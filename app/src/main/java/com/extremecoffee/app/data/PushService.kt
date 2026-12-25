package com.extremecoffee.app.data

import com.extremecoffee.app.Notifier
import com.extremecoffee.app.R
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Riceve i messaggi push FCM. Ad app chiusa/in background la notifica la mostra il sistema;
 *  qui gestiamo il caso app in primo piano e l'aggiornamento del token. */
class PushService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        val ctx = applicationContext
        // Scrivo solo ad accesso pronto, altrimenti le regole Firestore rifiutano il token
        com.extremecoffee.app.AuthGate.whenReady {
            CoffeeRepository.saveFcmToken(Profile.id(ctx), token, Profile.name(ctx), LocaleManager.getLang(ctx))
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        // Evento annullato: rimuovo l'eventuale invito ancora a schermo e avviso dell'annullamento.
        if (data["type"] == "cancelled") {
            val eventId = data["eventId"]
            if (!eventId.isNullOrBlank()) Notifier.cancelInvite(applicationContext, eventId)
            val title = data["title"] ?: LocaleManager.wrap(applicationContext).getString(R.string.push_cancelled_title)
            val body = data["body"] ?: LocaleManager.wrap(applicationContext).getString(R.string.push_cancelled_body)
            Notifier.showCancelled(applicationContext, title, body, eventId)
            return
        }
        if (data["launcherId"].orEmpty() in Profile.blocked(applicationContext)) return
        val n = message.notification
        val title = n?.title ?: data["title"] ?: LocaleManager.wrap(applicationContext).getString(R.string.push_generic_title)
        val body = n?.body ?: data["body"] ?: ""
        val expiresAt = data["expiresAt"]?.toLongOrNull()
        val eventId = data["eventId"]
        val route = data["nav_route"]
        // Con l'app aperta l'invito puo' comparire in app PRIMA del push: se l'ho gia' aperto
        // o rifiutato, il push in ritardo non deve far tornare notifica e pallino.
        if (!eventId.isNullOrBlank() && route == "invite/$eventId" &&
            (eventId in Profile.seenInvites(applicationContext) || eventId in Profile.declined(applicationContext))) return
        Notifier.showRaw(applicationContext, title, body, eventId, expiresAt, route)
    }
}
