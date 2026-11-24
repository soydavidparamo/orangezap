package es.davidparamo.zaptv

import android.app.Activity
import android.graphics.drawable.GradientDrawable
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
 */
class VodPlayerActivity : Activity(), OttPlayer.Listener {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var surface: SurfaceView
    private var player: OttPlayer? = null
    private lateinit var osd: LinearLayout
    private lateinit var title: TextView
    private lateinit var times: TextView
    private lateinit var bar: Ui.Progress
    private lateinit var center: TextView
    private var videoId = ""
    private var paused = false
    private var resumeAt = 0L
    /**
     * 0.8.21: VOD empieza SIN túnel (c2.bcm.decoder.avc.secure): con túnel, al venir del directo, el decodificador
     * en túnel falló con BERR_OUT_OF_DEVICE_MEMORY (memoria de nexus). Si falla, un reintento con túnel.
     */
    private var tunnel = false
    private var retried = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        videoId = intent.getStringExtra("id") ?: ""
        val c = this
        val root = FrameLayout(c).apply { setBackgroundColor(0xFF000000.toInt()) }
        surface = SurfaceView(c)
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        center = Ui.text(c, "Cargando «${intent.getStringExtra("title") ?: ""}»…", 16f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; setPadding(c.dp(40), 0, c.dp(40), 0) }
        root.addView(center, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        osd = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xCC000000.toInt(), 0xF0000000.toInt()))
            setPadding(c.dp(48), c.dp(50), c.dp(48), c.dp(36))
        }
        title = Ui.text(c, intent.getStringExtra("title") ?: "", 22f, Ui.TEXT, true)
        osd.addView(title)
        bar = Ui.Progress(c, 3)
        osd.addView(bar, LinearLayout.LayoutParams(-1, c.dp(3)).apply { topMargin = c.dp(14) })
        times = Ui.text(c, "", 13f, Ui.TEXT_DIM)
        osd.addView(times, LinearLayout.LayoutParams(-2, -2).apply { topMargin = c.dp(8) })
        root.addView(osd, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        ZapState.frontStart()
        val p = OttPlayer(this, surface, this, tunneling = tunnel)
        player = p
        Log.i(VodActivity.TAG, "reproducir VOD $videoId «${title.text}»")
        p.playVod(videoId, intent.getStringArrayListExtra("svc") ?: emptyList())
        showOsd()
        ui.post(tick)
    }

    override fun onStop() {
        resumeAt = player?.positionMs() ?: resumeAt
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
            if (d > 0) { bar.set(pos.toFloat() / d); times.text = "${fmt(pos)}  /  ${fmt(d)}" + if (paused) "   ·   En pausa" else "" }
            ui.postDelayed(this, 500)
        }
    }

    private fun fmt(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

    private val hideOsd = Runnable { if (!paused) osd.animate().alpha(0f).setDuration(200).start() }
    private fun showOsd() { osd.animate().cancel(); osd.alpha = 1f; ui.removeCallbacks(hideOsd); ui.postDelayed(hideOsd, 4000) }

    override fun onOttReady() {
        center.visibility = View.GONE
        if (resumeAt > 0) { player?.seekTo(resumeAt); resumeAt = 0 }
        Log.i(VodActivity.TAG, "VOD $videoId: primer fotograma, duración ${fmt(player?.durationMs() ?: 0)}")
    }
    override fun onOttBuffering() {}
    override fun onOttError(msg: String) {
        val m = OrangeApi(this).clean(msg.removePrefix(OttPlayer.SOURCE_PREFIX))
        Log.w(VodActivity.TAG, "VOD $videoId: error de reproducción: $m")
        if (m.contains("DECODER", true) && !retried) {
            retried = true; tunnel = !tunnel
            Log.i(VodActivity.TAG, "VOD $videoId: reintento ${if (tunnel) "con" else "sin"} túnel")
            center.text = "Cargando…"
            player?.dispose(); player = null
            ui.postDelayed({ if (player == null && !isFinishing) { osd.visibility = View.VISIBLE; val p = OttPlayer(this, surface, this, tunneling = tunnel); player = p; p.playVod(videoId, intent.getStringArrayListExtra("svc") ?: emptyList()); ui.post(tick) } }, 1500)
            return
        }
        val why = when {
            m.contains("ticket", true) -> "Orange no ha concedido el visionado de este título (sin ticket de reproducción)."
            else -> m
        }
        center.visibility = View.VISIBLE
        center.text = "No se puede reproducir «${title.text}»\n\n$why\n\nPulsa Atrás para volver a la ficha."
        osd.visibility = View.GONE
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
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
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> { p?.let { it.seekTo((it.positionMs() - 10_000).coerceAtLeast(0)) }; showOsd(); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { p?.let { it.seekTo(it.positionMs() + 30_000) }; showOsd(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_INFO -> { showOsd(); return true }
        }
        return super.dispatchKeyEvent(event)
    }
}
