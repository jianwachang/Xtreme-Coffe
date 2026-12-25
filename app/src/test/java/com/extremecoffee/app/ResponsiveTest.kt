package com.extremecoffee.app

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.model.CoffeeEvent
import com.extremecoffee.app.model.ParticipantLocation
import com.extremecoffee.app.ui.screens.ArrivalButtons
import com.extremecoffee.app.ui.theme.ExtremeCoffeeTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Ogni schermata su telefoni piccoli/medi/grandi, pieghevoli e tablet, in verticale e orizzontale,
 * anche con i caratteri ingranditi: nessun testo tagliato nei pulsanti e ogni pulsante raggiungibile.
 * Con -DscreenshotDir=... salva anche le immagini.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ResponsiveTest(private val name: String, private val size: String, private val font: Float, private val lang: String) {
    companion object {
        @JvmStatic @Parameters(name = "{0}") fun devices(): List<Array<Any>> = listOf(
            arrayOf("piccolo-vert", "w320dp-h533dp-port-hdpi", 1f, "it"),
            arrayOf("piccolo-oriz", "w533dp-h320dp-land-hdpi", 1f, "it"),
            arrayOf("medio-vert", "w360dp-h740dp-port-xhdpi", 1f, "it"),
            arrayOf("medio-oriz", "w740dp-h360dp-land-xhdpi", 1f, "it"),
            arrayOf("medio-vert-testo-grande", "w360dp-h740dp-port-xhdpi", 1.5f, "it"),
            arrayOf("medio-oriz-testo-grande", "w740dp-h360dp-land-xhdpi", 1.5f, "it"),
            arrayOf("grande-vert-en", "w412dp-h915dp-port-xhdpi", 1f, "en"),
            arrayOf("grande-oriz-en", "w915dp-h412dp-land-xhdpi", 1f, "en"),
            arrayOf("pieghevole", "w673dp-h841dp-port-xhdpi", 1f, "it"),
            arrayOf("tablet-vert", "w800dp-h1280dp-port-mdpi", 1f, "it"),
            arrayOf("tablet-oriz", "w1280dp-h800dp-land-mdpi", 1f, "it"),
        )
    }

    @get:Rule val compose = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val bg = CoroutineScope(Dispatchers.Unconfined)

    @Before fun setUp() {
        RuntimeEnvironment.setQualifiers("$lang-$size")
        RuntimeEnvironment.setFontScale(font)
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.READ_CONTACTS, Manifest.permission.ACCESS_FINE_LOCATION)
        Profile.setPhone(ctx, "+393331234567"); Profile.setName(ctx, "Dario"); Profile.setRegistered(ctx, true)
        com.extremecoffee.app.data.NotificationSetup.setDone(ctx)
        Profile.setTermsAccepted(ctx); Profile.setConsent(ctx, "CONTACTS"); Profile.setConsent(ctx, "LOCATION")
    }

    /** Rubrica finta: un contatto con l'app e alcuni senza. */
    private fun fakeContacts() {
        val phone = android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val c = org.robolectric.fakes.RoboCursor()
        c.setColumnNames(listOf("display_name", "data1"))
        c.setResults(arrayOf(arrayOf("Anna Maria Bevilacqua Montefiori", "+39 333 1112223"), arrayOf("Bruno", "+39 333 1112224"),
            arrayOf("Carla", "+39 333 1112225"), arrayOf("Dino", "+39 333 1112226")))
        shadowOf(ctx.contentResolver).setCursor(phone, c)
        val anna = "+393331112223"
        Profile.setCachedRegisteredUsers(ctx, mapOf(anna to com.extremecoffee.app.model.AppUser("anna", "Anna", anna)))
        Profile.setCachedRegisteredPhones(ctx, setOf(anna))
        listOf("users", "phones").forEach {
            Profile.setRegChecked(ctx, it); Profile.setRegRefreshedAt(ctx, it, System.currentTimeMillis())
            Profile.setCheckedPhones(ctx, it, (3..6).map { n -> "+39333111222$n" }.toSet())
        }
    }

    private fun settle() {
        repeat(4) { shadowOf(Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeBy(600) }
    }

    private fun shot(sc: ActivityScenario<MainActivity>, label: String) {
        val dir = System.getProperty("screenshotDir") ?: return
        sc.onActivity { a ->
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
            val v = dialog?.window?.decorView ?: a.window.decorView
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            File(dir).mkdirs()
            File(dir, "$label--$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    private fun SemanticsNode.texts(): List<TextLayoutResult> {
        val out = mutableListOf<TextLayoutResult>()
        fun walk(n: SemanticsNode) {
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            n.children.forEach { walk(it) }
        }
        walk(this); return out
    }

    /** Righe mancanti, puntini di sospensione o testo più grande del suo spazio. */
    private fun TextLayoutResult.isCut() = multiParagraph.didExceedMaxLines ||
        multiParagraph.height > size.height + 2 ||
        (0 until lineCount).any { isLineEllipsized(it) || getLineRight(it) - getLineLeft(it) > size.width + 2 }

    /** Ogni elemento toccabile: testo intero, parole non spezzate e tutto dentro lo schermo (anche scorrendo). */
    private fun checkButtons(where: String) {
        val nodes = compose.onAllNodes(hasClickAction() and !hasSetTextAction(), useUnmergedTree = true)
        val found = nodes.fetchSemanticsNodes()
        assertTrue("$where: nessun pulsante", found.isNotEmpty())
        found.forEachIndexed { i, n ->
            n.texts().forEach { t ->
                val txt = t.layoutInput.text.text
                assertFalse("$where [$name]: testo tagliato '$txt'", t.isCut())
                for (l in 0 until t.lineCount - 1) {
                    val end = t.getLineEnd(l)
                    assertTrue("$where [$name]: parola spezzata in '$txt'",
                        end >= txt.length || !(txt[end - 1].isLetterOrDigit() && txt[end].isLetterOrDigit()))
                }
            }
            runCatching { nodes[i].performScrollTo() }   // non tutti stanno in un'area che scorre
            val b = nodes[i].fetchSemanticsNode()
            val r = b.boundsInRoot
            assertTrue("$where [$name]: pulsante non visibile ${b.texts().map { it.layoutInput.text.text }} $r su ${b.size}",
                r.width >= b.size.width - 2 && r.height >= b.size.height * 0.95f - 2)
        }
    }

    private fun screen(route: String, label: String, then: (() -> Unit)? = null) {
        fakeContacts()
        ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java).putExtra("nav_route", route)).use {
            settle(); then?.invoke(); if (then != null) settle()
            shot(it, label)
            checkButtons(label)
        }
    }

    private fun event(launcher: String, invited: List<String> = emptyList(), mode: String = "CERCHIA", minutes: Int = 15): String {
        var id = ""
        val before = System.nanoTime()
        val tag = "Bar Pasticceria Centrale $before"
        bg.launch { CoffeeRepository.launchCoffee(CoffeeEvent(launcherId = launcher, launcherName = "Valerio", barName = tag,
            barLat = 44.4, barLng = 8.9, minutes = minutes, mode = mode, offerCount = 3, invitedIds = invited)) }
        val f = CoffeeRepository::class.java.getDeclaredField("eventsState").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val st = f.get(CoffeeRepository) as kotlinx.coroutines.flow.MutableStateFlow<Map<String, CoffeeEvent>>
        id = st.value.values.first { it.barName == tag }.id
        st.value = mapOf(id to st.value.getValue(id).copy(barName = "Bar Pasticceria Centrale"))   // un solo evento per prova
        return id
    }

    @Test fun `schermate principali`() {
        event("x", minutes = -1)
        listOf("home", "launch", "radar", "leaderboard", "notifications", "account", "recurring", "circles",
            "inviteFriends", "badges", "privacy", "language", "register", "setup", "blocked", "terms", "privacyPolicy").forEach { screen(it, it) }
    }

    @Test fun `chi ha lanciato`() {
        val me = Profile.id(ctx)
        val id = event(me, listOf("a", "b"))
        screen("inviteCircle/$id", "invita-cerchia")
        screen("launched/$id", "stato-in-corso")
        bg.launch { CoffeeRepository.updateMyLocation(id, ParticipantLocation(userId = "a", name = "Anna", lat = 44.4, lng = 8.9, arrived = true)) }
        bg.launch { CoffeeRepository.updateMyLocation(id, ParticipantLocation(userId = "b", name = "Bruno", lat = 44.4, lng = 8.9, arrived = true)) }
        bg.launch { CoffeeRepository.markLauncherArrived(id) }
        screen("launched/$id", "stato-tutti-arrivati")
        assertTrue(CoffeeRepository.eventById(id)!!.completedAt > 0)
    }

    @Test fun `chi e' invitato`() {
        val id = event("altro", listOf(Profile.id(ctx)))
        screen("invite/$id", "invito")
        screen("tracking/$id/guest", "viaggio")
        Profile.addArrived(ctx, id)
        screen("tracking/$id/guest", "viaggio-arrivato")
        screen("selfie/$id", "selfie-permesso")
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.CAMERA)
        screen("selfie/$id", "selfie")
        screen("tracking/${event("altro", minutes = -1)}/guest", "viaggio-scaduto")
    }

    @Test fun `spiegazioni, termini e segnalazione si leggono e si toccano`() {
        ctx.getSharedPreferences("extreme_coffee", Context.MODE_PRIVATE).edit()
            .remove("consent_CONTACTS").remove("consent_LOCATION").apply()
        event("x", minutes = -1)
        screen("launch", "spiega-posizione")
        screen("inviteFriends", "spiega-contatti")
        Profile.setConsent(ctx, "CONTACTS"); Profile.setConsent(ctx, "LOCATION")
        val id = event("altro", listOf(Profile.id(ctx)))
        screen("invite/$id", "segnala-blocca") {
            compose.onNodeWithText(ctx.getString(R.string.rb_title)).performScrollTo().performClick()
        }
        ctx.getSharedPreferences("extreme_coffee", Context.MODE_PRIVATE).edit().remove("termsAccepted").apply()
        screen("home", "termini-aggiornati")
        Profile.setRegistered(ctx, false)
        screen("register", "registrazione-nuova")
    }

    @Test fun `ruotando il telefono non si perde quello che si e' scritto`() {
        event("x", minutes = -1)
        ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java).putExtra("nav_route", "launch")).use {
            settle()
            compose.onNode(hasSetTextAction()).performTextInput("Bar Roma")
            compose.onNodeWithText(ctx.getString(R.string.launch_min, 10)).performScrollTo().performClick()
            settle()
            it.recreate()
            settle()
            compose.onNode(hasSetTextAction()).assertTextContains("Bar Roma")
            compose.onNodeWithText(ctx.getString(R.string.launch_cta, 10)).assertExists()
        }
    }

    @Test fun `il tasto Sono arrivato si legge sempre per intero`() {
        ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java)).use { sc ->
            sc.onActivity { it.setContent { ExtremeCoffeeTheme { Column { ArrivalButtons({}, {}) } } } }
            settle(); shot(sc, "tasti-arrivo")
            compose.onNodeWithText(ctx.getString(R.string.tr_confirm_arrival)).assertIsDisplayed()
            checkButtons("tasti-arrivo")
        }
    }
}
