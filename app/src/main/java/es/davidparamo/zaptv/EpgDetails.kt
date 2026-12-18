package es.davidparamo.zaptv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.JsonReader
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Sinopsis e id de programa (referenceProgramId) desde la EPG PÚBLICA de Orange (la misma que usa el addon de Kodi):
 * https://epg.orangetv.orange.es/epg/Smartphone_Android/1_PRO/AAAAMMDD_8h_N.json. Petición anónima, sin cookies ni
 * identidad. Solo se consulta bajo demanda ("Ver ficha", "Grabar", panel de la rejilla) si epg.json no trae ya el dato.
 * Se lee en streaming (JsonReader) y se guarda compacto; el fichero se cachea 6 h en disco.
 */
object EpgDetails {
    data class Detail(val start: Long, val end: Long, val title: String, val desc: String?, val pid: String?, val image: String?, val flags: Int? = null, val series: String? = null)

    private const val BASE = "https://epg.orangetv.orange.es/epg/Smartphone_Android/1_PRO/"
    private const val TTL = 6 * 3600_000L
    private const val KEEP_MS = 8 * 24 * 3600_000L
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val chunks = LinkedHashMap<String, Map<String, List<Detail>>>() // máx. 2 tramos en memoria

    private fun chunkName(t: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = t }
        val slot = cal.get(Calendar.HOUR_OF_DAY) / 8 + 1
        return SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(t)) + "_8h_$slot.json"
    }

    /** Busca el programa del canal que empieza en [startMs] (±2 min) o que está en emisión en ese instante. */
    fun lookup(c: Context, channelId: String, startMs: Long, cb: (Detail?) -> Unit) {
        val app = c.applicationContext
        io.execute {
            val d = try { find(app, channelId, startMs) } catch (_: Exception) { null }
            main.post { cb(d) }
        }
    }

    /** Igual que [lookup] pero completa el [Program] (sinopsis/pid) conservando lo que ya traía epg.json. */
    fun complete(c: Context, channelId: String, p: Program, cb: (Program) -> Unit) {
        if (p.desc != null && p.pid != null) { cb(p); return }
        lookup(c, channelId, p.startMs) { d -> cb(if (d == null) p else p.copy(desc = p.desc ?: d.desc, pid = p.pid ?: d.pid, image = p.image ?: d.image)) }
    }

    private fun find(c: Context, channelId: String, startMs: Long): Detail? {
        val list = chunk(c, chunkName(startMs))?.get(channelId) ?: return null
        return list.firstOrNull { kotlin.math.abs(it.start - startMs) < 120_000 } ?: list.firstOrNull { it.start <= startMs && startMs < it.end }
    }

    @Synchronized
    private fun chunk(c: Context, name: String): Map<String, List<Detail>>? {
        chunks[name]?.let { return it }
        val f = chunkFile(c, name) ?: return null
        val out = parse(f, null)
        chunks[name] = out
        while (chunks.size > 2) chunks.remove(chunks.keys.first())
        return out
    }

    /** Fichero del tramo en caché (6 h); lo descarga si falta o caducó. */
    @Synchronized
    private fun chunkFile(c: Context, name: String): File? {
        val dir = File(c.cacheDir, "epgpub").apply { mkdirs() }
        val f = File(dir, name)
        // Tramos de días ya pasados (Últimos 7 días): no cambian, no caducan. Hoy y futuros: 6 h.
        val past = name.take(8) < SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        if (!f.exists() || (!past && System.currentTimeMillis() - f.lastModified() > TTL)) download(BASE + name, f)
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > KEEP_MS }?.forEach { it.delete() }
        return f.takeIf { it.exists() }
    }

    /**
     * Últimos 7 días: programas de [channelId] que EMPIEZAN el día local que arranca en [dayStart] (00:00), desde los
     * tres tramos de 8 h de la EPG pública de ese día (como list_epg/epg_to_movies del addon de Kodi, que ofrece los
     * 6 días anteriores y hoy). Petición anónima. null = no se pudo descargar ningún tramo.
     */
    private val dayIo = Executors.newSingleThreadExecutor()
    fun day(c: Context, channelId: String, dayStart: Long, cb: (List<Detail>?) -> Unit) {
        val app = c.applicationContext
        dayIo.execute {
            val res = try { dayNow(app, channelId, dayStart) } catch (e: Exception) { android.util.Log.w("ZapTV-U7D", "día ${Date(dayStart)}: ${e.message}"); null }
            main.post { cb(res) }
        }
    }

    private fun dayNow(c: Context, channelId: String, dayStart: Long): List<Detail>? {
        val end = Calendar.getInstance().apply { timeInMillis = dayStart; add(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
        val date = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(dayStart))
        val out = java.util.TreeMap<Long, Detail>()
        var any = false
        for (slot in 1..3) {
            val f = chunkFile(c, "${date}_8h_$slot.json") ?: continue
            any = true
            parse(f, setOf(channelId))[channelId]?.forEach { if (it.start in dayStart until end && it.end > it.start) out[it.start] = it }
        }
        return if (any) out.values.toList() else null
    }

    private fun parse(f: File, only: Set<String>?): Map<String, List<Detail>> {
        val out = HashMap<String, List<Detail>>()
        JsonReader(f.bufferedReader()).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var id: String? = null; val progs = ArrayList<Detail>()
                r.beginObject()
                while (r.hasNext()) when (r.nextName()) {
                    "channelExternalId" -> id = str(r)
                    "programs" -> { r.beginArray(); while (r.hasNext()) progs += program(r); r.endArray() }
                    else -> r.skipValue()
                }
                r.endObject()
                if (id != null && (only == null || id in only)) out[id] = progs
            }
            r.endArray()
        }
        return out
    }

    /**
     * Actualización automática de epg.json DENTRO de la app (sin depender del cron del Mac): tramo anterior, actual y
     * dos siguientes (≈ 32 h) de la EPG pública, solo para los canales de channels.json, sinopsis recortada a 400
     * caracteres. Escritura atómica (tmp + rename). Síncrono: llamar desde un hilo de fondo (JobService o arranque).
     * No sobrescribe si el resultado es pobre (menos de 5 canales), para no perder un epg.json bueno.
     */
    private val refreshLock = Any()

    fun refreshEpg(c: Context): Boolean = synchronized(refreshLock) { doRefresh(c) }

    private fun doRefresh(c: Context): Boolean {
        val ids = ChannelStore.load(c).filter { it.usable }.map { it.id }.toSet()
        if (ids.isEmpty()) return false
        val now = System.currentTimeMillis()
        val merged = HashMap<String, java.util.TreeMap<Long, Detail>>()
        for (k in -1..2) {
            val f = try { chunkFile(c, chunkName(now + k * 8 * 3600_000L)) } catch (_: Exception) { null } ?: continue
            val m = try { parse(f, ids) } catch (_: Exception) { continue }
            for ((id, l) in m) { val t = merged.getOrPut(id) { java.util.TreeMap() }; for (d in l) if (d.end > now - 12 * 3600_000L) t[d.start] = d }
        }
        if (merged.size < 5) return false
        val out = File(ChannelStore.file(c).parentFile, "epg.json")
        val tmp = File(out.path + ".tmp")
        android.util.JsonWriter(tmp.bufferedWriter()).use { w ->
            w.beginObject(); w.name("source").value("epg-publica"); w.name("generated").value(now)
            w.name("programs").beginObject()
            for ((id, t) in merged) {
                w.name(id).beginArray()
                for (d in t.values) {
                    w.beginObject()
                    w.name("title").value(d.title); w.name("start").value(d.start); w.name("end").value(d.end)
                    d.image?.let { w.name("image").value(it) }
                    d.desc?.let { w.name("desc").value(if (it.length > 400) it.take(399) + "…" else it) }
                    d.pid?.let { w.name("pid").value(it) }
                    w.endObject()
                }
                w.endArray()
            }
            w.endObject(); w.endObject()
        }
        val ok = tmp.renameTo(out)
        if (ok) Prefs.setEpgRefreshedAt(c, now)
        android.util.Log.i("ZapTV-EPG", "epg.json actualizado: ${merged.size} canales, ok=$ok")
        return ok
    }

    /** Al arrancar: si epg.json tiene más de 6 h (o no existe), se actualiza en segundo plano. */
    fun refreshIfStale(c: Context) {
        val app = c.applicationContext
        Thread { // hilo propio: no bloquea las consultas de sinopsis (io)
            val f = File(ChannelStore.file(app).parentFile, "epg.json")
            val age = System.currentTimeMillis() - maxOf(if (f.exists()) f.lastModified() else 0L, Prefs.epgRefreshedAt(app))
            if (age > TTL) try { refreshEpg(app) } catch (e: Exception) { android.util.Log.w("ZapTV-EPG", "refresco: ${e.message}") }
        }.apply { priority = Thread.MIN_PRIORITY; start() }
    }

    private fun str(r: JsonReader): String = if (r.peek() == android.util.JsonToken.NULL) { r.nextNull(); "" } else r.nextString()

    private fun program(r: JsonReader): Detail {
        var s = 0L; var e = 0L; var t = ""; var d: String? = null; var pid: String? = null; var img: String? = null
        var flags: Int? = null; var series: String? = null
        r.beginObject()
        while (r.hasNext()) when (r.nextName()) {
            "startDate" -> s = str(r).toLongOrNull() ?: 0
            "endDate" -> e = str(r).toLongOrNull() ?: 0
            "name" -> t = str(r)
            "description" -> d = str(r).trim().ifBlank { null }
            "referenceProgramId" -> pid = str(r).ifBlank { null }
            "flags" -> flags = str(r).toIntOrNull()
            "seriesName" -> series = str(r).trim().ifBlank { null }
            "attachments" -> {
                r.beginArray()
                while (r.hasNext()) {
                    var n = ""; var v = ""
                    r.beginObject(); while (r.hasNext()) when (r.nextName()) { "name" -> n = str(r); "value" -> v = str(r); else -> r.skipValue() }; r.endObject()
                    if (img == null && v.isNotBlank() && (n == "COVER" || n.isEmpty())) img = v
                }
                r.endArray()
            }
            else -> r.skipValue()
        }
        r.endObject()
        return Detail(s, e, t, d, pid, img, flags, series)
    }

    /**
     * Último día con EPG pública hacia delante (0.8.9, guía): HEAD del primer tramo de 8 h de mañana en adelante hasta
     * el primer 404 (Orange publica ~7 días). Resultado (días desde hoy) en caché 6 h.
     */
    @Volatile private var lastDayAt = 0L
    @Volatile private var lastDayVal = -1
    fun lastDay(c: Context, cb: (Int) -> Unit) {
        if (lastDayVal >= 0 && System.currentTimeMillis() - lastDayAt < TTL) { cb(lastDayVal); return }
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            var n = 0
            val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
            for (d in 1..10) {
                val day = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, d) }.time
                val ok = try {
                    val conn = (URL(BASE + fmt.format(day) + "_8h_1.json").openConnection() as HttpURLConnection).apply {
                        requestMethod = "HEAD"; connectTimeout = 5000; readTimeout = 5000; instanceFollowRedirects = false
                        setRequestProperty("User-Agent", "ZapTV (uso personal)")
                    }
                    try { conn.responseCode == 200 } finally { conn.disconnect() }
                } catch (_: Exception) { false }
                if (!ok) break
                n = d
            }
            if (n > 0) { lastDayVal = n; lastDayAt = System.currentTimeMillis() }
            android.util.Log.i("ZapTV-Guia", "EPG pública hasta hoy+$n")
            main.post { cb(n) }
        }.apply { priority = Thread.MIN_PRIORITY; start() }
    }

    private fun download(url: String, out: File) {
        val u = URL(url)
        if (u.protocol != "https" || !u.host.endsWith(".orangetv.orange.es")) return
        val conn = (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000; readTimeout = 15000; instanceFollowRedirects = false
            setRequestProperty("User-Agent", "ZapTV (uso personal)")
        }
        try {
            if (conn.responseCode != 200) return
            val tmp = File(out.path + ".tmp")
            var total = 0L
            conn.inputStream.use { i -> tmp.outputStream().use { o ->
                val buf = ByteArray(16384)
                while (true) { val n = i.read(buf); if (n < 0) break; total += n; if (total > 12L * 1024 * 1024) { tmp.delete(); return }; o.write(buf, 0, n) }
            } }
            tmp.renameTo(out)
        } finally { conn.disconnect() }
    }
}
