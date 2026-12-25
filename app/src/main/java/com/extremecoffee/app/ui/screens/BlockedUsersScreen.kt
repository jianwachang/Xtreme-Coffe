package com.extremecoffee.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.extremecoffee.app.R
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.ui.CoffeeScaffold

/** Persone bloccate, con la possibilità di sbloccarle. */
@Composable
fun BlockedUsersScreen(nav: NavController) {
    val context = LocalContext.current
    val anonLabel = stringResource(R.string.anon)
    val blocked by CoffeeRepository.blockedUsers().collectAsState()
    CoffeeScaffold(stringResource(R.string.blk_title), nav, "blocked") { mod ->
        Column(mod.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text(
                stringResource(if (blocked.isEmpty()) R.string.blk_empty else R.string.blk_intro),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            blocked.entries.sortedBy { it.value.lowercase() }.forEach { (id, name) ->
                Surface(
                    shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                ) {
                    Row(Modifier.padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(name.ifBlank { anonLabel }, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        TextButton(onClick = { CoffeeRepository.unblock(context, id) }) {
                            Text(stringResource(R.string.blk_unblock))
                        }
                    }
                }
            }
        }
    }
}
