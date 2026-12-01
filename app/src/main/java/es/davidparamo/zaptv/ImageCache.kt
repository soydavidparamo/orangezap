package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Descarga y cachea en disco los logos/imágenes de programa del CDN de imágenes de Orange.
 * Es lo ÚNICO que usa INTERNET en la app. Solo https y solo hosts *.orangetv.orange.es, sin cookies ni
 * cabeceras de sesión (petición anónima de imagen), máx. 2 MB por imagen. Sin telemetría.
 */
object ImageCache {
    private val io = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val mem = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val pending = HashSet<String>()

    private fun allowed(u: URL) = u.protocol == "https" && (u.host == "orangetv.orange.es" || u.host.endsWith(".orangetv.orange.es"))

    private fun key(url: String) = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    fun get(c: Context, url: String?, maxPx: Int = 512, cb: (Bitmap?) -> Unit) {
        if (url == null) { cb(null); return }
        val mk = "$url@$maxPx"
        mem.get(mk)?.let { cb(it); return }
        val app = c.applicationContext
        io.execute {
            val file = File(File(app.cacheDir, "img").apply { mkdirs() }, key(url)) // SHA-1 y E/S fuera del hilo de UI
            var bmp = decode(file, maxPx)
            // 0.8.12: "toque" del fichero al usarlo: CacheJanitor borra por LRU (lo menos usado primero)
            if (bmp != null && System.currentTimeMillis() - file.lastModified() > 3_600_000L) file.setLastModified(System.currentTimeMillis())
            if (bmp == null) {
                val synced = synchronized(pending) { pending.add(url) }
                if (synced) {
                    try { download(url, file); bmp = decode(file, maxPx) } catch (_: Exception) {} finally { synchronized(pending) { pending.remove(url) } }
                }
            }
            if (bmp != null) mem.put(mk, bmp)
            main.post { cb(bmp) }
        }
    }

    private fun decode(f: File, maxPx: Int): Bitmap? {
        if (!f.exists() || f.length() == 0L) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var s = 1
        while (o.outWidth / (s * 2) >= maxPx && o.outHeight / (s * 2) >= maxPx / 2) s *= 2
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        // tamaño exacto: se escala al ancho pedido (menos memoria en la LRU y sin reescalado al dibujar)
        if (b.width <= maxPx) return b
        val out = android.graphics.Bitmap.createScaledBitmap(b, maxPx, (b.height.toLong() * maxPx / b.width).toInt().coerceAtLeast(1), true)
        if (out !== b) b.recycle()
        return out
    }

    private fun download(url: String, out: File) {
        val u = URL(url)
        if (!allowed(u)) return
        val conn = (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000; readTimeout = 8000; instanceFollowRedirects = false
            setRequestProperty("User-Agent", "ZapTV/0.2 (uso personal)")
        }
        try {
            if (conn.responseCode != 200) return
            val tmp = File(out.path + ".tmp")
            var total = 0
            conn.inputStream.use { i -> tmp.outputStream().use { o ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = i.read(buf); if (n < 0) break
                    total += n; if (total > 4 * 1024 * 1024) { tmp.delete(); return }
                    o.write(buf, 0, n)
                }
            } }
            tmp.renameTo(out)
            CacheJanitor.written(total.toLong())
        } finally { conn.disconnect() }
    }
}
