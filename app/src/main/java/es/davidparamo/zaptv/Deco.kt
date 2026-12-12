package es.davidparamo.zaptv

import android.os.Build

/**
 * Detección del deco en tiempo de ejecución (un solo APK).
 * KAON: camino OrangeCheckService (§8 del análisis).
 * Infinity / resto: comportamiento previo (cuenta ZapTV / plugin path).
 */
object Deco {
    /** KaonMedia KSTB6130 (Android 11), flavor Suricata. */
    val isKaon: Boolean
        get() = Build.MANUFACTURER.equals("KaonMedia", ignoreCase = true) &&
            Build.MODEL.equals("KSTB6130", ignoreCase = true)

    /** Sagemcom Infinity Homebox (Orange ES VSB3918). */
    val isInfinity: Boolean
        get() {
            val m = Build.MODEL.orEmpty()
            return Build.MANUFACTURER.equals("Sagemcom", ignoreCase = true) ||
                m.contains("VSB3918", ignoreCase = true) ||
                m.contains("Orange ES", ignoreCase = true)
        }

    /** Etiqueta corta para logs (sin seriales ni datos sensibles del aparato). */
    fun label(): String = when {
        isKaon -> "KAON"
        isInfinity -> "Infinity"
        else -> "other(" + Build.MANUFACTURER + "/" + Build.MODEL + ")"
    }
}
