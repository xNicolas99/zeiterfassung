package io.github.xnicolas99.zeiterfassung

import org.json.JSONObject
import java.io.*
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal fun ByteArray.reportHex() = joinToString("") { "%02x".format(it) }

internal fun InputStream.reportDigest(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(65536)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        digest.update(buffer, 0, n)
    }
    return digest.digest().reportHex()
}

internal fun List<Entry>.fileIds() = asSequence()
    .filter { it.kind == "FILE" && !it.deleted }
    .map { it.str("sha256") }
    .toSortedSet()
    .onEach { require(it.matches(Regex("[a-f0-9]{64}"))) }

internal data class Snapshot(
    val rows: List<Entry>,
    val settings: JSONObject,
    val created: Long = System.currentTimeMillis()
)

/**
 * Independent of Android Keystore. Each chunk has a unique counter nonce under a fresh key.
 * An authenticated empty record terminates the stream. Neither truncation nor reordering is valid.
 * Limits apply in both directions. No archive paths or decompression from untrusted input.
 */
internal object PortableBackup {
    private const val CHUNK = 65536
    private const val MAX_RECORD = 4 * 1024 * 1024
    private const val MAX_COUNT = 500_000
    private const val MAX_JSON = 64L * 1024 * 1024
    private const val MAX_BINARY = 8L * 1024 * 1024 * 1024
    private val magic = "WLOGBAK1".toByteArray()

    private class Session(val header: ByteArray, password: CharArray) {
        private val key: SecretKey
        private var counter = 0

        init {
            val spec = PBEKeySpec(password, header.copyOfRange(8, 24), 600_000, 256)
            try {
                key = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).encoded, "AES")
            } finally {
                spec.clearPassword()
            }
        }

        fun crypt(mode: Int, bytes: ByteArray, size: Int): ByteArray {
            check(counter < Int.MAX_VALUE)
            val nonce = ByteBuffer.allocate(12).put(header, 24, 8).putInt(counter++).array()
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(mode, key, GCMParameterSpec(128, nonce))
                updateAAD(header)
                doFinal(bytes, 0, size)
            }
        }
    }

    private class Sink(val dest: DataOutputStream, val session: Session) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            var sent = 0
            while (sent < len) {
                val n = minOf(CHUNK, len - sent)
                val p = off + sent
                seal(if (p == 0) b else b.copyOfRange(p, p + n), n)
                sent += n
            }
        }

        fun finish() = seal(ByteArray(0), 0)

        private fun seal(bytes: ByteArray, n: Int) {
            val sealed = session.crypt(Cipher.ENCRYPT_MODE, bytes, n)
            dest.writeInt(sealed.size)
            dest.write(sealed)
        }
    }

    private class Source(val src: DataInputStream, val session: Session) : InputStream() {
        private var block = ByteArray(0)
        private var index = 0
        private var ended = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 255
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (ended) return -1
            if (index == block.size) {
                val n = src.readInt()
                require(n in 16..CHUNK + 16)
                block = session.crypt(Cipher.DECRYPT_MODE, ByteArray(n).also { src.readFully(it) }, n)
                index = 0
                if (block.isEmpty()) {
                    require(src.read() == -1)
                    ended = true
                    return -1
                }
            }
            val count = minOf(len, block.size - index)
            block.copyInto(b, off, index, index + count)
            index += count
            return count
        }
    }

    fun write(dest: OutputStream, password: CharArray, data: Snapshot, dir: File) {
        require(password.size >= 12 && data.rows.size <= MAX_COUNT && verifyChain(data.rows))
        val header = magic + ByteArray(24).also { SecureRandom().nextBytes(it) }
        dest.write(header)
        val sink = Sink(DataOutputStream(dest), Session(header, password))
        val out = DataOutputStream(BufferedOutputStream(sink, CHUNK))
        var bytes = 0L
        fun record(json: JSONObject) {
            val raw = json.toString().toByteArray()
            bytes += raw.size
            require(raw.size <= MAX_RECORD && bytes <= MAX_JSON)
            out.writeInt(raw.size)
            out.write(raw)
        }
        out.writeLong(data.created)
        record(data.settings)
        out.writeInt(data.rows.size)
        data.rows.forEach { record(it.json()) }
        var remaining = MAX_BINARY
        for (hash in data.rows.fileIds()) {
            val file = File(dir, hash)
            val size = file.length()
            require(file.isFile && size in 0..remaining)
            remaining -= size
            out.writeLong(size)
            check(file.inputStream().use { it.copyTo(out, CHUNK / 2) } == size)
        }
        out.flush()
        sink.finish()
        dest.flush()
    }

    /** Supply an empty, private staging directory only when restoring. */
    fun read(source: InputStream, password: CharArray, staging: File? = null): Snapshot {
        val raw = DataInputStream(source)
        val header = ByteArray(32).also { raw.readFully(it) }
        require(header.copyOfRange(0, 8).contentEquals(magic))
        val input = DataInputStream(BufferedInputStream(Source(raw, Session(header, password)), CHUNK))
        var bytes = 0L
        fun record(): JSONObject {
            val size = input.readInt()
            bytes += size
            require(size in 2..MAX_RECORD && bytes <= MAX_JSON)
            return JSONObject(ByteArray(size).also { input.readFully(it) }.decodeToString(throwOnInvalidSequence = true))
        }
        val created = input.readLong()
        val settings = record()
        val count = input.readInt()
        require(count in 0..MAX_COUNT)
        val rows = List(count) { parseEntry(record()) }
        require(verifyChain(rows))
        val buffer = ByteArray(CHUNK)
        var remaining = MAX_BINARY
        for (hash in rows.fileIds()) {
            var n = input.readLong()
            require(n in 0..remaining)
            remaining -= n
            val digest = MessageDigest.getInstance("SHA-256")
            staging?.let { File(it, hash).outputStream() }.use { dest ->
                while (n > 0) {
                    val size = minOf(n, buffer.size.toLong()).toInt()
                    input.readFully(buffer, 0, size)
                    dest?.write(buffer, 0, size)
                    digest.update(buffer, 0, size)
                    n -= size
                }
            }
            require(digest.digest().reportHex() == hash)
        }
        require(input.read() == -1)
        return Snapshot(rows, settings, created)
    }
}
