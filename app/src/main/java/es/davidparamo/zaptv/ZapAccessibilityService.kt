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
 * pantalla, salvo en el arranque: ids splash_progress / parent_menu_layout / diálogos de Orange, B46) y escucha la tecla de activación. Hace:
 *  1) ZapTV como pantalla principal: al llegar a la home de Orange (NavigationActivity) tras arrancar o al
 *     volver de un directo / pulsar HOME, abre MainActivity de ZapTV (con antirrebote y sin bucles).
 *  2) Tecla amarilla (configurable): en directo abre la miniguía superpuesta; en otras pantallas de Orange abre ZapTV.
 */
class ZapAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var foregroundPackage: String = ""
        @Volatile var connected = false
        private const val DEBOUNCE_MS = 4_000L
        /** 0.9.3 (B46, opción a): tras arrancar el deco, esperar a que Orange termine de verdad sus validaciones. */
        const val BOOT_WINDOW_MS = 300_000L      // uptime en el que se considera «recién arrancado»
        const val BOOT_GATE_TIMEOUT_MS = 120_000L // pasado esto, si sigue el splash o hay error: no se abre
        const val BOOT_READY_STABLE_MS = 1_500L  // margen con el splash ya fuera y el menú (o el directo) cargado
        private const val ORANGE_ID = "com.orange.es.stb:id/"
        /** Directo de Orange: HerculesActivity (Infinity) o KaonActivity (KAON). */
        fun isOrangeLive(cls: String) = cls.contains("HerculesActivity") || cls.contains("KaonActivity")

        /** Más fiable que `connected` (que solo vale dentro del proceso del servicio). */
        fun enabledInSettings(c: android.content.Context): Boolean {
            val v = android.provider.Settings.Secure.getString(c.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return v.contains("${c.packageName}/${ZapAccessibilityService::class.java.name}")
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var prevKey = ""
    private var orangeCls = ""

    // ---- Puerta de arranque (B46) ----
    private enum class Gate { IDLE, WAITING, DONE }
    private var gate = Gate.IDLE
    private var gateStart = 0L
    private var readySince = 0L
    private var lastCheck = 0L
    private val gateTick = object : Runnable { override fun run() { checkBootGate(); if (gate == Gate.WAITING) handler.postDelayed(this, 1000) } }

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
            if (event.packageName?.toString() == Zapper.ORANGE_PKG) {
                if (ZapState.hideBannerUntil > 0) hideOrangeInfobar()
                if (gate == Gate.WAITING && ZapState.now() - lastCheck > 300) checkBootGate()
            }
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
        val isLive = isOrangeLive(cls)
        orangeCls = cls
        if (isLive) {
            ZapState.inLive = true
            ZapState.suppressUntil = 0 // ya está en directo: el cambio de canal terminó
        } else {
            ZapState.inLive = false; ZapState.liveId = null
        }
        Log.d("orange=$cls live=${ZapState.inLive} prev=$prevKey")
        if ((isNav || isLive) && startBootGate()) { prevKey = key; return }
        if (isNav && prevKey != key) maybeOpenZap(prevKey)
        prevKey = key
    }

    /** Pantalla principal: reproductor propio (TvView) o, si está desactivado, las tarjetas que delegan en Orange. */
    private fun home(): Class<*> = if (Prefs.ownPlayer(this)) PlayerActivity::class.java else MainActivity::class.java

    /**
     * B46: en el primer arranque (uptime < 5 min) no se abre OrangeZap a ciegas a los 2,5 s (el splash de Orange seguía
     * en pantalla y Orange no llegaba a startNormalApp()). Se espera a que desaparezca splash_progress y a que esté el menú
     * (parent_menu_layout con hijos) o el directo (KaonActivity / HerculesActivity), estable 1,5 s. En el KAON, además,
     * se espera a la cookie del deco (con timeout). Si Orange muestra un diálogo de error, o pasan 120 s, no se abre.
     * @return true si la puerta está activa (el llamador no debe usar el lanzamiento normal).
     */
    private fun startBootGate(): Boolean {
        if (gate == Gate.DONE) return false
        if (gate == Gate.WAITING) return true
        if (SystemClock.elapsedRealtime() >= BOOT_WINDOW_MS) { gate = Gate.DONE; return false }
        if (!Prefs.zapHome(this) || !Zapper.orangeInstalled(this)) { gate = Gate.DONE; return false }
        gate = Gate.WAITING; gateStart = ZapState.now(); readySince = 0L
        Log.d("arranque: esperando a que Orange termine sus validaciones (uptime=" + SystemClock.elapsedRealtime() / 1000 + " s)")
        handler.removeCallbacks(gateTick); handler.postDelayed(gateTick, 1000)
        return true
    }

    private fun finishGate(why: String) { gate = Gate.DONE; handler.removeCallbacks(gateTick); Log.d("arranque: $why") }

    private fun hasId(root: android.view.accessibility.AccessibilityNodeInfo, id: String): Boolean {
        val l = root.findAccessibilityNodeInfosByViewId(ORANGE_ID + id) ?: return false
        val any = l.any { it.isVisibleToUser }
        l.forEach { it.recycle() }
        return any
    }

    /** Raíces de las ventanas de Orange en pantalla (la activa y, si hay, diálogos). */
    private fun orangeRoots(): List<android.view.accessibility.AccessibilityNodeInfo> {
        val out = ArrayList<android.view.accessibility.AccessibilityNodeInfo>()
        try { windows?.forEach { w -> w.root?.let { r -> if (r.packageName?.toString() == Zapper.ORANGE_PKG) out.add(r) else r.recycle() } } } catch (_: Exception) {}
        if (out.isEmpty()) rootInActiveWindow?.let { r -> if (r.packageName?.toString() == Zapper.ORANGE_PKG) out.add(r) else r.recycle() }
        return out
    }

    private fun checkBootGate() {
        if (gate != Gate.WAITING) return
        val now = ZapState.now(); lastCheck = now
        if (now - gateStart > BOOT_GATE_TIMEOUT_MS) { finishGate("120 s sin terminar (splash o error): no se abre OrangeZap"); return }
        if (foregroundPackage != Zapper.ORANGE_PKG || ZapState.zapFront) { readySince = 0L; return }
        val roots = orangeRoots()
        if (roots.isEmpty()) { readySince = 0L; return }
        var splash = false; var menu = false; var error = false
        try {
            for (r in roots) {
                if (hasId(r, "splash_progress")) splash = true
                if (hasId(r, "dialog_error_code") || hasId(r, "dialog_message") || hasId(r, "dialog_title")) error = true
                r.findAccessibilityNodeInfosByViewId(ORANGE_ID + "parent_menu_layout")?.let { l -> if (l.any { it.childCount > 0 }) menu = true; l.forEach { it.recycle() } }
            }
        } finally { roots.forEach { it.recycle() } }
        if (error) { finishGate("Orange muestra un error/diálogo: no se abre OrangeZap"); return }
        val ready = !splash && (menu || isOrangeLive(orangeCls))
        if (!ready) { readySince = 0L; return }
        if (readySince == 0L) { readySince = now; return }
        if (now - readySince < BOOT_READY_STABLE_MS) return
        finishGate("Orange listo en " + (now - gateStart) / 1000 + " s (" + (if (menu) "menú" else "directo") + ")")
        if (Deco.isKaon) {
            // KAON: además, esperar a la cookie del deco (getCurrentCookie bloquea hasta el login; timeout propio de 60 s).
            Thread({
                val ok = try { KaonOrangeCheck.cachedSession(applicationContext); true } catch (e: Exception) { Log.d("arranque: cookie KAON: " + e.message); false }
                handler.post { Log.d("arranque: cookie del deco " + (if (ok) "lista" else "no disponible (se abre igualmente)")); openZapAfterBoot() }
            }, "zaptv-boot-cookie").start()
        } else openZapAfterBoot()
    }

    private fun openZapAfterBoot() {
        if (ZapState.zapFront || foregroundPackage != Zapper.ORANGE_PKG) return
        ZapState.lastLaunch = ZapState.now()
        Log.d("abrir OrangeZap tras el arranque de Orange")
        startActivity(Intent(this, home()).putExtra("home", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun maybeOpenZap(from: String) {
        if (!Prefs.zapHome(this)) return
        if (!Zapper.orangeInstalled(this)) return
        val now = ZapState.now()
        if (now < ZapState.suppressUntil) { Log.d("zapHome suprimido"); return }
        if (now - ZapState.lastLaunch < DEBOUNCE_MS) { Log.d("zapHome antirrebote"); return }
        ZapState.lastLaunch = now
        // El primer arranque lo gobierna la puerta de arranque (B46); aquí solo los regresos a la home de Orange.
        val delay = 500L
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
