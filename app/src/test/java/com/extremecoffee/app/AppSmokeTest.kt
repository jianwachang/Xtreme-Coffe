package com.extremecoffee.app

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.extremecoffee.app.data.Profile
import com.extremecoffee.app.model.CoffeeEvent
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** L'app si apre davvero (Home e invito) e reagisce alle notifiche. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "it-w400dp-h1200dp")
class AppSmokeTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val avviso get() = ctx.getString(R.string.home_notif_off_title)

    @Before fun setUp() {
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Profile.setPhone(ctx, "+393331234567"); Profile.setName(ctx, "Luca"); Profile.setRegistered(ctx, true)
        Profile.setTermsAccepted(ctx)
        com.extremecoffee.app.data.NotificationSetup.setDone(ctx)   // attivazione guidata gia' vista
        nm.cancelAll()
    }

    private fun open(route: String? = null) = ActivityScenario.launch<MainActivity>(
        Intent(ctx, MainActivity::class.java).apply { if (route != null) putExtra("nav_route", route) }
    )

    @Test fun `la Home si apre senza avviso quando le notifiche sono attive`() {
        open().use {
            compose.onNodeWithText("Extreme Coffee").assertExists()
            compose.onNodeWithText(avviso).assertDoesNotExist()
        }
    }

    @Test fun `con le notifiche spente la Home avvisa e porta alle impostazioni`() {
        shadowOf(nm).setNotificationsEnabled(false)
        open().use {
            compose.onNodeWithText(avviso).performClick()
            compose.waitForIdle()
            assertEquals("android.settings.APP_NOTIFICATION_SETTINGS", shadowOf(ctx as Application).nextStartedActivity?.action)
        }
    }

    @Test fun `aprire l'app non toglie il pallino, aprire l'invito si'`() {
        Notifier.showInvite(ctx, CoffeeEvent(id = "a", launcherId = "anna", launcherName = "Anna", barName = "Bar"))
        open().use { compose.waitForIdle(); assertEquals(1, nm.activeNotifications.size) }
        open("invite/a").use {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(0, nm.activeNotifications.size)
            assertTrue("a" in Profile.seenInvites(ctx))
        }
    }
}
