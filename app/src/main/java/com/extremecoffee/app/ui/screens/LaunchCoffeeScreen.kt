@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, com.google.accompanist.permissions.ExperimentalPermissionsApi::class)

package com.extremecoffee.app.ui.screens

import android.Manifest
import androidx.compose.ui.res.stringResource
import com.extremecoffee.app.R
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.extremecoffee.app.ui.ButtonText
import com.extremecoffee.app.ui.AdaptiveSplit
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.data.PlacesService
import com.extremecoffee.app.data.locationFlow
import com.extremecoffee.app.model.CoffeeEvent
import com.extremecoffee.app.ui.AppMap
import com.extremecoffee.app.ui.CoffeeScaffold
import com.extremecoffee.app.ui.GeoMarker
import com.extremecoffee.app.ui.goFresh
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val TIMES = listOf(5, 10, 15, 20, 25)

/**
 * "Lancia un caffè": tutta la pagina sta in UNO schermo, senza scorrere (stile Google Maps).
 *  - in alto la mappa occupa tutto lo spazio libero, con la barra di ricerca "galleggiante"
 *    e i suggerimenti di indirizzo che compaiono sopra la mappa mentre scrivi;
 *  - tocco sulla mappa = punto di ritrovo (con indirizzo ricavato in automatico);
 *    tocco su un bar/locale della mappa = ne prende direttamente il nome;
 *  - in basso un pannello compatto con durata, modalità e il pulsante di lancio.
 */
@Composable
fun LaunchCoffeeScreen(nav: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val myId = remember { Profile.id(context) }
    val acceptedInvite by CoffeeRepository.myAcceptedActiveEvent(myId).collectAsState(initial = null)
    val myActive by CoffeeRepository.myActiveEvent(myId).collectAsState(initial = null)

    var query by rememberSaveable { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<List<PlacesService.Suggestion>>(emptyList()) }
    var searchInfo by remember { mutableStateOf<String?>(null) }
    var picked by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }

    var minutes by rememberSaveable { mutableStateOf(15) }
    var mode by rememberSaveable { mutableStateOf("CERCHIA") }
    var offerCount by rememberSaveable { mutableStateOf(1) }
    var barLat by rememberSaveable { mutableStateOf<Double?>(null) }
    var barLng by rememberSaveable { mutableStateOf<Double?>(null) }
    // Dove spostare la camera: la posizione attuale all'avvio e il risultato scelto dalla ricerca.
    // Il tocco sulla mappa NON sposta la camera (come su Google Maps: il segnaposto appare dove tocchi).
    var camLat by rememberSaveable { mutableStateOf<Double?>(null) }
    var camLng by rememberSaveable { mutableStateOf<Double?>(null) }
    // Contatore dei tocchi: l'indirizzo ricavato da un tocco vecchio non sovrascrive quello nuovo.
    var tapSeq by remember { mutableStateOf(0) }

    // Posizione attuale del telefono
    var myLat by remember { mutableStateOf<Double?>(null) }
    var myLng by remember { mutableStateOf<Double?>(null) }
    val locPerm = rememberPermissionState(Manifest.permission.ACCESS_FINE_LOCATION)
    LaunchedEffect(Unit) { if (!locPerm.status.isGranted) locPerm.launchPermissionRequest() }
    LaunchedEffect(locPerm.status.isGranted) {
        if (locPerm.status.isGranted && myLat == null) {
            runCatching {
                val (lat, lng) = locationFlow(context).first()
                myLat = lat; myLng = lng
                if (barLat == null && camLat == null) { camLat = lat; camLng = lng }
            }
        }
    }

    // Autocompletamento indirizzi: parte da 2 caratteri, in tempo reale, con
    // debounce breve e bias sulla posizione. Mostra anche lo stato (cerco / nessuno / errore).
    LaunchedEffect(query) {
        if (picked) return@LaunchedEffect   // testo non scritto dall'utente (vale anche ruotando il telefono)
        searchInfo = null
        if (query.trim().length < 2) { suggestions = emptyList(); loading = false; return@LaunchedEffect }
        loading = true
        delay(250)
        when (val r = PlacesService.autocomplete(context, query, myLat, myLng)) {
            is PlacesService.Result.Ok -> {
                suggestions = r.items
                searchInfo = if (r.items.isEmpty()) context.getString(R.string.launch_addr_none) else null
            }
            is PlacesService.Result.Failed -> {
                suggestions = emptyList()
                searchInfo = context.getString(R.string.launch_addr_error) + "\n(" + r.reason + ")"
            }
        }
        loading = false
    }

    /** Imposta il testo del box SENZA avviare una nuova ricerca (non l'ha scritto l'utente). */
    fun setLabel(text: String) {
        if (query != text) { picked = true; query = text }
        suggestions = emptyList()
        searchInfo = null
        loading = false
    }

    fun pick(s: PlacesService.Suggestion) {
        setLabel(s.label)
        focusManager.clearFocus()
        tapSeq++
        scope.launch {
            PlacesService.fetchLatLng(context, s.placeId)?.let { (lat, lng) ->
                barLat = lat; barLng = lng
                camLat = lat; camLng = lng
            }
        }
    }

    fun pointTapped(lat: Double, lng: Double) {
        focusManager.clearFocus()
        barLat = lat; barLng = lng
        val seq = ++tapSeq
        setLabel(context.getString(R.string.launch_point_map))
        scope.launch {
            val addr = PlacesService.reverseGeocode(context, lat, lng)
            if (addr != null && seq == tapSeq) setLabel(addr)
        }
    }

    fun poiTapped(name: String, lat: Double, lng: Double) {
        focusManager.clearFocus()
        barLat = lat; barLng = lng
        tapSeq++
        setLabel(name.ifBlank { context.getString(R.string.launch_point_map) })
    }

    val startLat = myLat ?: 45.4642
    val startLng = myLng ?: 9.1900
    val blockLaunch = myActive != null || acceptedInvite != null

    CoffeeScaffold(stringResource(R.string.launch_title), nav, "launch", maxWidth = Dp.Unspecified) { mod ->
        AdaptiveSplit(
            mod,
            gap = 0.dp,
            // ---------------- PANNELLO COMPATTO: durata, modalità, lancio ----------------
            bottom = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(stringResource(R.string.launch_howlong), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        TIMES.forEach { t ->
                            FilterChip(selected = minutes == t, onClick = { minutes = t },
                                label = { Text(stringResource(R.string.launch_min, t), maxLines = 1, softWrap = false) })
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    // Affiancate se c'è spazio, altrimenti una sotto l'altra
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val options: @Composable (Modifier) -> Unit = { m ->
                            ModeOption(stringResource(R.string.launch_mode_circle), stringResource(R.string.launch_mode_circle_sub),
                                mode == "CERCHIA", m) { mode = "CERCHIA" }
                            ModeOption(stringResource(R.string.launch_mode_open), stringResource(R.string.launch_mode_open_sub),
                                mode == "AMICIZIA", m) { mode = "AMICIZIA" }
                        }
                        if (maxWidth < 280.dp * LocalDensity.current.fontScale) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { options(Modifier.fillMaxWidth()) }
                        } else {
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                options(Modifier.weight(1f).fillMaxHeight())
                            }
                        }
                    }

                    if (mode == "AMICIZIA") {
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.launch_offer_q), style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { if (offerCount > 1) offerCount-- }, enabled = offerCount > 1,
                                contentPadding = PaddingValues(0.dp), modifier = Modifier.size(40.dp)) { Text("−") }
                            Text(
                                "$offerCount",
                                modifier = Modifier.padding(horizontal = 14.dp),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedButton(onClick = { if (offerCount < 20) offerCount++ }, enabled = offerCount < 20,
                                contentPadding = PaddingValues(0.dp), modifier = Modifier.size(40.dp)) { Text("+") }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    if (blockLaunch) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (myActive != null) stringResource(R.string.launch_active_block)
                                else stringResource(R.string.launch_blocked),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Button(
                        enabled = !blockLaunch,
                        onClick = {
                            val la = barLat; val ln = barLng
                            if (query.isBlank() || la == null || ln == null) {
                                Toast.makeText(context, context.getString(R.string.launch_pick_place), Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            scope.launch {
                                try {
                                    val id = CoffeeRepository.launchCoffee(
                                        CoffeeEvent(
                                            launcherId = Profile.id(context), launcherName = Profile.name(context),
                                            launcherPhoto = Profile.photo64(context),
                                            barName = query, barLat = la, barLng = ln,
                                            minutes = minutes, mode = mode,
                                            offerCount = if (mode == "AMICIZIA") offerCount else 0
                                        )
                                    )
                                    if (mode == "CERCHIA") nav.goFresh("inviteCircle/$id")
                                    else nav.goFresh("launched/$id")
                                } catch (e: Exception) {
                                    Toast.makeText(context, context.getString(R.string.launch_error, e.message ?: ""), Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        shape = MaterialTheme.shapes.large
                    ) { ButtonText(stringResource(R.string.launch_cta, minutes)) }
                }
            }
        ) { area ->
            // ---------------- MAPPA + RICERCA (occupa tutto lo spazio libero) ----------------
            Box(area) {
                AppMap(
                    modifier = Modifier.fillMaxSize(),
                    centerLat = startLat, centerLng = startLng, zoom = 14.0,
                    markers = if (barLat != null)
                        listOf(GeoMarker(barLat!!, barLng!!, query.ifBlank { context.getString(R.string.launch_point_chosen) }, coffee = true))
                    else emptyList(),
                    recenterLat = camLat, recenterLng = camLng,
                    recenterZoom = 16f,
                    showMyLocation = locPerm.status.isGranted,
                    // spostamento istantaneo, non animato (vedi MapView.kt)
                    animateRecenter = false,
                    onMapTap = { lat, lng -> pointTapped(lat, lng) },
                    onPoiTap = { name, lat, lng -> poiTapped(name, lat, lng) }
                )

                Column(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    // Barra di ricerca galleggiante, come su Google Maps
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        shadowElevation = 6.dp,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextField(
                            value = query,
                            onValueChange = { picked = false; query = it },
                            placeholder = { Text(stringResource(R.string.launch_addr_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = {
                                when {
                                    loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    query.isNotEmpty() -> IconButton(onClick = {
                                        picked = false; query = ""; suggestions = emptyList(); searchInfo = null
                                        barLat = null; barLng = null; tapSeq++
                                    }) { Icon(Icons.Filled.Close, contentDescription = null) }
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                suggestions.firstOrNull()?.let { pick(it) } ?: focusManager.clearFocus()
                            }),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (suggestions.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            shadowElevation = 6.dp,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                                suggestions.forEachIndexed { i, s ->
                                    Row(
                                        Modifier.fillMaxWidth().clickable { pick(s) }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.LocationOn, contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(10.dp))
                                        Text(s.label, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    if (i < suggestions.lastIndex) HorizontalDivider()
                                }
                            }
                        }
                    } else if (searchInfo != null && !loading) {
                        // Nessun suggerimento, ma c'è qualcosa da dire (nessun risultato / errore di rete)
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            shadowElevation = 4.dp,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                searchInfo!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(14.dp)
                            )
                        }
                    }
                }

                // Suggerimento in basso sulla mappa: cosa fare / punto impostato
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    shadowElevation = 2.dp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)
                ) {
                    Text(
                        if (barLat != null) stringResource(R.string.launch_point_set)
                        else stringResource(R.string.launch_point_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeOption(title: String, subtitle: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Row(Modifier.padding(start = 2.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = onClick)
            Column {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
