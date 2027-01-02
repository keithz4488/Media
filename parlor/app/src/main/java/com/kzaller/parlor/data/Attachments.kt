package com.kzaller.parlor.data

import android.content.ContentValues
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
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
    val isAudio get() = type.startsWith("audio/")
}

class Attachments(private val context: Context, /** Fetches a picture that is still on Discord. */ private val download: suspend (String, File) -> Unit = { _, _ -> error("Not on this phone") }) {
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

    /** A copy of a message's picture, video or other part with a proper name and type, which the stored one lacks. */
    suspend fun picture(address: String): Attached? = withContext(Dispatchers.IO) {
        runCatching {
            val uri = if (!address.startsWith("https:")) Uri.parse(address)
            else blank(Uri.parse(address).lastPathSegment.orEmpty().takeLast(80)).let { download(address, it); Uri.fromFile(it) }
            val look = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, look) }
            val types = MimeTypeMap.getSingleton()
            val type = look.outMimeType ?: context.contentResolver.getType(uri)?.substringBefore(';')?.lowercase()
                ?: types.getMimeTypeFromExtension(uri.lastPathSegment.orEmpty().substringAfterLast('.')) ?: "image/jpeg"
            val ending = if (type.endsWith("vcard")) "vcf" else types.getExtensionFromMimeType(type) ?: type.substringAfter('/')
            val file = File(File(outbox, UUID.randomUUID().toString()).apply { mkdirs() }, "Textris-${System.currentTimeMillis()}.${ending.replace("jpeg", "jpg")}")
            context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            Attached(file.path, file.name, type)
        }.onFailure { Log.w("Parlor", "Could not copy a picture", it) }.getOrNull()
    }

    /** Into the phone's gallery. Android 10 and up need no permission for it. */
    suspend fun saveToGallery(address: String): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val a = picture(address) ?: return false
        return withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val to = resolver.insert(if (a.type.startsWith("video/")) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, a.name)
                    put(MediaStore.Images.Media.MIME_TYPE, a.type)
                    put(MediaStore.Images.Media.RELATIVE_PATH, if (a.type.startsWith("video/")) "Movies/Textris" else "Pictures/Textris")
                })!!
                resolver.openOutputStream(to)!!.use { out -> File(a.path).inputStream().use { it.copyTo(out) } }
            }.onFailure { Log.w("Parlor", "Could not save a picture", it) }.isSuccess
        }
    }

    /** Somewhere to record into. */
    fun blank(name: String) = File(File(outbox, UUID.randomUUID().toString()).apply { mkdirs() }, name)

    /** A packed message, for Android to pick up and send. */
    fun parcel(bytes: ByteArray): Uri =
        share(File(File(outbox, UUID.randomUUID().toString()).apply { mkdirs() }, "message.pdu").apply { writeBytes(bytes) }.path)

    fun share(path: String): Uri = FileProvider.getUriForFile(context, context.packageName + ".files", File(path))

    /** A sent picture stays with its message; everything else is only passing through. */
    fun keep(a: Attached): File =
        File(File(context.filesDir, "images").apply { mkdirs() }, UUID.randomUUID().toString() + "." + a.name.substringAfterLast('.', "img")).also { File(a.path).copyTo(it) }

    /** The other app may still be reading a file well after it was handed over. */
    fun tidy() {
        outbox.listFiles { f -> System.currentTimeMillis() - f.lastModified() > 2 * 24 * 60 * 60_000L }?.forEach { it.deleteRecursively() }
    }

    fun clear() { outbox.deleteRecursively() }

    /** Opens the chat's own app with the message ready to send, as close to the right chat as that app allows. */
    fun handOver(c: Conversation, handle: ReplyHandle?, a: Attached?, text: String): Intent {
        val app = handle?.packageName
            ?: (if (c.source == Source.TEXTS) Telephony.Sms.getDefaultSmsPackage(context) else null)
            ?: c.source.packages.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }
            ?: c.source.packages.first()
        // Chats from notifications are filed under the other app's own id for them.
        val chat = handle?.chatId ?: c.id.takeIf { c.source != Source.TEXTS && it.startsWith("${c.source}:chat:") }?.removePrefix("${c.source}:chat:")
        return Intent(Intent.ACTION_SEND).setPackage(app).setType(a?.type ?: "text/plain").apply {
                if (a != null) {
                    val uri = share(a.path)
                    putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = ClipData(a.name, arrayOf(a.type), ClipData.Item(uri))
                }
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
