package fr.reseauredmi.mode

/**
 * Commandes shell (uid shell, via ADB local) qui coupent toutes les données d’une appli.
 *
 * Vérifié dans AOSP (packages/modules/Connectivity, ConnectivityService.ShellCmd, Android 13 à 16) :
 * - `cmd connectivity set-chain3-enabled true` active la chaîne pare-feu FIREWALL_CHAIN_OEM_DENY_3.
 * - `cmd connectivity set-package-networking-enabled false <paquet>` met la règle DENY pour l’appli
 *   (tous les utilisateurs) dans cette chaîne : plus aucun réseau, quel que soit le support
 *   (données mobiles, Wi-Fi, itinérance, VPN, premier plan comme arrière-plan).
 * - `cmd connectivity get-chain3-enabled` et `get-package-networking-enabled <paquet>` relisent l’état.
 *   Ces appels exigent NETWORK_SETTINGS, que l’uid shell possède.
 * - `cmd netpolicy add restrict-background-blacklist <uid>` coupe en plus les données en arrière-plan
 *   (réglage système visible dans « Utilisation des données », conservé au redémarrage).
 *
 * Les règles de la chaîne vivent dans les maps BPF du noyau : elles disparaissent au redémarrage.
 * On ne désactive jamais la chaîne : sans règle DENY elle ne bloque rien, et un constructeur
 * pourrait s’en servir.
 */
object FirewallCommands {
    private const val CMD = "/system/bin/cmd"

    fun chainGet(): Array<String> = arrayOf(CMD, "connectivity", "get-chain3-enabled")

    fun chainEnable(): Array<String> = arrayOf(CMD, "connectivity", "set-chain3-enabled", "true")

    fun setPackageNetworking(packageName: String, enabled: Boolean): Array<String> =
        arrayOf(CMD, "connectivity", "set-package-networking-enabled", enabled.toString(), checkPackage(packageName))

    fun getPackageNetworking(packageName: String): Array<String> =
        arrayOf(CMD, "connectivity", "get-package-networking-enabled", checkPackage(packageName))

    fun addBackgroundDeny(uid: Int): Array<String> =
        arrayOf(CMD, "netpolicy", "add", "restrict-background-blacklist", checkUid(uid))

    fun removeBackgroundDeny(uid: Int): Array<String> =
        arrayOf(CMD, "netpolicy", "remove", "restrict-background-blacklist", checkUid(uid))

    fun listBackgroundDeny(): Array<String> =
        arrayOf(CMD, "netpolicy", "list", "restrict-background-blacklist")

    fun forceStop(packageName: String): Array<String> =
        arrayOf("/system/bin/am", "force-stop", checkPackage(packageName))

    /** « chain:enabled » / « chain:disabled », sinon null (commande absente ou refusée). */
    fun parseChain(output: String): Boolean? {
        val line = output.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("chain:") } ?: return null
        return when (line.removePrefix("chain:").trim()) {
            "enabled" -> true
            "disabled" -> false
            else -> null
        }
    }

    /** true = l’appli est bloquée (deny), false = autorisée, null = réponse inattendue. */
    fun parsePackageDenied(packageName: String, output: String): Boolean? {
        val line = output.lineSequence().map { it.trim() }
            .firstOrNull { it.startsWith("$packageName:") } ?: return null
        return when (line.removePrefix("$packageName:").trim()) {
            "deny" -> true
            "allow" -> false
            else -> null
        }
    }

    /** Liste « Restrict background blacklisted UIDs: 10123 10200 » ou « …: none ». */
    fun parseBackgroundDeny(output: String): Set<Int>? {
        val line = output.lineSequence().map { it.trim() }
            .firstOrNull { it.contains("UIDs:", ignoreCase = true) } ?: return null
        val rest = line.substringAfter(':').trim()
        if (rest.isEmpty() || rest.equals("none", ignoreCase = true)) return emptySet()
        return rest.split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }.toSet()
    }

    /** « Disabled networking for x, appId 10234 » ou « Enabled networking for … ». */
    fun setSucceeded(output: String): Boolean {
        val lower = output.lowercase()
        return lower.contains("networking for") && !failed(output)
    }

    /** Commande sans sortie attendue (set-chain3-enabled, netpolicy add/remove, am force-stop). */
    fun failed(output: String): Boolean {
        val lower = output.lowercase()
        return lower.contains("exception") ||
            lower.contains("error") ||
            lower.contains("unknown command") ||
            lower.contains("not supported") ||
            lower.contains("denied") ||
            lower.contains("usage:")
    }

    fun appIdOf(uid: Int): Int = uid % 100_000

    /** set-package-networking-enabled refuse les applis système (appId < 10000). */
    fun eligibleUid(uid: Int): Boolean = appIdOf(uid) >= 10_000

    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    private fun checkPackage(name: String): String {
        require(name.matches(PACKAGE)) { "nom de paquet refusé" }
        return name
    }

    private fun checkUid(uid: Int): String {
        require(uid >= 0) { "uid refusé" }
        return uid.toString()
    }
}

/** État réel d’une appli, relu sur le téléphone. */
data class AppNetState(
    val packageName: String,
    val firewallDenied: Boolean?,
    val backgroundRestricted: Boolean?,
) {
    enum class Kind {
        /** Pare-feu actif et règle DENY : plus aucune donnée. */
        CUT,

        /** Aucune restriction. */
        ACTIVE,

        /** Seulement une partie (arrière-plan coupé, ou règle présente mais chaîne arrêtée). */
        PARTIAL,

        /** Lecture impossible. */
        UNKNOWN,
    }

    fun kind(chainEnabled: Boolean?): Kind {
        val denied = firewallDenied
        return when {
            denied == null || chainEnabled == null -> if (backgroundRestricted == true) Kind.PARTIAL else Kind.UNKNOWN
            denied && chainEnabled -> Kind.CUT
            denied || backgroundRestricted == true -> Kind.PARTIAL
            else -> Kind.ACTIVE
        }
    }
}
