package com.kzaller.parlor.data

import android.telephony.PhoneNumberUtils
import com.google.android.mms.pdu_alt.PduHeaders
import com.google.android.mms.pdu_alt.PduParser
import com.google.android.mms.pdu_alt.SendConf
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.telephony.SmsManager
import com.google.android.mms.ContentType
import com.google.android.mms.pdu_alt.CharacterSets
import com.google.android.mms.pdu_alt.EncodedStringValue
import com.google.android.mms.pdu_alt.PduBody
import com.google.android.mms.pdu_alt.PduComposer
import com.google.android.mms.pdu_alt.PduPart
import com.google.android.mms.pdu_alt.SendReq
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Group texts and pictures. Android does the sending, and files a copy in the phone's own message store, so the
 * normal texting app shows it too. All that is left to do here is pack the message up.
 */
class Mms(private val context: Context) {
    /** A picture, recording or clip. [millis] is how long to show or play it. */
    class Picture(val bytes: ByteArray, val type: String, val millis: Long = 5_000)

    /** Carriers cap the whole message; the margin is for everything around the picture. */
    fun room(sms: SmsManager): Int {
        val limit = runCatching { sms.carrierConfigValues?.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE) }.getOrNull()?.takeIf { it > 0 } ?: (300 * 1024)
        return limit - 12 * 1024
    }

    /** Sound and video go as they are or not at all: of the kinds the MMS standard lists, and small enough. */
    fun carries(file: File, type: String, room: Int) = (ContentType.isSupportedAudioType(type) || ContentType.isSupportedVideoType(type)) && file.length() in 1..room

    /** [file] as it is if it fits, otherwise shrunk until it does. Null for a moving picture that is too big. */
    fun fit(file: File, type: String, sms: SmsManager): Picture? = fit(file, type, room(sms))

    internal fun fit(file: File, type: String, room: Int): Picture? {
        if (type in setOf("image/jpeg", "image/png", "image/gif") && file.length() <= room) return Picture(file.readBytes(), type)
        if (carries(file, type, room)) return Picture(file.readBytes(), type, lengthOf(file) ?: 5_000)
        if (type == "image/gif" || !type.startsWith("image/")) return null
        var edge = 2048
        while (edge >= 320) {
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, info, _ ->
                val scale = min(1.0, edge.toDouble() / maxOf(info.size.width, info.size.height))
                d.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            for (quality in listOf(88, 75, 60)) {
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                if (out.size() <= room) return Picture(out.toByteArray(), "image/jpeg")
            }
            edge = (edge / sqrt(2.0)).toInt()
        }
        return null
    }

    private fun lengthOf(file: File): Long? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.path)
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (e: RuntimeException) {
            null
        } finally {
            reader.release()
        }
    }

    internal fun pack(to: List<String>, text: String, picture: Picture?): ByteArray {
        val body = PduBody()
        val names = mutableListOf<String>()
        fun part(name: String, type: String, bytes: ByteArray, charset: Int? = null) = body.addPart(PduPart().apply {
            setContentType(type.toByteArray())
            setContentLocation(name.toByteArray())
            setContentId(name.substringBefore('.').toByteArray())
            charset?.let { setCharset(it) }
            data = bytes
        })
        if (picture != null) {
            val kind = picture.type.substringBefore('/')
            val name = "$kind." + picture.type.substringAfter('/').let { mapOf("jpeg" to "jpg", "3gpp" to "3gp", "mpeg" to "mp3")[it] ?: it }
            part(name, picture.type, picture.bytes)
            names += when (kind) {
                "audio" -> """<audio src="$name"/>"""
                "video" -> """<video src="$name" region="Image"/>"""
                else -> """<img src="$name" region="Image"/>"""
            }
        }
        if (text.isNotEmpty()) {
            part("text.txt", "text/plain", text.toByteArray(), CharacterSets.UTF_8)
            names += """<text src="text.txt" region="Text"/>"""
        }
        // The running order, which some carriers insist on and expect first.
        val order = """<smil><head><layout><root-layout/><region id="Image" top="0" left="0" height="80%" width="100%"/>""" +
            """<region id="Text" top="80%" left="0" height="20%" width="100%"/></layout></head><body><par dur="${picture?.millis ?: 5_000}ms">${names.joinToString("")}</par></body></smil>"""
        body.addPart(0, PduPart().apply {
            setContentId("smil".toByteArray()); setContentLocation("smil.xml".toByteArray()); setContentType("application/smil".toByteArray()); data = order.toByteArray()
        })
        val message = SendReq().apply {
            setTo(EncodedStringValue.encodeStrings(to.map { if ('@' in it) it else PhoneNumberUtils.stripSeparators(it) }.toTypedArray()))
            date = System.currentTimeMillis() / 1000
            setBody(body)
            messageClass = "personal".toByteArray()
            expiry = 7 * 24 * 60 * 60L
            priority = NORMAL
            deliveryReport = NO
            readReport = NO
        }
        return PduComposer(context, message).make() ?: error("Message could not be packed")
    }

    /** Whether the carrier's answer turns the message down. Without an answer that can be read, it is taken as sent. */
    fun refused(answer: ByteArray?): Boolean = try {
        answer != null && (PduParser(answer, true).parse() as? SendConf)?.let { it.responseStatus != PduHeaders.RESPONSE_STATUS_OK } == true
    } catch (e: Throwable) {
        // Also covers the library's logger, which is left out of this app.
        false
    }

    fun send(sms: SmsManager, packed: Uri, sent: PendingIntent) = sms.sendMultimediaMessage(context, packed, null, null, sent)

    private companion object {
        // From the MMS standard.
        const val NORMAL = 0x81
        const val NO = 0x81
    }
}
