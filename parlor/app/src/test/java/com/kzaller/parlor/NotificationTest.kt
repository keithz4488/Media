package com.kzaller.parlor

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.test.core.app.ApplicationProvider
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Route
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.routeFor
import com.kzaller.parlor.notify.NotificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NotificationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun builder() = NotificationCompat.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email)

    @Test fun `reads a group chat with my own replies in it`() {
        val me = Person.Builder().setName("Me").setKey("me").build()
        val sam = Person.Builder().setName("Sam").setKey("sam").build()
        val n = builder().setShortcutId("t42").setStyle(
            NotificationCompat.MessagingStyle(me).setConversationTitle("Trip").setGroupConversation(true)
                .addMessage("Who drives?", 10, sam).addMessage("I can", 20, null as Person?).addMessage("Great", 30, sam),
        ).build()
        val p = NotificationParser.parse(n, Source.MESSENGER, 99)!!
        assertEquals("Trip", p.title)
        assertEquals("t42", p.chatKey)
        assertTrue(p.isGroup)
        assertEquals(listOf(false, true, false), p.messages.map { it.fromMe })
        assertEquals(listOf("Sam", null, "Sam"), p.messages.map { it.sender })
        assertEquals(listOf(10L, 20L, 30L), p.messages.map { it.at })
    }

    @Test fun `reads a plain notification and drops the count from its title`() {
        val p = NotificationParser.parse(builder().setContentTitle("Sam (3 messages)").setContentText("yo").setWhen(50).build(), Source.DISCORD, 99)!!
        assertEquals("Sam", p.title)
        assertEquals("yo", p.messages.single().text)
        assertEquals(50, p.messages.single().at)
    }

    @Test fun `ignores calls, summaries and ongoing notices`() {
        fun base() = builder().setContentTitle("Sam").setContentText("x")
        assertNull(NotificationParser.parse(base().setCategory(Notification.CATEGORY_CALL).build(), Source.MESSENGER, 1))
        assertNull(NotificationParser.parse(base().setOngoing(true).build(), Source.MESSENGER, 1))
        assertNull(NotificationParser.parse(base().setGroup("g").setGroupSummary(true).build(), Source.MESSENGER, 1))
    }

    @Test fun `finds the reply action, and routes replies correctly`() {
        val pi = PendingIntent.getBroadcast(context, 0, Intent("reply").setPackage(context.packageName), PendingIntent.FLAG_MUTABLE)
        val n = Notification.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email)
            .addAction(Notification.Action.Builder(null, "Like", pi).build())
            .addAction(Notification.Action.Builder(null, "Reply", pi).addRemoteInput(RemoteInput.Builder("text").build()).build()).build()
        val handle = NotificationParser.replyHandle("k", n)
        assertNotNull(handle.action)
        assertEquals("text", handle.inputs.single().resultKey)

        val none = NotificationParser.replyHandle("k", builder().build())
        assertNull(none.action)

        val text = Conversation("a", Source.TEXTS, "Ana", address = "+15550100")
        assertEquals(Route.SMS, routeFor(text, handle, smsAllowed = true, newestIsRcs = false))
        assertEquals(Route.APP_REPLY, routeFor(text, handle, smsAllowed = true, newestIsRcs = true))
        assertEquals(Route.SMS, routeFor(text, null, smsAllowed = true, newestIsRcs = true))
        // A group text must never go out as an SMS to one person.
        assertEquals(Route.HAND_OVER, routeFor(text.copy(isGroup = true, address = null), null, smsAllowed = true, newestIsRcs = false))
        val group = text.copy(isGroup = true, address = null, smsThreadId = 7)
        assertEquals(Route.MMS, routeFor(group, null, smsAllowed = true, newestIsRcs = false))
        assertEquals(Route.APP_REPLY, routeFor(group, handle, smsAllowed = true, newestIsRcs = false))
        assertEquals(Route.HAND_OVER, routeFor(group, null, smsAllowed = false, newestIsRcs = false))
        assertEquals(Route.HAND_OVER, routeFor(Conversation("b", Source.DISCORD, "Sam"), null, smsAllowed = true, newestIsRcs = false))
    }

    @Test fun `knows which app belongs where`() {
        assertEquals(Source.DISCORD, Source.ofPackage("com.discord", null))
        assertEquals(Source.TEXTS, Source.ofPackage("org.fossify.messages", "org.fossify.messages"))
        assertNull(Source.ofPackage("com.example.bank", "org.fossify.messages"))
    }
}
