package es.davidparamo.zaptv

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 0.8.18: reproductor de contenidos bajo demanda (GetVideoPlayingInfo + Widevine con el dispositivo propio de OrangeZap).
 * OK / Play-Pausa: pausa; Izq./Der. o RW/FF: -10 s / +30 s; Atrás: vuelve a la ficha. Los decodificadores se liberan en onStop.
 * 0.8.22 (Figma 54-1019 / 54-1021, como el U7D):
 *  - Carga: fondo negro, barra indeterminada + "Cargando…" (LoadingBar, la misma de la cortina del directo), título de la
 *    serie o película (16 sp Bold) y, en series, "T1 E1 · Episodio" (13 sp Bold) debajo.
 *  - Controles: el marco del directo en pausa (LiveShiftView en modo VOD): título, "00:00 [barra] duración" y la posición
 *    bajo el tirador; nada encima del título. Pastilla de pausa/reproducción (SeekOsd compacta) en la posición fija del
 *    directo (x=874, y=800 px). Se ocultan juntos a los 4 s salvo en pausa.
 */
class VodPlayerActivity : Activity(), OttPlayer.Listener {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var root: FullRedrawFrame
    private lateinit var surface: SurfaceView
    private var player: OttPlayer? = null
    private lateinit var shift: LiveShiftView
    private lateinit var loading: VodLoadingView
    private lateinit var center: TextView
    /** 0.8.26 (B22): velo negro opaco sobre el SurfaceView hasta el primer fotograma real. */
    private lateinit var veil: View
    private var videoId = ""
    private var fullTitle = ""
    private var paused = false
    private var ready = false
    /** 0.8.25: el estado manda. El bloque de carga solo existe en LOADING; en PLAYING se quita del árbol. */
    private enum class Phase { LOADING, PLAYING, ERROR }
    private var phase = Phase.LOADING
    private var resumeAt = 0L
    private var everPlayed = false
    private var lastPos = -1L
    private var lastDur = 0L
    /**
     * 0.8.21: VOD empieza SIN túnel (c2.bcm.decoder.avc.secure): con túnel, al venir del directo, el decodificador
     * en túnel falló con BERR_OUT_OF_DEVICE_MEMORY (memoria de nexus). Si falla, un reintento con túnel.
     */
    private var tunnel = false
    private var retried = false
    private var gone = false // el título ya no existe en el catálogo: no volver a guardarlo en «En curso»

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        videoId = intent.getStringExtra("id") ?: ""
        // 0.8.22: reanuda donde se dejó (fila «En curso»)
        // 0.9.3 (Figma 4.5): «Desde el principio» empieza en 0 aunque haya progreso
        resumeAt = if (intent.getBooleanExtra("fromStart", false)) 0L else VodResume.positionOf(this, videoId)
        val series = clean(intent.getStringExtra("series") ?: intent.getStringExtra("title") ?: "")
        val episode = clean(intent.getStringExtra("episode") ?: "")
        fullTitle = clean(intent.getStringExtra("title") ?: "").ifBlank { listOf(series, episode).filter { it.isNotBlank() }.joinToString(" · ") }
        val c = this
        // 0.8.25 (B13/B18, fotos de David: «Cargando…» y franja del cartel con el vídeo ya en marcha, en todos
        // los títulos). 0.8.23 hizo la ventana TRANSLÚCIDA como el directo. En el directo no hay nada detrás; aquí
        // debajo sigue VodActivity con la ficha y el cartel. En HDMI esa capa se veía (franja del póster) y el bloque
        // de carga, aunque en el árbol estaba GONE, dejaba píxeles en el búfer translúcido (la captura por GPU sí
        // salía bien). Ventana OPACA negra: el SurfaceView abre un hueco al plano de vídeo; nada de la ficha se ve.
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        window.setFormat(android.graphics.PixelFormat.OPAQUE)
        root = FullRedrawFrame(c).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        surface = SurfaceView(c)
        surface.setZOrderOnTop(false)
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        // 0.8.26 (B22): cubre el hueco del SurfaceView hasta el primer fotograma; si se quitaba
        // el bloque de carga al avanzar solo el audio, quedaban ~2 s de negro arriba y una franja de vídeo abajo.
        veil = View(c).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        root.addView(veil, FrameLayout.LayoutParams(-1, -1))
        // 0.9.3 (Figma 5.1 296-1989): negro, indicador naranja 40 px, título Bold 44 y episodio Bold 28 (bloque en y 420)
        loading = VodLoadingView(c, series, episode)
        root.addView(loading, FrameLayout.LayoutParams(-1, -1))
        // error: texto central (16 sp Bold), como hasta ahora
        center = Ui.text(c, "", 16f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; setPadding(c.dp(40), 0, c.dp(40), 0); visibility = View.GONE }
        root.addView(center, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        // controles (Figma 54-1021): marco de 162 dp anclado abajo que sobresale 9 dp
        // 0.9.3 (Figma 5.2 296-2010): el OSD es la barra de pausa en x 96 / y 718 (zona segura 96/54), con «En pausa»,
        // «Siguiente episodio» (series, principal) y «Desde el principio»
        shift = LiveShiftView(c, vod = true)
        root.addView(shift, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        shift.bindVod(fullTitle, 0, 0)
        shift.setVodNext(queueIds.isNotEmpty())
        setContentView(root)
    }

    /** Quita espacios sobrantes y restos de comillas o puntos suspensivos ("Equipo Danger ", "…despierta»…"). */
    private fun clean(s: String) = s.trim().trim('«', '»', '…', ' ').replace(Regex("\\s+"), " ")

    override fun onStart() {
        super.onStart()
        ZapState.frontStart()
        val p = OttPlayer(this, surface, this, tunneling = tunnel)
        player = p
        Log.i(VodActivity.TAG, "reproducir VOD $videoId «$fullTitle»")
        // 0.8.23: arranca ya en la posición guardada (antes: primer fotograma en 00:00 y luego salto = parpadeo)
        if (resumeAt > 0) Log.i(VodActivity.TAG, "VOD $videoId: reanudar en ${Ui.clock(resumeAt)}")
        p.playVod(videoId, intent.getStringArrayListExtra("svc") ?: emptyList(), resumeAt)
        ready = false; lastPos = -1L; showLoading()
        ui.removeCallbacks(readyWatch); ui.postDelayed(readyWatch, 8_000)
        ui.post(tick)
    }

    /**
     * 0.8.23: el progreso se guarda ya en onPause. Al volver con Atrás, la pantalla de Cine/Series se reanuda (y rehace
     * «En curso») ANTES del onStop de este reproductor; guardando solo en onStop, la fila no salía hasta reentrar.
     */
    override fun onPause() {
        if (ready) player?.positionMs()?.let { resumeAt = it }
        player?.durationMs()?.takeIf { it > 0 }?.let { lastDur = it }
        saveProgress(resumeAt, lastDur)
        super.onPause()
    }

    override fun onStop() {
        resumeAt = player?.positionMs()?.takeIf { ready } ?: resumeAt
        player?.durationMs()?.takeIf { it > 0 }?.let { lastDur = it }
        saveProgress(resumeAt, lastDur)
        ui.removeCallbacksAndMessages(null)
        player?.dispose(); player = null
        Log.i(VodActivity.TAG, "VOD $videoId: onStop, decodificadores liberados")
        ZapState.frontStop()
        super.onStop()
    }

    private val tick = object : Runnable {
        override fun run() {
            val p = player ?: return
            val d = p.durationMs(); val pos = p.positionMs()
            if (d > 0) lastDur = d
            // 0.8.26 (B22): la posición (audio) puede avanzar antes de que el SurfaceView abra el hueco.
            // No se marca listo al instante: se espera el aviso de fotograma, o 600 ms tras el primer avance.
            if (phase == Phase.LOADING && pos > 0 && lastPos >= 0 && pos > lastPos) {
                ui.removeCallbacks(posReady)
                ui.postDelayed(posReady, 600)
            }
            lastPos = pos
            val dur = if (d > 0) d else lastDur
            if (dur > 0 && ready && shift.showing) shift.bindVod(fullTitle, pos, dur)
            ui.postDelayed(this, 500)
        }
    }

    /** 0.8.22: fila «En curso» (VodResume): película a medias o último episodio de la serie. */
    private fun saveProgress(pos: Long, dur: Long) {
        if (gone || !everPlayed || dur <= 0) return
        val i = intent
        val key = i.getStringExtra("key") ?: "M:$videoId"
        VodResume.update(this, VodResume.Entry(key, i.getStringExtra("sec")?.firstOrNull() ?: 'C', videoId, fullTitle,
            clean(i.getStringExtra("series") ?: ""), clean(i.getStringExtra("episode") ?: ""), i.getStringExtra("img"),
            i.getStringArrayListExtra("svc") ?: emptyList(), pos, dur, System.currentTimeMillis()))
        Log.i(VodActivity.TAG, "VOD $videoId: progreso ${Ui.clock(pos)} / ${Ui.clock(dur)} ($key)")
    }

    override fun onOttEnded() {
        Log.i(VodActivity.TAG, "VOD $videoId: fin del contenido")
        val d = player?.durationMs() ?: lastDur
        saveProgress(d, d) // visto entero: fuera de «En curso»
        everPlayed = false
        finish()
    }

    /** Primer fotograma (o, si el aviso no llega, la posición avanza): fuera la carga y se muestran los controles. */
    private fun markReady(why: String) {
        if (phase == Phase.PLAYING) return
        phase = Phase.PLAYING
        ready = true; everPlayed = true
        center.visibility = View.GONE
        hideLoading()
        ui.removeCallbacks(readyWatch)
        ui.removeCallbacks(posReady)
        Log.i(VodActivity.TAG, "VOD $videoId: listo ($why)")
        // Un fotograma después de quitar el bloque de carga: el SurfaceView abre el hueco y se retira el velo.
        // Mostrar el OSD entonces, y ocultarlo a los 4 s (antes el tiempo se congelaba y el OSD no se iba).
        surface.post {
            if (isFinishing) return@post
            veil.visibility = View.GONE
            showOsd()
        }
    }

    private val posReady = Runnable { if (phase == Phase.LOADING) markReady("posición avanza (espera al fotograma)") }

    /** Si a los 8 s no ha llegado el aviso, se entra igual cuando ya hay posición o duración. */
    private val readyWatch = object : Runnable {
        override fun run() {
            if (phase != Phase.LOADING) return
            val pl = player; val pos = pl?.positionMs() ?: 0L; val dur = pl?.durationMs() ?: 0L
            if (pos > 0 || dur > 0) markReady("espera de 8 s (pos=${Ui.clock(pos)} dur=${Ui.clock(dur)})")
            else { Log.w(VodActivity.TAG, "VOD $videoId: a los 8 s sigue sin imagen"); ui.postDelayed(this, 4_000) }
        }
    }

    private fun showLoading() {
        phase = Phase.LOADING
        loading.animate().cancel(); loading.alpha = 1f; loading.visibility = View.VISIBLE; loading.start()
        if (loading.parent == null) root.addView(loading, FrameLayout.LayoutParams(-1, -1))
        center.visibility = View.GONE
        veil.visibility = View.VISIBLE
        shift.hideNow()
    }

    private fun hideLoading() {
        // 0.8.25: se quita del árbol (GONE dejaba el último fotograma en el compositor HDMI)
        loading.stop()
        loading.animate().cancel()
        (loading.parent as? android.view.ViewGroup)?.removeView(loading)
        loading.visibility = View.GONE
        loading.alpha = 0f
        root.invalidate()
    }

    /** 0.9.3 (Figma 5.2): OSD = barra de pausa con su pastilla de estado; se oculta 4,5 s después de reanudar (M10). */
    private val hideOsd = Runnable { if (!paused) shift.hideAfter(0) }
    private fun showOsd(icon: Int = 0, label: String = "") {
        if (!ready) return
        player?.let { p -> val d = p.durationMs(); if (d > 0) shift.bindVod(fullTitle, p.positionMs(), d) }
        if (icon != 0) shift.setState(label, icon)
        else if (paused) shift.setState("En pausa", R.drawable.ic_pause) else shift.setState("Reproduciendo", R.drawable.ic_play)
        shift.showNow()
        ui.removeCallbacks(hideOsd)
        if (!paused) ui.postDelayed(hideOsd, 4500)
    }

    // 0.9.3: cola de episodios siguientes de la temporada (la pasa la ficha de serie)
    private val queueIds by lazy { intent.getStringArrayExtra("queueIds")?.toList() ?: emptyList() }
    private fun playNext() {
        val ids = queueIds; if (ids.isEmpty()) return
        val eps = intent.getStringArrayExtra("queueEps")?.toList() ?: emptyList()
        val imgs = intent.getStringArrayExtra("queueImgs")?.toList() ?: emptyList()
        val svcs = intent.getStringArrayExtra("queueSvc")?.toList() ?: emptyList()
        val series = clean(intent.getStringExtra("series") ?: "")
        val ep = eps.getOrElse(0) { "" }
        Log.i(VodActivity.TAG, "VOD siguiente episodio: " + ids[0] + " " + ep)
        val next = android.content.Intent(this, VodPlayerActivity::class.java).putExtra("id", ids[0]).putExtra("title", series + " · " + ep)
            .putExtra("series", series).putExtra("episode", ep).putExtra("img", imgs.getOrNull(0)?.ifBlank { null })
            .putExtra("sec", intent.getStringExtra("sec")).putExtra("key", intent.getStringExtra("key"))
            .putStringArrayListExtra("svc", ArrayList(svcs.getOrElse(0) { "" }.split(',').filter { it.isNotBlank() }))
            .putExtra("queueIds", ids.drop(1).toTypedArray()).putExtra("queueEps", eps.drop(1).toTypedArray())
            .putExtra("queueImgs", imgs.drop(1).toTypedArray()).putExtra("queueSvc", svcs.drop(1).toTypedArray())
        startActivity(next); finish(); overridePendingTransition(0, 0)
    }
    private fun restart() { player?.seekTo(0); if (paused) { paused = false; player?.setPaused(false) }; showOsd() }

    override fun onOttReady() {
        markReady("primer fotograma")
        Log.i(VodActivity.TAG, "VOD $videoId: primer fotograma, duración ${Ui.clock(player?.durationMs() ?: 0)}")
    }
    override fun onOttPlaying() { markReady("reproduciendo") }
    override fun onOttBuffering() {}
    override fun onOttError(msg: String) {
        val m = OrangeApi(this).clean(msg.removePrefix(OttPlayer.SOURCE_PREFIX))
        Log.w(VodActivity.TAG, "VOD $videoId: error de reproducción: $m")
        if (m.contains("not available", true) || m.contains("no disponible", true)) { gone = true; VodResume.remove(this, videoId) }
        if (m.contains("DECODER", true) && !retried) {
            retried = true; tunnel = !tunnel
            Log.i(VodActivity.TAG, "VOD $videoId: reintento ${if (tunnel) "con" else "sin"} túnel")
            ready = false; lastPos = -1L; phase = Phase.LOADING; showLoading()
            ui.removeCallbacks(readyWatch); ui.postDelayed(readyWatch, 8_000)
            player?.dispose(); player = null
            ui.postDelayed({ if (player == null && !isFinishing) { val p = OttPlayer(this, surface, this, tunneling = tunnel); player = p; p.playVod(videoId, intent.getStringArrayListExtra("svc") ?: emptyList(), resumeAt); ui.post(tick) } }, 1500)
            return
        }
        val why = when {
            m.contains("ticket", true) -> "Orange no ha concedido el visionado de este título (sin ticket de reproducción)."
            else -> m
        }
        hideLoading(); phase = Phase.ERROR
        ready = false; ui.removeCallbacks(hideOsd); ui.removeCallbacks(readyWatch); shift.hideNow()
        // 0.9.2.1: Figma 5.3 «VOD no se puede reproducir: error con salida» (Reintentar · Volver a la ficha; OK largo = detalles)
        Log.w("ZapTV", "VOD error: $why")
        val err = ErrorPanel(this, "No se puede reproducir «$fullTitle»",
            "El vídeo no ha arrancado. Puede ser la conexión o que Orange no lo tenga disponible ahora mismo.",
            "Detalles técnicos: OK largo", onBack = { finish() }, solidBlack = true)
        err.action("Reintentar", R.drawable.ic_restart) { recreate() }
        err.action("Volver a la ficha", R.drawable.ic_back) { finish() }
        err.setOnLongClickListener { err.pattern.detailView.text = why; true }
        errorPanel = err
        root.addView(err, android.widget.FrameLayout.LayoutParams(-1, -1))
    }

    private var errorPanel: ErrorPanel? = null
    private var errOkDown = 0L
    private var errLong = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        errorPanel?.let { e -> // 0.9.2.1: el panel de error gestiona sus teclas; OK largo (≥ 400 ms) enseña el detalle técnico
            val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER
            if (ok && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                errOkDown = event.eventTime; errLong = false
                val f = e.findFocus(); if (f != null) { val a = IntArray(2); val b = IntArray(2); f.getLocationInWindow(a); e.getLocationInWindow(b); e.ring.arm(a[0] - b[0] + f.width / 2f, a[1] - b[1] + f.height / 2f) }
            }
            if (ok && event.action == KeyEvent.ACTION_DOWN && event.eventTime - errOkDown >= V092.LONG_PRESS_MS) { if (!errLong) { errLong = true; e.ring.done(); e.performLongClick() }; return true }
            // 0.9.2.1: el UP que cierra un OK largo no pulsa además el botón enfocado
            if (ok && event.action == KeyEvent.ACTION_UP && errLong) { errLong = false; return true }
            if (ok && event.action == KeyEvent.ACTION_UP) e.ring.cancel()
            return e.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)
        }
        val p = player
        if (event.action != KeyEvent.ACTION_DOWN) return when (event.keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { finish(); true }
            else -> super.dispatchKeyEvent(event)
        }
        when (event.keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> return true
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                paused = when (event.keyCode) { KeyEvent.KEYCODE_MEDIA_PLAY -> false; KeyEvent.KEYCODE_MEDIA_PAUSE -> true; else -> !paused }
                p?.setPaused(paused); showOsd(); Log.i("ZapTV-KEY", "VOD ${if (paused) "pausa" else "reanudar"}"); return true
            }
            // 0.9.3 (Figma 5.2): ◀ ▶ −/+ 10 s
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> { p?.let { it.seekTo((it.positionMs() - 10_000).coerceAtLeast(0)) }; showOsd(R.drawable.ic_rew, "−10 s"); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { p?.let { it.seekTo(it.positionMs() + 10_000) }; showOsd(R.drawable.ic_ff, "+10 s"); return true }
            // ▼ = acción principal con la barra a la vista (Siguiente episodio en series, Desde el principio en películas); ▲ = Desde el principio
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (shift.showing) { if (queueIds.isNotEmpty()) playNext() else restart() } else showOsd(); return true }
            KeyEvent.KEYCODE_DPAD_UP -> { if (shift.showing && queueIds.isNotEmpty()) restart() else showOsd(); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { playNext(); return true }
            KeyEvent.KEYCODE_INFO -> { showOsd(); return true }
        }
        return super.dispatchKeyEvent(event)
    }
}
