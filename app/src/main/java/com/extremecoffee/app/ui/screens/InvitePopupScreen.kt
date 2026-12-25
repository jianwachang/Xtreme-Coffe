package com.extremecoffee.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.extremecoffee.app.ui.ReportOrBlockDialog
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.extremecoffee.app.ui.MaxContentWidth
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.extremecoffee.app.ui.ButtonText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.extremecoffee.app.Notifier
import com.extremecoffee.app.R
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.model.CoffeeEvent
import com.extremecoffee.app.model.ParticipantLocation
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.ui.CoffeeScaffold
import com.extremecoffee.app.ui.goFresh
import com.extremecoffee.app.ui.decodeAvatar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun InvitePopupScreen(nav: NavController, eventId: String) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val myId = remember { Profile.id(context) }
    val myActive by CoffeeRepository.myActiveEvent(myId).collectAsState(initial = null)
    val acceptedActive by CoffeeRepository.myAcceptedActiveEvent(myId).collectAsState(initial = null)
    val event by CoffeeRepository.eventFlow(eventId).collectAsState(initial = null)
    var remaining by remember { mutableStateOf(0L) }
    var reporting by rememberSaveable { mutableStateOf(false) }

    fun pass(e: CoffeeEvent) {
        scope.launch {
            CoffeeRepository.declineLocally(e.id)
            Profile.addDeclined(context, e.id)
            if (Profile.joinedEvent(context) == e.id) CoffeeRepository.clearJoined(context)
            CoffeeRepository.sendResponse(e, Profile.id(context), Profile.name(context), "declined")
        }
        nav.goFresh("home")
    }

    // Invito aperto = "letto": via la notifica e il suo pallino sull'icona (come una chat di WhatsApp)
    LaunchedEffect(eventId) {
        Profile.addSeenInvite(context, eventId)
        Notifier.cancelInvite(context, eventId)
    }

    LaunchedEffect(event?.id) {
        while (true) { remaining = event?.remainingMillis() ?: 0L; delay(1_000) }
    }

    CoffeeScaffold(stringResource(R.string.ip_title), nav, "invite/$eventId", maxWidth = Dp.Unspecified) { mod ->
        val e: CoffeeEvent? = event
        // Bloccare chi invita vale anche come "stavolta passo": chi ha lanciato non resta ad aspettare
        if (reporting && e != null) ReportOrBlockDialog(e.launcherId, e.launcherName, e.id,
            onClose = { reporting = false }, onBlocked = { pass(e) })
        // Centrato quando c'è spazio, scorrevole quando non ce n'è: i pulsanti restano raggiungibili.
        BoxWithConstraints(mod.fillMaxSize()) {
            val landscape = maxWidth > maxHeight
            val pad = if (landscape) 16.dp else 24.dp
            val minH = (maxHeight - pad * 2).coerceAtLeast(0.dp)
            // Il timer grande si adatta allo spazio, anche con i caratteri ingranditi
            val half = if (landscape) maxWidth / 2 else maxWidth
            val timerSize = minOf(72f, (half - pad * 2).value / 3.2f / LocalDensity.current.fontScale).sp

            val small = landscape && minH < 300.dp   // telefoni piccoli in orizzontale
            val min = (remaining / 60_000).coerceAtLeast(0)

            val who: @Composable ColumnScope.(CoffeeEvent) -> Unit = { e ->
                val avatar = remember(e.launcherPhoto) { decodeAvatar(e.launcherPhoto) }
                if (avatar != null) {
                    Image(
                        avatar.asImageBitmap(),
                        contentDescription = e.launcherName,
                        modifier = Modifier.size(if (small) 64.dp else 104.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text("\u2615\uD83D\uDD25", fontSize = if (small) 32.sp else 56.sp)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.ip_launched, e.launcherName),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(16.dp))

                val sec = (remaining % 60_000 / 1_000).coerceAtLeast(0)
                Text(
                    String.format("%02d:%02d", min, sec),
                    fontSize = timerSize, maxLines = 1, softWrap = false, fontWeight = FontWeight.Black,
                    color = if (remaining < 60_000) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.secondary
                )
            }
            val actions: @Composable ColumnScope.(CoffeeEvent) -> Unit = { e ->
                Text(
                    stringResource(R.string.ip_free, min, e.barName),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge
                )
                if (e.mode == "AMICIZIA" && e.offerCount > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        pluralStringResource(R.plurals.ip_offer, e.offerCount, e.offerCount),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(if (landscape) 16.dp else 32.dp))

                val busy = myActive != null || (acceptedActive?.let { it.id != eventId } ?: false)
                if (busy) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            stringResource(R.string.ip_busy),
                            modifier = Modifier.padding(16.dp),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Button(
                    onClick = {
                        scope.launch {
                            CoffeeRepository.acceptInvite(
                                eventId, ParticipantLocation(userId = Profile.id(context), name = Profile.name(context), photo = Profile.photo64(context))
                            )
                            CoffeeRepository.sendResponse(e, Profile.id(context), Profile.name(context), "accepted")
                            CoffeeRepository.markJoined(context, eventId)
                            nav.goFresh("tracking/$eventId/guest")
                        }
                    },
                    enabled = remaining > 0 && !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                    shape = RoundedCornerShape(20.dp)
                ) { ButtonText(stringResource(R.string.ip_accept), fontSize = 18.sp) }

                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { pass(e) }) { Text(stringResource(R.string.ip_pass)) }
                if (e.launcherId != myId) TextButton(onClick = { reporting = true }) {
                    Text(stringResource(R.string.rb_title), textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                if (remaining <= 0) {
                    Text(stringResource(R.string.ip_timeout),
                        color = MaterialTheme.colorScheme.error)
                }
            }

            Box(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad).heightIn(min = minH),
                contentAlignment = Alignment.Center
            ) {
                when {
                    e == null -> CircularProgressIndicator()
                    e.cancelled -> CenteredColumn(Modifier.widthIn(max = MaxContentWidth)) {
                        Text("\u274C", fontSize = 56.sp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.ip_cancelled),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(24.dp))
                        Button(
                            onClick = { nav.goFresh("home") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            shape = RoundedCornerShape(20.dp)
                        ) { ButtonText(stringResource(R.string.ip_back_home)) }
                    }
                    landscape -> Row(
                        Modifier.widthIn(max = 960.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CenteredColumn(Modifier.weight(1f)) { who(e) }
                        CenteredColumn(Modifier.weight(1f)) { actions(e) }
                    }
                    else -> CenteredColumn(Modifier.widthIn(max = MaxContentWidth)) { who(e); actions(e) }
                }
            }
        }
    }
}

@Composable
private fun CenteredColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, content = content)
