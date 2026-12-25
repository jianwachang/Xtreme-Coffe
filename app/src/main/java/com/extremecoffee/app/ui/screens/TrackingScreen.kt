package com.extremecoffee.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.res.stringResource
import com.extremecoffee.app.R
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.Dp
import com.extremecoffee.app.ui.AdaptiveSplit
import com.extremecoffee.app.ui.ButtonText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.data.DirectionsService
import com.extremecoffee.app.data.locationFlow
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.model.ParticipantLocation
import com.extremecoffee.app.ui.CoffeeScaffold
import com.extremecoffee.app.ui.GeoLine
import com.extremecoffee.app.ui.GeoMarker
import com.extremecoffee.app.ui.AppMap
import com.extremecoffee.app.ui.goFresh
import com.google.android.gms.maps.model.LatLng
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.widget.Toast

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun TrackingScreen(nav: NavController, eventId: String, isLauncher: Boolean) {
    val context = LocalContext.current
    val event by CoffeeRepository.eventFlow(eventId).collectAsState(initial = null)
    val locations by CoffeeRepository.participantLocations(eventId).collectAsState(initial = emptyList())

    // Se il lanciatore annulla mentre sei in viaggio, torni alla home (ricevi anche la notifica).
    LaunchedEffect(event?.cancelled) {
        if (event?.cancelled == true) nav.goFresh("home")
    }
    var remaining by remember { mutableStateOf(0L) }
    var myLat by remember { mutableStateOf<Double?>(null) }
    var myLng by remember { mutableStateOf<Double?>(null) }
    var maxDistKm by remember { mutableStateOf(0.0) }
    val role = if (isLauncher) "launcher" else "guest"
    val scope = rememberCoroutineScope()
    // Invitato già arrivato al bar (Selfie Coffee o tasto "Sono arrivato"): il suo timer è chiuso.
    var iArrived by remember { mutableStateOf(!isLauncher && eventId in Profile.arrivedEvents(context)) }
    var autoDeclined by remember { mutableStateOf(false) }

    fun markArrived(then: (() -> Unit)? = null) {
        val ev = event ?: return
        iArrived = true
        scope.launch {
            CoffeeRepository.confirmArrival(context, ev, myLat, myLng)
            then?.invoke()
        }
    }

    // Sono arrivati tutti: se ero sul posto senza aver premuto nulla, chiudo anche il mio timer.
    LaunchedEffect(event?.completedAt) {
        if (!isLauncher && !iArrived && (event?.completedAt ?: 0L) > 0L) markArrived()
    }

    val locPermission = rememberPermissionState(Manifest.permission.ACCESS_FINE_LOCATION)
    LaunchedEffect(Unit) { if (!locPermission.status.isGranted) locPermission.launchPermissionRequest() }

    LaunchedEffect(locPermission.status.isGranted, isLauncher, iArrived) {
        // Chi è arrivato non viene più seguito (timer chiuso), chi ha lanciato non invia posizione.
        if (!isLauncher && !iArrived && locPermission.status.isGranted) {
            locationFlow(context).collect { (lat, lng) ->
                myLat = lat; myLng = lng
                val ev = event
                val arrived = if (ev != null) {
                    val r = FloatArray(1)
                    android.location.Location.distanceBetween(lat, lng, ev.barLat, ev.barLng, r)
                    val km = r[0] / 1000.0
                    if (km > maxDistKm) {
                        maxDistKm = km
                        CoffeeRepository.setParticipationDistanceKm(eventId, Profile.id(context), km)
                    }
                    r[0] <= ARRIVAL_RADIUS_M
                } else false
                CoffeeRepository.updateMyLocation(
                    eventId,
                    ParticipantLocation(Profile.id(context), Profile.name(context), lat, lng, arrived, System.currentTimeMillis(), photo = Profile.photo64(context))
                )

                // --- RIFIUTO AUTOMATICO: fermo nello stesso posto per 5 minuti ---
                // Si valuta SOLO all'arrivo di una posizione nuova (mai "al buio"): se il telefono
                // limita il GPS in background, nessuno viene rifiutato per errore.
                if (ev != null && !arrived && !autoDeclined && !ev.cancelled && ev.remainingMillis() > 0 &&
                    StillnessTracker.isStill(eventId, lat, lng)
                ) {
                    autoDeclined = true
                    CoffeeRepository.autoDecline(context, ev)
                    com.extremecoffee.app.Notifier.showAutoDeclined(context, ev)
                    Toast.makeText(context, context.getString(R.string.tr_auto_declined_toast), Toast.LENGTH_LONG).show()
                    nav.goFresh("home")
                }
            }
        }
    }

    LaunchedEffect(event?.id) {
        while (true) { remaining = event?.remainingMillis() ?: 0L; delay(1_000) }
    }

    CoffeeScaffold(event?.barName ?: "Tracking", nav, "tracking/$eventId/$role", maxWidth = Dp.Unspecified) { mod ->
        val e = event
        if (e == null) {
            Box(mod.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            return@CoffeeScaffold
        }

        // Invitato arrivato (tasto o selfie), oppure sono arrivati tutti: timer chiuso
        if (!isLauncher && (iArrived || e.completedAt > 0L)) {
            AdaptiveSplit(
                mod.padding(16.dp),
                top = {
                    // --- INVITATO ARRIVATO: timer chiuso ---
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(20.dp)) {
                            Text("\u2615 ${e.barName}", style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.tr_arrived_done), style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.tr_arrived_done_sub), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { nav.navigate("selfie/$eventId") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        shape = MaterialTheme.shapes.large
                    ) { ButtonText(stringResource(R.string.tr_selfie_btn)) }
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = { nav.goFresh("home") }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.ls_home))
                    }
                }
            ) { area ->
                Box(area.clip(MaterialTheme.shapes.large)) {
                    AppMap(
                        modifier = Modifier.fillMaxSize(),
                        centerLat = e.barLat, centerLng = e.barLng, zoom = 16.0,
                        markers = listOf(GeoMarker(e.barLat, e.barLng, "${e.barName} \u2615", coffee = true))
                    )
                }
            }
            return@CoffeeScaffold
        }

        // Origini per i percorsi: il lanciatore vede TUTTI gli accettanti, l'ospite solo se stesso.
        val myId = remember { Profile.id(context) }
        val origins = if (isLauncher) locations else locations.filter { it.userId == myId }
        // --- AREA MAPPA DEDICATA (riempie lo spazio rimanente, separata) ---
        val markers = buildList {
            add(GeoMarker(e.barLat, e.barLng, "${e.barName} \u2615", coffee = true))
            (if (isLauncher) locations else origins).forEach {
                add(GeoMarker(it.lat, it.lng, it.name, photo = it.photo))
            }
        }
        // Percorsi su strada (Directions API). Si aggiornano al movimento e ogni 180s.
        var routes by remember { mutableStateOf<List<List<LatLng>>>(emptyList()) }
        val routeSig = origins.joinToString("|") {
            "${it.userId}:${(it.lat * 1000).toInt()},${(it.lng * 1000).toInt()}"
        } + "/${e.barLat},${e.barLng}"
        LaunchedEffect(routeSig) {
            while (true) {
                val acc = mutableListOf<List<LatLng>>()
                origins.forEach { o ->
                    DirectionsService.route(context, o.lat, o.lng, e.barLat, e.barLng, "driving")
                        ?.let { if (it.size >= 2) acc.add(it) }
                }
                routes = acc
                delay(180_000)
            }
        }
        // Se le strade non sono disponibili (Directions non abilitata), fallback alla retta.
        val straight = origins.map { GeoLine(it.lat, it.lng, e.barLat, e.barLng) }
        AdaptiveSplit(
            mod.padding(16.dp),
            gap = 16.dp,
            top = {
                // --- SEZIONE TIMER DEDICATA (separata dalla mappa) ---
                val min = (remaining / 60_000).coerceAtLeast(0)
                val sec = (remaining % 60_000 / 1_000).coerceAtLeast(0)
                val urgent = remaining in 1 until 60_000
                val timerColor = when {
                    remaining <= 0 -> MaterialTheme.colorScheme.error
                    urgent -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                }
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("\u2615 ${e.barName}", style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Text(
                                if (isLauncher) stringResource(R.string.tr_friends_incoming, locations.size) else stringResource(R.string.tr_arriving),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(stringResource(R.string.common_time), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                String.format("%02d:%02d", min, sec),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black, color = timerColor
                            )
                        }
                    }
                }

                if (remaining <= 0) {
                    // --- TIMER SCADUTO: 2 opzioni per chi ha ricevuto l'invito ---
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { nav.goFresh("selfie/$eventId") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        shape = MaterialTheme.shapes.large
                    ) { ButtonText(stringResource(R.string.ls_selfie)) }
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = { nav.goFresh("home") },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.ls_home)) }
                } else {
                    val arrivedNow = run {
                        val la = myLat; val ln = myLng
                        if (!isLauncher && la != null && ln != null) {
                            val r = FloatArray(1)
                            android.location.Location.distanceBetween(la, ln, e.barLat, e.barLng, r)
                            r[0] <= ARRIVAL_RADIUS_M
                        } else false
                    }
                    if (arrivedNow) {
                        // Arrivato al bar: Selfie Coffee OPPURE conferma con un tasto. In entrambi i casi
                        // il timer dell'invitato si chiude.
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.tr_at_bar), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(8.dp))
                        ArrivalButtons(
                            onSelfie = { markArrived { nav.navigate("selfie/$eventId") } },
                            onArrived = { markArrived() }
                        )
                    }
                }

                // Pulsante: chi ha accettato apre il proprio percorso su Google Maps (navigazione vera).
                if (!isLauncher && remaining > 0) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            val uri = Uri.parse("google.navigation:q=${e.barLat},${e.barLng}&mode=d")
                            val intent = Intent(Intent.ACTION_VIEW, uri)
                                .setPackage("com.google.android.apps.maps")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            try {
                                context.startActivity(intent)
                            } catch (ex: Exception) {
                                val web = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${e.barLat},${e.barLng}&travelmode=driving")
                                context.startActivity(Intent(Intent.ACTION_VIEW, web).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { ButtonText(stringResource(R.string.tr_navigate)) }
                }
            }
        ) { area ->
            Box(area.clip(MaterialTheme.shapes.large)) {
                AppMap(
                    modifier = Modifier.fillMaxSize(),
                    centerLat = e.barLat, centerLng = e.barLng, zoom = 15.0,
                    markers = markers,
                    lines = if (routes.isEmpty()) straight else emptyList(),
                    polylines = routes
                )
            }
        }
    }
}

/**
 * Selfie o "Sono arrivato": uno sotto l'altro a tutta larghezza. Affiancati, sui telefoni in
 * verticale ogni scritta aveva mezzo schermo e "Sono arrivato" veniva tagliato a "Sono".
 */
@Composable
internal fun ArrivalButtons(onSelfie: () -> Unit, onArrived: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSelfie, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            ButtonText(stringResource(R.string.tr_selfie_btn))
        }
        OutlinedButton(onClick = onArrived, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            ButtonText(stringResource(R.string.tr_confirm_arrival))
        }
    }
}

/** Distanza dal bar entro cui l'invitato è considerato arrivato. */
private const val ARRIVAL_RADIUS_M = 120f

/**
 * Rileva se l'invitato è FERMO nello stesso posto da 5 minuti.
 * Tiene un "punto di ancoraggio": se ci si sposta oltre [RADIUS_M] l'ancora si sposta e il
 * conteggio riparte. Vive a livello di app, così uscire e rientrare nella schermata non
 * azzera il conteggio (e non serve a "barare").
 */
internal object StillnessTracker {
    const val STILL_MS = 5 * 60_000L
    const val RADIUS_M = 100f

    private data class Anchor(val lat: Double, val lng: Double, val since: Long)
    private val anchors = mutableMapOf<String, Anchor>()

    @Synchronized
    fun isStill(eventId: String, lat: Double, lng: Double, now: Long = System.currentTimeMillis()): Boolean {
        val a = anchors[eventId]
        if (a == null) { anchors[eventId] = Anchor(lat, lng, now); return false }
        val r = FloatArray(1)
        android.location.Location.distanceBetween(a.lat, a.lng, lat, lng, r)
        if (r[0] > RADIUS_M) { anchors[eventId] = Anchor(lat, lng, now); return false }
        return now - a.since >= STILL_MS
    }
}
