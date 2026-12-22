package io.github.xnicolas99.zeiterfassung

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val SIGNER_ALIAS = "WorkLog.Export.1"

@Synchronized private fun reportSigner(): KeyPair {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val privateKey = store.getKey(SIGNER_ALIAS, null) as? PrivateKey
    if (privateKey != null) return KeyPair(store.getCertificate(SIGNER_ALIAS).publicKey, privateKey)
    return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
        initialize(KeyGenParameterSpec.Builder(SIGNER_ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256).build())
        generateKeyPair()
    }
}

internal fun signerFingerprint(): String =
    MessageDigest.getInstance("SHA-256").digest(reportSigner().public.encoded).asHex()

internal fun Report.writeArchive(dest: OutputStream, folder: File, signer: KeyPair = reportSigner()) {
    val hashes = this.files.fileIds()
    // Fail before even a ZIP header reaches the stream. Verify again during copying.
    for (hash in hashes) check(File(folder, hash).inputStream().use { it.reportDigest() } == hash)
    // The digest covers each uncompressed file. The signed manifest also binds the public key.
    val files = JSONObject()
    val zip = ZipOutputStream(dest)
    fun item(name: String, expected: String? = null, write: (OutputStream) -> Unit) {
        val hash = MessageDigest.getInstance("SHA-256")
        zip.putNextEntry(ZipEntry(name))
        write(DigestOutputStream(zip, hash))
        zip.closeEntry()
        val actual = hash.digest().asHex()
        check(expected == null || actual == expected)
        files.put(name, actual)
    }
    item("worklog.json") { it.write(json().toString().toByteArray()) }
    item("zeiten.csv") { writeCsv(it) }
    item("nachweis.pdf") { writePdf(it) }
    for (hash in hashes) {
        item("attachments/$hash", hash) { out -> File(folder, hash).inputStream().use { it.copyTo(out) } }
    }
    item("public.der") { it.write(signer.public.encoded) }
    val manifest = JSONObject().put("schemaVersion", 1)
        .put("created", options.now).put("signatureAlgorithm", "SHA256withECDSA")
        .put("sha256", files).toString().toByteArray()
    val signature = Signature.getInstance("SHA256withECDSA").run {
        initSign(signer.private)
        update(manifest)
        sign()
    }
    check(Signature.getInstance("SHA256withECDSA").run {
        initVerify(signer.public)
        update(manifest)
        verify(signature)
    })
    for ((name, value) in listOf("manifest.json" to manifest, "manifest.sig" to signature)) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(value)
        zip.closeEntry()
    }
    zip.finish()
}

private suspend fun Report.saveSettlement(context: Context, uri: Uri) {
    val folder = attachments(context)
    val temporary = File.createTempFile("settlement", ".part", folder)
    try {
        temporary.outputStream().use {
            writePdf(it)
            it.fd.sync()
        }
        val hash = temporary.inputStream().use { it.reportDigest() }
        val target = File(folder, hash)
        if (target.exists()) check(target.inputStream().use { it.reportDigest() } == hash)
        else check(temporary.renameTo(target))
        val data = JSONObject().put("name", options.filename).put("mime", "application/pdf")
            .put("sha256", hash).put("link", "private-settlement")
            .put("from", options.from.toString()).put("to", options.to.toString()).put("date", options.to.toString())
            .put("report", options.kind.title).put("head", all.lastOrNull()?.hash.orEmpty())
        ledger(context).put("FILE", options.to.ms(), data, source = "Abschluss")
        copyVersion(context, target, uri)
    } finally {
        temporary.delete()
    }
}

internal suspend fun writeReport(context: Context, options: ReportOptions, uri: Uri) = withContext(Dispatchers.IO) {
    require(uri.scheme == "content")
    val report = Report(ledger(context).rows(), options)
    if (options.kind.settlement) return@withContext report.saveSettlement(context, uri)
    if (options.kind == ReportKind.ARCHIVE) {
        check(report.files.map { it.id }.toSet() == options.selected)
        val temp = File.createTempFile("archive-", ".part", context.cacheDir)
        try {
            temp.outputStream().buffered().use { report.writeArchive(it, attachments(context)) }
            copyVersion(context, temp, uri)
        } finally {
            temp.delete()
        }
        return@withContext
    }
    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).buffered().use { out ->
        when (options.kind) {
            ReportKind.CSV -> report.writeCsv(out)
            ReportKind.EXCEL -> report.writeExcel(out)
            ReportKind.JSON -> out.write(report.json().toString().toByteArray())
            else -> report.writePdf(out)
        }
    }
}
