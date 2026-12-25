package com.extremecoffee.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.extremecoffee.app.R
import com.extremecoffee.app.data.Profile
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState

/**
 * Dati personali che escono dal telefono: Google Play chiede di spiegare nell'app quali dati si usano e
 * perché, e di avere un consenso esplicito, PRIMA della richiesta di permesso di Android.
 */
enum class Disclosure(val permission: String, @StringRes val title: Int, @StringRes val text: Int) {
    CONTACTS(Manifest.permission.READ_CONTACTS, R.string.disc_contacts_title, R.string.disc_contacts_text),
    LOCATION(Manifest.permission.ACCESS_FINE_LOCATION, R.string.disc_location_title, R.string.disc_location_text);

    /** true solo con il consenso dato nell'app E il permesso di Android. */
    fun allowed(context: Context): Boolean = Profile.hasConsent(context, name) &&
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

class DisclosedPermission internal constructor(val isGranted: Boolean, private val onRequest: () -> Unit) {
    fun request() = onRequest()
}

/**
 * Permesso preceduto dalla spiegazione. Con [askOnOpen] la domanda parte all'apertura della schermata;
 * chi risponde "Non ora" non la rivede finché resta lì (può sempre usare il pulsante, dove c'è).
 */
@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun rememberDisclosedPermission(kind: Disclosure, askOnOpen: Boolean = true): DisclosedPermission {
    val context = LocalContext.current
    val system = rememberPermissionState(kind.permission)
    var consent by remember { mutableStateOf(Profile.hasConsent(context, kind.name)) }
    var showing by rememberSaveable { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }

    val request = {
        if (!consent) showing = true
        else if (!system.status.isGranted) system.launchPermissionRequest()
    }
    LaunchedEffect(askOnOpen) { if (askOnOpen && !refused) request() }

    if (showing) {
        AlertDialog(
            // Toccare fuori o tornare indietro non vale come consenso
            onDismissRequest = { showing = false; refused = true },
            properties = DialogProperties(dismissOnClickOutside = false),
            title = { Text(stringResource(kind.title)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(stringResource(kind.text)) } },
            confirmButton = {
                TextButton(onClick = {
                    showing = false; consent = true
                    Profile.setConsent(context, kind.name)
                    if (!system.status.isGranted) system.launchPermissionRequest()
                }) { Text(stringResource(R.string.disc_accept)) }
            },
            dismissButton = {
                TextButton(onClick = { showing = false; refused = true }) { Text(stringResource(R.string.disc_refuse)) }
            }
        )
    }
    return DisclosedPermission(consent && system.status.isGranted, request)
}
