package fr.reseauredmi.mode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirewallCommandsTest {
    private fun line(args: Array<String>) = PhoneCommands.shell(args)

    @Test
    fun commandsMatchAospShellSyntax() {
        assertEquals("/system/bin/cmd connectivity set-chain3-enabled true", line(FirewallCommands.chainEnable()))
        assertEquals("/system/bin/cmd connectivity get-chain3-enabled", line(FirewallCommands.chainGet()))
        assertEquals(
            "/system/bin/cmd connectivity set-package-networking-enabled false deezer.android.app",
            line(FirewallCommands.setPackageNetworking("deezer.android.app", false)),
        )
        assertEquals(
            "/system/bin/cmd connectivity set-package-networking-enabled true deezer.android.app",
            line(FirewallCommands.setPackageNetworking("deezer.android.app", true)),
        )
        assertEquals(
            "/system/bin/cmd connectivity get-package-networking-enabled deezer.android.app",
            line(FirewallCommands.getPackageNetworking("deezer.android.app")),
        )
        assertEquals(
            "/system/bin/cmd netpolicy add restrict-background-blacklist 10234",
            line(FirewallCommands.addBackgroundDeny(10234)),
        )
        assertEquals(
            "/system/bin/cmd netpolicy remove restrict-background-blacklist 10234",
            line(FirewallCommands.removeBackgroundDeny(10234)),
        )
        assertEquals("/system/bin/cmd netpolicy list restrict-background-blacklist", line(FirewallCommands.listBackgroundDeny()))
        assertEquals("/system/bin/am force-stop deezer.android.app", line(FirewallCommands.forceStop("deezer.android.app")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInjectedPackage() {
        FirewallCommands.setPackageNetworking("a.b;reboot", false)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPackageWithoutDot() {
        FirewallCommands.forceStop("deezer")
    }

    @Test
    fun parsesChain() {
        assertEquals(true, FirewallCommands.parseChain("chain:enabled\n"))
        assertEquals(false, FirewallCommands.parseChain("chain:disabled"))
        assertNull(FirewallCommands.parseChain("java.lang.SecurityException: nope"))
        assertNull(FirewallCommands.parseChain("Unknown command: get-chain3-enabled"))
    }

    @Test
    fun parsesPackageRule() {
        assertEquals(true, FirewallCommands.parsePackageDenied("deezer.android.app", "deezer.android.app:deny\n"))
        assertEquals(false, FirewallCommands.parsePackageDenied("deezer.android.app", "deezer.android.app:allow"))
        assertNull(FirewallCommands.parsePackageDenied("deezer.android.app", "android.content.pm.PackageManager\$NameNotFoundException"))
    }

    @Test
    fun parsesBackgroundList() {
        assertEquals(setOf(10123, 10200), FirewallCommands.parseBackgroundDeny("Restrict background blacklisted UIDs: 10123 10200 \n"))
        assertEquals(emptySet<Int>(), FirewallCommands.parseBackgroundDeny("Restrict background blacklisted UIDs: none\n"))
        assertNull(FirewallCommands.parseBackgroundDeny("Error: unknown"))
    }

    @Test
    fun setOutputs() {
        assertTrue(FirewallCommands.setSucceeded("Disabled networking for deezer.android.app, appId 10234\n"))
        assertTrue(FirewallCommands.setSucceeded("Enabled networking for deezer.android.app, appId 10234"))
        assertFalse(FirewallCommands.setSucceeded("java.lang.RuntimeException: Can't set package firewall rule for system app x"))
        assertFalse(FirewallCommands.setSucceeded(""))
        assertFalse(FirewallCommands.failed(""))
        assertTrue(FirewallCommands.failed("java.lang.SecurityException: NETWORK_SETTINGS"))
    }

    @Test
    fun eligibility() {
        assertTrue(FirewallCommands.eligibleUid(10234))
        assertTrue(FirewallCommands.eligibleUid(1010234))
        assertFalse(FirewallCommands.eligibleUid(1000))
        assertFalse(FirewallCommands.eligibleUid(1001000))
    }

    @Test
    fun stateKinds() {
        fun s(d: Boolean?, b: Boolean?) = AppNetState("x.y", d, b)
        assertEquals(AppNetState.Kind.CUT, s(true, true).kind(true))
        assertEquals(AppNetState.Kind.CUT, s(true, false).kind(true))
        assertEquals(AppNetState.Kind.ACTIVE, s(false, false).kind(true))
        assertEquals(AppNetState.Kind.ACTIVE, s(false, false).kind(false))
        // Après un redémarrage : la chaîne est arrêtée, il ne reste que la règle netpolicy.
        assertEquals(AppNetState.Kind.PARTIAL, s(false, true).kind(false))
        assertEquals(AppNetState.Kind.PARTIAL, s(true, false).kind(false))
        assertEquals(AppNetState.Kind.UNKNOWN, s(null, null).kind(true))
        assertEquals(AppNetState.Kind.UNKNOWN, s(true, false).kind(null))
    }

    @Test
    fun viewForLostCut() {
        assertEquals(R.string.offline_state_lost, OfflineView.of(AppNetState.Kind.PARTIAL, wanted = true, busy = false).text)
        assertEquals(R.string.offline_state_lost, OfflineView.of(AppNetState.Kind.ACTIVE, wanted = true, busy = false).text)
        assertEquals(R.string.offline_state_cut, OfflineView.of(AppNetState.Kind.CUT, wanted = false, busy = false).text)
        assertEquals(R.string.offline_state_active, OfflineView.of(AppNetState.Kind.ACTIVE, wanted = false, busy = false).text)
        assertEquals(R.string.offline_state_unknown, OfflineView.of(AppNetState.Kind.UNKNOWN, wanted = true, busy = false).text)
    }

    @Test
    fun searchIgnoresCaseAndAccents() {
        val apps = listOf("Deezer deezer.android.app", "Météo com.meteo", "Spotify com.spotify.music")
        assertEquals(listOf(apps[0]), AppSearch.filter(apps, "DEEZ") { AppSearch.key(it) })
        assertEquals(listOf(apps[1]), AppSearch.filter(apps, "meteo") { AppSearch.key(it) })
        assertEquals(apps, AppSearch.filter(apps, "  ") { AppSearch.key(it) })
    }
}

class FiveGTest {
    @Test
    fun lteButtonKeeps5gWhenAllowed() {
        assertEquals(ModeTarget(33, NetworkBits.LTE_NR), ForcedMode.LTE.target(true))
        assertEquals(ModeTarget(9, NetworkBits.LTE_PREFERRED), ForcedMode.LTE.target(false))
        assertEquals(ModeTarget(2, NetworkBits.WCDMA_ONLY), ForcedMode.WCDMA.target(true))
        assertTrue(NetworkBits.LTE_NR and NetworkBits.NR != 0L)
        assertEquals("11001101001110000111", NetworkBits.LTE_NR.toString(2))
    }

    @Test
    fun knownTargetsOnly() {
        assertTrue(ForcedMode.known(33, NetworkBits.LTE_NR))
        assertTrue(ForcedMode.known(9, NetworkBits.LTE_PREFERRED))
        assertTrue(ForcedMode.known(2, NetworkBits.WCDMA_ONLY))
        assertFalse(ForcedMode.known(33, NetworkBits.WCDMA_ONLY))
    }

    @Test
    fun reportAccepts5gModes() {
        assertTrue(ModeReport.rilMatches(33, ForcedMode.LTE))
        assertTrue(ModeReport.rilMatches(9, ForcedMode.LTE))
        assertFalse(ModeReport.rilMatches(2, ForcedMode.LTE))
        assertFalse(ModeReport.rilMatches(33, ForcedMode.WCDMA))
        val report = ModeReport.parse("shell_get=LTE|NR|UMTS|GSM\n---\n")
        assertEquals(ModeReport.Level.CONFIRMED, ModeReport.level(report, ForcedMode.LTE))
        assertEquals(ForcedMode.LTE, ModeReport.inferred(ModeReport.parse("preferred=33")))
    }
}
