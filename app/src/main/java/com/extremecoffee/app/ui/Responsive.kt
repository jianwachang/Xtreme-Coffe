package com.extremecoffee.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Regole comuni per far stare l'app su ogni telefono e tablet, in verticale e in orizzontale.
 */

/** Oltre questa larghezza (tablet, telefono in orizzontale) elenchi e moduli restano centrati. */
val MaxContentWidth = 640.dp

/** Barre di sistema + notch/fotocamera: in orizzontale il notch sta di lato. */
val screenInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

/** Schermo basso (telefono in orizzontale): barre più sottili, per lasciare spazio al contenuto. */
@Composable
fun isCompactHeight(): Boolean = LocalConfiguration.current.screenHeightDp < 480

/** Testo di un pulsante: MAI tagliato. Se non ci sta va a capo, centrato, e il pulsante cresce. */
@Composable
fun ButtonText(text: String, fontSize: TextUnit = TextUnit.Unspecified) {
    Text(text, fontSize = fontSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
}

/**
 * Testo su UNA riga che si rimpicciolisce da [max] fino a [min] finché ci sta tutto.
 * [min] è la misura reale a schermo, anche se il telefono ha i caratteri ingranditi.
 */
@Composable
fun ShrinkText(text: String, max: Float, min: Float, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current) {
    val floor = min / LocalDensity.current.fontScale.coerceAtLeast(1f)
    var size by remember(text, max) { mutableStateOf(max) }
    var ready by remember(text, max) { mutableStateOf(false) }
    Text(
        text = text,
        style = style,
        maxLines = 1,
        softWrap = false,
        overflow = if (size > floor) TextOverflow.Clip else TextOverflow.Ellipsis,
        fontSize = size.sp,
        onTextLayout = { if (it.didOverflowWidth && size > floor) size -= 0.5f else ready = true },
        modifier = modifier.drawWithContent { if (ready) drawContent() }
    )
}

/**
 * Schermata con un'area principale (mappa, elenco, foto) e dei comandi.
 *  - verticale:   [top], poi [main] che riempie lo spazio libero, poi [bottom];
 *  - orizzontale: [top] e [bottom] in una colonna a sinistra, [main] a destra a tutta altezza.
 * I comandi scorrono se non ci stanno, quindi ogni pulsante resta raggiungibile, e [main]
 * conserva sempre una parte visibile dello schermo.
 */
@Composable
fun AdaptiveSplit(
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    top: (@Composable ColumnScope.() -> Unit)? = null,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    main: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        if (w > h) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Column(
                    Modifier.width((w * 0.45f).coerceAtMost(420.dp)).fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(gap)
                ) {
                    if (top != null) Column(Modifier.fillMaxWidth(), content = top)
                    if (bottom != null) Column(Modifier.fillMaxWidth(), content = bottom)
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { main(Modifier.fillMaxSize()) }
            }
        } else {
            val both = top != null && bottom != null
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                if (top != null) Column(
                    Modifier.fillMaxWidth().heightIn(max = h * (if (both) 0.45f else 0.7f))
                        .verticalScroll(rememberScrollState()), content = top
                )
                Box(Modifier.weight(1f).fillMaxWidth()) { main(Modifier.fillMaxSize()) }
                if (bottom != null) Column(
                    Modifier.fillMaxWidth().heightIn(max = h * (if (both) 0.35f else 0.7f))
                        .verticalScroll(rememberScrollState()), content = bottom
                )
            }
        }
    }
}

/** Conserva un insieme di testi quando il telefono viene ruotato. */
val StringSetSaver: Saver<Set<String>, Any> = listSaver(save = { it.toList() }, restore = { it.toSet() })
