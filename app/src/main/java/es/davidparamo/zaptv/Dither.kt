package es.davidparamo.zaptv

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Degradado sin franjas (banding) para el OLED: se calcula en coma flotante, se le suma ruido triangular de ±1 nivel
 * (tramado TPDF) en cada canal, alfa incluido, y se cuantiza a 8 bits ARGB_8888. Un GradientDrawable a 8 bits con
 * colores tan oscuros (p. ej. #0E1016 → negro: solo 14-22 niveles en 1080 px) pintaba escalones de ~50 px.
 *
 * Para no ocupar memoria se genera una TIRA de [STRIP] px a lo ancho (o alto) del degradado y se repite con un
 * BitmapShader (REPEAT en el eje perpendicular, CLAMP en el del degradado): el patrón de ruido de 128 px no se percibe.
 * Las tiras se cachean por colores+longitud (el banner, la miniguía y la cortina comparten las suyas).
 *
 * [radial] > 0: además del degradado lineal, un velo radial suave (viñeta) que oscurece hacia las esquinas, calculado
 * en la misma pasada con su propio tramado (bitmap a tamaño completo, solo para la cortina).
 */
class DitherGradient(
    private val colors: IntArray,
    private val stops: FloatArray? = null,
    private val vertical: Boolean = true,
    private val radial: Float = 0f,
) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private var bmp: Bitmap? = null
    private var alpha0 = 255

    override fun onBoundsChange(b: android.graphics.Rect) {
        super.onBoundsChange(b)
        if (b.width() <= 0 || b.height() <= 0) return
        val len = if (vertical) b.height() else b.width()
        val cross = if (radial > 0f) (if (vertical) b.width() else b.height()) else STRIP
        val key = colors.joinToString(",") + "|" + (stops?.joinToString(",") ?: "") + "|$vertical|$radial|$len|$cross"
        val bm = synchronized(cache) { cache[key] } ?: build(len, cross).also { synchronized(cache) { if (cache.size > 12) cache.clear(); cache[key] = it } }
        bmp = bm
        val sh = BitmapShader(bm, if (vertical) Shader.TileMode.REPEAT else Shader.TileMode.CLAMP, if (vertical) Shader.TileMode.CLAMP else Shader.TileMode.REPEAT)
        sh.setLocalMatrix(Matrix().apply { setTranslate(b.left.toFloat(), b.top.toFloat()) })
        paint.shader = sh
    }

    private fun build(len: Int, cross: Int): Bitmap {
        val w = if (vertical) cross else len
        val h = if (vertical) len else cross
        val px = IntArray(w * h)
        val n = colors.size
        val st = stops ?: FloatArray(n) { if (n == 1) 0f else it.toFloat() / (n - 1) }
        // colores por canal (0-255 en float)
        val ca = FloatArray(n) { (colors[it] ushr 24 and 0xFF).toFloat() }
        val cr = FloatArray(n) { (colors[it] shr 16 and 0xFF).toFloat() }
        val cg = FloatArray(n) { (colors[it] shr 8 and 0xFF).toFloat() }
        val cb = FloatArray(n) { (colors[it] and 0xFF).toFloat() }
        var seed = 0x2545F491
        fun rnd(): Float { seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5); return (seed ushr 8) * (1f / 16777216f) }
        val la = FloatArray(len); val lr = FloatArray(len); val lg = FloatArray(len); val lb = FloatArray(len)
        for (i in 0 until len) {
            val t = if (len == 1) 0f else i.toFloat() / (len - 1)
            var k = 0
            while (k < n - 2 && t > st[k + 1]) k++
            val span = (st[k + 1] - st[k]).coerceAtLeast(1e-6f)
            var u = ((t - st[k]) / span).coerceIn(0f, 1f)
            u = u * u * (3f - 2f * u) // suavizado (smoothstep) entre paradas: sin "codos" visibles
            la[i] = ca[k] + (ca[k + 1] - ca[k]) * u; lr[i] = cr[k] + (cr[k + 1] - cr[k]) * u
            lg[i] = cg[k] + (cg[k + 1] - cg[k]) * u; lb[i] = cb[k] + (cb[k + 1] - cb[k]) * u
        }
        val cx = w * 0.5f; val cy = h * 0.42f
        val maxD = Math.sqrt((cx * cx + cy.coerceAtLeast(h - cy).let { it * it }).toDouble()).toFloat()
        for (y in 0 until h) for (x in 0 until w) {
            val i = if (vertical) y else x
            var m = 1f
            if (radial > 0f) {
                val dx = x - cx; val dy = y - cy
                val d = (Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat() / maxD).coerceIn(0f, 1f)
                m = 1f - radial * d * d
            }
            fun q(v: Float): Int = (v + rnd() + rnd() - 1f).let { if (it <= 0f) 0 else if (it >= 255f) 255 else (it + 0.5f).toInt() }
            val a = q(la[i]); val r = q(lr[i] * m); val g = q(lg[i] * m); val b = q(lb[i] * m)
            px[y * w + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    override fun draw(canvas: Canvas) { if (bmp != null) canvas.drawRect(bounds, paint) }
    override fun setAlpha(a: Int) { alpha0 = a; paint.alpha = a; invalidateSelf() }
    override fun getAlpha(): Int = alpha0
    override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf; invalidateSelf() }
    @Deprecated("Drawable") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        const val STRIP = 128
        private val cache = LinkedHashMap<String, Bitmap>()
    }
}
