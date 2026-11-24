package es.davidparamo.zaptv

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Opcional. Solo lee el nombre de paquete/actividad de la ventana en primer plano (no el contenido de
 * pantalla) y escucha la tecla de activación. Hace:
 *  1) ZapTV como pantalla principal: al llegar a la home de Orange (NavigationActivity) tras arrancar o al
 *     volver de un directo / pulsar HOME, abre MainActivity de ZapTV (con antirrebote y sin bucles).
 *  2) Tecla amarilla (configurable): en directo abre la miniguía superpuesta; en otras pantallas de Orange abre ZapTV.
 */
class ZapAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var foregroundPackage: String = ""
        @Volatile var connected = false
        private const val DEBOUNCE_MS = 4_000L

        /** Más fiable que `connected` (que solo vale dentro del proceso del servicio). */
        fun enabledInSettings(c: android.content.Context): Boolean {
            val v = android.provider.Settings.Secure.getString(c.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return v.contains("${c.packageName}/${ZapAccessibilityService::class.java.name}")
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var prevKey = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        connected = false
        return super.onUnbind(intent)
    }

    /**
     * Tras delegar un canal en Orange, su infobar se cierra con BACK (sin salir del directo). Solo se actúa si la vista
     * del infobar (player_controller_container) está presente, dentro de una ventana de 12 s y como mucho 2 veces.
     */
    private fun hideOrangeInfobar() {
        if (ZapState.now() > ZapState.hideBannerUntil || ZapState.bannerBacks >= 2 || !ZapState.inLive) return
        val root = rootInActiveWindow ?: return
        try {
            if (root.packageName?.toString() != Zapper.ORANGE_PKG) return
            if (root.findAccessibilityNodeInfosByViewId("${Zapper.ORANGE_PKG}:id/player_controller_container").isNullOrEmpty()) return
            ZapState.bannerBacks++
            Log.d("cerrando infobar de Orange (#${ZapState.bannerBacks})")
            performGlobalAction(GLOBAL_ACTION_BACK)
        } finally { root.recycle() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (event.packageName?.toString() == Zapper.ORANGE_PKG && ZapState.hideBannerUntil > 0) hideOrangeInfobar()
            return
        }
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: ""
        if (pkg == "android" || pkg == "com.android.systemui") return
        if (pkg == packageName) {
            // ventanas propias (MainActivity/Ajustes/miniguía): no cambian la app "real" en primer plano
            if (cls.endsWith(".MainActivity") || cls.endsWith(".PlayerActivity")) prevKey = "zaptv"
            return
        }
        foregroundPackage = pkg
        if (pkg != Zapper.ORANGE_PKG) {
            ZapState.inLive = false; ZapState.liveId = null
            prevKey = "$pkg/$cls"
            Log.d("foreground=$pkg")
            return
        }
        // Solo cuentan las actividades de Orange (los diálogos/popups no deben alterar el estado).
        if (!cls.startsWith("com.orange.es")) return
        val key = "$pkg/$cls"
        val isNav = cls.endsWith(".NavigationActivity")
        val isLive = cls.contains("HerculesActivity")
        if (isLive) {
            ZapState.inLive = true
            ZapState.suppressUntil = 0 // ya está en directo: el cambio de canal terminó
        } else {
            ZapState.inLive = false; ZapState.liveId = null
        }
        Log.d("orange=$cls live=${ZapState.inLive} prev=$prevKey")
        if (isNav && prevKey != key) maybeOpenZap(prevKey)
        prevKey = key
    }

    /** Pantalla principal: reproductor propio (TvView) o, si está desactivado, las tarjetas que delegan en Orange. */
    private fun home(): Class<*> = if (Prefs.ownPlayer(this)) PlayerActivity::class.java else MainActivity::class.java

    private fun maybeOpenZap(from: String) {
        if (!Prefs.zapHome(this)) return
        if (!Zapper.orangeInstalled(this)) return
        val now = ZapState.now()
        if (now < ZapState.suppressUntil) { Log.d("zapHome suprimido"); return }
        if (now - ZapState.lastLaunch < DEBOUNCE_MS) { Log.d("zapHome antirrebote"); return }
        ZapState.lastLaunch = now
        // Justo tras arrancar el sistema damos más margen a Orange para que levante servicios/IPTV.
        val delay = if (SystemClock.elapsedRealtime() < 180_000) 2500L else 500L
        handler.postDelayed({
            if (ZapState.inLive || ZapState.zapFront) return@postDelayed
            if (foregroundPackage != Zapper.ORANGE_PKG) return@postDelayed
            Log.d("abrir ZapTV (desde $from)")
            startActivity(Intent(this, home()).putExtra("home", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, delay)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val trigger = Prefs.triggerKey(this)
        val extra = Prefs.extraKey(this)
        Log.d("key ${event.keyCode} act=${event.action} fg=$foregroundPackage live=${ZapState.inLive}")
        if (ottViewerKey(event)) return true
        // tecla configurada o la amarilla; las multimedia nunca: son solo timeshift
        if (Prefs.isMediaKey(event.keyCode)) return false
        val isTrigger = event.keyCode == trigger || event.keyCode == Prefs.LEGACY_TRIGGER_KEY
        // La tecla extra (p. ej. OK/Arriba) solo se capta en directo y con la guía cerrada, para no romper la navegación.
        val isExtra = extra != 0 && event.keyCode == extra && ZapState.inLive && foregroundPackage == Zapper.ORANGE_PKG && !OverlayController.isShowing
        if (!isTrigger && !isExtra) return false
        if (OverlayController.isShowing && !isTrigger) return false
        if (Prefs.onlyInOrange(this) && foregroundPackage != Zapper.ORANGE_PKG && !OverlayController.isShowing && !ZapState.zapFront) return false
        if (ZapState.zapFront) return false // dentro de ZapTV la tecla no hace nada especial
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when {
                OverlayController.isShowing -> OverlayController.hide()
                ZapState.inLive && Prefs.overlayEnabled(this) -> OverlayController.show(this)
                else -> {
                    ZapState.lastLaunch = ZapState.now()
                    startActivity(Intent(this, home()).putExtra("home", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
        return true
    }

    /**
     * Modo visor: ZapTV delegó un canal en Orange (p. ej. OTT) y Orange lo está reproduciendo. Las teclas de navegación
     * las gobierna ZapTV; pausa/retroceso/avance y izquierda/derecha se dejan pasar a Orange (no se consumen).
     */
    private fun ottViewerKey(event: KeyEvent): Boolean {
        val id = ZapState.liveId ?: return false
        if (!ZapState.inLive || foregroundPackage != Zapper.ORANGE_PKG || ZapState.zapFront || OverlayController.isShowing) return false
        val k = event.keyCode
        val mine = k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_CHANNEL_DOWN || k == KeyEvent.KEYCODE_DPAD_UP ||
            k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER ||
            k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_INFO || k == KeyEvent.KEYCODE_PROG_YELLOW
        if (!mine) return false
        if (event.action != KeyEvent.ACTION_DOWN) return true
        if (event.repeatCount > 0 && k != KeyEvent.KEYCODE_CHANNEL_UP && k != KeyEvent.KEYCODE_CHANNEL_DOWN) return true
        val cur = ChannelStore.load(this).firstOrNull { it.id == id }
        when (k) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> Zapper.neighbour(this, id, +1)?.let { Zapper.play(this, it) }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> Zapper.neighbour(this, id, -1)?.let { Zapper.play(this, it) }
            KeyEvent.KEYCODE_INFO -> cur?.let { OverlayController.showBanner(this, it, 6000) }
            KeyEvent.KEYCODE_BACK -> { ZapState.liveId = null; ZapState.lastLaunch = ZapState.now(); startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            else -> if (!OverlayController.show(this, force = true)) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return true
    }

    private object Log { fun d(m: String) { android.util.Log.d("ZapTV", m) } }

    override fun onInterrupt() {}
}
