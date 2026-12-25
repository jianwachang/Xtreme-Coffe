package com.extremecoffee.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import com.extremecoffee.app.R
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.data.Profile

/** Pila per il tasto "avanti": viene riempita quando si preme "indietro". */
object NavHistory { val forward = mutableStateListOf<String>() }

/** Navigazione "nuova": azzera la pila avanti (come quando apri una pagina nuova nel browser). */
fun NavController.goFresh(route: String) {
    NavHistory.forward.clear()
    navigate(route)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoffeeScaffold(
    title: String,
    nav: NavController,
    currentRoute: String,
    maxWidth: Dp = MaxContentWidth,   // Dp.Unspecified = tutta la larghezza (schermate con mappa/elenco affiancati)
    content: @Composable (Modifier) -> Unit
) {
    Scaffold(
        contentWindowInsets = screenInsets,
        topBar = {
            TopAppBar(
                title = { ShrinkText(title, max = 22f, min = 13f) },
                expandedHeight = topBarHeight(),
                windowInsets = screenInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                navigationIcon = {
                    IconButton(onClick = {
                        NavHistory.forward.add(currentRoute)
                        if (!nav.popBackStack()) nav.navigate("home")
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                },
                actions = {
                    IconButton(
                        enabled = NavHistory.forward.isNotEmpty(),
                        onClick = {
                            val r = NavHistory.forward.removeAt(NavHistory.forward.lastIndex)
                            nav.navigate(r)
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = stringResource(R.string.nav_forward))
                    }
                    IconButton(onClick = {
                        NavHistory.forward.clear()
                        nav.navigate("home") { popUpTo("home") { inclusive = true } }
                    }) {
                        Icon(Icons.Filled.Home, contentDescription = stringResource(R.string.nav_home))
                    }
                }
            )
        }
    ) { padding -> CenteredContent(padding, maxWidth, content) }
}

@Composable
private fun topBarHeight(): Dp = if (isCompactHeight()) 48.dp else 64.dp

/** Barra di navigazione inferiore condivisa tra le schede principali. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomBar(nav: NavController, selected: String) {
    val context = LocalContext.current
    val myId = remember { Profile.id(context) }
    val incoming by CoffeeRepository.incomingInvites(myId).collectAsState(initial = emptyList())
    val pending = incoming.size

    // In orizzontale la barra è più bassa e mostra solo le icone (il nome resta per TalkBack).
    val compact = isCompactHeight()
    val insets = screenInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    val barHeight = 52.dp + insets.asPaddingValues().calculateBottomPadding()

    NavigationBar(
        modifier = if (compact) Modifier.height(barHeight) else Modifier,
        windowInsets = insets,
        containerColor = MaterialTheme.colorScheme.surfaceVariant
    ) {
        NavigationBarItem(
            selected = selected == "home",
            onClick = { if (selected != "home") nav.goFresh("home") },
            icon = { Icon(Icons.Filled.Home, contentDescription = if (compact) stringResource(R.string.nav_home) else null) },
            label = if (compact) null else ({ AutoSizeLabel(stringResource(R.string.nav_home)) })
        )
        NavigationBarItem(
            selected = selected == "radar",
            onClick = { if (selected != "radar") nav.goFresh("radar") },
            icon = { Icon(Icons.Filled.TrackChanges, contentDescription = if (compact) stringResource(R.string.nav_radar) else null) },
            label = if (compact) null else ({ AutoSizeLabel(stringResource(R.string.nav_radar)) })
        )
        NavigationBarItem(
            selected = selected == "leaderboard",
            onClick = { if (selected != "leaderboard") nav.navigate("leaderboard") },
            icon = { Icon(Icons.Filled.EmojiEvents, contentDescription = if (compact) stringResource(R.string.nav_leaderboard) else null) },
            label = if (compact) null else ({ AutoSizeLabel(stringResource(R.string.nav_leaderboard)) })
        )
        NavigationBarItem(
            selected = selected == "notifications",
            onClick = { if (selected != "notifications") nav.navigate("notifications") },
            icon = {
                BadgedBox(badge = {
                    if (pending > 0) Badge { Text(if (pending > 9) "9+" else pending.toString()) }
                }) { Icon(Icons.Filled.Notifications, contentDescription = if (compact) stringResource(R.string.nav_notifications) else null) }
            },
            label = if (compact) null else ({ AutoSizeLabel(stringResource(R.string.nav_notifications)) })
        )
        NavigationBarItem(
            selected = selected == "account",
            onClick = { if (selected != "account") nav.navigate("account") },
            icon = { Icon(Icons.Filled.Person, contentDescription = if (compact) stringResource(R.string.nav_account) else null) },
            label = if (compact) null else ({ AutoSizeLabel(stringResource(R.string.nav_account)) })
        )
    }
}

/** Etichetta sempre su una riga: parte da 12sp e rimpicciolisce fino a 8sp. */
@Composable
private fun AutoSizeLabel(text: String) {
    ShrinkText(text, max = 12f, min = 8f, style = LocalTextStyle.current.copy(
        color = LocalContentColor.current, textAlign = TextAlign.Center, lineHeight = 14.sp))
}

/** Contenuto centrato e non più largo di [maxWidth] (tablet e orizzontale). */
@Composable
private fun CenteredContent(padding: PaddingValues, maxWidth: Dp, content: @Composable (Modifier) -> Unit) {
    Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
        content(Modifier.widthIn(max = maxWidth))
    }
}

/** Scaffold per le schede principali: titolo serif (senza freccia indietro) + barra inferiore. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabScaffold(
    title: String,
    nav: NavController,
    selected: String,
    content: @Composable (Modifier) -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = screenInsets,
        topBar = {
            TopAppBar(
                title = { ShrinkText(title, max = 27f, min = 16f, style = MaterialTheme.typography.headlineMedium) },
                expandedHeight = topBarHeight(),
                windowInsets = screenInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        bottomBar = { AppBottomBar(nav, selected) }
    ) { padding -> CenteredContent(padding, MaxContentWidth, content) }
}
