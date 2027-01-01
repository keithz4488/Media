package com.kzaller.parlor.data

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Telephony
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.kzaller.parlor.notify.ReplyHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Something picked to send, already copied into the app, since access to the original can lapse at any time. */
data class Attached(val path: String, val name: String, val type: String) {
    val isImage get() = type.startsWith("image/")
}

class Attachments(private val context: Context) {
    private val outbox get() = File(context.filesDir, "outbox")

    suspend fun take(uri: Uri): Attached? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val types = MimeTypeMap.getSingleton()
            val type = resolver.getType(uri) ?: types.getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl("$uri").lowercase()) ?: "application/octet-stream"
            val given = runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
            var name = given.orEmpty().substringAfterLast('/').replace(Regex("[\\x00-\\x1F\\\\:*?\"<>|]"), "_").takeLast(80).trim('.', ' ').ifEmpty { "file" }
            if ('.' !in name) types.getExtensionFromMimeType(type)?.let { name += ".$it" }
            val file = File(File(outbox, UUID.randomUUID().toString()).apply { mkdirs() }, name)
            resolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            Attached(file.path, name, type)
        }.onFailure { Log.w("Parlor", "Could not take a file", it) }.getOrNull()
    }

    fun share(path: String): Uri = FileProvider.getUriForFile(context, context.packageName + ".files", File(path))

    /** A sent picture stays with its message; everything else is only passing through. */
    fun keep(a: Attached): File =
        File(File(context.filesDir, "images").apply { mkdirs() }, UUID.randomUUID().toString() + "." + a.name.substringAfterLast('.', "img")).also { File(a.path).copyTo(it) }

    /** The other app may still be reading a file well after it was handed over. */
    fun tidy() {
        outbox.listFiles { f -> System.currentTimeMillis() - f.lastModified() > 2 * 24 * 60 * 60_000L }?.forEach { it.deleteRecursively() }
    }

    fun clear() { outbox.deleteRecursively() }

    /** Opens the chat's own app with the file ready to send, as close to the right chat as that app allows. */
    fun handOver(c: Conversation, handle: ReplyHandle?, a: Attached, text: String): Intent {
        val uri = share(a.path)
        val app = handle?.packageName
            ?: (if (c.source == Source.TEXTS) Telephony.Sms.getDefaultSmsPackage(context) else null)
            ?: c.source.packages.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }
            ?: c.source.packages.first()
        // Chats from notifications are filed under the other app's own id for them.
        val chat = handle?.chatId ?: c.id.takeIf { c.source != Source.TEXTS && it.startsWith("${c.source}:chat:") }?.removePrefix("${c.source}:chat:")
        return Intent(Intent.ACTION_SEND).setPackage(app).setType(a.type).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply {
                clipData = ClipData(a.name, arrayOf(a.type), ClipData.Item(uri))
                if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, text.trim())
                if (chat != null) putExtra(Intent.EXTRA_SHORTCUT_ID, chat)
                if (c.source == Source.TEXTS && !c.isGroup && c.address != null && !isRcsGroup(c.address)) putExtra("address", c.address)
            }
    }
}

/** Whether the other app's own reply box takes this kind of file. Few do, and only for pictures. */
fun ReplyHandle.takes(a: Attached) = a.isImage && action != null &&
    inputs.any { i -> i.allowedDataTypes.orEmpty().any { ClipDescription.compareMimeTypes(a.type, it) } }

private val unseen = Regex("""(?:.{1,60} )?sent (?:an?|you an?|\d+) (?:gif|photo|picture|image|video|sticker|voice message|audio|attachment|file)s?[.!]?""", RegexOption.IGNORE_CASE)

/** "Sent a GIF.": all some apps put in a notification, with the thing itself left out. */
fun isStandIn(text: String) = unseen.matches(text.trim())
