package com.extremecoffee.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsNone
import com.extremecoffee.app.ui.ReportOrBlockDialog
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.extremecoffee.app.R
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.model.CoffeeEvent
import com.extremecoffee.app.ui.TabScaffold
import com.extremecoffee.app.ui.decodeAvatar
import com.extremecoffee.app.ui.goFresh

@Composable
fun NotificationsScreen(nav: NavController) {
    val context = LocalContext.current
    val myId = remember { Profile.id(context) }
    val invites by CoffeeRepository.allMyInvites(myId).collectAsState(initial = emptyList())
    val declined by CoffeeRepository.declinedFlow().collectAsState()

    var reporting by remember { mutableStateOf<CoffeeEvent?>(null) }
    reporting?.let { ReportOrBlockDialog(it.launcherId, it.launcherName, it.id, onClose = { reporting = null }) }

    TabScaffold(stringResource(R.string.nav_notifications), nav, "notifications") { mod ->
        if (invites.isEmpty()) {
            Box(mod.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.NotificationsNone, contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.notif_empty_title),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.notif_empty_sub),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = mod.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(invites) { e ->
                    NotificationCard(e, e.id in declined, onReport = { reporting = e }) { nav.goFresh("invite/${e.id}") }
                }
            }
        }
    }
}

@Composable
private fun NotificationCard(e: CoffeeEvent, declined: Boolean, onReport: () -> Unit, onOpen: () -> Unit) {
    val now = System.currentTimeMillis()
    val remaining = e.remainingMillis(now)
    val statusKey = when {
        declined -> "declined"
        e.cancelled -> "cancelled"
        remaining <= 0 -> "expired"
        else -> "active"
    }
    val active = statusKey == "active"
    val statusText = when (statusKey) {
        "active" -> stringResource(R.string.status_active)
        "cancelled" -> stringResource(R.string.status_cancelled)
        "declined" -> stringResource(R.string.status_declined)
        else -> stringResource(R.string.status_expired)
    }
    val statusColor = when (statusKey) {
        "active" -> MaterialTheme.colorScheme.primary
        "cancelled" -> MaterialTheme.colorScheme.error
        "declined" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val m = (now - e.createdAt) / 60000
    val timeText = when {
        m < 1 -> stringResource(R.string.time_now)
        m < 60 -> stringResource(R.string.time_min, m.toInt())
        m < 1440 -> stringResource(R.string.time_hour, (m / 60).toInt())
        else -> stringResource(R.string.time_day, (m / 1440).toInt())
    }

    val someone = stringResource(R.string.notif_someone)
    val inviterName = e.launcherName.ifBlank { someone }

    Surface(
        onClick = onOpen,
        enabled = active,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val av = remember(e.launcherPhoto) { decodeAvatar(e.launcherPhoto) }
            if (av != null) {
                Image(
                    av.asImageBitmap(), contentDescription = inviterName,
                    modifier = Modifier.size(44.dp).clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) { Text("\u2615", fontSize = 20.sp) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.notif_invited_you, inviterName),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    buildString {
                        if (e.barName.isNotBlank()) append(e.barName + " \u2022 ")
                        append(timeText)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                statusText, style = MaterialTheme.typography.labelMedium,
                color = statusColor, fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onReport) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.rb_title),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
