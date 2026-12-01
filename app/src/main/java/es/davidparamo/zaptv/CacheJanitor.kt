package es.davidparamo.zaptv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.storage.StorageManager
import android.util.Log
import java.io.File

/**
 * 0.8.12: limpieza de la caché de OrangeZap (el almacenamiento del decodificador se llenaba muy rápido).
 *
 * Qué crece en disco (medido en el código; confirmar en la tele con tools/cache_diag.sh):
 *  - cacheDir/img: logos y fotos de programa del CDN de Orange a máxima resolución (hasta 4 MB cada una). Antes de la
 *    0.8.12 NO se borraba nunca: cada programa visto en banner, guía o U7D dejaba su foto para siempre.
 *  - cacheDir/epgpub: tramos de 8 h de la EPG pública (~1,25 MB cada uno; 7 días atrás + futuros ≈ 45 tramos ≈ 56 MB).
 *  - restos *.tmp de descargas cortadas, y lo que dejen Media3/WebView/el sistema en cacheDir o code_cache.
 * Media3 no usa caché en disco (sin SimpleCache) y el timeshift va en memoria/servidor, así que no ocupan disco.
 *
 * Política (justificación en el informe 0.8.12):
 *  - Tope total de cacheDir: 96 MB, o la cuota de caché que da Android si es menor (StorageManager.getCacheQuotaBytes).
 *  - img: tope 48 MB, LRU por última lectura (ImageCache "toca" el fichero al usarlo) y fuera lo no usado en 3 días.
 *  - epgpub: tope 40 MB (cabe la semana de U7D más hoy y mañana) y fuera lo de más de 8 días.
 *  - *.tmp de más de 10 min: fuera.
 *  - Se ejecuta al arrancar (a los 8 s, en segundo plano), cada 2 h con la app abierta y en el trabajo de EPG (6 h).
 */
object CacheJanitor {
    private const val TAG = "ZapTV-CACHE"
    const val TOTAL_MAX = 96L * 1024 * 1024
    const val IMG_MAX = 48L * 1024 * 1024
    const val EPG_MAX = 40L * 1024 * 1024
    private const val IMG_IDLE_MS = 3 * 24 * 3600_000L
    private const val EPG_KEEP_MS = 8 * 24 * 3600_000L
    private const val TMP_MS = 10 * 60_000L
    const val PERIOD_MS = 2 * 3600_000L

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var app: Context? = null
    private val periodic = object : Runnable {
        override fun run() { app?.let { runAsync(it, "periódica") }; main.postDelayed(this, PERIOD_MS) }
    }

    /** Arranque: primera pasada a los 8 s (no compite con el primer fotograma) y luego cada 2 h mientras viva el proceso. */
    fun start(c: Context) {
        if (app != null) return
        app = c.applicationContext
        main.postDelayed(periodic, 8_000)
    }

    /**
     * 0.8.23: la pasada cada 2 h no bastaba: recorriendo Cine/Series las carátulas subieron la caché de 57 a 174 MB en
     * 15 min (tope 96 MB). Ahora, cada 16 MB descargados se lanza una pasada en segundo plano.
     */
    private const val WRITE_TRIGGER = 16L * 1024 * 1024
    private val sinceRun = java.util.concurrent.atomic.AtomicLong(0)
    fun written(bytes: Long) {
        if (sinceRun.addAndGet(bytes) < WRITE_TRIGGER) return
        sinceRun.set(0)
        app?.let { a -> main.post { runAsync(a, "por descargas") } }
    }

    fun runAsync(c: Context, why: String) {
        if (running) return
        running = true
        val a = c.applicationContext
        Thread { try { run(a, why) } catch (e: Exception) { Log.w(TAG, "limpieza: ${e.message}") } finally { running = false } }
            .apply { name = "zaptv-cache"; priority = Thread.MIN_PRIORITY; start() }
    }

    /** Síncrono (hilo de fondo o JobService). Devuelve los bytes liberados. */
    @Synchronized
    fun run(c: Context, why: String): Long {
        val now = System.currentTimeMillis()
        val cache = c.cacheDir
        val before = size(cache) + size(c.codeCacheDir)
        var freed = 0L
        // 1) restos de descargas cortadas en cache y files (channels/epg .tmp)
        listOfNotNull(cache, c.filesDir, c.getExternalFilesDir(null)).forEach { d ->
            d.walkTopDown().filter { it.isFile && it.name.endsWith(".tmp") && now - it.lastModified() > TMP_MS }.forEach { freed += del(it) }
        }
        // 2) imágenes: sin usar en 3 días y tope LRU
        val img = File(cache, "img")
        img.listFiles()?.filter { it.isFile && now - it.lastModified() > IMG_IDLE_MS }?.forEach { freed += del(it) }
        freed += trim(img, IMG_MAX)
        // 3) EPG pública: más de 8 días y tope
        val epg = File(cache, "epgpub")
        epg.listFiles()?.filter { it.isFile && now - it.lastModified() > EPG_KEEP_MS }?.forEach { freed += del(it) }
        freed += trim(epg, EPG_MAX)
        // 4) tope total de cacheDir (lo más antiguo primero, sea de quien sea) con la cuota de Android si es menor
        val quota = try { c.getSystemService(StorageManager::class.java)?.getCacheQuotaBytes(c.getSystemService(StorageManager::class.java).getUuidForPath(cache)) ?: 0L } catch (_: Exception) { 0L }
        val total = if (quota in (16L * 1024 * 1024) until TOTAL_MAX) quota else TOTAL_MAX
        freed += trim(cache, total)
        // 5) code_cache: solo si pasa de 32 MB (lo regenera el sistema)
        if (size(c.codeCacheDir) > 32L * 1024 * 1024) freed += trim(c.codeCacheDir, 16L * 1024 * 1024)
        val after = size(cache) + size(c.codeCacheDir)
        Log.i(TAG, "limpieza ($why): antes ${mb(before)} · después ${mb(after)} · liberado ${mb(freed)} · img ${mb(size(img))} · epg ${mb(size(epg))} · tope ${mb(total)} (cuota Android ${mb(quota)}) · files ${mb(size(c.filesDir))} · ext ${mb(size(c.getExternalFilesDir(null)))}")
        return freed
    }

    /** Borra los ficheros menos usados (lastModified más antiguo) hasta dejar [dir] por debajo de [max]. */
    private fun trim(dir: File, max: Long): Long {
        if (!dir.exists()) return 0
        val files = dir.walkTopDown().filter { it.isFile }.toMutableList()
        var total = files.sumOf { it.length() }
        if (total <= max) return 0
        var freed = 0L
        files.sortBy { it.lastModified() }
        // se baja al 80 % del tope para no repetir la limpieza en cada pasada
        val target = max * 8 / 10
        for (f in files) {
            if (total <= target) break
            val n = del(f); total -= n; freed += n
        }
        return freed
    }

    private fun del(f: File): Long { val n = f.length(); return if (f.delete()) n else 0 }
    fun size(d: File?): Long = d?.takeIf { it.exists() }?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    private fun mb(b: Long) = String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)
}
