package com.extremecoffee.app.data

import android.content.Context
import android.os.Handler
import android.os.Looper

import com.extremecoffee.app.Config
import com.extremecoffee.app.model.AppUser
import com.extremecoffee.app.model.CoffeeEvent
import com.extremecoffee.app.model.InviteResponse
import com.extremecoffee.app.model.ParticipantLocation
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.ktx.toObject
import com.google.firebase.ktx.Firebase
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Repository IBRIDO:
 *  - lo stato vive in locale (StateFlow): l'app è istantanea e non crasha mai;
 *  - se Firebase è configurato e raggiungibile, scrive/legge anche da Firestore,
 *    così i telefoni si vedono in tempo reale.
 *  - OGNI accesso a Firebase è in runCatching: un errore non può chiudere l'app.
 */
object CoffeeRepository {

    // Id del progetto segnaposto: se è questo, Firebase NON è configurato -> resta tutto locale.
    private const val PLACEHOLDER_PROJECT = "extreme-coffee-demo"

    private val db: FirebaseFirestore? by lazy {
        try {
            val projectId = FirebaseApp.getInstance().options.projectId
            if (projectId.isNullOrBlank() || projectId == PLACEHOLDER_PROJECT) {
                null // segnaposto -> nessun accesso a Firestore (niente crash)
            } else {
                Firebase.firestore
            }
        } catch (e: Throwable) {
            null
        }
    }

    private val invitedEventsState = MutableStateFlow<List<CoffeeEvent>>(emptyList())
    private val declinedState = MutableStateFlow<Set<String>>(emptySet())
    fun setDeclined(ids: Set<String>) { declinedState.value = ids }
    fun addDeclined(id: String) { declinedState.value = declinedState.value + id }
    fun declinedFlow(): kotlinx.coroutines.flow.StateFlow<Set<String>> = declinedState

    // Invito ACCETTATO e ancora in corso (per bloccare il lancio di un nuovo caffè)
    private val joinedState = MutableStateFlow<String?>(null)
    fun setJoined(eventId: String?) { joinedState.value = eventId }
    fun markJoined(context: Context, eventId: String) {
        Profile.setJoinedEvent(context, eventId)
        joinedState.value = eventId
    }
    fun clearJoined(context: Context) {
        Profile.clearJoinedEvent(context)
        joinedState.value = null
    }
    fun declineLocally(eventId: String) = addDeclined(eventId)

    /** Persone bloccate (id -> nome): i loro inviti e i loro caffè sul radar non si vedono più. */
    private val blockedState = MutableStateFlow<Map<String, String>>(emptyMap())
    fun blockedUsers(): StateFlow<Map<String, String>> = blockedState
    fun setBlocked(users: Map<String, String>) { blockedState.value = users }
    fun block(context: Context, userId: String, name: String) {
        if (userId.isNotBlank()) saveBlocked(context, Profile.blocked(context) + (userId to name))
    }
    fun unblock(context: Context, userId: String) = saveBlocked(context, Profile.blocked(context) - userId)

    private fun saveBlocked(context: Context, users: Map<String, String>) {
        Profile.setBlocked(context, users)
        setBlocked(users)
        // Il server legge questo elenco per non mandare il push dell'invito
        val me = Profile.id(context)
        com.extremecoffee.app.AuthGate.whenReady {
            runCatching {
                db?.collection("tokens")?.document(me)?.set(mapOf("blocked" to users.keys.toList()), SetOptions.merge())
            }
        }
    }

    private val responsesState = MutableStateFlow<List<InviteResponse>>(emptyList())
    private val responsesQuery = LiveQuery { id, onSnap ->
        db?.collection("responses")?.whereEqualTo("launcherId", id)?.addSnapshotListener(onSnap)
    }
    /** Risposte (accetta/rifiuta) agli eventi che HO lanciato io. */
    fun responsesForMe(myId: String): StateFlow<List<InviteResponse>> {
        responsesQuery.start(myId) { snap -> responsesState.value = snap.documents.mapNotNull { it.toObject<InviteResponse>() } }
        return responsesState
    }

    /** Scrive la risposta dell'invitato (per notificare chi ha lanciato). */
    suspend fun sendResponse(event: CoffeeEvent, fromId: String, fromName: String, status: String, auto: Boolean = false) {
        runCatching {
            db?.collection("responses")?.document("${event.id}_$fromId")?.set(
                InviteResponse(event.id, event.launcherId, fromId, fromName, status, System.currentTimeMillis(), event.barName, auto = auto)
            )?.await()
        }
    }

    /**
     * L'invitato è ARRIVATO al bar (Selfie Coffee oppure tasto "Sono arrivato"):
     * il suo timer si chiude, chi ha lanciato lo vede come arrivato e il telefono
     * smette di seguirne la posizione. Può di nuovo lanciare/accettare altri caffè.
     */
    suspend fun confirmArrival(context: Context, event: CoffeeEvent, lat: Double?, lng: Double?) {
        val me = Profile.id(context)
        Profile.addArrived(context, event.id)
        if (Profile.joinedEvent(context) == event.id) clearJoined(context)
        com.extremecoffee.app.Notifier.cancelInvite(context, event.id)
        val prev = locationsState.value[event.id].orEmpty().find { it.userId == me }
        updateMyLocation(
            event.id,
            ParticipantLocation(
                me, Profile.name(context),
                lat ?: prev?.lat ?: event.barLat, lng ?: prev?.lng ?: event.barLng,
                arrived = true, updatedAt = System.currentTimeMillis(), photo = Profile.photo64(context)
            )
        )
    }

    /**
     * Rifiuto AUTOMATICO: l'invitato ha accettato ma è rimasto fermo nello stesso posto per 5 minuti.
     * Esegue le stesse azioni del rifiuto manuale (invito nascosto, risposta "declined" a chi ha
     * lanciato -> notifica) e in più lo toglie dalla mappa di chi ha lanciato.
     */
    suspend fun autoDecline(context: Context, event: CoffeeEvent) {
        val me = Profile.id(context)
        declineLocally(event.id)
        Profile.addDeclined(context, event.id)
        if (Profile.joinedEvent(context) == event.id) clearJoined(context)
        com.extremecoffee.app.Notifier.cancelInvite(context, event.id)
        putLocations(event.id, locationsState.value[event.id].orEmpty().filter { it.userId != me })
        runCatching {
            db?.collection("events")?.document(event.id)
                ?.collection("locations")?.document(me)?.delete()?.await()
        }
        sendResponse(event, me, Profile.name(context), "declined", auto = true)
    }


    /** Statistiche personali (caffè totali, del mese, streak, locale preferito) per il loop di retention. */
    suspend fun loadMyStats(context: android.content.Context): MyStats {
        val d = db ?: return MyStats()
        val me = Profile.id(context)
        val launchedTimes = ArrayList<Long>()
        val joinedTimes = ArrayList<Long>()
        val bars = ArrayList<String>()
        var maxDist = 0.0
        // Eventi che ho lanciato io (escludo annullati e simulati)
        runCatching {
            val snap = d.collection("events").whereEqualTo("launcherId", me).get().await()
            for (doc in snap.documents) {
                val ev = doc.toObject<CoffeeEvent>() ?: continue
                if (ev.cancelled) continue
                if (doc.getBoolean("simulated") == true) continue
                if (ev.createdAt > 0) {
                    launchedTimes.add(ev.createdAt)
                    if (ev.barName.isNotBlank()) bars.add(ev.barName)
                }
            }
        }
        // Inviti che HO accettato io (filtro lo status lato client: una sola query per evitare indici)
        runCatching {
            val snap = d.collection("responses").whereEqualTo("fromId", me).get().await()
            for (doc in snap.documents) {
                val r = doc.toObject<InviteResponse>() ?: continue
                if (r.status != "accepted") continue
                if (r.updatedAt > 0) {
                    joinedTimes.add(r.updatedAt)
                    if (r.barName.isNotBlank()) bars.add(r.barName)
                    if (r.distanceKm > maxDist) maxDist = r.distanceKm
                }
            }
        }
        val times = launchedTimes + joinedTimes
        if (times.isEmpty()) return MyStats()
        val now = System.currentTimeMillis()
        val curWeek = weekIndex(now)
        val curMonth = monthKey(now)
        val weeks = times.map { weekIndex(it) }.toSet()
        val streak = computeStreak(weeks, curWeek)
        val month = times.count { monthKey(it) == curMonth }
        val favorite = bars.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: ""
        val atRisk = streak > 0 && !weeks.contains(curWeek)
        return MyStats(
            launched = launchedTimes.size,
            joined = joinedTimes.size,
            total = times.size,
            thisMonth = month,
            streakWeeks = streak,
            atRisk = atRisk,
            favoriteBar = favorite,
            distinctBars = bars.distinct().size,
            maxDistanceKm = maxDist
        )
    }

    /** Registra (merge) la distanza percorsa dal partecipante per il badge "amico vero". */
    suspend fun setParticipationDistanceKm(eventId: String, userId: String, km: Double) {
        runCatching {
            db?.collection("responses")?.document("${eventId}_$userId")
                ?.set(mapOf("distanceKm" to km), SetOptions.merge())?.await()
        }
    }

    /** Conta (lanciati, partecipati) di un utente, per la classifica. */
    suspend fun countCoffeesFor(userId: String): Pair<Int, Int> = coroutineScope {
        val d = db ?: return@coroutineScope 0 to 0
        // Punto 5 (classifica più veloce): le 2 query per utente ora partono insieme
        // invece che una dopo l'altra. Stesso risultato, tempo dimezzato.
        val launchedDeferred = async {
            runCatching {
                d.collection("events").whereEqualTo("launcherId", userId).get().await()
            }.getOrNull()?.documents?.count { doc ->
                doc.getBoolean("cancelled") != true && doc.getBoolean("simulated") != true
            } ?: 0
        }
        val joinedDeferred = async {
            runCatching {
                d.collection("responses").whereEqualTo("fromId", userId).get().await()
            }.getOrNull()?.documents?.count { it.getString("status") == "accepted" } ?: 0
        }
        launchedDeferred.await() to joinedDeferred.await()
    }

    /** Costruisce la classifica per un insieme di utenti (id -> nome). */
    suspend fun loadLeaderboard(users: List<Pair<String, String>>): List<LeaderEntry> = coroutineScope {
        // Punto 5 (classifica più veloce): prima erano N utenti interrogati uno dopo l'altro
        // (N x 2 round-trip in sequenza). Ora tutte le richieste partono insieme: il tempo totale
        // è quello dell'utente più lento, non la somma di tutti. Stessi dati, stesso ordine.
        users.map { (id, name) ->
            async {
                val (l, j) = countCoffeesFor(id)
                LeaderEntry(id, name, l, j)
            }
        }.awaitAll()
    }

    private val downloadUrlState = MutableStateFlow(Config.DOWNLOAD_URL)
    private var configReg: ListenerRegistration? = null
    /** Link di download dell'APK: si aggiorna da Firestore (config/app -> downloadUrl). */
    fun downloadUrl(): StateFlow<String> {
        if (configReg == null) {
            runCatching {
                configReg = db?.collection("config")?.document("app")
                    ?.addSnapshotListener { snap, _ ->
                        runCatching {
                            val u = snap?.getString("downloadUrl")
                            if (!u.isNullOrBlank()) downloadUrlState.value = u
                        }
                    }
            }
        }
        return downloadUrlState
    }

    private val eventsState = MutableStateFlow<Map<String, CoffeeEvent>>(emptyMap())
    private val locationsState = MutableStateFlow<Map<String, List<ParticipantLocation>>>(emptyMap())

    private fun putEvent(e: CoffeeEvent) { eventsState.value = eventsState.value + (e.id to e) }
    /** Recupera un evento per id, in modo sincrono (per calcolare la scadenza delle notifiche). */
    fun eventById(id: String): CoffeeEvent? = eventsState.value[id]
    private fun putLocations(id: String, list: List<ParticipantLocation>) {
        locationsState.value = locationsState.value + (id to list)
    }

    suspend fun launchCoffee(event: CoffeeEvent): String {
        val id = UUID.randomUUID().toString()
        val e = event.copy(id = id)
        putEvent(e)
        runCatching { db?.collection("events")?.document(id)?.set(e)?.await() }
        return id
    }

    suspend fun cancelCoffee(eventId: String) {
        // Segna l'evento come annullato (NON lo cancella): la Cloud Function avvisa gli invitati
        // e tutte le viste filtrano gli eventi annullati, quindi sparisce da solo.
        eventsState.value[eventId]?.let { putEvent(it.copy(cancelled = true)) }
        runCatching {
            db?.collection("events")?.document(eventId)
                ?.set(mapOf("cancelled" to true), SetOptions.merge())?.await()
        }
    }

    /** Chi ha lanciato è sul posto (GPS o tasto "Sono arrivato"). */
    suspend fun markLauncherArrived(eventId: String) {
        eventsState.value[eventId]?.let { putEvent(it.copy(launcherArrived = true)) }
        runCatching {
            db?.collection("events")?.document(eventId)
                ?.set(mapOf("launcherArrived" to true), SetOptions.merge())?.await()
        }
    }

    /** Sono arrivati tutti: il timer si chiude anche per chi ha lanciato. */
    suspend fun completeCoffee(eventId: String) {
        val now = System.currentTimeMillis()
        eventsState.value[eventId]?.let { putEvent(it.copy(completedAt = now)) }
        runCatching {
            db?.collection("events")?.document(eventId)
                ?.set(mapOf("completedAt" to now), SetOptions.merge())?.await()
        }
    }

    suspend fun acceptInvite(eventId: String, me: ParticipantLocation) = updateMyLocation(eventId, me)

    suspend fun updateMyLocation(eventId: String, me: ParticipantLocation) {
        val updated = locationsState.value[eventId].orEmpty().filter { it.userId != me.userId } + me
        putLocations(eventId, updated)
        runCatching {
            db?.collection("events")?.document(eventId)
                ?.collection("locations")?.document(me.userId)?.set(me)?.await()
        }
    }

    /** Salva il token FCM del dispositivo per ricevere push anche ad app chiusa. */
    fun saveFcmToken(deviceId: String, token: String, name: String, lang: String = "it") {
        if (token.isBlank()) return
        runCatching {
            val data = mapOf<String, Any>(
                "token" to token, "name" to name, "lang" to lang,
                "updatedAt" to System.currentTimeMillis()
            )
            db?.collection("tokens")?.document(deviceId)?.set(data, SetOptions.merge())
        }
    }

    /** Elimina account e dati personali: profilo, nickname, token e dati locali. */
    suspend fun deleteMyAccountAndData(context: android.content.Context) {
        val d = db
        val id = Profile.id(context)
        val phone = Profile.phone(context)
        val nick = Profile.name(context).lowercase()
        runCatching { d?.collection("tokens")?.document(id)?.delete()?.await() }
        if (phone.isNotBlank()) runCatching { d?.collection("users")?.document(phone)?.delete()?.await() }
        if (nick.isNotBlank()) runCatching { d?.collection("nicknames")?.document(nick)?.delete()?.await() }
        // eventi lanciati da me (+ eventuali posizioni live) e mie risposte
        runCatching {
            d?.collection("events")?.whereEqualTo("launcherId", id)?.get()?.await()
                ?.documents?.forEach { ev ->
                    runCatching {
                        ev.reference.collection("locations").get().await().documents.forEach { it.reference.delete().await() }
                    }
                    runCatching { ev.reference.delete().await() }
                }
        }
        // le mie risposte + la mia posizione negli eventi degli altri
        runCatching {
            d?.collection("responses")?.whereEqualTo("fromId", id)?.get()?.await()
                ?.documents?.forEach { r ->
                    val eventId = r.getString("eventId")
                    if (!eventId.isNullOrBlank()) runCatching {
                        d.collection("events").document(eventId).collection("locations").document(id).delete().await()
                    }
                    runCatching { r.reference.delete().await() }
                }
        }
        // pulizia stato locale (id, profilo, foto, flag)
        Profile.clearAll(context)
        setBlocked(emptyMap())
    }

    /** Registra il mio numero nel registro "users" (chi ha l'app). Idempotente. */
    suspend fun registerMe(phone: String, id: String, name: String) {
        if (phone.isBlank()) return
        runCatching {
            db?.collection("users")?.document(phone)?.set(
                mapOf("phone" to phone, "id" to id, "name" to name,
                      "updatedAt" to System.currentTimeMillis())
            )?.await()
        }
    }

    /**
     * Registrazione UNA-TANTUM: nickname univoco + telefono.
     * Usa una transazione per garantire che due utenti non prendano lo stesso nickname.
     * Lo stesso telefono può "riprendersi" il proprio nickname (es. dopo reinstallazione).
     */
    suspend fun registerOnce(rawNickname: String, rawPhone: String, id: String): RegisterResult {
        val d = db ?: return RegisterResult.Error
        val phone = Phones.normalizeIt(rawPhone) ?: return RegisterResult.InvalidPhone
        val nick = rawNickname.trim()
        if (nick.length < 3 || nick.length > 20 ||
            !nick.all { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }) {
            return RegisterResult.InvalidNickname
        }
        val key = nick.lowercase()
        return try {
            d.runTransaction { tx ->
                val nickRef = d.collection("nicknames").document(key)
                val snap = tx.get(nickRef)
                if (snap.exists() && snap.getString("id") != id && snap.getString("phone") != phone) {
                    throw NicknameTakenException()
                }
                val now = System.currentTimeMillis()
                tx.set(nickRef, mapOf("nickname" to nick, "id" to id, "phone" to phone, "createdAt" to now))
                tx.set(
                    d.collection("users").document(phone),
                    mapOf("phone" to phone, "id" to id, "name" to nick, "nickname" to nick, "updatedAt" to now)
                )
                true
            }.await()
            RegisterResult.Success(nick, phone)
        } catch (e: NicknameTakenException) {
            RegisterResult.NicknameTaken
        } catch (e: Exception) {
            if (e.cause is NicknameTakenException) RegisterResult.NicknameTaken else RegisterResult.Error
        }
    }

    /** Dato un elenco di numeri E.164, restituisce quelli registrati (numero -> utente). */
    suspend fun findRegistered(phones: List<String>): Map<String, AppUser> = coroutineScope {
        val d = db ?: return@coroutineScope emptyMap()
        if (phones.isEmpty()) return@coroutineScope emptyMap()
        val chunks = phones.distinct().chunked(10)
        val results = chunks.map { chunk ->
            async {
                runCatching {
                    d.collection("users").whereIn("phone", chunk).get().await()
                }.getOrNull()
            }
        }.awaitAll()
        val out = mutableMapOf<String, AppUser>()
        results.forEach { snap ->
            snap?.documents?.forEach { doc ->
                val ph = doc.getString("phone") ?: return@forEach
                out[ph] = AppUser(doc.getString("id") ?: "", doc.getString("name") ?: "", ph)
            }
        }
        out
    }

    /** Invita in-app un utente registrato all'evento: aggiunge il suo id agli invitati. */
    suspend fun inviteUserToEvent(eventId: String, userId: String) {
        if (userId.isBlank()) return
        runCatching {
            db?.collection("events")?.document(eventId)
                // un nuovo invitato deve ancora arrivare: se il timer era già chiuso, riparte
                ?.update("invitedIds", FieldValue.arrayUnion(userId), "completedAt", 0L)?.await()
        }
    }

    suspend fun sendInAppInvite(eventId: String, phone: String) {
        runCatching {
            db?.collection("events")?.document(eventId)
                ?.collection("invites")?.document(phone)
                ?.set(mapOf("phone" to phone, "invitedAt" to System.currentTimeMillis()))?.await()
        }
    }

    suspend fun findRegisteredPhones(phones: List<String>): Set<String> = coroutineScope {
        val d = db ?: return@coroutineScope emptySet()
        if (phones.isEmpty()) return@coroutineScope emptySet()
        val chunks = phones.distinct().chunked(10)
        val results = chunks.map { chunk ->
            async {
                runCatching {
                    d.collection("users").whereIn("phone", chunk).get().await()
                }.getOrNull()
            }
        }.awaitAll()
        val found = mutableSetOf<String>()
        results.forEach { snap -> snap?.documents?.forEach { doc -> doc.getString("phone")?.let { found.add(it) } } }
        found
    }

    private var friendshipReg: ListenerRegistration? = null
    fun openFriendshipEvents(): Flow<List<CoffeeEvent>> {
        if (friendshipReg == null) {
            runCatching {
                friendshipReg = db?.collection("events")
                    ?.whereEqualTo("mode", "AMICIZIA")
                    ?.addSnapshotListener { snap, _ ->
                        runCatching {
                            snap?.documents?.mapNotNull { it.toObject<CoffeeEvent>() }?.forEach { putEvent(it) }
                        }
                    }
            }
        }
        return combine(eventsState, blockedState) { m, blocked ->
            val now = System.currentTimeMillis()
            m.values.filter { it.mode == "AMICIZIA" && it.launcherId !in blocked && !it.cancelled && it.remainingMillis(now) > 0 }
                .sortedByDescending { it.createdAt }
        }
    }

    private val invitesLoadedState = MutableStateFlow(false)
    /** true dopo il primo elenco di inviti CONFERMATO dal server, non dalla cache (serve per non rinotificare i vecchi). */
    fun invitesLoaded(): StateFlow<Boolean> = invitesLoadedState

    private val incomingQuery = LiveQuery { id, onSnap ->
        // INCLUDE: mi serve sapere quando l'elenco in cache viene confermato dal server
        db?.collection("events")?.whereArrayContains("invitedIds", id)
            ?.addSnapshotListener(MetadataChanges.INCLUDE, onSnap)
    }
    /** Avvia (una sola volta) l'ascolto degli eventi in cui sono tra gli invitati. */
    private fun ensureIncomingListener(myId: String) = incomingQuery.start(myId) { snap ->
        val list = snap.documents.mapNotNull { it.toObject<CoffeeEvent>() }
        invitedEventsState.value = list
        list.forEach { putEvent(it) }   // così InvitePopup/Tracking lo trovano via eventFlow
        if (!snap.metadata.isFromCache) invitesLoadedState.value = true
    }

    private fun activeInvites(list: List<CoffeeEvent>, declined: Set<String>, myId: String): List<CoffeeEvent> {
        val now = System.currentTimeMillis()
        return list.filter { it.launcherId != myId && !it.cancelled && it.remainingMillis(now) > 0 && it.id !in declined &&
            it.launcherId !in blockedState.value }
            .sortedByDescending { it.createdAt }
    }

    /** Inviti attivi in questo istante. */
    fun currentInvites(myId: String): List<CoffeeEvent> =
        activeInvites(invitedEventsState.value, declinedState.value, myId)

    /** "Hai ricevuto un Extreme Coffee": eventi lanciati da ALTRI, ancora attivi. */
    fun incomingInvites(myId: String): Flow<List<CoffeeEvent>> {
        ensureIncomingListener(myId)
        return combine(invitedEventsState, declinedState, blockedState) { list, declined, _ -> activeInvites(list, declined, myId) }
    }

    /** Centro notifiche: TUTTI gli Extreme Coffee ricevuti (anche scaduti/annullati), piu' recenti prima. */
    fun allMyInvites(myId: String): Flow<List<CoffeeEvent>> {
        ensureIncomingListener(myId)
        return combine(invitedEventsState, blockedState) { list, blocked ->
            list.filter { it.launcherId != myId && it.launcherId !in blocked }
                .sortedByDescending { it.createdAt }
        }
    }

    /** L'invito che ho ACCETTATO ed e' ancora in corso (non scaduto/annullato). Null se nessuno. */
    fun myAcceptedActiveEvent(myId: String): Flow<CoffeeEvent?> {
        ensureIncomingListener(myId)
        return combine(invitedEventsState, joinedState, declinedState) { list, joined, declined ->
            if (joined == null || joined in declined) null
            else list.find {
                it.id == joined && it.launcherId != myId && !it.cancelled && it.remainingMillis() > 0
            }
        }
    }

    private val eventRegs = mutableSetOf<String>()
    /** L'Extreme Coffee attivo lanciato da me (se c'è), altrimenti null. */
    fun myActiveEvent(myId: String): Flow<CoffeeEvent?> = eventsState.map { m ->
        val now = System.currentTimeMillis()
        m.values.filter { it.launcherId == myId && !it.cancelled && it.remainingMillis(now) > 0 }
            .maxByOrNull { it.createdAt }
    }

    fun eventFlow(eventId: String): Flow<CoffeeEvent?> {
        if (eventRegs.add(eventId)) {
            runCatching {
                db?.collection("events")?.document(eventId)
                    ?.addSnapshotListener { snap, _ ->
                        runCatching { snap?.toObject<CoffeeEvent>()?.let { putEvent(it) } }
                    }
            }
        }
        return eventsState.map { it[eventId] }
    }

    private val locRegs = mutableSetOf<String>()
    fun participantLocations(eventId: String): Flow<List<ParticipantLocation>> {
        if (locRegs.add(eventId)) {
            runCatching {
                db?.collection("events")?.document(eventId)?.collection("locations")
                    ?.addSnapshotListener { snap, _ ->
                        runCatching {
                            val list = snap?.documents?.mapNotNull { it.toObject<ParticipantLocation>() }
                            if (list != null) putLocations(eventId, list)
                        }
                    }
            }
        }
        return locationsState.map { it[eventId].orEmpty() }
    }
}

/**
 * Ascolto in tempo reale che parte solo ad accesso Firebase pronto e si riattiva da solo.
 * Senza, al PRIMO avvio l'ascolto partiva prima dell'accesso, le regole lo rifiutavano
 * e gli inviti non comparivano finché l'app non veniva chiusa e riaperta.
 */
internal class LiveQuery(
    private val whenReady: (() -> Unit) -> Unit = { com.extremecoffee.app.AuthGate.whenReady(it) },
    private val listen: (key: String, (QuerySnapshot?, FirebaseFirestoreException?) -> Unit) -> ListenerRegistration?
) {
    private var key: String? = null
    private var reg: ListenerRegistration? = null
    private val retry = Handler(Looper.getMainLooper())

    @Synchronized
    fun start(newKey: String, onData: (QuerySnapshot) -> Unit) {
        if (key == newKey) return
        reg?.remove(); reg = null       // id cambiato (account eliminato e ricreato)
        key = newKey
        attach(newKey, onData)
    }

    private fun attach(forKey: String, onData: (QuerySnapshot) -> Unit) {
        whenReady {
            synchronized(this) {
                if (key != forKey) return@whenReady
                reg = runCatching {
                    listen(forKey) { snap, err ->
                        if (err != null) {
                            // Dopo un errore Firestore chiude l'ascolto: lo riapro poco dopo
                            retry.postDelayed({ if (key == forKey) attach(forKey, onData) }, RETRY_MS)
                        } else if (snap != null) runCatching { onData(snap) }
                    }
                }.getOrNull()
            }
        }
    }

    private companion object { const val RETRY_MS = 5_000L }
}

/** Eccezione interna usata per annullare la transazione quando il nickname è già preso. */
private class NicknameTakenException : Exception()

/** Esito della registrazione una-tantum. */
sealed class RegisterResult {
    data class Success(val nickname: String, val phone: String) : RegisterResult()
    object NicknameTaken : RegisterResult()
    object InvalidNickname : RegisterResult()
    object InvalidPhone : RegisterResult()
    object Error : RegisterResult()
}
