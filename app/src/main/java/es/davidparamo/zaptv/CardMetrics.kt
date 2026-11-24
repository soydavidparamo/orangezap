package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color

/**
 * Tamaño de tarjeta 16:9 calculado con el ancho real de pantalla: 8 tarjetas completas + media novena que
 * sale por el borde derecho. Empieza en la zona segura izquierda (48dp ≈ 5% a 1080p).
 */
object CardMetrics {
    const val VISIBLE = 8
    class M(val w: Int, val h: Int, val gap: Int) { val step get() = w + gap }

    fun of(c: Context): M {
        val dm = c.resources.displayMetrics
        val gap = c.dp(10)
        val avail = dm.widthPixels - c.dp(48) - (VISIBLE) * gap
        val w = (avail / (VISIBLE + 0.5f)).toInt()
        return M(w, w * 9 / 16, gap)
    }

    /** Color dominante del logo: el cubo de color (16 niveles/canal) más frecuente entre los píxeles opacos no blancos ni negros. */
    fun dominant(b: Bitmap): Int? {
        val stepX = maxOf(1, b.width / 64); val stepY = maxOf(1, b.height / 64)
        val cnt = IntArray(4096); val sr = LongArray(4096); val sg = LongArray(4096); val sb = LongArray(4096)
        var total = 0
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                val p = b.getPixel(x, y)
                val a = Color.alpha(p); val r = Color.red(p); val g = Color.green(p); val bl = Color.blue(p)
                val mx = maxOf(r, g, bl); val mn = minOf(r, g, bl)
                if (a >= 160 && mn < 225 && mx > 35) {
                    val k = (r shr 4 shl 8) or (g shr 4 shl 4) or (bl shr 4)
                    cnt[k]++; sr[k] += r.toLong(); sg[k] += g.toLong(); sb[k] += bl.toLong(); total++
                }
                x += stepX
            }
            y += stepY
        }
        if (total < 8) return null
        var best = 0
        for (i in 1 until 4096) if (cnt[i] > cnt[best]) best = i
        val n = cnt[best].toLong()
        return Color.rgb((sr[best] / n).toInt(), (sg[best] / n).toInt(), (sb[best] / n).toInt())
    }

    private val cache = HashMap<String, Int>()

    /** Fondo de tarjeta: color dominante del logo al 33% de opacidad (0x54). Se cachea por canal. */
    fun cardColor(c: Context, channelId: String, bmp: Bitmap): Int? {
        synchronized(cache) { cache[channelId]?.let { return it } }
        val sp = c.getSharedPreferences("logocolors", Context.MODE_PRIVATE)
        if (sp.contains(channelId)) { val v = sp.getInt(channelId, 0); synchronized(cache) { cache[channelId] = v }; return v }
        val d = dominant(bmp) ?: return null
        val v = (0x54 shl 24) or (d and 0xFFFFFF)
        sp.edit().putInt(channelId, v).apply()
        synchronized(cache) { cache[channelId] = v }
        return v
    }

    fun cached(c: Context, channelId: String): Int? {
        synchronized(cache) { cache[channelId]?.let { return it } }
        val sp = c.getSharedPreferences("logocolors", Context.MODE_PRIVATE)
        return if (sp.contains(channelId)) sp.getInt(channelId, 0).also { synchronized(cache) { cache[channelId] = it } } else null
    }
}
