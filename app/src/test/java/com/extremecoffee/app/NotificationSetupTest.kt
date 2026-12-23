package com.extremecoffee.app

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.extremecoffee.app.data.NotificationSetup
import com.extremecoffee.app.data.Profile
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

/** Attivazione guidata delle notifiche subito dopo l'installazione. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "it-w400dp-h1200dp")
class NotificationSetupTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val ctx: Context = app
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private fun s(id: Int) = ctx.getString(id)
    private fun launch() = ActivityScenario.launch(MainActivity::class.java)
    private fun grant() { shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS); shadowOf(nm).setNotificationsEnabled(true) }
    private fun deny() { shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS); shadowOf(nm).setNotificationsEnabled(false) }
    private fun requested(a: MainActivity) = shadowOf(a).lastRequestedPermission?.requestedPermissions?.toList().orEmpty()

    @Before fun setUp() {
        Profile.setPhone(ctx, "+393331234567"); Profile.setName(ctx, "Luca"); Profile.setRegistered(ctx, true)
        ShadowBuild.setManufacturer("Google"); ShadowBuild.setBrand("google")
    }

    @Test fun `appena installata la richiesta di Android compare da sola`() {
        deny()
        launch().use { sc ->
            compose.onNodeWithText(s(R.string.ns_title)).assertExists()
            sc.onActivity { assertTrue(Manifest.permission.POST_NOTIFICATIONS in requested(it)) }
        }
    }

    @Test fun `prima della registrazione non chiede nulla`() {
        deny(); Profile.setRegistered(ctx, false)
        launch().use { sc -> compose.waitForIdle(); sc.onActivity { assertTrue(requested(it).isEmpty()) } }
    }

    @Test fun `con tutto attivo passa alla Home`() {
        grant()
        launch().use { compose.onNodeWithText("Extreme Coffee").assertExists() }
    }

    @Test fun `concesse le notifiche va da sola alla Home e non torna`() {
        deny()
        launch().use { sc ->
            compose.onNodeWithText(s(R.string.ns_title)).assertExists()
            sc.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
            grant()
            sc.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            compose.onNodeWithText(s(R.string.ns_title)).assertDoesNotExist()
            compose.onNodeWithText("Extreme Coffee").assertExists()
        }
        assertFalse(NotificationSetup.shouldShow(ctx))
    }

    @Test fun `rimandando arriva alla Home che continua ad avvisare`() {
        deny()
        launch().use {
            compose.onNodeWithText(s(R.string.ns_later)).performScrollTo().performClick()
            compose.onNodeWithText(s(R.string.home_notif_off_title)).assertExists()
        }
        launch().use { compose.onNodeWithText(s(R.string.ns_title)).assertDoesNotExist() }
    }

    @Test fun `sui telefoni che bloccano le app chiuse propone l'avvio automatico`() {
        grant(); ShadowBuild.setManufacturer("realme")
        shadowOf(app).checkActivities(true)      // nessuna schermata del produttore: ripiego sulla scheda app
        shadowOf(ctx.packageManager).addResolveInfoForIntent(
            android.content.Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)),
            android.content.pm.ResolveInfo().apply {
                activityInfo = android.content.pm.ActivityInfo().apply { packageName = "com.android.settings"; name = "Dettagli" }
            })
        launch().use {
            compose.onNodeWithText(s(R.string.ns_auto_btn)).performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(app).nextStartedActivity?.action)
            compose.onNodeWithText(s(R.string.ns_continue)).performScrollTo().performClick()
            compose.onNodeWithText("Extreme Coffee").assertExists()
        }
    }

    @Test fun `un backup ripristinato su un telefono nuovo ripropone l'attivazione`() {
        deny()
        NotificationSetup.setDone(ctx)
        assertFalse(NotificationSetup.shouldShow(ctx))
        val info = shadowOf(ctx.packageManager).getInternalMutablePackageInfo(ctx.packageName)
        info.firstInstallTime += 1000
        assertTrue(NotificationSetup.shouldShow(ctx))
    }
}
