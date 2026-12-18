package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 0.9.2.1: barra de pausa reconstruida desde el Figma «DESPUÉS · 2.1 Pausa 0.9.2» (261-822), en px del lienzo
 * 1920×1080 (ver [V092.px]). Bloque de 1728 px a 96 px de los lados y 54 px del borde inferior (zona segura):
 *  1. [En pausa] (v092/Boton accion sin foco) · título Bold 40 px · hueco · «EN DIRECTO hh:mm» Bold 24 px naranja.
 *  2. Barra 56 px: pista 8 px blanco 20 %, «visto hasta el directo» blanco 30 %, posición naranja, marcador 36 px blanco
 *     y marca EN DIRECTO 6×40 px naranja (radio 3 px).
 *  3. inicio (tenue) · «hh:mm · N min por detrás del directo» (principal) · fin (tenue), Bold 28 px, 1,2.
 *  4. [Ir al directo] (foco) [Desde el principio] · pistas OK Reanudar · ◀ ▶ −/+ 10 s.
 * Modo [vod]: sin marca de directo ni «Ir al directo»; inicio 00:00, fin = duración y el texto central es la posición.
 */
class LiveShiftView(c: Context, private val vod: Boolean = false) : FrameLayout(c) {
    private fun px(v: Float) = V092.px(context, v)
    private val state = ActionButton(c, "En pausa", R.drawable.ic_pause).apply { isFocusable = false }
    private val title = V092.t(c, "", 40f, V092.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val liveLabel = V092.t(c, "", 24f, V092.ACCENT, true)
    private val bar = FrameLayout(c)
    private val track = View(c).apply { background = Ui.rounded(V092.FILL20, V092.pxf(c, 4f)) }
    private val seen = View(c).apply { background = Ui.rounded(0x4DFFFFFF, V092.pxf(c, 4f)); pivotX = 0f }
    private val pos = View(c).apply { background = Ui.rounded(V092.ACCENT, V092.pxf(c, 4f)); pivotX = 0f }
    private val knob = View(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) } }
    private val liveMark = View(c).apply { background = Ui.rounded(V092.ACCENT, V092.pxf(c, 3f)) }
    private val start = V092.t(c, "", 28f, V092.DIM, true, 1.2f)
    private val center = V092.t(c, "", 28f, V092.TEXT, true, 1.2f)
    private val end = V092.t(c, "", 28f, V092.DIM, true, 1.2f)
    val goLive = ActionButton(c, "Ir al directo", R.drawable.ic_live)
    val fromStart = ActionButton(c, "Desde el principio", R.drawable.ic_restart)
    // 0.9.2.1 (David 23:17): Atrás = Ir al directo; OK = Reanudar; ▼ sigue como atajo secundario
    // 0.9.3 (Figma 2.1 261-822): pistas «OK Reanudar · ◀ ▶ −/+ 10 s» (Atrás sigue siendo «Ir al directo», el botón principal)
    private val hints = KeyHint.row(c, 20f, "OK" to "Reanudar", "◀ ▶" to "−/+ 10 s")
    // 0.9.3 (Figma 2.2 / 2.3, 286-1062 / 286-1105): con avance o retroceso, OK = ver desde aquí; la flecha repetida sube la velocidad
    private val hintsRew = KeyHint.row(c, 20f, "OK" to "Ver desde aquí", "◀" to "Más rápido (×2 · ×4 · ×8)").apply { visibility = GONE }
    private val hintsFf = KeyHint.row(c, 20f, "OK" to "Ver desde aquí", "▶" to "Más rápido (×2 · ×4 · ×8)").apply { visibility = GONE }
    // 0.9.3 (Figma 3.5b 289-1788): reproducción de Últimos 7 días con la misma barra: «OK Pausa · ◀ ▶ −/+ 10 s»
    private val hintsU7d = KeyHint.row(c, 20f, "OK" to "Pausa", "◀ ▶" to "−/+ 10 s").apply { visibility = GONE }
    // 0.9.3 (Figma 5.2 296-2010): OSD del reproductor VOD: «OK Reanudar · ◀ ▶ −/+ 10 s · Atrás Volver a la ficha»
    private val hintsVod = KeyHint.row(c, 20f, "OK" to "Reanudar", "◀ ▶" to "−/+ 10 s", "Atrás" to "Volver a la ficha").apply { visibility = GONE }
    private var u7dMode = false
    private var u7dPaused = false
    /** Posición y duración del programa de Últimos 7 días (ms); la barra se refresca cada segundo mientras se ve. */
    var u7dPos: (() -> Pair<Long, Long>?)? = null
    private val u7dTick = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow || visibility != VISIBLE || !u7dMode) return
            u7dPos?.invoke()?.let { (p, d) -> setU7dPos(p, d) }
            postDelayed(this, 1000)
        }
    }
    private val col = LinearLayout(c)
    private var posFrac = 0f; private var liveFrac = 1f

    private var lastLcn: Int? = null; private var lastName = ""; private var lastStart = 0L; private var lastEnd = 0L; private var lastWall = 0L
    private val lagTick = object : Runnable {
        override fun run() { // B39: el retraso y la marca de directo avanzan solos mientras se ve la barra
            if (!isAttachedToWindow || visibility != VISIBLE || vod || lastWall == 0L) return
            render(); postDelayed(this, 5000)
        }
    }

    init {
        visibility = GONE; clipChildren = false; clipToPadding = false
        // 0.9.3.2 (David, Figma 286-1065): el mismo velo inferior que banner, Inicio y miniguía
        background = DitherGradient(intArrayOf(Color.TRANSPARENT, 0xCC000000.toInt(), 0xF0000000.toInt()))
        setPadding(0, px(160f), 0, 0)
        // degradado inferior para legibilidad sobre vídeo (el Figma usa un vídeo de marcador de posición)
        // Figma 2.1: sin degradado propio (el bloque va directamente sobre el vídeo)
        col.orientation = LinearLayout.VERTICAL; col.clipChildren = false; col.clipToPadding = false
        val row1 = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        row1.addView(state, LinearLayout.LayoutParams(-2, px(64f)))
        row1.addView(title, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = px(20f) })
        // 0.9.3 (Figma 2.1): la hora del directo va centrada sobre la marca EN DIRECTO (acaba 3 px sobre la fila de la barra)
        val row1f = FrameLayout(c).apply { clipChildren = false }
        row1f.addView(row1, LayoutParams(-1, px(64f)))
        row1f.addView(liveLabel, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { bottomMargin = px(3f) })
        col.addView(row1f, LinearLayout.LayoutParams(-1, px(64f)))
        bar.clipChildren = false
        bar.addView(track, LayoutParams(-1, px(8f)).apply { topMargin = px(24f) })
        bar.addView(seen, LayoutParams(-1, px(8f)).apply { topMargin = px(24f) })
        bar.addView(pos, LayoutParams(-1, px(8f)).apply { topMargin = px(24f) })
        bar.addView(liveMark, LayoutParams(px(6f), px(40f)).apply { topMargin = px(8f) })
        bar.addView(knob, LayoutParams(px(36f), px(36f)).apply { topMargin = px(10f) })
        col.addView(bar, LinearLayout.LayoutParams(-1, px(56f)).apply { topMargin = px(18f) })
        // 0.9.3 (Figma 2.1): inicio a la izquierda, fin a la derecha y la hora de la posición centrada bajo el marcador
        val row3 = FrameLayout(c)
        row3.addView(start, LayoutParams(-2, -2, Gravity.START))
        row3.addView(end, LayoutParams(-2, -2, Gravity.END))
        row3.addView(center, LayoutParams(-2, -2, Gravity.START))
        col.addView(row3, LinearLayout.LayoutParams(-1, px(34f)).apply { topMargin = px(18f) })
        val row4 = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
        goLive.primary = true // Figma 2.1: «Ir al directo» es la acción principal (blanco); ▼ la lanza
        row4.addView(goLive, LinearLayout.LayoutParams(-2, px(64f)))
        row4.addView(fromStart, LinearLayout.LayoutParams(-2, px(64f)).apply { leftMargin = px(20f) })
        row4.addView(hints, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(20f + 24f + 20f) })
        row4.addView(hintsRew, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(20f + 24f + 20f) })
        row4.addView(hintsFf, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(20f + 24f + 20f) })
        row4.addView(hintsU7d, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(20f + 24f + 20f) })
        row4.addView(hintsVod, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(20f + 24f + 20f) })
        col.addView(row4, LinearLayout.LayoutParams(-2, px(100f)).apply { topMargin = px(18f) })
        // 0.9.3 (Figma 5.2): en VOD se ven la pastilla de estado («En pausa»), la barra con marcador y las horas; sin marca de directo
        if (vod) { liveLabel.visibility = GONE; liveMark.visibility = GONE; seen.visibility = GONE; hints.visibility = GONE; hintsVod.visibility = VISIBLE; setVodNext(false) }
        addView(col, LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(px(V092.SAFE_X), 0, px(V092.SAFE_X), px(V092.SAFE_Y)) })
        bar.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or_, _ -> if (r - l != or_ - ol) post { place() } }
    }

    /** Estado de la píldora izquierda: «En pausa», «Retroceso ×4», «Avance ×2»… */
    fun setState(label: String, iconRes: Int) { state.setLabel(label); state.setIconRes(iconRes) }

    /** 0.9.3: velocidad de avance (+) o retroceso (−); 0 = pausa/reproducción. Cambia las pistas como el Figma 2.2 / 2.3. */
    /** 0.9.3 (Figma 5.2): «Siguiente episodio» (principal, foco inicial) en series; en películas «Desde el principio». */
    fun setVodNext(has: Boolean) {
        goLive.setLabel("Siguiente episodio"); goLive.setIconRes(R.drawable.ic_skip_next)
        goLive.visibility = if (has) VISIBLE else GONE
        goLive.primary = has; fromStart.primary = !has
        (fromStart.layoutParams as? LinearLayout.LayoutParams)?.let { it.leftMargin = if (has) px(20f) else 0; fromStart.layoutParams = it }
    }

    fun setTrick(t: Int) {
        if (vod) return
        hintsU7d.visibility = if (t == 0 && u7dMode && !u7dPaused) VISIBLE else GONE
        hints.visibility = if (t == 0 && !(u7dMode && !u7dPaused)) VISIBLE else GONE
        hintsRew.visibility = if (t < 0) VISIBLE else GONE
        hintsFf.visibility = if (t > 0) VISIBLE else GONE
    }

    fun bind(lcn: Int?, channelName: String, programTitle: String, startMs: Long, endMs: Long, wallMs: Long) {
        if (u7dMode) setU7dMode(false)
        lastLcn = lcn; lastName = channelName; lastStart = startMs; lastEnd = endMs; lastWall = wallMs
        title.text = programTitle
        render()
        removeCallbacks(lagTick); postDelayed(lagTick, 5000)
    }

    private fun render() {
        val now = System.currentTimeMillis()
        val d = (lastEnd - lastStart).coerceAtLeast(1)
        posFrac = ((lastWall - lastStart).toFloat() / d).coerceIn(0f, 1f)
        liveFrac = ((now - lastStart).toFloat() / d).coerceIn(0f, 1f)
        start.text = Ui.hm(lastStart); end.text = Ui.hm(lastEnd)
        liveLabel.text = Ui.hm(now) // 0.9.3 (Figma 2.1): solo la hora, sobre la marca
        center.text = Ui.hm(lastWall)
        place()
    }

    private fun setU7dMode(on: Boolean) {
        u7dMode = on
        val lv = if (on || vod) GONE else VISIBLE
        liveLabel.visibility = lv; liveMark.visibility = lv; seen.visibility = lv
        goLive.setLabel(if (on) "Volver al directo" else "Ir al directo")
        // Figma 3.5b: «Desde el principio» es la acción principal (blanca, ▼); en el directo lo es «Ir al directo»
        goLive.primary = !on; fromStart.primary = on
        if (!on) removeCallbacks(u7dTick)
    }

    /** 0.9.3 (Figma 3.5b): Últimos 7 días · cadena en la píldora, título, 00:00 … duración y la posición bajo el marcador. */
    fun bindU7d(channelName: String, programTitle: String, posMs: Long, durMs: Long, trick: Int, paused: Boolean) {
        if (!u7dMode) setU7dMode(true)
        u7dPaused = paused
        lastWall = 0L; removeCallbacks(lagTick)
        when {
            trick < 0 -> setState("Retroceso ×" + (-trick), R.drawable.ic_rew)
            trick > 0 -> setState("Avance ×" + trick, R.drawable.ic_ff)
            else -> setState("Últimos 7 días · $channelName", R.drawable.ic_history)
        }
        setTrick(trick)
        title.text = programTitle
        setU7dPos(posMs, durMs)
        removeCallbacks(u7dTick); postDelayed(u7dTick, 1000)
    }

    private fun setU7dPos(posMs: Long, durMs: Long) {
        start.text = Ui.clock(0); end.text = Ui.clock(durMs); center.text = Ui.clock(posMs)
        posFrac = if (durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
        place()
    }

    /** VOD: título, 00:00 … duración y la posición en el centro ("09:42", "1:02:03"). */
    fun bindVod(programTitle: String, posMs: Long, durMs: Long) {
        title.text = programTitle
        start.text = Ui.clock(0); end.text = Ui.clock(durMs); center.text = Ui.clock(posMs)
        posFrac = if (durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
        place()
    }

    private fun place() {
        val w = bar.width; if (w <= 0) return
        pos.scaleX = posFrac; seen.scaleX = liveFrac
        knob.translationX = (w * posFrac - px(18f)).coerceIn(0f, (w - px(36f)).toFloat())
        liveMark.translationX = (w * liveFrac - px(3f)).coerceIn(0f, (w - px(6f)).toFloat())
        fun mw(v: View) = if (v.width > 0) v.width else { v.measure(0, 0); v.measuredWidth }
        val cw = mw(center); val lw = mw(liveLabel)
        center.translationX = (w * posFrac - cw / 2f).coerceIn(0f, (w - cw).toFloat())
        liveLabel.translationX = (w * liveFrac - lw / 2f).coerceIn(0f, (w - lw).toFloat())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); place() }

    val showing get() = visibility == VISIBLE && alpha > 0f

    fun showNow() {
        removeCallbacks(hider)
        if (visibility == VISIBLE && alpha >= 1f) return
        animate().cancel(); visibility = VISIBLE; alpha = 0f
        animate().alpha(1f).setDuration(V092.FOCUS_IN_MS).setInterpolator(Ui.FOSI).start()
    }

    private val hider = Runnable { animate().cancel(); animate().alpha(0f).setDuration(V092.FOCUS_OUT_MS).withEndAction { visibility = GONE }.start() }
    fun hideAfter(ms: Long) { removeCallbacks(hider); postDelayed(hider, ms) }
    fun hideNow() { removeCallbacks(hider); removeCallbacks(lagTick); removeCallbacks(u7dTick); animate().cancel(); visibility = GONE }
    override fun onDetachedFromWindow() { removeCallbacks(lagTick); super.onDetachedFromWindow() }
}
