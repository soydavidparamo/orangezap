package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextUtils
import android.view.Choreographer
import android.view.View
import android.widget.TextView

/**
 * Si el texto de una línea (título, canal, teclas) no cabe, se desplaza en bucle (tipo Bloomberg).
 * Las sinopsis de varias líneas siguen con elipsis.
 *
 * 0.8.26 (B24/B27): nunca usa capa hardware (buildLayer sobre TickerText colgaba el compositor del Sagemcom
 * y rompía el recorte de los paneles del PiP). El avance lo marca un solo Choreographer para todas las
 * instancias; no se pide requestLayout al arrancar el ticker, y FullRedrawFrame no rehace la pantalla entera.
 */
class TickerText(c: Context) : TextView(c) {
    private var shift = 0f
    private var holdUntil = 0L
    private var loop = 0f
    private var rolling = false
    private var last = 0L
    private var savedEllipsize: TextUtils.TruncateAt? = TextUtils.TruncateAt.END
    private var savedSingle = false
    private var enrolled = false
    /**
     * 0.9.0.4 (B31): línea con el texto COMPLETO para dibujar el desplazamiento. Desde 0.8.26 no se usa
     * setHorizontallyScrolling(true), así que el Layout de TextView se construye con el ancho de la vista y maxLines=1:
     * solo contiene el principio del texto (con o sin «…»). Dibujarlo desplazado movía ese trozo cortado y nunca
     * aparecía el resto: la descripción del banner «se cortaba».
     */
    private var full: Layout? = null

    init {
        // Nunca capa hardware: withLayer()/buildLayer en esta vista bloqueó la app (B27) y pintó el texto
        // del PiP dentro de la ventana, sin relleno y recortado (B25).
        super.setLayerType(LAYER_TYPE_NONE, null)
    }

    override fun setLayerType(type: Int, paint: Paint?) {
        super.setLayerType(LAYER_TYPE_NONE, paint)
    }

    override fun onTextChanged(t: CharSequence, start: Int, before: Int, count: Int) {
        super.onTextChanged(t, start, before, count)
        full = null
        shift = 0f; last = 0L
        post { revise() }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        shift = 0f
        post { revise() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post { revise() } }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }

    /**
     * 0.9.0.3: cuando la vista (o un antecesor, p. ej. el banner al ocultarse) deja de verse, el ticker vuelve al
     * principio y se da de baja del Choreographer: no sigue despertando a 60 Hz oculto. Al volver a verse arranca
     * desde el inicio (petición de David: no hace falta que el desplazamiento termine antes de ocultarse).
     */
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        syncVisibility()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        syncVisibility()
    }

    private fun syncVisibility() {
        if (!isShown || windowVisibility != VISIBLE) {
            shift = 0f; last = 0L
            if (enrolled) { enrolled = false; Engine.remove(this) }
            invalidate()
        } else if (rolling) {
            last = 0L
            enroll()
        } else post { revise() }
    }

    override fun onDraw(canvas: Canvas) {
        val lay = layout
        if (!rolling || lay == null || loop <= 0f) { super.onDraw(canvas); return }
        // 0.9.0.4 (B31): se dibuja la línea completa, no el Layout recortado de TextView
        val fl = fullLayout()
        val pl = paddingLeft.toFloat()
        // 0.9.0: antes paddingTop + extendedPaddingTop (el relleno superior contaba DOS veces: al empezar a
        // desplazarse el texto bajaba y en los paneles del PiP se cortaba por abajo). Mismo sitio que TextView.
        val pt = extendedPaddingTop.toFloat() + vOffset(fl)
        val save = canvas.save()
        // recorte al área de contenido: el relleno izquierdo/derecho se respeta (B25: «D» recortada, texto a ras)
        canvas.clipRect(paddingLeft, 0, (width - paddingRight).coerceAtLeast(paddingLeft), height)
        canvas.translate(pl - shift, pt)
        fl.draw(canvas)
        canvas.translate(loop, 0f)
        fl.draw(canvas)
        canvas.restoreToCount(save)
    }

    private fun fullLayout(): Layout {
        full?.let { return it }
        val t: CharSequence = text ?: ""
        val w = (kotlin.math.ceil(Layout.getDesiredWidth(t, paint).toDouble()).toInt() + 4).coerceAtLeast(1)
        val l = StaticLayout.Builder.obtain(t, 0, t.length, paint, w)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setIncludePad(includeFontPadding)
            .setLineSpacing(lineSpacingExtra, lineSpacingMultiplier)
            .setMaxLines(1)
            .build()
        full = l
        return l
    }

    /** Desplazamiento vertical de la gravedad (como TextView.getVerticalOffset). */
    private fun vOffset(lay: Layout): Float {
        val box = height - extendedPaddingTop - extendedPaddingBottom
        val free = (box - lay.height).toFloat()
        if (free <= 0f) return 0f
        return when (gravity and android.view.Gravity.VERTICAL_GRAVITY_MASK) {
            android.view.Gravity.CENTER_VERTICAL -> free / 2f
            android.view.Gravity.BOTTOM -> free
            else -> 0f
        }
    }

    private fun revise() {
        val avail = width - paddingLeft - paddingRight
        if (avail <= 0) { stop(); return }
        // sinopsis (3+ líneas): se quedan con elipsis
        val title = maxLines in 1..2 || isSingleLine
        if (!title) { stop(); return }
        val raw = text ?: ""
        if (raw.isEmpty()) { stop(); return }
        val tw = Layout.getDesiredWidth(raw, paint)
        // 2 px de holgura: el antialias del último glifo no debe activar el ticker ni recortar la letra
        val need = tw > avail + 2f
        // oculto: no se da de alta; syncVisibility() lo revisa al volver a verse
        if (!isShown || windowVisibility != View.VISIBLE) {
            if (!need && rolling) { ellipsize = savedEllipsize; stop() }
            if (need && !rolling) { savedEllipsize = ellipsize; ellipsize = null; rolling = true }
            if (need) loop = tw + context.dpf(GAP_DP)
            shift = 0f; last = 0L
            return
        }
        if (need && !rolling) {
            savedEllipsize = ellipsize
            savedSingle = isSingleLine
            ellipsize = null
            // no setSingleLine / setHorizontallyScrolling: piden layout y recortan el padding
            rolling = true
            loop = tw + context.dpf(GAP_DP)
            last = 0L; shift = 0f
            enroll()
            invalidate()
        } else if (!need && rolling) {
            ellipsize = savedEllipsize
            stop()
            invalidate()
        } else if (need) {
            loop = tw + context.dpf(GAP_DP)
            enroll()
        }
    }

    private fun step() {
        if (!rolling || loop <= 0f || !isShown) return
        val now = SystemClock.uptimeMillis()
        // 0.9.2 (M2): el principio se lee completo (pausa) antes de empezar y en cada vuelta
        if (last == 0L) holdUntil = now + START_PAUSE_MS
        if (now < holdUntil) { last = now; return }
        val dt = if (last == 0L) 0f else (now - last) / 1000f
        last = now
        shift += SPEED * dt
        if (shift >= loop) { shift = 0f; holdUntil = now + END_PAUSE_MS } // 0.9.2.1 (Figma «Fin: parada 1,5 s y repite»)
        // solo esta vista, no el padre (FullRedrawFrame no debe enterarse como árbol completo)
        invalidate(paddingLeft, 0, (width - paddingRight).coerceAtLeast(paddingLeft), height)
    }

    private fun enroll() {
        if (enrolled) return
        enrolled = true
        Engine.add(this)
    }

    private fun stop() {
        rolling = false; loop = 0f; shift = 0f; last = 0L
        if (enrolled) { enrolled = false; Engine.remove(this) }
    }

    private object Engine {
        private val live = ArrayList<TickerText>(8)
        private var ticking = false
        private val frame = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                ticking = false
                var i = 0
                while (i < live.size) {
                    val v = live[i]
                    if (v.rolling && v.isShown && v.windowVisibility == View.VISIBLE) v.step()
                    i++
                }
                if (live.isNotEmpty()) {
                    ticking = true
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }
        fun add(v: TickerText) {
            if (v in live) return
            live.add(v)
            if (!ticking) {
                ticking = true
                Choreographer.getInstance().postFrameCallback(frame)
            }
        }
        fun remove(v: TickerText) {
            live.remove(v)
        }
    }

    companion object {
        private const val SPEED = 48f // px/s a densidad 2 ≈ 24 dp/s, leíble en tele
        private const val GAP_DP = 48f
        private const val START_PAUSE_MS = 1200L
        private const val END_PAUSE_MS = 1500L
    }
}
