package es.davidparamo.zaptv

import android.content.Context
import org.json.JSONObject
import java.io.File

/** desc = sinopsis; pid = referenceProgramId de Orange (para grabar). Ambos opcionales: epg.json antiguos no los traen. */
data class Program(val title: String, val startMs: Long, val endMs: Long, val image: String?, val desc: String? = null, val pid: String? = null) {
    fun airing(now: Long = System.currentTimeMillis()) = startMs <= now && now < endMs
}

/**
 * Programación "ahora / después" por canal desde epg.json (mismo directorio que channels.json).
 * Lo genera tools/dump_epg_stetho.py leyendo la tabla local program_v2 de la app de Orange en tu aparato
 * (sin llamar a las APIs de Orange). Es solo un fallback de "vista previa"; no hay vídeo en directo.
 */
object EpgStore {
    @Volatile private var cache: Map<String, List<Program>> = emptyMap()
    @Volatile private var cacheStamp = 0L

    private fun file(c: Context) = File(ChannelStore.file(c).parentFile, "epg.json")

    @Volatile private var checkedAt = 0L

    /** Precarga en segundo plano (arranque): el primer banner no parsea el JSON en el hilo de UI. */
    fun warm(c: Context) { try { load(c) } catch (_: Exception) {} }

    @Synchronized private fun load(c: Context): Map<String, List<Program>> {
        // El almacenamiento externo (FUSE) es lento en el decodificador: se comprueba el fichero como mucho cada 5 s.
        val t = android.os.SystemClock.elapsedRealtime()
        if (checkedAt != 0L && t - checkedAt < 5_000) return cache
        checkedAt = t
        val f = file(c)
        if (!f.exists()) { cache = emptyMap(); return cache }
        if (f.lastModified() == cacheStamp) return cache
        val out = HashMap<String, List<Program>>()
        try {
            val progs = JSONObject(f.readText()).optJSONObject("programs")
            progs?.keys()?.forEach { id ->
                val arr = progs.getJSONArray(id)
                val l = ArrayList<Program>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    l += Program(clean(o.optString("title")), ms(o.optLong("start")), ms(o.optLong("end")), o.optString("image", "").ifBlank { null },
                        o.optString("desc", "").ifBlank { null }, o.optString("pid", "").ifBlank { null })
                }
                out[id] = l.sortedBy { it.startMs }
            }
        } catch (_: Exception) {}
        cache = out; cacheStamp = f.lastModified()
        return out
    }

    /** "Mañaneros 360 - T1, E417: Mañaneros 360 - 19.11.2026" -> "Mañaneros 360". */
    fun clean(t: String) = t.replace(Regex("\\s+-\\s+T\\d+,\\s*E\\d+.*$"), "").trim()

    private fun ms(v: Long) = if (v < 100_000_000_000L) v * 1000 else v

    fun programs(c: Context, channelId: String): List<Program> = load(c)[channelId] ?: emptyList()

    /** (ahora, después) o nulls si no hay datos vigentes. */
    fun nowNext(c: Context, channelId: String, now: Long = System.currentTimeMillis()): Pair<Program?, Program?> {
        val l = load(c)[channelId] ?: return null to null
        val cur = l.firstOrNull { it.startMs <= now && now < it.endMs }
        val next = l.firstOrNull { it.startMs >= (cur?.endMs ?: now) }
        return cur to next
    }
}
