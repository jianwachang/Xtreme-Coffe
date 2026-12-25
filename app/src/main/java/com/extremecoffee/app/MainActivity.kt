@file:OptIn(com.google.accompanist.permissions.ExperimentalPermissionsApi::class)

package com.extremecoffee.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.data.Phones
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.data.Reminders
import com.extremecoffee.app.data.locationFlow
import com.extremecoffee.app.data.RetentionScheduler
import com.google.firebase.auth.FirebaseAuth
import com.extremecoffee.app.ui.Disclosure
import com.extremecoffee.app.ui.TermsGate
import com.extremecoffee.app.ui.screens.*
import com.extremecoffee.app.ui.theme.ExtremeCoffeeTheme
import com.google.firebase.messaging.FirebaseMessaging
import com.extremecoffee.app.Notifier
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.extremecoffee.app.data.LocaleManager.wrap(newBase))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Da Android 15+ (e obbligatorio da Android 16/targetSdk 36) il sistema disegna sempre
        // a schermo intero sotto le barre di stato/navigazione: questa è la chiamata ufficiale
        // Google per gestirlo correttamente (Scaffold di Compose applica già da solo il padding
        // giusto ai contenuti, quindi non serve altro).
        enableEdgeToEdge()
        // Accesso anonimo Firebase: necessario perché le regole Firestore richiedono un utente autenticato.
        AuthGate.ensure()
        Notifier.ensureChannel(applicationContext)
        RetentionScheduler.schedule(applicationContext)
        Reminders.rescheduleAll(applicationContext)
        val initialRoute = routeFromIntent(intent)
        setContent { ExtremeCoffeeApp(initialRoute) }
    }

    override fun onResume() {
        super.onResume()
        AppForeground.resumed = true
        AuthGate.syncPushToken(applicationContext)
    }

    override fun onPause() {
        AppForeground.resumed = false
        super.onPause()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        NavTarget.set(routeFromIntent(intent))
    }
}

/** true mentre l'app è aperta in primo piano. */
object AppForeground { @Volatile var resumed: Boolean = false }

/**
 * Accesso anonimo Firebase condiviso: un solo tentativo alla volta, e chi deve scrivere
 * su Firestore aspetta che sia pronto (le regole rifiutano le scritture non autenticate).
 */
object AuthGate {
    private var pending: com.google.android.gms.tasks.Task<*>? = null

    @Synchronized
    fun ensure() {
        runCatching {
            val auth = FirebaseAuth.getInstance()
            if (auth.currentUser == null && (pending == null || pending!!.isComplete)) {
                pending = auth.signInAnonymously()
            }
        }
    }

    fun whenReady(block: () -> Unit) {
        val auth = runCatching { FirebaseAuth.getInstance() }.getOrNull()
        if (auth == null || auth.currentUser != null) { block(); return }
        ensure()
        val t = synchronized(this) { pending }
        if (t == null) block() else t.addOnCompleteListener { block() }
    }

    /**
     * Salva il token push SOLO dopo che l'accesso anonimo è pronto: prima la scrittura poteva
     * partire troppo presto ed essere rifiutata dalle regole, e l'invitato non riceveva le notifiche.
     */
    fun syncPushToken(ctx: android.content.Context) {
        whenReady {
            runCatching {
                FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                    CoffeeRepository.saveFcmToken(Profile.id(ctx), token, Profile.name(ctx),
                        com.extremecoffee.app.data.LocaleManager.getLang(ctx))
                }
            }
        }
    }
}

/** Estrae la rotta di destinazione da una notifica (nav_route, con fallback legacy "eventId"). */
private fun routeFromIntent(intent: android.content.Intent?): String? {
    if (intent == null) return null
    intent.getStringExtra("nav_route")?.let { if (it.isNotBlank()) return it }
    intent.getStringExtra("eventId")?.let { if (it.isNotBlank()) return "invite/$it" }
    return null
}

/** Canale per navigare quando si tocca una notifica ad app GIÀ aperta. */
object NavTarget {
    val route = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    fun set(r: String?) { if (!r.isNullOrBlank()) route.value = r }
    fun consume() { route.value = null }
}

/**
 * Toglie notifica e pallino degli inviti SICURAMENTE conclusi. Un invito che l'app non conosce ancora
 * (push arrivato prima dei dati) non va toccato: potrebbe essere appena arrivato.
 */
private fun cleanInviteNotifications(context: android.content.Context, myId: String) {
    val declined = Profile.declined(context)
    Notifier.cancelFinishedInvites(context) { id ->
        val ev = CoffeeRepository.eventById(id)
        id in declined || (ev != null && (ev.cancelled || ev.remainingMillis() <= 0L))
    }
    if (AppForeground.resumed && CoffeeRepository.invitesLoaded().value &&
        CoffeeRepository.currentInvites(myId).isEmpty()) Notifier.cancelUntaggedPushes(context)
}

/**
 * Chi ha lanciato: appena lui e tutti gli invitati (tranne chi ha rifiutato) sono sul posto, il suo
 * timer si chiude, qualunque schermata stia guardando. Il suo arrivo è rilevato qui dal GPS, oppure
 * dichiarato col tasto nella schermata di stato.
 */
@Composable
private fun CloseTimerWhenAllArrived(myId: String) {
    val event = remember(myId) { CoffeeRepository.myActiveEvent(myId) }.collectAsState(initial = null).value ?: return
    val locations by remember(event.id) { CoffeeRepository.participantLocations(event.id) }.collectAsState(initial = emptyList())
    val responses by CoffeeRepository.responsesForMe(myId).collectAsState()
    val done = event.remainingMillis() > 0 && event.everyoneArrived(responses, locations)
    LaunchedEffect(event.id, done) { if (done) CoffeeRepository.completeCoffee(event.id) }

    val context = LocalContext.current
    LaunchedEffect(event.id, event.launcherArrived) {
        if (event.launcherArrived || event.mode != "CERCHIA") return@LaunchedEffect
        // Il permesso può arrivare dopo (lo chiedono le schermate di lancio e di stato)
        while (!Disclosure.LOCATION.allowed(context)) delay(3_000)
        locationFlow(context).collect { (lat, lng) ->
            if (event.isAtBar(lat, lng)) CoffeeRepository.markLauncherArrived(event.id)
        }
    }
}

@Composable
fun ExtremeCoffeeApp(initialRoute: String?) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val registered = remember { Profile.isRegistered(context) }
    val start = remember { when {
        !registered -> "register"
        initialRoute != null -> initialRoute
        com.extremecoffee.app.data.NotificationSetup.shouldShow(context) -> "setup"
        else -> "home"
    } }

    // Tocco di una notifica ad app GIÀ aperta: naviga alla sezione coerente.
    val warmTarget by NavTarget.route.collectAsState()
    LaunchedEffect(warmTarget, registered) {
        val t = warmTarget
        if (t != null && registered) {
            nav.navigate(t) { launchSingleTop = true }
            NavTarget.consume()
        }
    }

    // Permesso notifiche (Android 13+). Chi si sta registrando lo riceve subito dopo, nella schermata "setup".
    if (Build.VERSION.SDK_INT >= 33 && registered && start != "setup") {
        val notifPerm = rememberPermissionState(Manifest.permission.POST_NOTIFICATIONS)
        LaunchedEffect(Unit) { if (!notifPerm.status.isGranted) notifPerm.launchPermissionRequest() }
    }

    // CICLO DI VITA DELLE NOTIFICHE DI INVITO (modalità cerchia):
    // - NASCE col push FCM nel momento in cui vieni invitato (ad app chiusa la mostra il sistema);
    // - RESTA, con il pallino sull'icona, finché l'invito non viene aperto;
    // - si ESAURISCE quando l'invito è aperto, rifiutato, annullato o scaduto.
    val myId = remember { Profile.id(context) }
    val incoming by CoffeeRepository.incomingInvites(myId).collectAsState(initial = emptyList())
    val invitesLoaded by CoffeeRepository.invitesLoaded().collectAsState()
    var baselineDone by remember { mutableStateOf(false) }
    LaunchedEffect(incoming, invitesLoaded) {
        cleanInviteNotifications(context, myId)

        // RETE DI SICUREZZA per chi viene invitato: se l'invito arriva MENTRE l'app è aperta,
        // mostro io la notifica (stesso tag del push -> mai doppia). Gli inviti già presenti
        // all'apertura NON vengono rinotificati (li ha già mostrati il push di sistema):
        // il primo elenco caricato fa da "linea di partenza", e ogni invito è notificato al massimo una volta.
        if (!invitesLoaded) return@LaunchedEffect
        val active = CoffeeRepository.currentInvites(myId)
        if (!baselineDone) {
            baselineDone = true
            Profile.addNotifiedInvites(context, active.map { it.id })
            return@LaunchedEffect
        }
        val already = Profile.notifiedInvites(context)
        val fresh = active.filter { it.id !in already }
        if (fresh.isEmpty()) return@LaunchedEffect
        if (AppForeground.resumed) {
            val skip = Profile.seenInvites(context) + setOfNotNull(Profile.joinedEvent(context))
            fresh.filter { it.id !in skip }.forEach { Notifier.showInvite(context, it) }
        }
        Profile.addNotifiedInvites(context, fresh.map { it.id })
    }
    // Tick periodico: rimuove la notifica alla scadenza anche senza aggiornamenti da Firestore.
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            cleanInviteNotifications(context, myId)
        }
    }

    // Inviti già rifiutati: non devono riapparire
    LaunchedEffect(Unit) {
        CoffeeRepository.setDeclined(Profile.declined(context))
        CoffeeRepository.setJoined(Profile.joinedEvent(context))
        CoffeeRepository.setBlocked(Profile.blocked(context))
    }

    // Mi registro nel registro "users" (se ho già messo il numero) così gli amici mi trovano
    LaunchedEffect(Unit) {
        val ph = Phones.normalizeIt(Profile.phone(context))
        if (!ph.isNullOrBlank()) CoffeeRepository.registerMe(ph, myId, Profile.name(context))
    }

    // Notifiche per CHI HA LANCIATO: risposte accetta/rifiuta degli invitati.
    // Ciclo di vita = durata dell'Extreme Coffee: si notifica SOLO per eventi ancora in corso,
    // NON si ricreano mai notifiche vecchie alla riapertura (soglia persistente su updatedAt),
    // e quelle di eventi finiti/annullati vengono rimosse subito.
    val responses by CoffeeRepository.responsesForMe(myId).collectAsState(initial = emptyList())
    LaunchedEffect(responses) {
        if (responses.isEmpty()) return@LaunchedEffect
        val now = System.currentTimeMillis()

        // 1) Rete di sicurezza: togli le notifiche di risposta di eventi non più attivi
        //    (scaduti o annullati). Così una vecchia "rifiutato" non resta appesa alla riapertura.
        responses.forEach { r ->
            val ev = CoffeeRepository.eventById(r.eventId)
            if (ev == null || ev.cancelled || ev.remainingMillis(now) <= 0L) {
                Notifier.cancelResponse(context, r.eventId)
            }
        }

        // 2) Soglia persistente: al primissimo avvio segno il timestamp massimo senza notificare
        //    nulla di storico; nelle aperture successive niente di ciò che è già stato visto ricompare.
        val lastSeen = Profile.lastRespSeen(context)
        val maxTs = responses.maxOf { it.updatedAt }
        if (lastSeen == 0L) {
            Profile.setLastRespSeen(context, maxTs)
            return@LaunchedEffect
        }

        // 3) Notifico SOLO le risposte davvero nuove e SOLO se il caffè è ancora in corso.
        responses.filter { it.updatedAt > lastSeen }
            .sortedBy { it.updatedAt }
            .forEach { r ->
                val ev = CoffeeRepository.eventById(r.eventId)
                if (ev != null && !ev.cancelled && ev.remainingMillis(now) > 0L) {
                    Notifier.showResponse(context, r, ev.createdAt + ev.minutes * 60_000L)
                }
            }
        if (maxTs > lastSeen) Profile.setLastRespSeen(context, maxTs)
    }

    CloseTimerWhenAllArrived(myId)

    ExtremeCoffeeTheme {
        NavHost(navController = nav, startDestination = start) {
            composable("register") { RegisterScreen(nav) }
            composable("setup") { NotificationSetupScreen(nav) }
            composable("home") { HomeScreen(nav) }
            composable("account") { AccountScreen(nav) }
            composable("language") { LanguageScreen(nav) }
            composable("privacy") { PrivacyScreen(nav) }
            composable("terms") { TermsScreen(nav) }
            composable("privacyPolicy") { PrivacyPolicyScreen(nav) }
            composable("launch") { LaunchCoffeeScreen(nav) }
            composable("inviteCircle/{eventId}") {
                InviteCircleScreen(nav, it.arguments?.getString("eventId") ?: "")
            }
            composable("launched/{eventId}") {
                LauncherStatusScreen(nav, it.arguments?.getString("eventId") ?: "")
            }
            composable("invite/{eventId}") {
                InvitePopupScreen(nav, it.arguments?.getString("eventId") ?: "")
            }
            composable("tracking/{eventId}/{role}") {
                TrackingScreen(
                    nav = nav,
                    eventId = it.arguments?.getString("eventId") ?: "",
                    isLauncher = it.arguments?.getString("role") == "launcher"
                )
            }
            composable("selfie/{eventId}") {
                SelfieCoffeeScreen(nav, it.arguments?.getString("eventId") ?: "")
            }
            composable("radar") { RadarScreen(nav) }
            composable("badges") { BadgesScreen(nav) }
            composable("recurring") { RecurringScreen(nav) }
            composable("leaderboard") { LeaderboardScreen(nav) }
            composable("notifications") { NotificationsScreen(nav) }
            composable("circles") { CirclesScreen(nav) }
            composable("inviteFriends") { InviteFriendsScreen(nav) }
            composable("blocked") { BlockedUsersScreen(nav) }
        }
        TermsGate()
    }
}
