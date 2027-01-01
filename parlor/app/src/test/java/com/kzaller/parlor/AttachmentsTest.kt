package com.kzaller.parlor

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Attached
import com.kzaller.parlor.data.Attachments
import com.kzaller.parlor.data.Contacts
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Delivery
import com.kzaller.parlor.data.MessageStore
import com.kzaller.parlor.data.ParlorDatabase
import com.kzaller.parlor.data.Prefs
import com.kzaller.parlor.data.Sender
import com.kzaller.parlor.data.SmsSync
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.isStandIn
import com.kzaller.parlor.data.takes
import com.kzaller.parlor.notify.Alerts
import com.kzaller.parlor.notify.NotificationInbox
import com.kzaller.parlor.notify.NotificationParser
import com.kzaller.parlor.ui.linked
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AttachmentsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, ParlorDatabase::class.java).allowMainThreadQueries().build()
    private val store = MessageStore(db)
    private val prefs = Prefs(context)
    private val files = Attachments(context)
    private val inbox = NotificationInbox(context, store, SmsSync(context, store, Contacts(context), prefs), prefs, Alerts(context, store, prefs))

    @Before fun types() = with(shadowOf(MimeTypeMap.getSingleton())) {
        addExtensionMimeTypeMapping("jpg", "image/jpeg"); addExtensionMimeTypeMapping("pdf", "application/pdf")
        // It remembers folders for the life of the process, and every test here gets a new one.
        FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null).let { (it as MutableMap<*, *>).clear() }
    }
    @After fun close() = db.close()

    private fun picked(name: String): Attached = runBlocking {
        files.take(Uri.fromFile(File(context.cacheDir, name).apply { writeText("data") }))!!
    }
    private suspend fun messages(id: String) = store.dao.watchMessages(id, 100).first()
    private fun note(data: Boolean) = Notification.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email)
        .setContentTitle("Sam").setContentText("hey").setShortcutId("t42")
        .addAction(Notification.Action.Builder(null, "Reply", PendingIntent.getBroadcast(context, 0, Intent("reply").setPackage(context.packageName), PendingIntent.FLAG_MUTABLE))
            .addRemoteInput(RemoteInput.Builder("text").apply { if (data) setAllowDataType("image/*", true) }.build()).build())

    @Test fun `opens the other app with the file, aimed at the chat`() {
        val a = picked("trip.jpg")
        val i = files.handOver(Conversation("MESSENGER:chat:t42", Source.MESSENGER, "Sam"), null, a, " look ")
        assertEquals("com.facebook.orca", i.`package`)
        assertEquals("t42", i.getStringExtra(Intent.EXTRA_SHORTCUT_ID))
        assertEquals("look", i.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("image/jpeg", i.type)
        assertTrue(i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("content", i.clipData!!.getItemAt(0).uri.scheme)
        assertEquals("+15550100", files.handOver(Conversation("TEXTS:thread:1", Source.TEXTS, "Ana", address = "+15550100"), null, a, "").getStringExtra("address"))
        // A group's made-up code is no use to anyone.
        assertNull(files.handOver(Conversation("TEXTS:thread:2", Source.TEXTS, "G", true, "d4vtcnjvguydcmbqge2aabcdefgh"), null, a, "").getStringExtra("address"))
    }

    @Test fun `sends a picture from here only where the reply box takes one`() = runBlocking {
        val a = picked("trip.jpg")
        assertFalse(NotificationParser.replyHandle("0|com.facebook.orca|1|x|1", note(false).build()).takes(a))
        inbox.receive("0|com.facebook.orca|1|x|1", Source.MESSENGER, note(true).build(), System.currentTimeMillis())
        val handle = inbox.handles.value.getValue("MESSENGER:chat:t42")
        assertEquals("com.facebook.orca", handle.packageName)
        assertTrue(handle.takes(a)); assertFalse(handle.takes(picked("notes.pdf")))
        Sender(context, store, inbox, files).sendFile("MESSENGER:chat:t42", "look", a)
        shadowOf(Looper.getMainLooper()).idle()
        val sent = messages("MESSENGER:chat:t42").first { it.fromMe }
        assertEquals(Delivery.SENT, sent.delivery)
        assertTrue(File(Uri.parse(sent.attachment).path!!).exists())
        val reply = shadowOf(context as Application).broadcastIntents.last { it.action == "reply" }
        assertEquals("look", RemoteInput.getResultsFromIntent(reply).getCharSequence("text").toString())
        assertEquals("content", RemoteInput.getDataResultsFromIntent(reply, "text").getValue("image/jpeg").scheme)
    }

    @Test fun `a picture that arrives after the words joins them`() = runBlocking {
        fun gif() = Notification.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle("Sam").setContentText("Sent a GIF.").setShortcutId("t1").setWhen(5_000)
        inbox.receive("k", Source.MESSENGER, gif().build(), 5_000)
        assertNull(messages("MESSENGER:chat:t1").single().attachment)
        inbox.receive("k", Source.MESSENGER, gif().setStyle(Notification.BigPictureStyle().bigPicture(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)).setSummaryText("Sent a GIF.")).build(), 5_000)
        assertNotNull(messages("MESSENGER:chat:t1").single().attachment)
    }

    @Test fun `knows a stand-in from a real message, and a link from a kiss`() {
        for (s in listOf("Sent a GIF.", "Trevor sent a photo.", "sent you a sticker", "Ana sent 3 photos")) assertTrue(s, isStandIn(s))
        for (s in listOf("I sent a photo to Mom yesterday", "GIF", "Sent a check")) assertFalse(s, isStandIn(s))
        fun links(t: String) = linked(t).let { it.getLinkAnnotations(0, it.length).size }
        assertEquals(0, links("give the baby a kiss.\uD83C\uDF89\uD83D\uDE18"))
        assertEquals(1, links("menu is at example.com/menu")); assertEquals(1, links("https://photos.example.com:47443/share/a_b-c"))
    }
}
