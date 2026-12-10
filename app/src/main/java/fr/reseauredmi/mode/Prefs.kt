package fr.reseauredmi.mode

import android.content.Context

object Prefs {
    private const val FILE = "mode_reseau"
    private const val MODE = "mode"
    private const val BOOT = "reapply_on_boot"
    private const val ADB = "adb_loopback_ready"
    private const val ALLOW_5G = "allow_5g"
    private const val OFFLINE_APPS = "offline_apps"
    private const val OFFLINE_WANTED = "offline_wanted_cut"
    private const val OFFLINE_FORCE_STOP = "offline_force_stop"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun mode(context: Context): ForcedMode? = when (prefs(context).getString(MODE, null)) {
        "3g" -> ForcedMode.WCDMA
        "4g" -> ForcedMode.LTE
        else -> null
    }

    fun setMode(context: Context, mode: ForcedMode) {
        prefs(context).edit()
            .putString(MODE, if (mode == ForcedMode.WCDMA) "3g" else "4g")
            .apply()
    }

    fun reapplyOnBoot(context: Context): Boolean = prefs(context).getBoolean(BOOT, true)

    fun setReapplyOnBoot(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(BOOT, enabled).apply()
    }

    fun allow5g(context: Context): Boolean = prefs(context).getBoolean(ALLOW_5G, true)

    fun setAllow5g(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(ALLOW_5G, enabled).apply()
    }

    /** Applis de la liste « hors connexion », dans l’ordre d’ajout. */
    fun offlineApps(context: Context): List<String> =
        prefs(context).getString(OFFLINE_APPS, "").orEmpty().split(',').filter { it.isNotBlank() }

    fun setOfflineApps(context: Context, packages: List<String>) {
        prefs(context).edit().putString(OFFLINE_APPS, packages.distinct().joinToString(",")).apply()
    }

    /** Applis que l’utilisateur a voulu couper (pour repérer une coupure perdue au redémarrage). */
    fun offlineWanted(context: Context): Set<String> =
        prefs(context).getStringSet(OFFLINE_WANTED, emptySet()).orEmpty().toSet()

    fun setOfflineWanted(context: Context, packageName: String, cut: Boolean) {
        val next = offlineWanted(context).toMutableSet()
        if (cut) next += packageName else next -= packageName
        prefs(context).edit().putStringSet(OFFLINE_WANTED, next).apply()
    }

    fun offlineForceStop(context: Context): Boolean = prefs(context).getBoolean(OFFLINE_FORCE_STOP, true)

    fun setOfflineForceStop(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(OFFLINE_FORCE_STOP, enabled).apply()
    }

    fun adbLoopbackReady(context: Context): Boolean = prefs(context).getBoolean(ADB, false)

    fun setAdbLoopbackReady(context: Context, ready: Boolean) {
        prefs(context).edit().putBoolean(ADB, ready).apply()
    }
}
