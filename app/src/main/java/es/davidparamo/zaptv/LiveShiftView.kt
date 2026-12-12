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
    private companion object { const val CLOCK_W = 60 }
    private val chan = Ui.text(c, "", 14f, Ui.ACCENT, true).apply { maxLines = 1 }
    private val title = Ui.text(c, "", 22f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val start = Ui.text(c, "", 14f, Ui.TEXT_DIM) // 0.9.2 (#4)
    private val end = Ui.text(c, "", 14f, Ui.TEXT_DIM)
    private val track = FrameLayout(c).apply { background = Ui.rounded(0x33FFFFFF, c.dpf(2f)) }
    // 0.8.23 (parpadeo): el relleno ocupa toda la pista y se recorta con scaleX (pivote 0), sin cambiar su ancho.
    // Antes, place() cambiaba fill.layoutParams desde el aviso de layout de la pista: requestLayout() dentro del
    // layout -> segundo pase -> nuevo aviso -> otro requestLayout... en bucle a cada fotograma mientras se veía la
    // barra (330 avisos "requestLayout() improperly called" en 8 s de VOD, 3180 en retroceso de directo).
    private val fill = View(c).apply { setBackgroundColor(Ui.ACCENT); pivotX = 0f; scaleX = 0f }
    private val knob = View(c).apply { background = Ui.rounded(Ui.ACCENT, c.dpf(12f)) }
    private val clock: TextView = Ui.text(c, "", 12f, Ui.TEXT, true) /* 0.9.2 (#4): 10 → 12 sp */.apply { gravity = Gravity.CENTER_HORIZONTAL }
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
        track.addView(fill, LayoutParams(LayoutParams.MATCH_PARENT, c.dp(3)))
        track.addView(knob, LayoutParams(c.dp(16), c.dp(8), Gravity.CENTER_VERTICAL))
        row.addView(track, LinearLayout.LayoutParams(0, c.dp(3), 1f).apply { leftMargin = c.dp(10); rightMargin = c.dp(10) })
        row.addView(end, LinearLayout.LayoutParams(-2, -2))
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(if (vod) 14 else 4) })
        // relleno: 120 px arriba, 96 px a los lados; Caja (134 px) + hora (24 px) + 80 px abajo = 358 px
        addView(col, LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(c.dp(48), c.dp(if (vod) 50 else 60), c.dp(48), 0) })
        // VOD: la posición va justo bajo la fila (se coloca en place() con translationY)
        // 0.8.23: ancho fijo (texto centrado): cambiar la hora/posición cada segundo ya no remaqueta el marco
        addView(clock, LayoutParams(c.dp(CLOCK_W), c.dp(16), Gravity.TOP or Gravity.START).apply { topMargin = if (vod) 0 else c.dp(60 + 67) })
        // solo si cambia la geometría de la pista (no en cada pase de layout)
        track.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob -> if (r - l != or_ - ol || t != ot || l != ol || b != ob) post { place() } }
    }

    /** 0.8.23: setText solo si cambia (un setText igual también pide layout en vistas WRAP_CONTENT). */
    private fun TextView.put(s: String) { if (text.toString() != s) text = s }

    private var lastLcn: Int? = null; private var lastName = ""; private var lastWall = 0L; private var boundAt = 0L
    private val lagTick = object : Runnable {
        override fun run() { // 0.9.2.1: «N min por detrás» se actualiza solo con la pausa (r911: se quedaba en «En directo»)
            if (!isAttachedToWindow || visibility != VISIBLE || vod || lastWall == 0L) return
            val behind = ((System.currentTimeMillis() - lastWall) / 60_000L).toInt()
            val lag = if (behind >= 1) " · $behind min por detrás del directo" else " · En directo"
            chan.put((if (lastLcn != null) "$lastLcn · $lastName" else lastName) + lag)
            postDelayed(this, 5000)
        }
    }
    override fun onDetachedFromWindow() { removeCallbacks(lagTick); super.onDetachedFromWindow() }

    fun bind(lcn: Int?, channelName: String, programTitle: String, startMs: Long, endMs: Long, wallMs: Long) {
        lastLcn = lcn; lastName = channelName; lastWall = wallMs; boundAt = System.currentTimeMillis()
        removeCallbacks(lagTick); postDelayed(lagTick, 5000)
        // 0.9.2 (Pausa): cuánto vas por detrás del directo, siempre a la vista
        val behind = ((System.currentTimeMillis() - wallMs) / 60_000L).toInt()
        val lag = if (behind >= 1) " · $behind min por detrás del directo" else " · En directo"
        chan.put((if (lcn != null) "$lcn · $channelName" else channelName) + lag)
        title.put(programTitle)
        start.put(Ui.hm(startMs)); end.put(Ui.hm(endMs))
        clock.put(Ui.hm(wallMs))
        val d = (endMs - startMs).coerceAtLeast(1)
        frac = ((wallMs - startMs).toFloat() / d).coerceIn(0f, 1f)
        place()
    }

    /** 0.8.22 (VOD): título, 00:00 … duración y la posición bajo el tirador ("09:42", "1:02:03"). */
    fun bindVod(programTitle: String, posMs: Long, durMs: Long) {
        title.put(programTitle)
        start.put(Ui.clock(0)); end.put(Ui.clock(durMs))
        clock.put(Ui.clock(posMs))
        frac = if (durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
        place()
    }

    private fun place() {
        val w = track.width; if (w <= 0) return
        val x = (w * frac).toInt()
        fill.scaleX = frac
        knob.translationX = (x - context.dp(8)).coerceIn(0, (w - context.dp(16)).coerceAtLeast(0)).toFloat()
        // hora de reloj centrada bajo el tirador (en coordenadas de este marco)
        val trackLeft = track.left + (track.parent as View).left + ((track.parent as View).parent as View).left
        val cx = trackLeft + x
        val cw = clock.width.takeIf { it > 0 } ?: context.dp(CLOCK_W)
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
