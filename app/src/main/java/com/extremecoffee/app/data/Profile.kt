package com.extremecoffee.app.data

import android.content.Context
import com.extremecoffee.app.model.AppUser
import java.util.UUID

/** Identità locale del telefono: un id stabile + un nome modificabile dall'utente. */
object Profile {
    private const val PREFS = "extreme_coffee"

    fun id(context: Context): String {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getString("uid", null) ?: UUID.randomUUID().toString().also {
            p.edit().putString("uid", it).apply()
        }
    }

    fun name(context: Context): String {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getString("name", null) ?: ("Utente-" + id(context).take(4)).also {
            p.edit().putString("name", it).apply()
        }
    }

    fun phone(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("phone", "") ?: ""

    fun setPhone(context: Context, phone: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("phone", phone).apply()
    }

    fun declined(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("declined", emptySet()) ?: emptySet()

    fun addDeclined(context: Context, id: String) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cur = HashSet(p.getStringSet("declined", emptySet()) ?: emptySet())
        cur.add(id)
        p.edit().putStringSet("declined", cur).apply()
    }

    /** Id dell'invito che ho accettato e a cui sto andando (null se nessuno). */
    fun joinedEvent(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("joinedEventId", null)

    fun setJoinedEvent(context: Context, id: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("joinedEventId", id).apply()
    }

    fun clearJoinedEvent(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove("joinedEventId").apply()
    }

    /** Inviti (event id) per cui sono già ARRIVATO al bar: timer chiuso per me. */
    fun arrivedEvents(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("arrivedEvents", emptySet())?.toSet() ?: emptySet()

    fun addArrived(context: Context, id: String) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cur = HashSet(p.getStringSet("arrivedEvents", emptySet()) ?: emptySet())
        cur.add(id)
        // tengo solo gli ultimi 200 per non far crescere il file all'infinito
        val trimmed = if (cur.size > 200) HashSet(cur.toList().takeLast(200)) else cur
        p.edit().putStringSet("arrivedEvents", trimmed).apply()
    }

    /** Inviti per cui ho già mostrato una notifica (per non ripeterla alla riapertura). */
    fun notifiedInvites(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("notifiedInvites", emptySet())?.toSet() ?: emptySet()

    fun addNotifiedInvites(context: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cur = LinkedHashSet(p.getStringSet("notifiedInvites", emptySet()) ?: emptySet())
        cur.addAll(ids)
        val trimmed = if (cur.size > 300) LinkedHashSet(cur.toList().takeLast(300)) else cur
        p.edit().putStringSet("notifiedInvites", trimmed).apply()
    }

    /** Inviti che ho gia' APERTO: la loro notifica (e il pallino sull'icona) non deve tornare. */
    fun seenInvites(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("seenInvites", emptySet())?.toSet() ?: emptySet()

    fun addSeenInvite(context: Context, id: String) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cur = p.getStringSet("seenInvites", emptySet()) ?: emptySet()
        // un set salvato non conserva l'ordine: oltre 300 riparto dal piu' recente (gli inviti durano minuti)
        val next = if (cur.size >= 300) hashSetOf(id) else HashSet(cur).apply { add(id) }
        p.edit().putStringSet("seenInvites", next).apply()
    }

    /** true dopo il primo controllo degli inviti su questo telefono (evita notifiche "storiche"). */
    fun invitesPrimed(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("invitesPrimed", false)

    fun setInvitesPrimed(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("invitesPrimed", true).apply()
    }

    /** Consenso dato nell'app all'uso di un tipo di dato (contatti, posizione), prima del permesso di Android. */
    fun hasConsent(context: Context, kind: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("consent_$kind", false)

    fun setConsent(context: Context, kind: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("consent_$kind", true).apply()
    }

    fun termsAccepted(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("termsAccepted", false)

    fun setTermsAccepted(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("termsAccepted", true).apply()
    }

    /** Persone bloccate: id -> nome. */
    fun blocked(context: Context): Map<String, String> =
        (context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("blocked", emptySet()) ?: emptySet())
            .associate { it.substringBefore('\t') to it.substringAfter('\t', "") }

    fun setBlocked(context: Context, users: Map<String, String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet("blocked", users.map { (id, name) -> id + "\t" + name }.toSet()).apply()
    }

    fun setName(context: Context, name: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("name", name.ifBlank { "Utente" }).apply()
    }

    fun isRegistered(context: Context): Boolean {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getBoolean("registered", false) && phone(context).isNotBlank()
    }

    fun setRegistered(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("registered", value).apply()
    }

    fun photoPath(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("photoPath", null)

    fun setPhotoPath(context: Context, path: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("photoPath", path).apply()
    }

    fun photo64(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("photo64", "") ?: ""

    fun setPhoto64(context: Context, b64: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("photo64", b64 ?: "").apply()
    }

    /** Ultima settimana per cui è stato inviato il recap (per non duplicarlo). */
    fun lastRecapWeek(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("lastRecapWeek", -1)

    fun setLastRecapWeek(context: Context, week: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt("lastRecapWeek", week).apply()
    }

    /** Timestamp (updatedAt) dell'ultima risposta già "vista": evita di ri-notificare le vecchie alla riapertura. */
    fun lastRespSeen(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("lastRespSeen", 0L)

    fun setLastRespSeen(context: Context, ts: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong("lastRespSeen", ts).apply()
    }

    /** Cache locale: numeri (normalizzati) dei contatti che HANNO l'app.
     *  Serve per mostrare subito la schermata "Invita amici" senza ricalcolare via rete a ogni apertura. */
    fun cachedRegisteredPhones(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("regPhonesCache", emptySet())?.toSet() ?: emptySet()

    fun setCachedRegisteredPhones(context: Context, phones: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet("regPhonesCache", HashSet(phones)).apply()
    }

    /** Cache locale: mappa numero -> utente app (con id), per l'invito in-app della cerchia. */
    fun cachedRegisteredUsers(context: Context): Map<String, AppUser> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("regUsersCache", "") ?: ""
        if (raw.isBlank()) return emptyMap()
        return raw.split("\n").mapNotNull { line ->
            val p = line.split("\t")
            if (p.size >= 3 && p[0].isNotBlank()) p[0] to AppUser(p[1], p[2], p[0]) else null
        }.toMap()
    }

    fun setCachedRegisteredUsers(context: Context, map: Map<String, AppUser>) {
        val raw = map.entries.joinToString("\n") { (phone, u) ->
            phone + "\t" + u.id + "\t" + u.name.replace('\t', ' ').replace('\n', ' ')
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("regUsersCache", raw).apply()
    }

    /** Cache locale della lista contatti (nome/telefono/raw): la schermata Invita amici
     *  si apre subito con l'ultimo elenco noto, poi si aggiorna in background. */
    fun cachedContacts(context: Context): List<Contact> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("contactsCache", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val p = line.split("\t")
            if (p.size >= 3) Contact(p[0], p[1], p[2]) else null
        }
    }

    fun setCachedContacts(context: Context, list: List<Contact>) {
        fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')
        val raw = list.joinToString("\n") { c -> clean(c.name) + "\t" + clean(c.phone) + "\t" + clean(c.raw) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("contactsCache", raw).apply()
    }

    /** Flag: la ricerca "chi ha l'app" è già stata fatta almeno una volta (per la data cache).
     *  Serve a mostrare l'indicatore di caricamento SOLO la primissima volta. */
    fun regChecked(context: Context, key: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("chk_$key", false)

    fun setRegChecked(context: Context, key: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("chk_$key", true).apply()
    }

    /** Insieme dei numeri già verificati (per capire quali sono NUOVI e vanno interrogati). */
    fun checkedPhones(context: Context, key: String): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("chkph_$key", emptySet())?.toSet() ?: emptySet()

    fun setCheckedPhones(context: Context, key: String, phones: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet("chkph_$key", HashSet(phones)).apply()
    }

    /** Timestamp dell'ultimo ri-controllo COMPLETO (per throttlare chi ha installato di recente). */
    fun regRefreshedAt(context: Context, key: String): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("refat_$key", 0L)

    fun setRegRefreshedAt(context: Context, key: String, ts: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong("refat_$key", ts).apply()
    }

    /** Cancella tutti i dati locali (profilo, foto, flag). Usato per "Elimina account". */
    fun clearAll(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        runCatching { java.io.File(context.filesDir, "profile").deleteRecursively() }
    }
}
