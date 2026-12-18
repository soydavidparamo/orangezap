package es.davidparamo.zaptv

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class OrangeException(msg: String) : Exception(msg)

/** Datos de reproducción de un canal OTT (GetLivePlayingInfo). */
data class OttPlayback(val url: String, val token: String?, val sourceType: String)

/** 0.8.18: elemento del catálogo bajo demanda. kind: 'M' película/vídeo, 'S' serie, 'H' subcategoría, 'E' episodio. */
data class VodItem(
    val kind: Char, val id: String, val title: String, val desc: String = "", val year: Int = 0, val durMin: Int = 0,
    val poster: String? = null, val land: String? = null, val provider: String = "", val genre: String = "",
    val rating: String = "", val season: Int = 0, val episode: Int = 0,
    /** Servicios (securityGroups tipo Service) que dan acceso: se comparan con los SVOD contratados. */
    val services: List<String> = emptyList(),
)

data class VodPlayback(val url: String, val token: String?, val licenseUrl: String?, val mime: String?)

/** Canal según la API de Orange (GetChannelList), por externalChannelId (= channel_v2.id de ZapTV). */
data class OttChannelInfo(
    val id: String, val number: Int?, val name: String, val sourceType: String,
    val externalUrl: String?, val bpkioServiceId: String?, val das: Boolean = false,
    /** Catch-up (Últimos 7 días) según la lista de canales, si Orange lo indica de forma explícita; null = no consta. */
    val catchup: Boolean? = null,
) {
    /** HLS externo en abierto (canales FAST como Runtime): no son emisiones de Orange, sin catch-up. */
    val externalHls get() = sourceType.equals("HLS", true) && externalUrl != null
    /** Igual que el addon: IP (multicast) y DVB-SI no son OTT; el resto (MPEGDash, HLS, SS...) sí. */
    val ott get() = !sourceType.equals("IP", true) && !sourceType.equals("DVB-SI", true)
}

/**
 * Port a Kotlin de la parte de directo del addon de Kodi plugin.video.orange.spain (Paco8, LGPL-2.1):
 * login web (pc.orangetv.orange.es/pc/api), lista de terminales, registro de un terminal PROPIO SmartTV_Android,
 * lista de canales y GetLivePlayingInfo con casToken para la licencia Widevine.
 * Solo habla con hosts *.orangetv.orange.es por https.
 */
class OrangeApi(context: Context) {
    private val c = context.applicationContext

    companion object {
        /** 0.9.1.2: aviso único para Grabar sin cuenta ZapTV (la sesión del deco no sirve para nPVR). */
        const val RECORD_LOGIN_MSG = "Para grabar, inicia sesión de Orange TV en Ajustes de ZapTV"
        const val TAG = "ZapTV-OTT"
        const val API_URL = "https://pc.orangetv.orange.es/pc/api/"
        const val API_RTV = API_URL + "rtv/v1/"
        const val API_RECO = API_URL + "reco/v1/"
        const val REGISTER_URL = "https://smarttv.orangetv.orange.es/stb/api/rtv/v1/RegisterTerminal"
        const val LICENSE_URL = "https://pc.orangetv.orange.es/pc/api/rtv/v1/widevinedrm"
        const val DEVICE_TYPE = "SmartTV_Android"
        const val COOKIE_MAX_AGE = 60 * 60_000L // el addon reutiliza la cookie 60 min
        const val UA = "Mozilla/5.0 (X11; Linux x86_64; rv:141.0) Gecko/20100101 Firefox/141.0"

        val HEADERS = mapOf(
            "Accept" to "application/json, text/plain, */*",
            "Accept-Language" to "es-ES,es;q=0.9",
            "Origin" to "https://orangetv.orange.es",
            "Referer" to "https://orangetv.orange.es/",
            "Sec-Fetch-Dest" to "empty",
            "Sec-Fetch-Mode" to "cors",
            "Sec-Fetch-Site" to "same-site",
            "User-Agent" to UA,
        )

        /** Filtro de hosts de la API/licencia: solo https y *.orangetv.orange.es. */
        fun allowedApiHost(u: URL) = u.protocol == "https" && (u.host == "orangetv.orange.es" || u.host.endsWith(".orangetv.orange.es"))

        /** Certificado de servicio Widevine que usa el addon (cert_license_widevine_com). */
        const val SERVICE_CERT_B64 =
            "CsECCAMSEBcFuRfMEgSGiwYzOi93KowYgrSCkgUijgIwggEKAoIBAQCZ7Vs7Mn2rXiTvw7YqlbWY" +
            "UgrVvMs3UD4GRbgU2Ha430BRBEGtjOOtsRu4jE5yWl5KngeVKR1YWEAjp+GvDjipEnk5MAhhC28V" +
            "jIeMfiG/+/7qd+EBnh5XgeikX0YmPRTmDoBYqGB63OBPrIRXsTeo1nzN6zNwXZg6IftO7L1KEMpH" +
            "SQykfqpdQ4IY3brxyt4zkvE9b/tkQv0x4b9AsMYE0cS6TJUgpL+X7r1gkpr87vVbuvVk4tDnbNfF" +
            "XHOggrmWEguDWe3OJHBwgmgNb2fG2CxKxfMTRJCnTuw3r0svAQxZ6ChD4lgvC2ufXbD8Xm7fZPvT" +
            "CLRxG88SUAGcn1oJAgMBAAE6FGxpY2Vuc2Uud2lkZXZpbmUuY29tEoADrjRzFLWoNSl/JxOI+3u4" +
            "y1J30kmCPN3R2jC5MzlRHrPMveoEuUS5J8EhNG79verJ1BORfm7BdqEEOEYKUDvBlSubpOTOD8S/" +
            "wgqYCKqvS/zRnB3PzfV0zKwo0bQQQWz53ogEMBy9szTK/NDUCXhCOmQuVGE98K/PlspKkknYVeQr" +
            "OnA+8XZ/apvTbWv4K+drvwy6T95Z0qvMdv62Qke4XEMfvKUiZrYZ/DaXlUP8qcu9u/r6DhpV51Wj" +
            "x7zmVflkb1gquc9wqgi5efhn9joLK3/bNixbxOzVVdhbyqnFk8ODyFfUnaq3fkC3hR3f0kmYgI41" +
            "sljnXXjqwMoW9wRzBMINk+3k6P8cbxfmJD4/Paj8FwmHDsRfuoI6Jj8M76H3CTsZCZKDJjM3BQQ6" +
            "Kb2m+bQ0LMjfVDyxoRgvfF//M/EEkPrKWyU2C3YBXpxaBquO4C8A0ujVmGEEqsxN1HX9lu6c5OMm" +
            "8huDxwWFd7OHMs3avGpr7RP7DUnTikXrh6X0"

        @Volatile private var channelCache: Map<String, OttChannelInfo>? = null
        /** Lista de canales ya cargada (sin red): para marcar en la interfaz los canales sin catch-up. */
        fun cachedChannel(id: String): OttChannelInfo? = channelCache?.get(id)
        @Volatile private var keysLogged = false
        @Volatile var cuLogged = false
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    }

    private class Resp(val code: Int, val body: String, val setCookies: List<String>)

    private fun http(url: String, cookie: String?, post: String? = null, extra: Map<String, String> = emptyMap()): Resp {
        val u = URL(url)
        if (!allowedApiHost(u)) throw OrangeException("Host no permitido: ${u.host}")
        val conn = (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 12000; instanceFollowRedirects = true; useCaches = false
            HEADERS.forEach { (k, v) -> setRequestProperty(k, v) }
            extra.forEach { (k, v) -> setRequestProperty(k, v) }
            if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
            if (post != null) {
                requestMethod = "POST"; doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                outputStream.use { it.write(post.toByteArray()) }
            }
        }
        try {
            val code = conn.responseCode
            val body = (if (code in 200..399) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            val sc = conn.headerFields.entries.filter { it.key.equals("Set-Cookie", true) }.flatMap { it.value }
            return Resp(code, body, sc)
        } finally { conn.disconnect() }
    }

    private fun json(r: Resp, what: String, check: Boolean = true): JSONObject {
        val o = try { JSONObject(r.body) } catch (_: Exception) {
            throw OrangeException("$what: respuesta no válida (HTTP ${r.code})")
        }
        val resp = o.optJSONObject("response")
        if (check && resp != null && resp.optString("status") == "FAILURE")
            throw OrangeException("$what: ${resp.optString("message").ifBlank { "error" }}")
        return o
    }

    private fun identity(msg: String) = Regex("identity=(.*)").find(msg)?.groupValues?.get(1) ?: ""

    // ---------------- sesión ----------------

    /** Login como el addon: Login rtv (POST) -> Login reco -> perfil -> cookie de GetHouseholdSubscribedChannelList. */
    fun login(user: String, pass: String): String {
        var username = user.trim()
        if ('@' in username) username = "Orange.$username"
        val r1 = http(API_RTV + "Login?client=json&username=" + enc(username), null, "username=${enc(username)}&password=${enc(pass)}")
        val d1 = json(r1, "Login", check = false)
        val resp1 = d1.optJSONObject("response")
        if (resp1?.optString("status") != "SUCCESS")
            throw OrangeException("Usuario o contraseña incorrectos" + (resp1?.optString("message")?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""))
        val initial = "timestamp=" + d1.optJSONObject("metadata")?.opt("timestamp") + "; identity=" + identity(resp1.optString("message")) + "; "

        val d2 = json(http(API_RECO + "Login?client=json", initial), "Login reco", check = false)
        if (d2.optJSONObject("response")?.optString("status") != "SUCCESS") throw OrangeException("Login reco fallido")
        var cookie = initial + "compass-identity=" + identity(d2.getJSONObject("response").optString("message"))

        var profile = OrangeAccount.profile(c)
        if (profile == null) {
            val pl = json(http(API_RECO + "GetProfileList?client=json", cookie), "Perfiles").optJSONArray("response")
            if (pl != null && pl.length() > 0) { profile = pl.getJSONObject(0).opt("id").toString(); OrangeAccount.setProfile(c, profile) }
        }
        if (profile != null) {
            val d3 = json(http(API_RECO + "Login?client=json&profile_id=" + enc(profile), cookie), "Login perfil", check = false)
            if (d3.optJSONObject("response")?.optString("status") != "SUCCESS") throw OrangeException("Login de perfil fallido")
            cookie = initial + "compass-identity=" + identity(d3.getJSONObject("response").optString("message"))
        }
        // Parte de la cookie que llega en la cabecera de la lista de canales contratados.
        val r4 = http(API_RTV + "GetHouseholdSubscribedChannelList?client=json", cookie)
        val extra = r4.setCookies.mapNotNull { it.substringBefore(';').trim().takeIf { s -> '=' in s } }.joinToString("; ")
        if (extra.isNotBlank()) cookie = "$extra; $cookie"
        OrangeAccount.setCookie(c, cookie)
        return cookie
    }

    fun cookie(forceNew: Boolean = false): String {
        // 0.9.1 KAON: la identidad es la sesión del propio deco (OrangeCheckService), no la cuenta ZapTV.
        // Así funcionan Bouquets/GetChannelList (URL de los HLS externos), U7D y "desde el principio". Infinity: sin cambios.
        if (Deco.isKaon) {
            try { return KaonOrangeCheck.cookie(c, forceNew) } catch (e: Exception) {
                if (!OrangeAccount.configured(c)) throw OrangeException("KAON: sin sesión del deco (" + (e.message ?: e.javaClass.simpleName) + ")")
                Log.w(TAG, "KAON sesión deco falló (" + (e.message ?: e.javaClass.simpleName) + "); respaldo cuenta ZapTV")
            }
        }
        if (!forceNew) OrangeAccount.cookie(c, COOKIE_MAX_AGE)?.let { return it }
        val u = OrangeAccount.user(c); val p = OrangeAccount.pass(c)
        if (u.isNullOrBlank() || p.isNullOrBlank()) throw OrangeException("Inicia sesión en Ajustes > Cuenta Orange TV")
        return login(u, p)
    }

    /** 0.9.1.2 (B35): cookie SOLO de la cuenta ZapTV (login de Ajustes), nunca la sesión del deco. nPVR la exige. */
    fun accountCookie(forceNew: Boolean = false): String {
        if (!forceNew) OrangeAccount.cookie(c, COOKIE_MAX_AGE)?.let { return it }
        val u = OrangeAccount.user(c); val p = OrangeAccount.pass(c)
        if (u.isNullOrBlank() || p.isNullOrBlank()) throw OrangeException(RECORD_LOGIN_MSG)
        return login(u, p)
    }

    private fun getJsonAccount(url: String, what: String): JSONObject {
        return try { json(http(url, accountCookie()), what) } catch (e: OrangeException) {
            if (e.message == RECORD_LOGIN_MSG) throw e
            Log.w(TAG, "${what} (cuenta) falló (${e.message}); reintento con sesión nueva")
            json(http(url, accountCookie(forceNew = true)), what)
        }
    }

    /** GET con la cookie; si la sesión ha caducado, se repite una vez con login nuevo. */
    private fun getJson(url: String, what: String): JSONObject {
        return try { json(http(url, cookie()), what) } catch (e: OrangeException) {
            Log.w(TAG, "$what falló (${e.message}); reintento con sesión nueva")
            json(http(url, cookie(forceNew = true)), what)
        }
    }

    // ---------------- dispositivo propio ----------------

    data class Terminal(val serial: String, val name: String, val type: String)

    fun terminals(): List<Terminal> {
        val arr = getJson(API_RTV + "GetTerminalList?client=json", "Terminales").optJSONObject("response")?.optJSONArray("terminals") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val t = arr.getJSONObject(i)
            Terminal(t.optString("serialNumber"), t.optString("name"), t.optJSONObject("model")?.optString("externalId") ?: "")
        }
    }

    /**
     * Garantiza que el terminal PROPIO de ZapTV existe en la cuenta y devuelve su serie. A diferencia del
     * get_preferred_device del addon, nunca elige un terminal existente que no sea el de ZapTV.
     */
    fun ensureDevice(): String {
        val serial = OrangeAccount.serial(c)
        val list = terminals()
        if (list.any { it.serial == serial }) { OrangeAccount.setDeviceRegistered(c, true); return serial }
        if (list.size >= 5) throw OrangeException("Tu cuenta ya tiene ${list.size} dispositivos (máx. 5). Libera uno en orangetv.orange.es > Dispositivos y vuelve a iniciar sesión")
        val name = "ZapTV $DEVICE_TYPE"
        val url = REGISTER_URL + "?client=json&serial_number=${enc(serial)}&name=${enc(name)}&model_external_id=$DEVICE_TYPE"
        json(http(url, cookie()), "Registro de dispositivo")
        if (terminals().none { it.serial == serial }) throw OrangeException("No se pudo registrar el dispositivo ZapTV")
        OrangeAccount.setDeviceRegistered(c, true)
        Log.i(TAG, "dispositivo ZapTV registrado (${serial.take(12)}…)")
        return serial
    }

    // ---------------- canales ----------------

    private fun cacheFile() = File(c.filesDir, "orange_channels.json")

    fun channels(force: Boolean = false): Map<String, OttChannelInfo> {
        if (!force) channelCache?.let { return it }
        val f = cacheFile()
        val text = if (!force && f.exists() && System.currentTimeMillis() - f.lastModified() < 24 * 3600_000L) f.readText() else {
            val bq = getJson(API_RTV + "GetHouseholdBouquetList?client=json", "Bouquets").optJSONArray("response")
                ?: throw OrangeException("Sin bouquet")
            val bouquet = bq.getJSONObject(0).opt("id").toString()
            val t = getJson(API_RTV + "GetChannelList?client=json&bouquet_id=${enc(bouquet)}&model_external_id=$DEVICE_TYPE&filter_unsupported_channels=true", "Canales").toString()
            f.writeText(t); t
        }
        val arr = JSONObject(text).optJSONArray("response") ?: JSONArray()
        val out = HashMap<String, OttChannelInfo>()
        for (i in 0 until arr.length()) {
            val d = arr.getJSONObject(i)
            var ext: String? = null; var bpk: String? = null; var das = false
            val ef = d.optJSONArray("extrafields") ?: JSONArray()
            for (k in 0 until ef.length()) {
                val f2 = ef.getJSONObject(k)
                try {
                    when (f2.optString("name")) {
                        "externalStreamingUrl" -> {
                            val p = JSONObject(f2.optString("value"))
                            ext = p.optString("externalURL").ifBlank { null }
                            val pp = p.optJSONObject("params")?.optJSONObject("providerParams")?.optString("provider_channel_params")
                            if (ext != null && !pp.isNullOrBlank()) ext += "?$pp"
                        }
                        // Como el addon: bpkio_serviceid es un objeto {"live": "..."}; solo se usa su "live" y solo si channelDAS=true.
                        // (0.7.x/0.8.0 lo leían con optString: con un objeto metía el JSON entero en la URL del manifiesto.)
                        "channelDASContextParameters" -> {
                            val v = JSONObject(f2.optString("value")).opt("bpkio_serviceid")
                            bpk = when (v) {
                                is JSONObject -> v.optString("live").ifBlank { null }
                                is String -> v.takeIf { it.isNotBlank() && !it.trimStart().startsWith("{") }
                                else -> null
                            }
                        }
                        "channelDAS" -> das = f2.optString("value").equals("true", true)
                    }
                } catch (_: Exception) {}
            }
            val id = d.optString("externalChannelId")
            // Diagnóstico U7D (una vez): qué campos trae la lista de canales y si alguno habla de catch-up
            var cu: Boolean? = null
            val it0 = d.keys()
            val names = ArrayList<String>()
            while (it0.hasNext()) { val k = it0.next(); names += k; if (Regex("(?i)catch.?up").containsMatchIn(k)) cu = d.optBoolean(k) }
            for (k in 0 until ef.length()) {
                val f2 = ef.optJSONObject(k) ?: continue
                val n = f2.optString("name")
                if (Regex("(?i)catch.?up").containsMatchIn(n)) cu = f2.optString("value").let { v -> v.equals("true", true) || v == "1" }
            }
            if (!keysLogged && (id == "1010" || id == "1011")) {
                keysLogged = true
                Log.i("ZapTV-U7D", "GetChannelList $id: campos=${names.joinToString(",")} extrafields=${(0 until ef.length()).joinToString(",") { ef.optJSONObject(it)?.optString("name").orEmpty() }} catchup=$cu")
            }
            out[id] = OttChannelInfo(id, if (d.has("number")) d.optInt("number") else null, d.optString("name"), d.optString("sourceType"), ext, bpk, das, cu)
        }
        channelCache = out
        if (!cuLogged) {
            cuLogged = true
            val v = out.values
            Log.i("ZapTV-U7D", "catch-up explícito por canal (U7DAssets no cuenta: no indica catch-up): sí=${v.count { it.catchup == true }} no=${v.filter { it.catchup == false }.joinToString(",") { it.id }} sin dato=${v.count { it.catchup == null }}")
        }
        return out
    }

    // ---------------- reproducción ----------------

    /** GetLivePlayingInfo con casToken para el terminal propio (como get_tv_playback_url del addon). */
    /**
     * "Grabar programa" (nPVR en la nube), como order_recording del addon: GetExtendedProgram -> OrderRecording.
     * 0.9.1.2 (B35): SIEMPRE con la cuenta ZapTV (login de Ajustes). r908: con la sesión del deco KAON Orange responde
     * «Got request without identification cookie. Please login.», así que la sesión del deco no sirve para grabar.
     */
    fun orderRecording(programExternalId: String): String {
        val ext = getJsonAccount(API_RTV + "GetExtendedProgram?client=json&program_external_id=${enc(programExternalId)}", "Programa")
        val id = ext.optJSONObject("response")?.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            ?: throw OrangeException("Programa: Orange no devolvió el identificador")
        val r = getJsonAccount(API_RTV + "OrderRecording?client=json&program_id=${enc(id)}&recursive=false&allow_scheduling_over_quota=false", "Grabación")
        return r.optJSONObject("response")?.optString("message").orEmpty()
    }

    /** [programId] (referenceProgramId de la EPG) = "desde el principio" del programa en emisión: el mismo
     *  GetLivePlayingInfo con time_shifting_service=catchup&program_external_id (get_tv_playback_url_start del addon). */
    fun livePlayback(channelId: String, programId: String? = null): OttPlayback {
        // 0.9.1: en KAON reutilizar la sesión del deco (OrangeCheckService) antes que la cuenta ZapTV.
        if (Deco.isKaon) {
            try {
                return KaonOrangeCheck.livePlayback(c, channelId, programId)
            } catch (e: Exception) {
                Log.w(TAG, "KAON sesión deco falló (" + (e.message ?: e.javaClass.simpleName) + "); respaldo cuenta ZapTV")
            }
        }
        val serial = OrangeAccount.serial(c)
        val extra = if (programId != null) "&time_shifting_service=catchup&program_external_id=" + enc(programId) else ""
        val d = getJson(API_RTV + "GetLivePlayingInfo?client=json&include_cas_token=true" + extra + "&channel_external_id=" + enc(channelId) + "&serial_number=" + enc(serial), "Reproducción")
        val r = d.optJSONObject("response") ?: throw OrangeException("Reproducción: respuesta vacía")
        val url = r.optString("playingUrl").ifBlank { throw OrangeException("Reproducción: sin URL") }
        return OttPlayback(url, r.optString("casToken").ifBlank { null }, r.optString("sourceType"))
    }
    /** Petición de licencia Widevine: POST del challenge a widevinedrm?token=casToken (cabeceras del addon). */
    fun license(token: String, challenge: ByteArray): ByteArray {
        val u = URL("$LICENSE_URL?token=" + enc(token))
        if (!allowedApiHost(u)) throw OrangeException("Host de licencia no permitido")
        val conn = (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 12000; requestMethod = "POST"; doOutput = true
            HEADERS.forEach { (k, v) -> setRequestProperty(k, v) }
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Content-Type", "application/octet-stream")
            outputStream.use { it.write(challenge) }
        }
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            if (code !in 200..299) throw OrangeException("Licencia HTTP $code: " + String(body).take(200))
            return body
        } finally { conn.disconnect() }
    }

    // ---------------- 0.8.16: sonda VOD (solo lectura) ----------------
    /**
     * Prueba de solo lectura del catálogo bajo demanda con la sesión PROPIA de OrangeZap (cookie de su login y su
     * dispositivo SmartTV_Android): GetUnifiedList de una categoría (como get_category_list del addon) y un nivel de
     * subcategorías. No reproduce, no alquila, no compra. Registra en ZapTV-VOD un resumen sin datos personales.
     */
    fun vodProbe(rootIds: List<String>) {
        val T = "ZapTV-VOD"
        for (id in rootIds) {
            try {
                val t0 = System.currentTimeMillis()
                val arr = getJson(API_RTV + "GetUnifiedList?client=json&external_category_id=${enc(id)}&statuses=published&definitions=SD;HD", "VOD $id").optJSONArray("response") ?: JSONArray()
                val byT = HashMap<String, Int>(); var subs = 0; var withImg = 0
                val sample = ArrayList<String>(); val heads = ArrayList<Pair<String, String>>()
                for (i in 0 until arr.length()) {
                    val d = arr.optJSONObject(i) ?: continue
                    val tpl = d.optString("template"); byT[tpl] = (byT[tpl] ?: 0) + 1
                    val name = when (tpl) { "SeriesFolder" -> d.optJSONObject("tvShowSeries")?.optString("name") ?: ""; else -> d.optString("name") }
                    if (tpl == "Heading" || tpl == "Members") heads += d.optString("externalId") to name
                    val att = (if (tpl == "SeriesFolder") d.optJSONObject("tvShowSeries")?.optJSONArray("attachments") else d.optJSONArray("attachments"))
                    if (att != null && att.length() > 0) withImg++
                    val sg = d.optJSONArray("securityGroups"); if (sg != null && sg.length() > 0) subs++
                    if (sample.size < 6 && tpl != "Heading" && tpl != "Members") sample += "$tpl:«$name»${d.optString("contentProvider").takeIf { it.isNotBlank() }?.let { " [$it]" } ?: ""}"
                }
                Log.i(T, "categoría $id: ${arr.length()} elementos en ${System.currentTimeMillis() - t0} ms · tipos=$byT · con carátula=$withImg · con securityGroups=$subs")
                if (sample.isNotEmpty()) Log.i(T, "  ejemplos: ${sample.joinToString(" | ")}")
                if (heads.isNotEmpty()) Log.i(T, "  subcategorías: ${heads.take(12).joinToString(" | ") { "${it.first}=«${it.second}»" }}")
                heads.take(3).forEach { (hid, hname) ->
                    try {
                        val a2 = getJson(API_RTV + "GetUnifiedList?client=json&external_category_id=${enc(hid)}&statuses=published&definitions=SD;HD", "VOD $hid").optJSONArray("response") ?: JSONArray()
                        val names = (0 until minOf(a2.length(), 4)).mapNotNull { j -> a2.optJSONObject(j)?.let { it.optString("template") + ":«" + (it.optJSONObject("tvShowSeries")?.optString("name") ?: it.optString("name")) + "»" } }
                        Log.i(T, "  · $hid «$hname»: ${a2.length()} elementos · ${names.joinToString(" | ")}")
                    } catch (e: Exception) { Log.w(T, "  · $hid: ${e.message}") }
                }
            } catch (e: Exception) { Log.w(T, "categoría $id: ${e.javaClass.simpleName}: ${e.message}") }
        }
    }

    // ---------------- 0.8.18: catálogo bajo demanda (solo lectura + GetVideoPlayingInfo) ----------------
    private val vodDir get() = File(c.cacheDir, "vod").apply { mkdirs() }

    /** GET con caché en disco (cacheDir/vod, 6 h): el catálogo cambia poco y así no se pide en cada apertura. */
    private fun cachedJson(key: String, url: String, what: String, maxAgeMs: Long = 6 * 3_600_000L): JSONObject {
        val f = File(vodDir, key.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".json")
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < maxAgeMs) try { return JSONObject(f.readText()) } catch (_: Exception) {}
        val o = getJson(url, what)
        try { f.writeText(o.toString()) } catch (_: Exception) {}
        return o
    }

    /** Imágenes de Orange (como get_art del addon): VERTICAL = cartel 2:3; cover_16_9 / cover_4_3 = apaisada. */
    private fun art(att: JSONArray?): Pair<String?, String?> {
        if (att == null) return null to null
        var poster: String? = null; var land: String? = null; var thumb: String? = null
        for (i in 0 until att.length()) {
            val a = att.optJSONObject(i) ?: continue
            val v = a.optString("value").ifBlank { null } ?: continue
            val u = if (v.startsWith("https")) v else API_RTV + "images" + (if (v.startsWith("/")) v else "/$v")
            when (a.optString("name")) {
                "VERTICAL" -> poster = poster ?: u
                "cover_16_9", "HORIZONTAL", "COVER_16_9", "BACKGROUND", "background" -> land = land ?: u
                "cover_4_3", "COVER5_1", "APP_SLSHOW_3" -> thumb = thumb ?: u
            }
        }
        return (poster ?: thumb ?: land) to (land ?: thumb ?: poster)
    }

    private fun svc(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        .filter { it.optString("type").equals("Service", true) }.map { it.optString("externalId") }.filter { it.isNotBlank() }

    /** SVOD contratados por el hogar (GetHouseholdServiceList, solo lectura; caché 6 h). */
    fun entitlements(): Set<String> {
        val arr = cachedJson("services", API_RTV + "GetHouseholdServiceList?client=json", "Servicios").optJSONArray("response") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.optString("model") == "SVOD" }.map { it.optString("externalId") }.toSet()
    }

    /** Quita números largos (ids de película/hogar) de los mensajes de Orange antes de mostrarlos o registrarlos. */
    fun clean(m: String): String = m.replace(Regex("\\b\\d{6,}\\b"), "…")

    /**
     * Ticket de visionado bajo SUSCRIPCIÓN (subscription=true, como la app de Orange y el addon al pulsar Ver).
     * Solo se llama si el título está en un SVOD contratado (nunca alquiler/compra).
     */
    fun vodOrder(videoId: String): String {
        val serial = OrangeAccount.serial(c)
        val url = API_RTV + "OrderVideo?client=json&external_video_id=${enc(videoId)}&subscription=true&viewing_method=streaming&model_external_id=$DEVICE_TYPE&terminal_identifier=${enc(serial)}"
        val r = http(url, cookie())
        val o = try { JSONObject(r.body) } catch (_: Exception) { null }
        val resp = o?.opt("response")
        val st = (resp as? JSONObject)?.optString("status")?.ifBlank { null } ?: o?.optString("status")?.ifBlank { null } ?: "?"
        val msg = (resp as? JSONObject)?.optString("message")?.ifBlank { null } ?: o?.optString("message")?.ifBlank { null } ?: ""
        Log.i("ZapTV-VOD", "OrderVideo (suscripción) $videoId: HTTP ${r.code} estado=$st ${clean(msg).take(200)}")
        return clean(msg)
    }

    private fun genres(a: JSONArray?): String = if (a == null) "" else (0 until minOf(a.length(), 2)).mapNotNull { a.optJSONObject(it)?.optString("name")?.takeIf { s -> s.isNotBlank() } }.joinToString(", ")

    /** GetUnifiedList de una categoría: subcategorías ('H'), películas ('M') y series ('S'). "Members" se despliega. */
    fun vodList(catId: String, depth: Int = 0): List<VodItem> {
        val arr = cachedJson("cat_$catId", API_RTV + "GetUnifiedList?client=json&external_category_id=${enc(catId)}&statuses=published&definitions=SD;HD", "Catálogo $catId").optJSONArray("response") ?: JSONArray()
        val out = ArrayList<VodItem>()
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i) ?: continue
            when (d.optString("template")) {
                "Heading" -> out += VodItem('H', d.optString("externalId"), d.optString("name"), poster = art(d.optJSONArray("attachments")).first)
                "Members" -> if (depth < 2) out += vodList(d.optString("externalId"), depth + 1)
                "SeriesFolder" -> {
                    val s = d.optJSONObject("tvShowSeries") ?: continue
                    val (p, l) = art(s.optJSONArray("attachments"))
                    out += VodItem('S', s.optString("externalId"), s.optString("name"), s.optString("description"), s.optInt("year"),
                        poster = p, land = l, provider = d.optString("contentProvider"), genre = genres(s.optJSONArray("genreEntityList")), rating = d.optString("prName").removePrefix("ML_"), services = svc(d.optJSONArray("securityGroups")))
                }
                "SVOD_SERVICE" -> {
                    val (p, l) = art(d.optJSONArray("attachments"))
                    out += VodItem('M', d.optString("externalId"), d.optString("name"), d.optString("description"), d.optInt("year"), (d.optLong("duration") / 60_000L).toInt(),
                        poster = p, land = l, provider = d.optString("contentProvider"), genre = genres(d.optJSONArray("genreEntityList")), rating = d.optString("prName").removePrefix("ML_"), services = svc(d.optJSONArray("securityGroups")))
                }
            }
        }
        return out
    }

    /** Temporadas de una serie: (externalId, nombre, número). */
    fun vodSeasons(seriesId: String): List<Triple<String, String, Int>> {
        val arr = cachedJson("seasons_$seriesId", API_RTV + "GetVideoTvShowSeasonList?client=json&series_external_id=${enc(seriesId)}", "Temporadas").optJSONArray("response") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { Triple(it.optString("externalId"), it.optString("name"), it.optInt("seasonNumber")) }.sortedBy { it.third }
    }

    fun vodEpisodes(seasonId: String): List<VodItem> {
        val arr = cachedJson("eps_$seasonId", API_RTV + "GetVideoTvShowEpisodeList?client=json&season_external_id=${enc(seasonId)}", "Episodios").optJSONArray("response") ?: JSONArray()
        val out = ArrayList<VodItem>()
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i) ?: continue
            val uv = d.optJSONArray("uniqueVideos")?.optJSONObject(0)
            val vid = uv?.optString("externalId")?.ifBlank { null } ?: continue
            val ref = d.optJSONObject("tvShowReference")
            val (p, l) = art(d.optJSONArray("attachments"))
            out += VodItem('E', vid, d.optString("name"), d.optString("description"), d.optInt("year"), (d.optLong("duration") / 60_000L).toInt(),
                poster = p, land = l, season = ref?.optInt("seasonNumber") ?: 0, episode = ref?.optInt("episodeNumber") ?: 0, services = svc(uv.optJSONArray("securityGroups")))
        }
        return out.sortedBy { it.episode }
    }

    /** GetVideoPlayingInfo con el dispositivo PROPIO de OrangeZap (modelo SmartTV_Android, su número de serie). */
    fun vodPlayback(videoId: String): VodPlayback {
        val serial = OrangeAccount.serial(c)
        val url = API_RTV + "GetVideoPlayingInfo?client=json&video_external_id=${enc(videoId)}&model_external_id=$DEVICE_TYPE&serial_number=${enc(serial)}"
        val r = http(url, cookie())
        val o = try { JSONObject(r.body) } catch (_: Exception) { throw OrangeException("Reproducción VOD: respuesta no válida (HTTP ${r.code})") }
        val resp = o.optJSONObject("response")
        if (resp == null || resp.optString("status") == "FAILURE" || resp.optString("url").isBlank()) {
            val msg = resp?.optString("message")?.ifBlank { null } ?: o.optString("message").ifBlank { null } ?: "HTTP ${r.code}"
            Log.w("ZapTV-VOD", "GetVideoPlayingInfo $videoId: HTTP ${r.code} ${clean(msg).take(300)}")
            throw OrangeException(msg)
        }
        val u = resp.optString("url")
        Log.i("ZapTV-VOD", "GetVideoPlayingInfo $videoId: OK ${try { URL(u).host } catch (_: Exception) { "?" }} token=${resp.optString("token").isNotBlank()} licencia=${resp.optString("license_url").let { try { URL(it).host } catch (_: Exception) { "-" } }}")
        return VodPlayback(u, resp.optString("token").ifBlank { null }, resp.optString("license_url").ifBlank { null },
            when { ".mpd" in u -> "application/dash+xml"; ".m3u8" in u -> "application/x-mpegURL"; else -> null })
    }

    /** Licencia Widevine para VOD: la URL que da Orange (si es de *.orangetv.orange.es) o la de siempre, con ?token=. */
    fun vodLicense(token: String, licenseUrl: String?, challenge: ByteArray): ByteArray {
        val base = licenseUrl?.takeIf { try { allowedApiHost(URL(it)) } catch (_: Exception) { false } }
        if (base == null) return license(token, challenge)
        val u = URL(base + (if ('?' in base) "&" else "?") + "token=" + enc(token))
        val conn = (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 12000; requestMethod = "POST"; doOutput = true
            HEADERS.forEach { (k, v) -> setRequestProperty(k, v) }
            setRequestProperty("Accept", "*/*"); setRequestProperty("Content-Type", "application/octet-stream")
            outputStream.use { it.write(challenge) }
        }
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            if (code !in 200..299) throw OrangeException("Licencia VOD HTTP $code: " + String(body).take(200))
            return body
        } finally { conn.disconnect() }
    }
}
