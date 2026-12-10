package fr.reseauredmi.mode

/**
 * Masques « network type bitmask » d'Android (1 << (type - 1)).
 * Ils correspondent à TelephonyManager.NETWORK_TYPE_BITMASK_* depuis Android 7
 * et à RadioAccessFamily.getRafFromNetworkType() depuis Android 11.
 *
 * 3G = WCDMA only (mode RIL 2) : UMTS, HSDPA, HSUPA, HSPA, HSPAP.
 * 4G = LTE/GSM/WCDMA (mode RIL 9) : LTE préféré, repli 3G/2G, sans 5G.
 */
object NetworkBits {
    fun typeBit(networkType: Int): Long = 1L shl (networkType - 1)

    val GPRS = typeBit(1)
    val EDGE = typeBit(2)
    val UMTS = typeBit(3)
    val HSDPA = typeBit(8)
    val HSUPA = typeBit(9)
    val HSPA = typeBit(10)
    val LTE = typeBit(13)
    val HSPAP = typeBit(15)
    val GSM = typeBit(16)
    val LTE_CA = typeBit(19)
    val NR = typeBit(20)

    val WCDMA_ONLY: Long = UMTS or HSDPA or HSUPA or HSPA or HSPAP

    val LTE_PREFERRED: Long = WCDMA_ONLY or GSM or GPRS or EDGE or LTE or LTE_CA

    /** 4G + 5G (mode RIL 33, NR/LTE/GSM/WCDMA) : le réglage d’usine d’un téléphone 5G comme le POCO F8 Pro. */
    val LTE_NR: Long = LTE_PREFERRED or NR

    /** Modes RIL qui contiennent le LTE (TelephonyManager / RILConstants). */
    val LTE_RIL_MODES: Set<Int> = setOf(8, 9, 10, 11, 12, 15, 17, 19, 20, 22, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33)
}

/** Ce qui est réellement envoyé au téléphone pour un bouton. */
data class ModeTarget(val ril: Int, val mask: Long)

enum class ForcedMode(val ril: Int, val mask: Long) {
    WCDMA(2, NetworkBits.WCDMA_ONLY),
    LTE(9, NetworkBits.LTE_PREFERRED),
    ;

    /**
     * Sur un téléphone 5G, le bouton 4G garde la 5G autorisée par défaut (sinon il la couperait).
     * Le modem ignore le bit NR s’il ne gère pas la 5G.
     */
    fun target(allow5g: Boolean): ModeTarget =
        if (this == LTE && allow5g) ModeTarget(33, NetworkBits.LTE_NR) else ModeTarget(ril, mask)

    companion object {
        fun known(ril: Int, mask: Long): Boolean =
            entries.any { mode -> listOf(true, false).any { mode.target(it) == ModeTarget(ril, mask) } }
    }
}
