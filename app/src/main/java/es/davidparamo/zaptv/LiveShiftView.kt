package es.davidparamo.zaptv

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 0.8.14: directo en pausa / retroceso / avance, réplica del Figma 28-933 (BannerView, 1920x1080, 2 px = 1 dp).
 * Marco de 358 px anclado abajo que sobresale 24 px de la pantalla (y=746 en el Figma), degradado negro 0 → 80 % → 94 %,
 * márgenes 96 px, relleno superior 120 px. Contenido: "nº · canal" (naranja, 28 px bold), título (44 px bold),
 * "inicio [barra 6 px con tirador 32x16] fin" (26 px, tenue, separación 20 px) y la hora de reloj (20 px bold) bajo el
 * tirador. La pastilla 28-1002 es la SeekOsd, colocada encima (y=54 px dentro del marco). Sin cabecera ni barra de estado.
 *
 * 0.8.22, modo [vod] (reproductor VOD, Figma 54-1021): sin la línea "nº · canal"; relleno superior 100 px (50 dp),
 * 28 px (14 dp) entre título y fila, inicio "00:00", fin = duración y bajo el tirador la POSICIÓN (no la hora).
 * Marco de 324 px (162 dp) que sobresale 18 px (9 dp) por abajo.
 */
class LiveShiftView(c: Context, private val vod: Boolean = false) : FrameLayout(c) {
    private val chan = Ui.text(c, "", 14f, Ui.ACCENT, true).apply { maxLines = 1 }
    private val title = Ui.text(c, "", 22f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val start = Ui.text(c, "", 13f, Ui.TEXT_DIM)
    private val end = Ui.text(c, "", 13f, Ui.TEXT_DIM)
    private val track = FrameLayout(c).apply { background = Ui.rounded(0x33FFFFFF, c.dpf(2f)) }
    private val fill = View(c).apply { setBackgroundColor(Ui.ACCENT) }
    private val knob = View(c).apply { background = Ui.rounded(Ui.ACCENT, c.dpf(12f)) }
    private val clock: TextView = Ui.text(c, "", 10f, Ui.TEXT, true).apply { gravity = Gravity.CENTER_HORIZONTAL }
    private var frac = 0f
    private val col: LinearLayout
    private val row: LinearLayout

    init {
        visibility = GONE; clipChildren = false; clipToPadding = false
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xCC000000.toInt(), 0xF0000000.toInt()))
        col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        col.addView(chan, LinearLayout.LayoutParams(-2, -2))
        if (vod) chan.visibility = GONE
        col.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (vod) 0 else c.dp(4) })
        row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        row.addView(start, LinearLayout.LayoutParams(-2, -2))
        track.clipChildren = false
        track.addView(fill, LayoutParams(0, c.dp(3)))
        track.addView(knob, LayoutParams(c.dp(16), c.dp(8), Gravity.CENTER_VERTICAL))
        row.addView(track, LinearLayout.LayoutParams(0, c.dp(3), 1f).apply { leftMargin = c.dp(10); rightMargin = c.dp(10) })
        row.addView(end, LinearLayout.LayoutParams(-2, -2))
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(if (vod) 14 else 4) })
        // relleno: 120 px arriba, 96 px a los lados; Caja (134 px) + hora (24 px) + 80 px abajo = 358 px
        addView(col, LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(c.dp(48), c.dp(if (vod) 50 else 60), c.dp(48), 0) })
        // VOD: la posición va justo bajo la fila (se coloca en place() con translationY)
        addView(clock, LayoutParams(-2, c.dp(12), Gravity.TOP or Gravity.START).apply { topMargin = if (vod) 0 else c.dp(60 + 67) })
        track.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }
    }

    fun bind(lcn: Int?, channelName: String, programTitle: String, startMs: Long, endMs: Long, wallMs: Long) {
        chan.text = if (lcn != null) "$lcn · $channelName" else channelName
        title.text = programTitle
        start.text = Ui.hm(startMs); end.text = Ui.hm(endMs)
        clock.text = Ui.hm(wallMs)
        val d = (endMs - startMs).coerceAtLeast(1)
        frac = ((wallMs - startMs).toFloat() / d).coerceIn(0f, 1f)
        place()
    }

    /** 0.8.22 (VOD): título, 00:00 … duración y la posición bajo el tirador ("09:42", "1:02:03"). */
    fun bindVod(programTitle: String, posMs: Long, durMs: Long) {
        if (title.text.toString() != programTitle) title.text = programTitle
        start.text = Ui.clock(0); end.text = Ui.clock(durMs)
        clock.text = Ui.clock(posMs)
        frac = if (durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
        place()
    }

    private fun place() {
        val w = track.width; if (w <= 0) return
        val x = (w * frac).toInt()
        fill.layoutParams = (fill.layoutParams as LayoutParams).apply { width = x }
        knob.translationX = (x - context.dp(8)).coerceIn(0, (w - context.dp(16)).coerceAtLeast(0)).toFloat()
        // hora de reloj centrada bajo el tirador (en coordenadas de este marco)
        val trackLeft = track.left + (track.parent as View).left + ((track.parent as View).parent as View).left
        val cx = trackLeft + x
        val cw = clock.width.takeIf { it > 0 } ?: clock.paint.measureText(clock.text.toString()).toInt()
        if (vod) clock.translationY = (col.top + row.bottom).toFloat()
        clock.translationX = (cx - cw / 2).coerceIn(context.dp(48), (width - context.dp(48) - cw).coerceAtLeast(0)).toFloat()
    }

    val showing get() = visibility == VISIBLE && alpha > 0f

    fun showNow() {
        removeCallbacks(hider)
        if (visibility == VISIBLE && alpha >= 1f) return
        animate().cancel(); visibility = VISIBLE; alpha = 0f
        animate().alpha(1f).setDuration(160).start()
    }

    private val hider = Runnable { animate().cancel(); animate().alpha(0f).setDuration(200).withEndAction { visibility = GONE }.start() }
    fun hideAfter(ms: Long) { removeCallbacks(hider); postDelayed(hider, ms) }
    fun hideNow() { removeCallbacks(hider); animate().cancel(); visibility = GONE }
}
