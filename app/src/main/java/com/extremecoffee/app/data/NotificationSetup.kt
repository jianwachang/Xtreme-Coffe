package com.extremecoffee.app.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.extremecoffee.app.Notifier

/**
 * Attivazione guidata di ciò che serve per ricevere gli inviti: notifiche, pallino sull'icona e,
 * sui telefoni che chiudono le app in background, l'avvio automatico.
 * Android non permette a un'app di concedersi da sola queste autorizzazioni: qui si riduce tutto a un tocco.
 */
object NotificationSetup {
    private const val PREFS = "extreme_coffee"
    private const val KEY = "notifSetupInstall"

    // Marche che bloccano le app chiuse finché l'utente non consente l'avvio automatico
    private val STRICT_BRANDS = setOf(
        "xiaomi", "redmi", "poco", "oppo", "realme", "oneplus", "vivo", "iqoo", "huawei", "honor"
    )

    // Schermate "avvio automatico" dei produttori: non documentate, cambiano tra versioni.
    // Si prova in ordine; se nessuna si apre si ripiega sulla scheda dell'app nelle impostazioni.
    private val AUTOSTART_SCREENS = listOf(
        "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
        "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
        "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
    )

    fun needsAutostart(): Boolean =
        Build.MANUFACTURER.lowercase() in STRICT_BRANDS || Build.BRAND.lowercase() in STRICT_BRANDS

    // Lego "già fatto" a QUESTA installazione: il backup di Google ripristina le preferenze anche su
    // un telefono nuovo, dove però le autorizzazioni vanno date da capo.
    private fun installId(context: Context): Long = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
    }.getOrDefault(1L)

    fun isDone(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY, -1L) == installId(context)

    fun setDone(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY, installId(context)).apply()
    }

    /** true se va mostrata la schermata: una sola volta per installazione e solo se manca qualcosa. */
    fun shouldShow(context: Context): Boolean =
        !isDone(context) && (!Notifier.invitesReady(context) || needsAutostart())

    fun openNotificationSettings(context: Context) {
        open(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) || openAppDetails(context)
    }

    fun openAutostartSettings(context: Context) {
        AUTOSTART_SCREENS.any { (pkg, cls) -> open(context, Intent().setComponent(ComponentName(pkg, cls))) } ||
            openAppDetails(context)
    }

    private fun openAppDetails(context: Context): Boolean =
        open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))

    // La schermata può mancare o essere vietata alle altre app: in entrambi i casi false, mai un crash
    private fun open(context: Context, intent: Intent): Boolean =
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}
