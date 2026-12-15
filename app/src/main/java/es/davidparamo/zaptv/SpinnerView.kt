package es.davidparamo.zaptv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Indicador de carga (Figma «Indicador de carga»: arco de 270° con trazo del 10 % del lado, una vuelta cada 0,9 s). Sustituye al
 * ProgressBar indeterminado: se dibuja igual en las capturas JVM y solo anima mientras es visible.
 */
class SpinnerView(c: Context) : View(c) {
    var color: Int = Color.WHITE
        set(v) { field = v; paint.color = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.WHITE }
    private val box = RectF()
    private var angle = 0f
    private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 900; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { angle = it.animatedValue as Float; invalidate() }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && isAttachedToWindow) { if (!anim.isStarted) anim.start() } else anim.cancel()
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (isShown && !anim.isStarted) anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        val sw = s * 0.1f
        paint.strokeWidth = sw
        box.set((width - s) / 2f + sw / 2f, (height - s) / 2f + sw / 2f, (width + s) / 2f - sw / 2f, (height + s) / 2f - sw / 2f)
        canvas.save(); canvas.rotate(angle, width / 2f, height / 2f)
        canvas.drawArc(box, 0f, 270f, false, paint)
        canvas.restore()
    }
}
