package fr.reseauredmi.mode

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Coupe ou rétablit toutes les données d’une appli, par le shell ADB local (127.0.0.1:5555).
 * Une connexion par action, refermée aussitôt : rien ne tourne en arrière-plan.
 */
object OfflineApps {
    const val MIN_SDK = Build.VERSION_CODES.TIRAMISU

    fun supported(): Boolean = Build.VERSION.SDK_INT >= MIN_SDK

    data class Snapshot(
        val chainEnabled: Boolean?,
        val apps: Map<String, AppNetState>,
        val log: String,
    ) {
        fun kind(packageName: String): AppNetState.Kind =
            apps[packageName]?.kind(chainEnabled) ?: AppNetState.Kind.UNKNOWN
    }

    sealed class Result {
        data class Done(val snapshot: Snapshot, val error: String? = null) : Result()
        data class Offline(val message: String) : Result()
    }

    fun read(context: Context, packages: Collection<String>): Result =
        withSession(context) { session, log -> Result.Done(snapshot(context, session, packages, log)) }

    fun setCut(
        context: Context,
        packageName: String,
        cut: Boolean,
        forceStop: Boolean,
        packages: Collection<String>,
    ): Result = withSession(context) { session, log ->
        val error = change(context, session, packageName, cut, forceStop, log)
        Result.Done(snapshot(context, session, packages, log), error)
    }

    fun reapply(
        context: Context,
        toCut: Collection<String>,
        forceStop: Boolean,
        packages: Collection<String>,
    ): Result = withSession(context) { session, log ->
        val errors = toCut.mapNotNull { change(context, session, it, true, forceStop, log) }
        Result.Done(snapshot(context, session, packages, log), errors.firstOrNull())
    }

    fun uidOf(context: Context, packageName: String): Int? = try {
        @Suppress("DEPRECATION")
        context.packageManager.getApplicationInfo(packageName, 0).uid
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun change(
        context: Context,
        session: AdbSession,
        packageName: String,
        cut: Boolean,
        forceStop: Boolean,
        log: StringBuilder,
    ): String? {
        val uid = uidOf(context, packageName) ?: return "Appli introuvable : $packageName"
        if (!FirewallCommands.eligibleUid(uid)) return "Android refuse de couper une appli système ($packageName)."
        if (cut) {
            val chain = run(session, FirewallCommands.chainEnable(), log)
            if (FirewallCommands.failed(chain)) return "Le pare-feu d’Android a refusé la commande : ${chain.trim().take(200)}"
            val set = run(session, FirewallCommands.setPackageNetworking(packageName, false), log)
            if (!FirewallCommands.setSucceeded(set)) return "Coupure refusée : ${set.trim().take(200)}"
            run(session, FirewallCommands.addBackgroundDeny(uid), log)
            if (forceStop) run(session, FirewallCommands.forceStop(packageName), log)
        } else {
            val set = run(session, FirewallCommands.setPackageNetworking(packageName, true), log)
            run(session, FirewallCommands.removeBackgroundDeny(uid), log)
            if (!FirewallCommands.setSucceeded(set)) return "Rétablissement refusé : ${set.trim().take(200)}"
        }
        return null
    }

    private fun snapshot(
        context: Context,
        session: AdbSession,
        packages: Collection<String>,
        log: StringBuilder,
    ): Snapshot {
        val chain = FirewallCommands.parseChain(run(session, FirewallCommands.chainGet(), log))
        val background = FirewallCommands.parseBackgroundDeny(run(session, FirewallCommands.listBackgroundDeny(), log))
        val apps = linkedMapOf<String, AppNetState>()
        for (name in packages) {
            val uid = uidOf(context, name)
            val denied = if (uid == null) {
                null
            } else {
                FirewallCommands.parsePackageDenied(name, run(session, FirewallCommands.getPackageNetworking(name), log))
            }
            val restricted = if (uid == null || background == null) null else uid in background
            apps[name] = AppNetState(name, denied, restricted)
        }
        return Snapshot(chain, apps, log.toString().takeLast(3500))
    }

    private fun run(session: AdbSession, args: Array<String>, log: StringBuilder): String {
        val out = session.exec(args)
        log.append("$ ").append(args.drop(1).joinToString(" ")).append('\n')
        if (out.isNotBlank()) log.append(out.trim().take(300)).append('\n')
        return out
    }

    private fun withSession(context: Context, block: (AdbSession, StringBuilder) -> Result): Result {
        if (!supported()) return Result.Offline("Il faut Android 13 ou plus récent pour couper les données d’une appli.")
        return try {
            AdbSession(context).use { session ->
                session.connect(PhoneCommands.LOOPBACK, PhoneCommands.PORT, prompt = false, handshakeSeconds = 8)
                Prefs.setAdbLoopbackReady(context, true)
                block(session, StringBuilder())
            }
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            Result.Offline("Interrompu.")
        } catch (error: Exception) {
            Prefs.setAdbLoopbackReady(context, false)
            Result.Offline(AdbMode.french(error))
        }
    }
}
