package com.kzaller.parlor

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.google.android.mms.pdu_alt.PduParser
import com.google.android.mms.pdu_alt.SendReq
import com.kzaller.parlor.data.Mms
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Random

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class MmsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val mms = Mms(context)

    @Test fun `a packed group message opens again with everyone and everything in it`() {
        val picture = Mms.Picture(ByteArray(5_000) { it.toByte() }, "image/jpeg")
        val read = PduParser(mms.pack(listOf("+15550100", "(555) 010-0142"), "Hi \uD83D\uDE02 \u65E5\u672C", picture), true).parse() as SendReq
        assertEquals(2, read.to.size)
        assertTrue(read.to[0].string.startsWith("+15550100"))
        assertTrue(read.to[1].string.startsWith("5550100142"))
        val parts = (0 until read.body.partsNum).map { read.body.getPart(it) }
        assertEquals(listOf("application/smil", "image/jpeg", "text/plain"), parts.map { String(it.contentType) })
        assertArrayEquals(picture.bytes, parts[1].data)
        assertEquals("Hi \uD83D\uDE02 \u65E5\u672C", String(parts[2].data))
        val words = PduParser(mms.pack(listOf("+15550100"), "just words", null), true).parse() as SendReq
        assertEquals(2, words.body.partsNum)
    }

    @Test fun `tells a refusal from a yes`() {
        // X-Mms-Message-Type: m-send-conf, a transaction id, version 1.0, then the response status.
        fun answer(status: Int) = byteArrayOf(0x8C.toByte(), 0x81.toByte(), 0x98.toByte(), 'T'.code.toByte(), 0, 0x8D.toByte(), 0x90.toByte(), 0x92.toByte(), status.toByte())
        assertEquals(false, mms.refused(answer(0x80)))
        assertEquals(true, mms.refused(answer(0xE0)))
        assertEquals(false, mms.refused(null)); assertEquals(false, mms.refused(byteArrayOf(1, 2, 3)))
    }

    @Test fun `a big photo is shrunk to what the carrier takes`() {
        val random = Random(1)
        val noisy = Bitmap.createBitmap(IntArray(1600 * 1200) { random.nextInt() or (0xFF shl 24) }, 1600, 1200, Bitmap.Config.ARGB_8888)
        val file = File(context.cacheDir, "big.png").apply { outputStream().use { noisy.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val fitted = mms.fit(file, "image/png", 250_000)!!
        assertTrue(fitted.bytes.size <= 250_000)
        assertEquals("image/jpeg", fitted.type)
        val look = BitmapFactory.decodeByteArray(fitted.bytes, 0, fitted.bytes.size)
        assertEquals(1600f / 1200, look.width.toFloat() / look.height, 0.02f)
        // A GIF would stop moving, so it is left to the other app.
        assertNull(mms.fit(file, "image/gif", 250_000))
        assertEquals(file.length().toInt(), mms.fit(file, "image/png", 90_000_000)!!.bytes.size)
    }
}
