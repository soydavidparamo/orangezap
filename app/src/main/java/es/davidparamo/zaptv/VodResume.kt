package es.davidparamo.zaptv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 0.8.22: fila «En curso» del VOD (propuesta Figma 53-1690 / 53-1779 / 53-1868). Guarda en el aparato (SharedPreferences
 * privadas, nada sale de él) las películas a medias y las series empezadas: una entrada por película y una por serie
 * (el último episodio visto). Se guarda al salir del reproductor si se ha visto al menos 1 min y quedan más de 3 min
 * (o del 5 % final); si se ha llegado al final, la entrada se quita. Máximo 30 entradas, la más reciente primero.
 */
object VodResume {
    private const val FILE = "zaptv_vod"
    private const val KEY = "enCurso"
    private const val MAX = 30
    const val MIN_WATCHED_MS = 60_000L

    data class Entry(
        val key: String, val section: Char, val videoId: String, val title: String, val series: String, val episode: String,
        val image: String?, val services: List<String>, val posMs: Long, val durMs: Long, val at: Long,
    ) {
        val leftMs get() = (durMs - posMs).coerceAtLeast(0)
        val fraction get() = if (durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
    }

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun all(c: Context): List<Entry> {
        val arr = try { JSONArray(sp(c).getString(KEY, "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { o ->
            try {
                val svc = o.optJSONArray("svc")
                Entry(o.getString("key"), o.optString("sec", "C").firstOrNull() ?: 'C', o.getString("id"), o.optString("title"),
                    o.optString("series"), o.optString("episode"), o.optString("img").ifBlank { null },
                    if (svc == null) emptyList() else (0 until svc.length()).map { svc.optString(it) },
                    o.optLong("pos"), o.optLong("dur"), o.optLong("at"))
            } catch (_: Exception) { null }
        }.sortedByDescending { it.at }
    }

    fun forSection(c: Context, s: Char) = all(c).filter { it.section == s }

    /** Posición guardada del vídeo [videoId] (para reanudar), o 0. */
    fun positionOf(c: Context, videoId: String): Long = all(c).firstOrNull { it.videoId == videoId }?.posMs ?: 0L

    /** Guarda o quita la entrada según lo visto. */
    fun update(c: Context, e: Entry) {
        val list = all(c).filter { it.key != e.key }.toMutableList()
        val tail = maxOf(180_000L, e.durMs / 20)
        if (e.durMs > 0 && e.posMs >= MIN_WATCHED_MS && e.posMs < e.durMs - tail) list.add(0, e)
        save(c, list.take(MAX))
    }

    /** Quita el vídeo de «En curso» (0.8.23: el título ya no está en el catálogo y «En curso» llevaba a un error). */
    fun remove(c: Context, videoId: String) { save(c, all(c).filter { it.videoId != videoId }) }

    private fun save(c: Context, list: List<Entry>) {
        val arr = JSONArray()
        for (e in list) arr.put(JSONObject().apply {
            put("key", e.key); put("sec", e.section.toString()); put("id", e.videoId); put("title", e.title)
            put("series", e.series); put("episode", e.episode); put("img", e.image ?: ""); put("svc", JSONArray(e.services))
            put("pos", e.posMs); put("dur", e.durMs); put("at", e.at)
        })
        sp(c).edit().putString(KEY, arr.toString()).apply()
    }

    /** "Quedan 1 h 4 min" / "Quedan 38 min". */
    fun leftLabel(ms: Long): String {
        val m = ((ms + 59_999) / 60_000).toInt()
        return if (m >= 60) "Quedan ${m / 60} h ${m % 60} min" else "Quedan $m min"
    }
}
