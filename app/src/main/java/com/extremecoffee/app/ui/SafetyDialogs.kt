package com.extremecoffee.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.extremecoffee.app.R
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.ui.screens.PrivacyPolicyContent
import com.extremecoffee.app.ui.screens.TermsContent

const val SUPPORT_EMAIL = "unlimitedvisionltd@gmail.com"

/** Segnala o blocca un'altra persona (nome, foto e inviti sono contenuti degli utenti). */
@Composable
fun ReportOrBlockDialog(userId: String, name: String, eventId: String, onClose: () -> Unit, onBlocked: () -> Unit = {}) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.rb_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) { Text(stringResource(R.string.rb_text, name)) }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth()) {
                TextButton(onClick = { onClose(); reportByEmail(context, userId, name, eventId) }) {
                    Text(stringResource(R.string.rb_report))
                }
                TextButton(onClick = {
                    CoffeeRepository.block(context, userId, name)
                    Toast.makeText(context, context.getString(R.string.rb_blocked_toast, name), Toast.LENGTH_LONG).show()
                    onClose(); onBlocked()
                }) { Text(stringResource(R.string.rb_block), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onClose) { Text(stringResource(R.string.common_cancel)) }
            }
        }
    )
}

private fun reportByEmail(context: Context, userId: String, name: String, eventId: String) {
    val subject = Uri.encode(context.getString(R.string.rb_mail_subject))
    val body = Uri.encode(context.getString(R.string.rb_mail_body, name, userId, eventId))
    try {
        context.startActivity(
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT_EMAIL?subject=$subject&body=$body"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.rb_no_mail, SUPPORT_EMAIL), Toast.LENGTH_LONG).show()
    }
}

/** I due link "Termini" e "Informativa", leggibili anche prima di essere registrati. */
@Composable
fun LegalLinks() {
    var open by rememberSaveable { mutableStateOf("") }
    Column {
        TextButton(onClick = { open = "terms" }) { Text(stringResource(R.string.terms_read)) }
        TextButton(onClick = { open = "privacy" }) { Text(stringResource(R.string.pp_read)) }
    }
    if (open.isNotEmpty()) {
        val terms = open == "terms"
        AlertDialog(
            onDismissRequest = { open = "" },
            title = { Text(stringResource(if (terms) R.string.account_terms else R.string.account_pp)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (terms) TermsContent() else PrivacyPolicyContent()
                }
            },
            confirmButton = { TextButton(onClick = { open = "" }) { Text(stringResource(R.string.common_close)) } }
        )
    }
}

/** Chi era già registrato prima che l'accettazione dei termini fosse richiesta la dà qui, una volta sola. */
@Composable
fun TermsGate() {
    val context = LocalContext.current
    var needed by rememberSaveable { mutableStateOf(Profile.isRegistered(context) && !Profile.termsAccepted(context)) }
    if (!needed) return
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.terms_gate_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.terms_gate_text))
                LegalLinks()
            }
        },
        confirmButton = {
            TextButton(onClick = { Profile.setTermsAccepted(context); needed = false }) {
                Text(stringResource(R.string.terms_accept))
            }
        }
    )
}
