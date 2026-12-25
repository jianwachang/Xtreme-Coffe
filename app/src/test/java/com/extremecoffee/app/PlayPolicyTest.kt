package com.extremecoffee.app

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.data.NotificationSetup
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.model.CoffeeEvent
import com.extremecoffee.app.ui.Disclosure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Norme di Google Play: livello API, consenso prima dei dati personali, termini, segnalazione e blocco. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "it-w400dp-h1200dp")
class PlayPolicyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val app get() = shadowOf(ctx as Application)

    @Before fun setUp() {
        app.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.denyPermissions(Manifest.permission.READ_CONTACTS, Manifest.permission.ACCESS_FINE_LOCATION)
        Profile.setPhone(ctx, "+393331234567"); Profile.setName(ctx, "Luca"); Profile.setRegistered(ctx, true)
        NotificationSetup.setDone(ctx); Profile.setTermsAccepted(ctx)
    }

    @After fun tearDown() = CoffeeRepository.setBlocked(emptyMap())

    private fun text(id: Int, vararg a: Any) = compose.onNodeWithText(ctx.getString(id, *a))
    private fun settle() = repeat(4) { shadowOf(Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeBy(600) }
    private fun open(route: String, block: (ActivityScenario<MainActivity>) -> Unit) =
        ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java).putExtra("nav_route", route)).use { settle(); block(it) }
    private fun asked(s: ActivityScenario<MainActivity>): List<String> {
        var out = emptyList<String>()
        s.onActivity { out = shadowOf(it).lastRequestedPermission?.requestedPermissions?.toList().orEmpty() }
        return out
    }

    @Test fun `l'app punta ad Android 16 o successivo`() =
        assertTrue(ctx.packageManager.getApplicationInfo(ctx.packageName, 0).targetSdkVersion >= 36)

    @Test fun `la spiegazione viene prima del permesso, che parte solo dopo Accetto`() {
        listOf("inviteFriends" to Disclosure.CONTACTS, "launch" to Disclosure.LOCATION).forEach { (route, kind) ->
            open(route) { s ->
                text(kind.title).assertExists()
                assertFalse(kind.permission in asked(s))
                text(R.string.disc_accept).performClick(); settle()
                assertTrue(kind.permission in asked(s))
                assertTrue(Profile.hasConsent(ctx, kind.name))
            }
        }
    }

    @Test fun `chi risponde Non ora non da' alcun consenso`() = open("inviteFriends") { s ->
        text(R.string.disc_refuse).performClick(); settle()
        text(Disclosure.CONTACTS.title).assertDoesNotExist()
        assertFalse(Profile.hasConsent(ctx, "CONTACTS"))
        assertFalse(Manifest.permission.READ_CONTACTS in asked(s))
        text(R.string.ic_perm_btn).performClick(); settle()     // il pulsante permette di ripensarci
        text(Disclosure.CONTACTS.title).assertExists()
    }

    @Test fun `il permesso gia' dato in passato non basta senza consenso`() {
        app.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertFalse(Disclosure.LOCATION.allowed(ctx))
        Profile.setConsent(ctx, "LOCATION")
        assertTrue(Disclosure.LOCATION.allowed(ctx))
    }

    @Test fun `i termini si accettano alla registrazione`() {
        Profile.setRegistered(ctx, false)
        ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java)).use {
            settle()
            compose.onNodeWithTag("reg_nickname").performTextInput("Luca")
            compose.onNodeWithTag("reg_phone").performTextInput("3331234567")
            compose.onNodeWithTag("reg_submit").assertIsNotEnabled()
            compose.onNodeWithTag("reg_terms").performClick()
            compose.onNodeWithTag("reg_submit").assertIsEnabled()
        }
    }

    @Test fun `chi era gia' registrato li accetta una volta sola`() {
        ctx.getSharedPreferences("extreme_coffee", Context.MODE_PRIVATE).edit().remove("termsAccepted").apply()
        open("home") { text(R.string.terms_accept).performClick(); settle(); text(R.string.terms_gate_title).assertDoesNotExist() }
        open("home") { text(R.string.terms_gate_title).assertDoesNotExist() }
    }

    @Test fun `si segnala e si blocca dall'invito, e i caffe' della persona spariscono`() {
        val bg = CoroutineScope(Dispatchers.Unconfined)
        bg.launch { CoffeeRepository.launchCoffee(CoffeeEvent(launcherId = "mario", launcherName = "Mario", barName = "Bar", minutes = 15, mode = "AMICIZIA")) }
        val id = runBlocking { CoffeeRepository.openFriendshipEvents().first() }.first { it.launcherId == "mario" }.id
        open("invite/$id") {
            text(R.string.rb_title).performScrollTo().performClick(); settle()
            text(R.string.rb_report).performClick(); settle()
            val mail = app.nextStartedActivity
            assertEquals(Intent.ACTION_SENDTO, mail.action)
            assertTrue(mail.dataString!!.startsWith("mailto:"))
            text(R.string.rb_title).performScrollTo().performClick(); settle()
            text(R.string.rb_block).performClick(); settle()
        }
        assertEquals(mapOf("mario" to "Mario"), Profile.blocked(ctx))
        assertTrue(id in Profile.declined(ctx))
        assertTrue(runBlocking { CoffeeRepository.openFriendshipEvents().first() }.none { it.launcherId == "mario" })
        open("blocked") { text(R.string.blk_unblock).performClick(); settle() }
        assertTrue(Profile.blocked(ctx).isEmpty())
        assertEquals(1, runBlocking { CoffeeRepository.openFriendshipEvents().first() }.count { it.launcherId == "mario" })
    }

    @Test fun `gli inviti di chi e' bloccato non compaiono`() {
        val me = Profile.id(ctx)
        val f = CoffeeRepository::class.java.getDeclaredField("invitedEventsState").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (f.get(CoffeeRepository) as MutableStateFlow<List<CoffeeEvent>>).value = listOf("mario", "anna").map {
            CoffeeEvent(id = it, launcherId = it, launcherName = it, minutes = 15, invitedIds = listOf(me), createdAt = System.currentTimeMillis())
        }
        CoffeeRepository.block(ctx, "mario", "Mario")
        assertEquals(listOf("anna"), CoffeeRepository.currentInvites(me).map { it.id })
        assertEquals(listOf("anna"), runBlocking { CoffeeRepository.allMyInvites(me).first() }.map { it.id })
    }
}
