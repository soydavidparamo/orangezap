package es.davidparamo.zaptv

import android.content.Context
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/**
 * 0.9.2 (M3, Figma «Propuesta 0.9.2», hallazgo M3 aprobado por David el 12/12): sinopsis larga sin «…».
 * Muestra [lines] líneas del texto; si no cabe, tras una pausa de 2 s se desplaza en vertical a 12 dp/s,
 * se para al final 3 s y vuelve arriba (otra pausa de 2 s). Nunca recorta con puntos suspensivos.
 */
class VScrollBox(c: Context, private val lines: Int, val text: TextView) : FrameLayout(c) {
    private val speedPx = c.resources.displayMetrics.density * SPEED_DP
    private var cycleStart = 0L
    private var running = false

    init {
        text.maxLines = Int.MAX_VALUE
        text.ellipsize = null
        clipChildren = true
        addView(text, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        text.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun afterTextChanged(s: Editable?) { restart() }
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val wSpec = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) widthMeasureSpec
            else MeasureSpec.makeMeasureSpec(w.coerceAtLeast(0), MeasureSpec.EXACTLY)
        text.measure(wSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val cap = lines * text.lineHeight + text.paddingTop + text.paddingBottom
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom
            else minOf(text.measuredHeight, cap)
        setMeasuredDimension(resolveSize(text.measuredWidth + paddingLeft + paddingRight, widthMeasureSpec), h + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        text.layout(paddingLeft, paddingTop, paddingLeft + text.measuredWidth, paddingTop + text.measuredHeight)
        clipBounds = android.graphics.Rect(0, 0, r - l, b - t) // B44: la sinopsis desplazada nunca se pinta fuera de su caja
        if (changed) restart()
    }

    private fun overflow(): Int = (text.measuredHeight - (height - paddingTop - paddingBottom)).coerceAtLeast(0)

    fun restart() {
        text.translationY = 0f
        cycleStart = SystemClock.uptimeMillis()
        removeCallbacks(tick); running = true; post(tick)
    }

    /**
     * B41 (0.9.2.1): barato en reposo. Solo se pide un fotograma (postOnAnimation) mientras el texto se desplaza; en las
     * pausas (2 s al principio, 3 s al final), oculto o sin desbordar, se programa una única llamada diferida (o ninguna).
     */
    private val tick = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) { running = false; return }
            val ov = overflow()
            if (ov <= 0) { text.translationY = 0f; running = false; return }
            val e = SystemClock.uptimeMillis() - cycleStart
            if (visibility != View.VISIBLE || !isShown) { text.translationY = 0f; cycleStart = SystemClock.uptimeMillis(); postDelayed(this, 500); return }
            if (e < START_PAUSE_MS) { text.translationY = 0f; postDelayed(this, START_PAUSE_MS - e); return }
            val px = (e - START_PAUSE_MS) / 1000f * speedPx
            if (px < ov) { text.translationY = -px; postOnAnimation(this); return }
            text.translationY = -ov.toFloat()
            val endAt = START_PAUSE_MS + (ov / speedPx * 1000f).toLong() + END_HOLD_MS
            if (e < endAt) { postDelayed(this, endAt - e); return }
            cycleStart = SystemClock.uptimeMillis(); text.translationY = 0f
            postDelayed(this, START_PAUSE_MS)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); restart() }
    override fun onDetachedFromWindow() { removeCallbacks(tick); running = false; super.onDetachedFromWindow() }

    companion object {
        const val START_PAUSE_MS = 2000L
        const val END_HOLD_MS = 3000L
        const val SPEED_DP = 12f
    }
}
