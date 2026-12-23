package com.extremecoffee.app

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.extremecoffee.app.data.LiveQuery
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.data.PushService
import com.extremecoffee.app.model.CoffeeEvent
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.messaging.RemoteMessage
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

/** Notifica dell'invito e pallino sull'icona: il numero e' la somma dei "number" delle notifiche presenti. */
@RunWith(RobolectricTestRunner::class)
class InviteNotificationsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    @Before fun setUp() {
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        nm.cancelAll()
    }

    private fun iconCount() = nm.activeNotifications.sumOf { maxOf(1, it.notification.number) }

    private fun push(vararg data: Pair<String, String>) {
        val msg = RemoteMessage.Builder("test").apply { data.forEach { addData(it.first, it.second) } }.build()
        Robolectric.buildService(PushService::class.java).create().get().onMessageReceived(msg)
    }

    private fun invitePush(id: String, minutes: Int = 15) = push(
        "title" to "Anna ti invita", "body" to "Bar Sport", "eventId" to id, "nav_route" to "invite/$id",
        "expiresAt" to (System.currentTimeMillis() + minutes * 60_000L).toString()
    )

    /** Come la notifica che FCM mostra ad app chiusa: tag scelto dal server, id 0. */
    private fun systemPush(tag: String) {
        Notifier.ensureChannel(ctx)
        nm.notify(tag, 0, Notification.Builder(ctx, "extreme_coffee_invites")
            .setSmallIcon(R.drawable.ic_notification).setNumber(1).build())
    }

    private fun event(id: String) = CoffeeEvent(id = id, launcherId = "anna", launcherName = "Anna", barName = "Bar Sport")

    @Test fun `ogni invito aumenta di uno il numero sull'icona`() {
        invitePush("a"); assertEquals(1, iconCount())
        invitePush("b"); assertEquals(2, iconCount())
        invitePush("c"); assertEquals(3, iconCount())
    }

    @Test fun `il canale degli inviti mostra il pallino ed e' ad alta importanza`() {
        Notifier.ensureChannel(ctx)
        val ch = nm.getNotificationChannel("extreme_coffee_invites")
        assertTrue(ch.canShowBadge())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, ch.importance)
    }

    @Test fun `push e app aperta non duplicano lo stesso invito`() {
        systemPush("invite_a")
        invitePush("a")
        Notifier.showInvite(ctx, event("a"))
        assertEquals(1, iconCount())
        assertTrue(nm.activeNotifications.single().notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
    }

    @Test fun `aprire l'invito toglie il pallino anche se la notifica l'ha mostrata il sistema`() {
        systemPush("invite_a"); systemPush("invite_b")
        Notifier.cancelInvite(ctx, "a")
        assertEquals(1, iconCount())
    }

    @Test fun `un push in ritardo non riporta il pallino di un invito gia' visto o rifiutato`() {
        Profile.addSeenInvite(ctx, "a"); Profile.addDeclined(ctx, "b")
        invitePush("a"); invitePush("b")
        assertEquals(0, iconCount())
    }

    @Test fun `annullamento toglie l'invito e avvisa`() {
        systemPush("invite_a")
        push("type" to "cancelled", "eventId" to "a", "title" to "Annullato", "body" to "x")
        assertNull(nm.activeNotifications.find { it.tag == "invite_a" })
        assertEquals(1, nm.activeNotifications.size)
    }

    @Test fun `invito scaduto non viene mostrato e quello attivo scade da solo`() {
        invitePush("vecchio", minutes = -1)
        assertEquals(0, iconCount())
        invitePush("a", minutes = 10)
        assertTrue(nm.activeNotifications.single().notification.timeoutAfter in 1..600_000L)
    }

    @Test fun `la pulizia tocca solo gli inviti conclusi`() {
        systemPush("invite_finito"); systemPush("invite_attivo"); systemPush("altro")
        Notifier.cancelFinishedInvites(ctx) { it == "finito" }
        assertEquals(setOf("invite_attivo", "altro"), nm.activeNotifications.map { it.tag }.toSet())
    }

    @Test fun `risposta al lanciatore resta separata dagli inviti e apre la schermata giusta`() {
        push("title" to "Luca arriva", "body" to "x", "eventId" to "a", "nav_route" to "launched/a",
            "expiresAt" to (System.currentTimeMillis() + 60_000).toString())
        Notifier.cancelInvite(ctx, "a")
        val n = nm.activeNotifications.single()
        assertNull(n.tag)
        assertEquals("launched/a", shadowOf(n.notification.contentIntent).savedIntent.getStringExtra("nav_route"))
        Notifier.cancelResponse(ctx, "a")
        assertEquals(0, nm.activeNotifications.size)
    }

    @Test fun `toccare l'invito apre quell'invito`() {
        invitePush("a")
        val pi = nm.activeNotifications.single().notification.contentIntent
        assertEquals("invite/a", shadowOf(pi).savedIntent.getStringExtra("nav_route"))
    }

    @Test fun `avviso notifiche spente`() {
        assertTrue(Notifier.invitesEnabled(ctx))
        shadowOf(nm).setNotificationsEnabled(false)
        assertFalse(Notifier.invitesEnabled(ctx))
    }

    @Test fun `l'ascolto degli inviti aspetta l'accesso e riparte dopo un errore`() {
        var ready: (() -> Unit)? = null
        val listeners = mutableListOf<(FirebaseFirestoreException?) -> Unit>()
        val q = LiveQuery(whenReady = { if (ready == null) ready = it else it() }) { _, cb ->
            listeners += { cb(null, it) }; null
        }
        q.start("io") {}
        assertEquals(0, listeners.size)
        ready!!()
        assertEquals(1, listeners.size)
        q.start("io") {}
        assertEquals("un solo ascolto", 1, listeners.size)
        listeners[0](FirebaseFirestoreException("x", FirebaseFirestoreException.Code.PERMISSION_DENIED))
        shadowOf(Looper.getMainLooper()).idleFor(6, TimeUnit.SECONDS)
        assertEquals(2, listeners.size)
    }
}
