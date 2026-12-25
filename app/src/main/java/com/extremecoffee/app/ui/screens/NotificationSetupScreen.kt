package com.extremecoffee.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.extremecoffee.app.ui.ButtonText
import com.extremecoffee.app.ui.screenInsets
import com.extremecoffee.app.ui.MaxContentWidth
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavController
import com.extremecoffee.app.Notifier
import com.extremecoffee.app.R
import com.extremecoffee.app.data.NotificationSetup

/**
 * Subito dopo l'installazione: la richiesta di Android compare da sola e, sui telefoni che lo richiedono,
 * un secondo tocco consente l'avvio automatico. Se è già tutto attivo passa direttamente alla Home.
 */
@Composable
fun NotificationSetupScreen(nav: NavController) {
    val context = LocalContext.current
    val activity = context as? Activity
    val autostart = remember { NotificationSetup.needsAutostart() }
    var ready by remember { mutableStateOf(Notifier.invitesReady(context)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var autostartOpened by rememberSaveable { mutableStateOf(false) }

    fun finish() {
        NotificationSetup.setDone(context)
        nav.navigate("home") { popUpTo("setup") { inclusive = true }; launchSingleTop = true }
    }

    fun hasPermission() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun canAskAgain() = Build.VERSION.SDK_INT >= 33 && activity != null &&
        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)

    // Se Android non mostra più la richiesta (rifiutata due volte) il tasto deve aprire le impostazioni
    var settingsIfRefused by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        ready = Notifier.invitesReady(context)
        if (!granted && settingsIfRefused && !canAskAgain()) NotificationSetup.openNotificationSettings(context)
        settingsIfRefused = false
    }

    fun activate() {
        if (!hasPermission()) {
            settingsIfRefused = !canAskAgain()
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else NotificationSetup.openNotificationSettings(context)
    }

    LaunchedEffect(Unit) {
        if (!asked && !hasPermission()) {
            asked = true
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // Di ritorno dalle impostazioni aggiorno lo stato
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { ready = Notifier.invitesReady(context) }
    LaunchedEffect(ready) { if (ready && !autostart) finish() }
    BackHandler { finish() }

    Scaffold(containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = screenInsets) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState())
                .wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = MaxContentWidth).fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))
            Image(painterResource(R.drawable.ic_coffee_marker), contentDescription = null, modifier = Modifier.size(88.dp))
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.ns_title), style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.ns_intro), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))

            SetupStep(stringResource(R.string.ns_notif_title), stringResource(R.string.ns_notif_sub),
                stringResource(R.string.ns_notif_btn), done = ready) { activate() }
            if (autostart) {
                Spacer(Modifier.height(14.dp))
                SetupStep(stringResource(R.string.ns_auto_title), stringResource(R.string.ns_auto_sub),
                    stringResource(R.string.ns_auto_btn), done = autostartOpened) {
                    autostartOpened = true
                    NotificationSetup.openAutostartSettings(context)
                }
            }

            Spacer(Modifier.height(24.dp))
            if (ready) {
                Button(onClick = { finish() }, shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    ButtonText(stringResource(R.string.ns_continue))
                }
            } else {
                TextButton(onClick = { finish() }) { Text(stringResource(R.string.ns_later)) }
            }
        }
    }
}

@Composable
private fun SetupStep(title: String, text: String, button: String, done: Boolean, onClick: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant,
        shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                if (done) Icon(Icons.Filled.CheckCircle, contentDescription = stringResource(R.string.ns_done),
                    tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(4.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!done) {
                Spacer(Modifier.height(12.dp))
                Button(onClick = onClick, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                    ButtonText(button)
                }
            }
        }
    }
}
