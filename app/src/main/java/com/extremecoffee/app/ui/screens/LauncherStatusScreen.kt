package com.extremecoffee.app.ui.screens

import androidx.compose.ui.res.stringResource
import com.extremecoffee.app.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.Dp
import com.extremecoffee.app.ui.AdaptiveSplit
import com.extremecoffee.app.ui.ButtonText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import com.extremecoffee.app.model.InviteResponse
import com.extremecoffee.app.ui.ReportOrBlockDialog
import com.extremecoffee.app.ui.Disclosure
import com.extremecoffee.app.ui.rememberDisclosedPermission
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.data.DirectionsService
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.model.CoffeeEvent
import com.google.android.gms.maps.model.LatLng
import com.extremecoffee.app.ui.AppMap
import com.extremecoffee.app.ui.CoffeeScaffold
import com.extremecoffee.app.ui.GeoLine
import com.extremecoffee.app.ui.GeoMarker
import com.extremecoffee.app.ui.goFresh
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LauncherStatusScreen(nav: NavController, eventId: String) {
    val context = LocalContext.current
    val event by CoffeeRepository.eventFlow(eventId).collectAsState(initial = null)
    val blocked by CoffeeRepository.blockedUsers().collectAsState()
    val allLocations by CoffeeRepository.participantLocations(eventId).collectAsState(initial = emptyList())
    val locations = allLocations.filter { it.userId !in blocked }
    var reporting by remember { mutableStateOf<InviteResponse?>(null) }
    val myId = remember { Profile.id(context) }
    val responses by CoffeeRepository.responsesForMe(myId).collectAsState(initial = emptyList())
    var remaining by remember { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()
    var showCancel by remember { mutableStateOf(false) }
    val routes = remember { mutableStateMapOf<String, List<LatLng>>() }
    val lastRouteAt = remember { mutableStateMapOf<String, Long>() }

    val locPermission = rememberDisclosedPermission(Disclosure.LOCATION)

    LaunchedEffect(event?.id) {
        while (true) { remaining = event?.remainingMillis() ?: 0L; delay(1_000) }
    }

    // Percorso su strada (Directions API): 1 chiamata quando un amico accetta,
    // poi 1 aggiornamento ogni 180 secondi per ciascuno. Il tentativo viene segnato
    // anche se fallisce, così non si moltiplicano le chiamate (e i costi).
    LaunchedEffect(eventId) {
        while (true) {
            val ev = event
            if (ev != null) {
                val current = allLocations.filter { it.userId !in blocked }
                val now = System.currentTimeMillis()
                current.forEach { p ->
                    val last = lastRouteAt[p.userId]
                    if (last == null || now - last >= 180_000L) {
                        lastRouteAt[p.userId] = now
                        val r = DirectionsService.route(context, p.lat, p.lng, ev.barLat, ev.barLng)
                        if (r != null) routes[p.userId] = r
                    }
                }
                val ids = current.map { it.userId }.toSet()
                (routes.keys - ids).forEach { routes.remove(it); lastRouteAt.remove(it) }
            }
            delay(12_000)
        }
    }

    CoffeeScaffold(stringResource(R.string.ls_title), nav, "launched/$eventId", maxWidth = Dp.Unspecified) { mod ->
        val e: CoffeeEvent? = event
        if (e == null) {
            Box(mod.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            return@CoffeeScaffold
        }

        val min = (remaining / 60_000).coerceAtLeast(0)
        val sec = (remaining % 60_000 / 1_000).coerceAtLeast(0)
        val allArrived = e.completedAt > 0L   // tutti gli invitati sul posto: timer chiuso
        val finished = remaining <= 0 || allArrived
        val urgent = remaining in 1 until 60_000
        val timerColor = when {
            allArrived -> MaterialTheme.colorScheme.primary
            finished -> MaterialTheme.colorScheme.error
            urgent -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.primary
        }

        // --- MAPPA LIVE: bar + chi ha accettato (marker + linea verso il bar) + la tua posizione ---
        val markers = buildList {
            add(GeoMarker(e.barLat, e.barLng, "${e.barName} \u2615", coffee = true))
            locations.forEach { add(GeoMarker(it.lat, it.lng, it.name, photo = it.photo)) }
        }
        val lines = locations.filter { it.userId !in routes }
            .map { GeoLine(it.lat, it.lng, e.barLat, e.barLng) }
        val routePolylines = routes.values.toList()
        // --- chi ho invitato / chi ha accettato (per l'elenco in sovraimpressione) ---
        val evResp = responses.filter { it.eventId == eventId && it.fromId !in blocked }
        val latestByPerson = evResp.groupBy { it.fromId }
            .mapValues { entry -> entry.value.maxByOrNull { it.updatedAt } }
        val accepted = latestByPerson.values.filterNotNull()
            .filter { it.status == "accepted" }.sortedBy { it.fromName.lowercase() }
        val declined = latestByPerson.values.filterNotNull()
            .filter { it.status == "declined" }.sortedBy { it.fromName.lowercase() }
        val respondedIds = latestByPerson.keys
        val invitedTotal = e.invitedIds.size
        val waiting = e.invitedIds.count { it !in respondedIds && it !in blocked }
        val arrivedIds = locations.filter { it.arrived }.map { it.userId }.toSet()
        val onWayIds = locations.map { it.userId }.toSet()
        val hasList = accepted.isNotEmpty() || declined.isNotEmpty()
        AdaptiveSplit(
            mod.padding(16.dp),
            top = {
                // --- INTESTAZIONE: hai lanciato + amici in arrivo + countdown ---
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.ls_launched), style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                            Text(e.barName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (allArrived) stringResource(R.string.ls_all_arrived)
                                else if (finished) stringResource(R.string.ls_timeout)
                                else stringResource(R.string.ls_incoming, locations.size, min),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(stringResource(R.string.common_time), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                if (allArrived) "00:00" else String.format("%02d:%02d", min, sec),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black, color = timerColor
                            )
                        }
                    }
                }
                // --- ANCHE CHI HA LANCIATO DEVE ARRIVARE: GPS, oppure questo tasto ---
                if (!finished && e.mode == "CERCHIA") {
                    Spacer(Modifier.height(10.dp))
                    if (e.launcherArrived) {
                        Text(stringResource(R.string.ls_me_arrived), style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 4.dp))
                    } else {
                        Button(
                            onClick = { scope.launch { CoffeeRepository.markLauncherArrived(eventId) } },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                            shape = MaterialTheme.shapes.large
                        ) { ButtonText(stringResource(R.string.tr_confirm_arrival)) }
                    }
                }
            },
            bottom = {
                if (finished) {
                    // --- TIMER SCADUTO: 3 opzioni ---
                    Button(
                        onClick = { nav.goFresh("selfie/$eventId") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                        shape = MaterialTheme.shapes.large
                    ) { ButtonText(stringResource(R.string.ls_selfie)) }

                    Spacer(Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = { nav.goFresh("launch") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        shape = MaterialTheme.shapes.large
                    ) { ButtonText(stringResource(R.string.ls_relaunch)) }

                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = { nav.goFresh("home") },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.ls_home)) }
                } else {
                    if (e.mode == "CERCHIA") {
                        OutlinedButton(
                            onClick = { nav.goFresh("inviteCircle/$eventId") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                            shape = MaterialTheme.shapes.large
                        ) { Text(stringResource(R.string.ic_title)) }
                        Spacer(Modifier.height(10.dp))
                    }

                    Button(
                        onClick = { },
                        enabled = false,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                        shape = MaterialTheme.shapes.large
                    ) {
                        Text(
                            stringResource(R.string.ls_new_in).trim() + " " + String.format("%02d:%02d", min, sec),
                            fontWeight = FontWeight.Bold
                        )
                    }

                    TextButton(
                        onClick = { showCancel = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.ls_cancel), color = MaterialTheme.colorScheme.error) }
                }
            }
        ) { area ->
            Box(
                area.clip(MaterialTheme.shapes.large)
            ) {
                AppMap(
                    modifier = Modifier.fillMaxSize(),
                    centerLat = e.barLat, centerLng = e.barLng, zoom = 15.0,
                    markers = markers, lines = lines, polylines = routePolylines,
                    showMyLocation = locPermission.isGranted
                )
                // Banner "in attesa" solo quando non c'è ancora NESSUNA info da mostrare (niente sovrapposizioni)
                if (locations.isEmpty() && !hasList && invitedTotal == 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                    ) {
                        Text(
                            stringResource(R.string.ls_waiting),
                            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                // Riquadro in sovraimpressione (angolo alto-sinistra): chi ho invitato / chi ha accettato
                if (hasList || invitedTotal > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        shape = MaterialTheme.shapes.medium,
                        shadowElevation = 3.dp,
                        tonalElevation = 3.dp,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .widthIn(max = 240.dp)
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(
                                stringResource(R.string.ls_participants),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(4.dp))
                            Column(
                                Modifier.heightIn(max = 168.dp).verticalScroll(rememberScrollState())
                            ) {
                                accepted.forEach { r ->
                                    val st = when {
                                        r.fromId in arrivedIds -> stringResource(R.string.ls_p_arrived)
                                        r.fromId in onWayIds -> stringResource(R.string.ls_p_incoming)
                                        else -> stringResource(R.string.ls_p_accepted)
                                    }
                                    ParticipantRow(r.fromName, st, MaterialTheme.colorScheme.primary) { reporting = r }
                                }
                                declined.forEach { r ->
                                    ParticipantRow(
                                        r.fromName,
                                        stringResource(R.string.ls_p_declined),
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    ) { reporting = r }
                                }
                            }
                            if (waiting > 0) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.ls_p_waiting, waiting),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (invitedTotal > 0) {
                                Text(
                                    stringResource(R.string.ls_p_summary, accepted.size, invitedTotal),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        reporting?.let { r ->
            ReportOrBlockDialog(r.fromId, r.fromName, eventId, onClose = { reporting = null })
        }

        if (showCancel) {
            AlertDialog(
                onDismissRequest = { showCancel = false },
                title = { Text(stringResource(R.string.ls_cancel_title)) },
                text = { Text(stringResource(R.string.ls_cancel_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        showCancel = false
                        scope.launch { CoffeeRepository.cancelCoffee(eventId) }
                        nav.goFresh("home")
                    }) { Text(stringResource(R.string.ls_cancel_yes), color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(onClick = { showCancel = false }) { Text(stringResource(R.string.ls_cancel_no)) }
                }
            )
        }
    }
}

/** Riga compatta dell'elenco: nome a sinistra, stato (Accettato/In arrivo/Arrivato/Ha rifiutato) a destra. Toccandola si segnala o blocca. */
@Composable
private fun ParticipantRow(name: String, status: String, statusColor: androidx.compose.ui.graphics.Color, onReport: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.rb_title), onClick = onReport)
            .heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            name,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            status,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = statusColor
        )
        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.rb_title),
            modifier = Modifier.padding(start = 4.dp).size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
