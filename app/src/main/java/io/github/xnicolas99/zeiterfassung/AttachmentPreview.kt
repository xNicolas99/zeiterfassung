package io.github.xnicolas99.zeiterfassung

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class PreviewContent(val text: String, val image: Bitmap? = null, val external: Boolean = false)

private fun previewFile(file: File, mime: String): PreviewContent {
    if (mime == "text/plain") {
        val text = file.bufferedReader().use { reader ->
            val chunk = CharArray(1200)
            String(chunk,0,reader.read(chunk).coerceAtLeast(0))
        }
        return PreviewContent(text)
    }
    if (mime == "application/pdf") {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { pdf ->
                pdf.openPage(0).use { page ->
                    val scale = 1024f / maxOf(page.width, page.height)
                    val bitmap = Bitmap.createBitmap((page.width*scale).toInt().coerceIn(1,1024),
                        (page.height*scale).toInt().coerceIn(1,1024), Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return PreviewContent("Seite 1 von ${pdf.pageCount}",bitmap)
                }
            }
        }
    }
    if (mime.startsWith("image/")) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path,options)
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 1024)
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        options.inJustDecodeBounds = false
        return PreviewContent("Bildvorschau", checkNotNull(BitmapFactory.decodeFile(file.path,options)))
    }
    return PreviewContent("Für dieses Format ist eine andere App nötig. Die ausgewählte App darf die Datei lesen und kann eine Kopie behalten.", external = true)
}

@Composable
internal fun AttachmentPreview(file: Entry, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val content by produceState<PreviewContent?>(null, file.seq) {
        value = try {
            withContext(Dispatchers.IO) { previewFile(checkedFile(context,file),file.str("mime")) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            PreviewContent("Prüfung oder Vorschau fehlgeschlagen.")
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Vorschau · Nr. ${file.seq}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(file.str("name"))
                Hint("Importiert ${stamp(file.recorded)} · SHA-256 ${file.str("sha256")}")
                Text(content?.text ?: "Datei wird geprüft …")
                content?.image?.let { Image(it.asImageBitmap(), file.str("name"), Modifier.fillMaxWidth()) }
                if (content?.external == true) {
                    TextButton({
                        scope.launch {
                            try {
                                openDocument(context,file)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                context.tell("Die Datei konnte nicht geöffnet werden.")
                            }
                        }
                    }) { Text("In anderer App öffnen") }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Schließen") } }
    )
}
