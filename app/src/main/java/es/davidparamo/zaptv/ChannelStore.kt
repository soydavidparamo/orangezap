package es.davidparamo.zaptv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Channel(
    val id: String,
    val name: String,
    val lcn: Int?,
    val favorite: Boolean,
    val logo: String? = null, // ruta relativa (se resuelve con imageBase) o URL https completa
    val source: String? = null, // channel_v2.source_type: "IP" (multicast IPTV) | "MPEGDash" | "HLS" (OTT)
    val orangeLcn: Int? = null, // 0.8.14: número de Orange cuando OrangeZap lo renumera (se guarda este, no el propio)
) {
    val usable get() = id.isNotBlank()
    /** OTT: el input de Sagemcom no lo reproduce; solo la app de Orange (su sesión y DRM). */
    val ott get() = source != null && !source.equals("IP", ignoreCase = true)
}

/**
 * Mapa de canales en un JSON editable:
 *   /sdcard/Android/data/es.davidparamo.zaptv/files/channels.json
 * (editable con `adb push`; si no hay almacenamiento externo, usa filesDir).
 */
object ChannelStore {
    const val FILE_NAME = "channels.json"

    fun file(c: Context): File {
        val dir = c.getExternalFilesDir(null) ?: c.filesDir
        return File(dir, FILE_NAME)
    }

    @Volatile private var cache: List<Channel>? = null
    @Volatile private var cacheStamp = 0L

    /** Lectura con caché por fecha/tamaño del fichero (antes se parseaba el JSON entero en cada llamada). */
    @Volatile private var checkedAt = 0L

    fun load(c: Context): List<Channel> {
        // stat en almacenamiento externo (FUSE) cuesta: con caché válida se comprueba el fichero como mucho cada 3 s
        val now = android.os.SystemClock.elapsedRealtime()
        cache?.let { if (now - checkedAt < 3_000) return it }
        checkedAt = now
        val f = file(c)
        if (!f.exists()) seed(c, f)
        val stamp = f.lastModified() * 31 + f.length()
        cache?.let { if (stamp == cacheStamp) return it }
        return try {
            parse(f.readText()).also { cache = it; cacheStamp = stamp }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun seed(c: Context, f: File) {
        try {
            f.parentFile?.mkdirs()
            c.assets.open("channels.sample.json").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        } catch (_: Exception) {
        }
    }

    /**
     * 0.8.14 (David): numeración propia de OrangeZap, solo en la app (no cambia la de Orange ni el fichero):
     * La Séptima → 7, Telemadrid → 8, LaOtra → 9, Déjate de historias TV → 10. Por nombre normalizado.
     */
    private val OWN_LCN = mapOf("laseptima" to 7, "telemadrid" to 8, "telemadridhd" to 8, "laotra" to 9, "dejatedehistoriastv" to 10, "dejatedehistorias" to 10)

    fun normName(n: String): String =
        java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^a-z0-9]"), "")

    fun renumber(name: String, lcn: Int?): Int? = OWN_LCN[normName(name)] ?: lcn

    fun parse(text: String): List<Channel> {
        val arr: JSONArray = JSONObject(text).optJSONArray("channels") ?: return emptyList()
        val out = ArrayList<Channel>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += Channel(
                id = o.optString("id", "").trim(),
                name = o.optString("name", "?"),
                lcn = renumber(o.optString("name", ""), if (o.has("lcn") && !o.isNull("lcn")) o.optInt("lcn") else null),
                orangeLcn = if (o.has("lcn") && !o.isNull("lcn")) o.optInt("lcn") else null,
                favorite = o.optBoolean("favorite", false),
                logo = o.optString("logo", "").ifBlank { null },
                source = o.optString("source", "").ifBlank { null },
            )
        }
        return out
    }

    /** Base de imágenes de Orange (ApiUrlManager/ConstAndValues.IMAGE de la app). Editable en channels.json. */
    const val DEFAULT_IMAGE_BASE = "https://stb.orangetv.orange.es/stb/api/rtv/v1/images/"

    @Volatile private var baseCache: String? = null
    @Volatile private var baseAt = 0L

    fun imageBase(c: Context): String {
        val t = android.os.SystemClock.elapsedRealtime()
        baseCache?.let { if (t - baseAt < 30_000) return it }
        val v = try {
            JSONObject(file(c).readText()).optString("imageBase", DEFAULT_IMAGE_BASE).ifBlank { DEFAULT_IMAGE_BASE }
        } catch (_: Exception) { DEFAULT_IMAGE_BASE }
        baseCache = v; baseAt = t
        return v
    }

    /** Misma regla que getPlatformImageUrl de Orange: si no empieza por https, se antepone la base. */
    fun resolveImage(c: Context, path: String?): String? {
        if (path.isNullOrBlank()) return null
        val u = if (path.startsWith("https")) path else imageBase(c) + path
        return u.replace(Regex("(?<!:)//+"), "/")
    }

    fun save(c: Context, channels: List<Channel>) {
        val f = file(c)
        // Conserva los campos desconocidos del fichero (p. ej. _comment) si existe.
        val root = try { JSONObject(f.readText()) } catch (_: Exception) { JSONObject().put("version", 1) }
        val arr = JSONArray()
        for (ch in channels) {
            arr.put(JSONObject().apply {
                put("id", ch.id)
                put("name", ch.name)
                (ch.orangeLcn ?: ch.lcn)?.let { put("lcn", it) } // la numeración de Orange no se toca en el fichero
                put("favorite", ch.favorite)
                if (ch.logo != null) put("logo", ch.logo)
                if (ch.source != null) put("source", ch.source) // 0.8.0 y anteriores lo perdían al guardar: los OTT pasaban a "IPTV"
            })
        }
        root.put("channels", arr)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(root.toString(2))
        if (!tmp.renameTo(f)) { f.writeText(tmp.readText()); tmp.delete() }
        cache = channels; cacheStamp = f.lastModified() * 31 + f.length()
        favVersion++
    }

    /** Sube cada vez que cambian los favoritos (las vistas reutilizadas comparan este número para refrescarse). */
    @Volatile var favVersion = 0; private set

    fun isFavorite(c: Context, id: String) = load(c).any { it.id == id && it.favorite }

    /** Alterna el favorito de un canal por id; devuelve el estado nuevo. */
    fun toggleFavorite(c: Context, id: String): Boolean {
        val l = load(c).toMutableList()
        val i = l.indexOfFirst { it.id == id }
        if (i < 0) return false
        val v = !l[i].favorite
        l[i] = l[i].copy(favorite = v)
        save(c, l)
        return v
    }

    fun setFavorite(c: Context, index: Int, fav: Boolean) {
        val l = load(c).toMutableList()
        if (index in l.indices) {
            l[index] = l[index].copy(favorite = fav)
            save(c, l)
        }
    }

    /** Favoritos por número de canal (dial), como la lista de Orange. */
    fun favorites(c: Context) = load(c).filter { it.favorite }.sortedBy { it.lcn ?: Int.MAX_VALUE }

    fun recents(c: Context): List<Channel> {
        val all = load(c).associateBy { it.id }
        return Prefs.recents(c).mapNotNull { all[it] }
    }
}
