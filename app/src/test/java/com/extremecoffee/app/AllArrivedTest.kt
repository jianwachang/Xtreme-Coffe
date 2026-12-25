package com.extremecoffee.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.model.CoffeeEvent
import com.extremecoffee.app.model.InviteResponse
import com.extremecoffee.app.model.ParticipantLocation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Il timer di chi ha lanciato si chiude SOLO quando tutti gli invitati sono sul posto. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "it-w400dp-h900dp")
class AllArrivedTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val ev = CoffeeEvent(id = "e", launcherId = "dario", invitedIds = listOf("valerio", "federico"))

    private fun loc(id: String, arrived: Boolean = true) = ParticipantLocation(userId = id, arrived = arrived)
    private fun resp(id: String, status: String, event: String = "e") = InviteResponse(eventId = event, fromId = id, status = status)

    @Before fun setUp() {
        Profile.setPhone(ctx, "+393331234567"); Profile.setName(ctx, "Dario"); Profile.setRegistered(ctx, true)
        com.extremecoffee.app.data.NotificationSetup.setDone(ctx)
    }

    @Test fun `tutti arrivati chiude, uno solo no`() {
        assertTrue(ev.allGuestsArrived(emptyList(), listOf(loc("valerio"), loc("federico"))))
        assertFalse(ev.allGuestsArrived(emptyList(), listOf(loc("valerio"))))
        assertFalse(ev.allGuestsArrived(emptyList(), listOf(loc("valerio"), loc("federico", arrived = false))))
        assertFalse(ev.allGuestsArrived(emptyList(), emptyList()))
    }

    @Test fun `anche chi ha lanciato deve essere sul posto`() {
        val guests = listOf(loc("valerio"), loc("federico"))
        assertFalse(ev.everyoneArrived(emptyList(), guests))
        assertTrue(ev.copy(launcherArrived = true).everyoneArrived(emptyList(), guests))
        assertFalse(ev.copy(launcherArrived = true).everyoneArrived(emptyList(), listOf(loc("valerio"))))
        val bar = ev.copy(barLat = 44.4, barLng = 8.9)
        assertTrue(bar.isAtBar(44.4005, 8.9))    // circa 55 m
        assertFalse(bar.isAtBar(44.402, 8.9))    // circa 220 m
    }

    @Test fun `chi rifiuta non conta, chi non ha risposto si'`() {
        assertTrue(ev.allGuestsArrived(listOf(resp("federico", "declined")), listOf(loc("valerio"))))
        assertFalse(ev.allGuestsArrived(listOf(resp("valerio", "accepted")), listOf(loc("valerio"))))
        // rifiuto di un ALTRO caffe'
        assertFalse(ev.allGuestsArrived(listOf(resp("federico", "declined", "altro")), listOf(loc("valerio"))))
    }

    @Test fun `se rifiutano tutti, o senza invitati, il timer prosegue`() {
        assertFalse(ev.allGuestsArrived(listOf(resp("valerio", "declined"), resp("federico", "declined")), emptyList()))
        assertFalse(ev.copy(invitedIds = emptyList()).allGuestsArrived(emptyList(), listOf(loc("valerio"))))
    }

    @Test fun `timer chiuso vale zero, altrimenti scorre come prima`() {
        assertTrue(ev.remainingMillis() > 0)
        assertEquals(0L, ev.copy(completedAt = 1L).remainingMillis())
    }

    @Test fun `nell'app il timer di chi ha lanciato finisce quando ci sono tutti, lui compreso`() {
        val bg = CoroutineScope(Dispatchers.Unconfined)
        // launchCoffee e updateMyLocation aggiornano subito lo stato locale, poi scrivono in rete
        bg.launch { CoffeeRepository.launchCoffee(CoffeeEvent(launcherId = Profile.id(ctx), launcherName = "Dario",
            barName = "Bar Prova", minutes = 15, invitedIds = listOf("valerio", "federico"))) }
        var id = ""
        bg.launch { CoffeeRepository.myActiveEvent(Profile.id(ctx)).collect { if (it != null) id = it.id } }
        assertTrue(id.isNotBlank())

        ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java).putExtra("nav_route", "launched/$id")).use {
            fun settle() { repeat(5) { shadowOf(Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeBy(1_100) } }
            settle()
            bg.launch { CoffeeRepository.updateMyLocation(id, loc("valerio")) }
            settle()
            assertEquals(0L, CoffeeRepository.eventById(id)!!.completedAt)
            compose.onNodeWithText(ctx.getString(R.string.ls_all_arrived)).assertDoesNotExist()

            bg.launch { CoffeeRepository.updateMyLocation(id, loc("federico")) }
            settle()
            // gli invitati ci sono tutti, ma Dario non ancora: il suo timer prosegue
            assertEquals(0L, CoffeeRepository.eventById(id)!!.completedAt)
            compose.onNodeWithText(ctx.getString(R.string.tr_confirm_arrival)).performClick()
            settle()
            assertTrue(CoffeeRepository.eventById(id)!!.completedAt > 0)
            compose.onNodeWithText(ctx.getString(R.string.ls_all_arrived)).assertExists()
            compose.onNodeWithText(ctx.getString(R.string.ls_selfie)).assertExists()
        }
    }
}
