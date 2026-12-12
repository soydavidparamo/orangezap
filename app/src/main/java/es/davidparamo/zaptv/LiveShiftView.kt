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
    private val hints = KeyHint.row(c, 36f, "OK" to "Reanudar", "Atrás" to "Ir al directo", "◀ ▶" to "−/+ 10 s")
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
        // degradado inferior para legibilidad sobre vídeo (el Figma usa un vídeo de marcador de posición)
        // Figma 2.1: sin degradado propio (el bloque va directamente sobre el vídeo)
        col.orientation = LinearLayout.VERTICAL; col.clipChildren = false; col.clipToPadding = false
        val row1 = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        row1.addView(state, LinearLayout.LayoutParams(-2, px(64f)))
        row1.addView(title, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = px(20f) })
        row1.addView(liveLabel, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(20f) })
        col.addView(row1, LinearLayout.LayoutParams(-1, -2))
        bar.clipChildren = false
        bar.addView(track, LayoutParams(-1, px(8f)).apply { topMargin = px(24f) })
        bar.addView(seen, LayoutParams(-1, px(8f)).apply { topMargin = px(24f) })
        bar.addView(pos, LayoutParams(-1, px(8f)).apply { topMargin = px(24f) })
        bar.addView(liveMark, LayoutParams(px(6f), px(40f)).apply { topMargin = px(8f) })
        bar.addView(knob, LayoutParams(px(36f), px(36f)).apply { topMargin = px(10f) })
        col.addView(bar, LinearLayout.LayoutParams(-1, px(56f)).apply { topMargin = px(18f) })
        val row3 = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row3.addView(start, LinearLayout.LayoutParams(-2, -2))
        row3.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        row3.addView(center, LinearLayout.LayoutParams(-2, -2))
        row3.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        row3.addView(end, LinearLayout.LayoutParams(-2, -2))
        col.addView(row3, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18f) })
        val row4 = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
        goLive.primary = true // Figma 2.1: «Ir al directo» es la acción principal (blanco); ▼ la lanza
        row4.addView(goLive, LinearLayout.LayoutParams(-2, px(64f)))
        row4.addView(fromStart, LinearLayout.LayoutParams(-2, px(64f)).apply { leftMargin = px(20f) })
        row4.addView(hints, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(20f + 24f) })
        col.addView(row4, LinearLayout.LayoutParams(-2, px(100f)).apply { topMargin = px(18f - 18f) })
        if (vod) { liveLabel.visibility = GONE; liveMark.visibility = GONE; seen.visibility = GONE; goLive.visibility = GONE; state.visibility = GONE }
        addView(col, LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(px(V092.SAFE_X), 0, px(V092.SAFE_X), px(V092.SAFE_Y)) })
        bar.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or_, _ -> if (r - l != or_ - ol) post { place() } }
    }

    /** Estado de la píldora izquierda: «En pausa», «Retroceso ×4», «Avance ×2»… */
    fun setState(label: String, iconRes: Int) { state.setLabel(label); state.setIconRes(iconRes) }

    fun bind(lcn: Int?, channelName: String, programTitle: String, startMs: Long, endMs: Long, wallMs: Long) {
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
        liveLabel.text = "EN DIRECTO " + Ui.hm(now)
        val behind = ((now - lastWall) / 60_000L).toInt()
        center.text = Ui.hm(lastWall) + if (behind >= 1) " · $behind min por detrás del directo" else " · En directo"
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
    fun hideNow() { removeCallbacks(hider); removeCallbacks(lagTick); animate().cancel(); visibility = GONE }
    override fun onDetachedFromWindow() { removeCallbacks(lagTick); super.onDetachedFromWindow() }
}
