package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.text.TextUtils
import android.widget.TextView

/**
 * 0.8.25 (B20/B21, petición de David): si el texto no cabe, en lugar de elipsis se desplaza en bucle
 * (tipo ticker de Bloomberg), con un hueco al repetir. Títulos, nombres de programa y teclas (maxLines ≤ 2);
 * las sinopsis de varias líneas siguen con elipsis. [Ui.text] devuelve esta vista, así el ticker es de toda la app.
 */
class TickerText(c: Context) : TextView(c) {
    private var shift = 0f
    private var loop = 0f
    private var rolling = false
    private var last = 0L
    private var savedEllipsize: TextUtils.TruncateAt? = TextUtils.TruncateAt.END
    private val tick = object : Runnable {
        override fun run() {
            if (!rolling || loop <= 0f || !isShown) return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 0f else (now - last) / 1000f
            last = now
            shift += SPEED * dt
            while (shift >= loop) shift -= loop
            invalidate()
            postOnAnimation(this)
        }
    }

    override fun onTextChanged(t: CharSequence, start: Int, before: Int, count: Int) {
        super.onTextChanged(t, start, before, count)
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

    override fun onDraw(canvas: Canvas) {
        val lay = layout
        if (!rolling || lay == null || loop <= 0f) { super.onDraw(canvas); return }
        val pl = paddingLeft.toFloat(); val pt = paddingTop.toFloat()
        val save = canvas.save()
        canvas.clipRect(paddingLeft, 0, width - paddingRight, height)
        canvas.translate(pl - shift, pt)
        lay.draw(canvas)
        canvas.translate(loop, 0f)
        lay.draw(canvas)
        canvas.restoreToCount(save)
    }

    private fun revise() {
        val avail = width - paddingLeft - paddingRight
        if (avail <= 0) { stop(); return }
        // sinopsis (3+ líneas): se quedan con elipsis; títulos y nombres (1-2 líneas) pasan a ticker
        val title = maxLines in 1..2 || isSingleLine
        if (!title) { stop(); return }
        // medir el texto completo, no el recortado
        val tw = android.text.Layout.getDesiredWidth(text ?: "", paint)
        val lay = layout
        val need = if (text.isNullOrEmpty()) false
            else if (isSingleLine || maxLines == 1) tw > avail + 1f
            else lay != null && lay.lineCount >= 2 && lay.getEllipsisCount(lay.lineCount - 1) > 0
        if (need && !rolling) {
            savedEllipsize = ellipsize
            ellipsize = null
            setSingleLine(true)
            setHorizontallyScrolling(true)
            rolling = true
            loop = tw + context.dpf(GAP_DP)
            last = 0L; shift = 0f
            postOnAnimation(tick)
        } else if (!need && rolling) {
            ellipsize = savedEllipsize
            setHorizontallyScrolling(false)
            stop()
            requestLayout()
        } else if (need) {
            loop = tw + context.dpf(GAP_DP)
            if (last == 0L) postOnAnimation(tick)
        }
    }

    private fun stop() {
        rolling = false; loop = 0f; shift = 0f; last = 0L
        removeCallbacks(tick)
        invalidate()
    }

    companion object {
        private const val SPEED = 48f // px/s a densidad 2 ≈ 24 dp/s, leíble en tele
        private const val GAP_DP = 48f
    }
}
