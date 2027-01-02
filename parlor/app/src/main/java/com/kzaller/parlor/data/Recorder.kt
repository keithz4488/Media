package com.kzaller.parlor.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File

/** What the message box needs of a microphone. */
interface Mic {
    fun allowed(): Boolean
    /** [onFull] is called when the recording has reached the most a text can carry, and has stopped. */
    fun start(onFull: () -> Unit): Boolean
    /** Loudness since last asked, from 0 to 1. */
    fun level(): Float
    /** Null if nothing usable was recorded. */
    fun stop(): Attached?
    fun cancel()
}

/**
 * Android's recorder. For a text, what Android's own open source messaging app records for MMS: AMR speech in a 3GPP
 * file, which is small and which phones of every kind and age can play. Other apps get clearer AAC.
 */
class Recorder(private val context: Context, private val files: Attachments, private val forText: Boolean, private val room: Long?) : Mic {
    private var recorder: MediaRecorder? = null
    private var file: File? = null

    override fun allowed() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun start(onFull: () -> Unit): Boolean {
        cancel()
        val to = files.blank(if (forText) "Voice message.3gp" else "Voice message.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            if (forText) {
                r.setOutputFormat(MediaRecorder.OutputFormat.THREE_GPP)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB)
            } else {
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setAudioSamplingRate(44_100)
                r.setAudioEncodingBitRate(64_000)
            }
            r.setOutputFile(to.path)
            // A little under, for the file's own index at the end.
            room?.let { r.setMaxFileSize(it - 8 * 1024) }
            r.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) onFull() }
            r.prepare()
            r.start()
            recorder = r
            file = to
            true
        } catch (e: Exception) {
            // Another app, or a call, may be holding the microphone.
            Log.w("Parlor", "Could not record", e)
            r.release()
            to.parentFile?.deleteRecursively()
            false
        }
    }

    override fun level() = runCatching { (recorder?.maxAmplitude ?: 0) / 32_767f }.getOrDefault(0f)

    override fun stop(): Attached? {
        val r = recorder ?: return null
        val made = file!!
        recorder = null
        file = null
        // Fails when it was let go at once, and when it had already stopped for being full.
        val stopped = runCatching { r.stop() }.isSuccess
        r.release()
        if (made.length() < 200 || (!stopped && room == null)) {
            made.parentFile?.deleteRecursively()
            return null
        }
        return Attached(made.path, made.name, if (forText) "audio/3gpp" else "audio/mp4")
    }

    override fun cancel() {
        recorder?.let { r -> runCatching { r.stop() }; r.release() }
        recorder = null
        file?.parentFile?.deleteRecursively()
        file = null
    }
}
