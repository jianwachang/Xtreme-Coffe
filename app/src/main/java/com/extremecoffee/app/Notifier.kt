package com.extremecoffee.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.extremecoffee.app.model.CoffeeEvent
import com.extremecoffee.app.model.InviteResponse

object Notifier {
    private const val CHANNEL = "extreme_coffee_invites"

    // Le notifiche partono anche da servizi/worker, dove il Context di sistema non conosce
    // la lingua scelta dall'utente (su Android 8-12): la applichiamo qui.
    private fun loc(context: Context): Context =
        com.extremecoffee.app.data.LocaleManager.wrap(context)

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        // Ricreare il canale con lo stesso id non lo duplica: ne aggiorna solo il nome.
        // Cosi' anche il nome del canale (visibile nelle impostazioni notifiche di Android)
        // segue la lingua scelta quando l'utente la cambia.
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, loc(context).getString(R.string.notif_channel), NotificationManager.IMPORTANCE_HIGH)
        )
    }

    private fun hasPerm(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** PendingIntent che apre l'app nella sezione [route] (deep-link via MainActivity). */
    private fun contentPI(context: Context, requestCode: Int, route: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("nav_route", route)
        }
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    // Ogni invito ha UNA sola notifica, identificata da questo tag (id sempre 0, come fa FCM).
    // Il server usa lo stesso tag: cosi' la notifica mostrata dal sistema ad app chiusa e quella
    // creata dall'app sono la stessa, non si duplicano, e l'app puo' rimuoverla.
    // Il numero sull'icona e' la somma delle notifiche presenti: una per invito da vedere.
    private const val INVITE_TAG = "invite_"
    private const val INVITE_NOTIF_ID = 0
    private const val FCM_DEFAULT_TAG = "FCM-Notification"

    private fun inviteTag(eventId: String) = INVITE_TAG + eventId

    /** Rimuove la notifica di un singolo invito (visto, annullato, rifiutato o scaduto): il pallino si aggiorna. */
    fun cancelInvite(context: Context, eventId: String) {
        ContextCompat.getSystemService(context, NotificationManager::class.java)
            ?.cancel(inviteTag(eventId), INVITE_NOTIF_ID)
    }

    /** Rimuove le notifiche di invito per cui [isOver] e' vero (anche quelle mostrate dal sistema ad app chiusa). */
    fun cancelFinishedInvites(context: Context, isOver: (eventId: String) -> Boolean) {
        val nm = ContextCompat.getSystemService(context, NotificationManager::class.java) ?: return
        runCatching {
            nm.activeNotifications.forEach { n ->
                val tag = n.tag ?: return@forEach
                if (tag.startsWith(INVITE_TAG) && isOver(tag.removePrefix(INVITE_TAG))) nm.cancel(tag, n.id)
            }
        }
    }

    /** Rimuove i push senza tag nostro (inviati da un server non ancora aggiornato). */
    fun cancelUntaggedPushes(context: Context) {
        val nm = ContextCompat.getSystemService(context, NotificationManager::class.java) ?: return
        runCatching {
            nm.activeNotifications.forEach { n ->
                if (n.tag?.startsWith(FCM_DEFAULT_TAG) == true) nm.cancel(n.tag, n.id)
            }
        }
    }

    /** false se l'utente ha disattivato le notifiche dell'app o quelle degli inviti. */
    fun invitesEnabled(context: Context): Boolean {
        val nm = ContextCompat.getSystemService(context, NotificationManager::class.java) ?: return true
        if (!nm.areNotificationsEnabled()) return false
        val ch = nm.getNotificationChannel(CHANNEL) ?: return true
        return ch.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** Notifiche degli inviti attive E pallino sull'icona consentito. */
    fun invitesReady(context: Context): Boolean {
        val nm = ContextCompat.getSystemService(context, NotificationManager::class.java) ?: return true
        return invitesEnabled(context) && nm.getNotificationChannel(CHANNEL)?.canShowBadge() != false
    }

    /** Rimuove la notifica di risposta (accetta/rifiuta) di uno specifico invitato. */
    fun cancelResponse(context: Context, eventId: String) {
        ContextCompat.getSystemService(context, NotificationManager::class.java)
            ?.cancel(eventId.hashCode())
    }

    /** Rimuove TUTTE le notifiche dell'app. Usato alla riapertura per non lasciare avvisi di caffè scaduti. */
    /** Notifica del promemoria ricorrente. Tap = apre l'app. */
    fun showReminder(context: Context, label: String, notifId: Int) {
        if (!hasPerm(context)) return
        ensureChannel(context)
        val pi = contentPI(context, notifId, "home")
        val text = if (label.isBlank()) loc(context).getString(R.string.push_reminder_body)
        else loc(context).getString(R.string.push_reminder_body_with, label)
        val notif = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(loc(context).getString(R.string.push_reminder_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        ContextCompat.getSystemService(context, NotificationManager::class.java)?.notify(notifId, notif)
    }

    fun cancelAll(context: Context) {
        ContextCompat.getSystemService(context, NotificationManager::class.java)?.cancelAll()
    }

    /** Notifica di recap settimanale (statistiche + streak). Tap = apre l'app. */
    fun showRecap(context: Context, title: String, body: String) {
        if (!hasPerm(context)) return
        ensureChannel(context)
        val pi = contentPI(context, "recap".hashCode(), "home")
        val notif = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        ContextCompat.getSystemService(context, NotificationManager::class.java)
            ?.notify("recap".hashCode(), notif)
    }

    /** Notifica di annullamento. Persistente finché l'utente non la scarta. */
    fun showCancelled(context: Context, title: String, body: String, eventId: String?) {
        if (!hasPerm(context)) return
        ensureChannel(context)
        val pi = contentPI(context, ("cancel_" + (eventId ?: "")).hashCode(), "notifications")
        val notif = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        ContextCompat.getSystemService(context, NotificationManager::class.java)
            ?.notify(("cancel_" + (eventId ?: title)).hashCode(), notif)
    }

    /**
     * Notifica di invito creata dall'app stessa (rete di sicurezza quando l'app è aperta).
     * Usa lo STESSO tag della notifica push, quindi non si duplica mai.
     */
    fun showInvite(context: Context, event: CoffeeEvent) {
        if (!hasPerm(context)) return
        val remaining = event.remainingMillis()
        if (remaining <= 0L) return                 // già scaduto: non mostrare nulla
        ensureChannel(context)
        val pi = contentPI(context, event.id.hashCode(), "invite/${event.id}")
        val notif = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(loc(context).getString(R.string.push_invite_title, event.launcherName))
            .setContentText(loc(context).getString(R.string.push_invite_body, event.barName, event.minutes))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(remaining)             // sparisce da sola quando l'Extreme Coffee scade
            .setOnlyAlertOnce(true)                 // push + app aperta: suona una volta sola
            .setNumber(1)                           // ogni invito vale 1 nel contatore sull'icona
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(pi)
            .build()
        ContextCompat.getSystemService(context, NotificationManager::class.java)
            ?.notify(inviteTag(event.id), INVITE_NOTIF_ID, notif)
    }

    /** Notifica generica (usata dal push in primo piano). Se [expiresAt] è noto, scade da sola. */
    fun showRaw(context: Context, title: String, body: String, eventId: String?, expiresAt: Long? = null, route: String? = null) {
        if (!hasPerm(context)) return
        val now = System.currentTimeMillis()
        val remaining = expiresAt?.let { it - now }
        if (remaining != null && remaining <= 0L) return   // arrivato dopo la scadenza: ignora
        ensureChannel(context)
        val finalRoute = route?.takeIf { it.isNotBlank() }
            ?: if (!eventId.isNullOrBlank()) "invite/$eventId" else "notifications"
        val pi = contentPI(context, (eventId ?: title).hashCode(), finalRoute)
        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
        if (remaining != null) b.setTimeoutAfter(remaining)
        val nm = ContextCompat.getSystemService(context, NotificationManager::class.java)
        if (!eventId.isNullOrBlank() && finalRoute == "invite/$eventId") {
            b.setOnlyAlertOnce(true)
                .setNumber(1)
                .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            nm?.notify(inviteTag(eventId), INVITE_NOTIF_ID, b.build())
        } else {
            nm?.notify((eventId ?: title).hashCode(), b.build())
        }
    }

    /** Avvisa l'invitato che il suo invito è stato rifiutato in automatico (fermo per 5 minuti). */
    fun showAutoDeclined(context: Context, event: CoffeeEvent) {
        if (!hasPerm(context)) return
        ensureChannel(context)
        val id = ("auto_" + event.id).hashCode()
        val text = loc(context).getString(R.string.push_auto_declined_body, event.launcherName)
        val notif = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(loc(context).getString(R.string.push_auto_declined_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPI(context, id, "home"))
            .build()
        ContextCompat.getSystemService(context, NotificationManager::class.java)?.notify(id, notif)
    }

    /** Notifica al lanciatore (accetta/rifiuta). Scade insieme all'Extreme Coffee (fallback 30 min). */
    fun showResponse(context: Context, response: InviteResponse, expiresAt: Long? = null) {
        if (!hasPerm(context)) return
        val now = System.currentTimeMillis()
        val remaining = (expiresAt ?: (now + 30L * 60_000L)) - now
        if (remaining <= 0L) return
        ensureChannel(context)
        val declined = response.status == "declined"
        val title = when {
            declined && response.auto -> loc(context).getString(R.string.push_resp_auto_title, response.fromName)
            declined -> loc(context).getString(R.string.push_resp_decline_title, response.fromName)
            else -> loc(context).getString(R.string.push_resp_accept_title, response.fromName)
        }
        val text = when {
            declined && response.auto -> loc(context).getString(R.string.push_resp_auto_body, response.fromName)
            declined -> loc(context).getString(R.string.push_resp_decline_body, response.fromName)
            else -> loc(context).getString(R.string.push_resp_accept_body, response.fromName)
        }
        val notif = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(remaining)
            .setContentIntent(contentPI(context, response.eventId.hashCode(), "launched/${response.eventId}"))
            .build()
        ContextCompat.getSystemService(context, NotificationManager::class.java)
            ?.notify(response.eventId.hashCode(), notif)
    }
}
