package es.davidparamo.zaptv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import com.kaon.orangecheckservice.IAndroidTVA
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Sesión OTT del deco KAON vía com.kaon.orangecheckservice (AIDL IAndroidTVA).
 * Bind y llamadas SIEMPRE fuera del hilo principal. Nunca registra serial/cookie/token en claro.
 */
object KaonOrangeCheck {
    private const val TAG = "ZapTV-KAON"
    private const val ACTION = "com.kaon.action.IOrangeCheckService"
    private const val PKG = "com.kaon.orangecheckservice"
    private const val BIND_TIMEOUT_MS = 8_000L
    /** 0.9.3 (B46): getCurrentCookie() no tiene timeout en el servicio; justo tras arrancar se queda esperando al login del deco. */
    const val COOKIE_TIMEOUT_MS = 60_000L
    private val cookieExec = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r, "zaptv-kaon-cookie").apply { isDaemon = true } }

    /** Bases BCG candidatas (Suricata STB primero; PC API como respaldo). */
    private val BCG_BASES = listOf(
        "https://rightv-suricata.orangetv.orange.es/api/sb/v1/",
        "https://pc.orangetv.orange.es/pc/api/rtv/v1/",
    )

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Forma redactada: solo longitud (nunca el valor). */
    private fun shape(v: String?): String =
        when {
            v == null -> "null"
            v.isEmpty() -> "empty"
            else -> "len=" + v.length
        }

    data class Session(val serial: String, val identity: String)

    private const val SESSION_TTL_MS = 5 * 60_000L
    @Volatile private var cached: Pair<Long, Session>? = null

    /** Sesión del deco cacheada 5 min (evita un bind por cada petición de la API). */
    fun cachedSession(context: Context, forceNew: Boolean = false): Session {
        val now = System.currentTimeMillis()
        val hit = cached
        if (!forceNew && hit != null && now - hit.first < SESSION_TTL_MS) return hit.second
        val s = session(context)
        cached = now to s
        return s
    }

    /** 0.9.1: cabecera Cookie (identity + timestamp) de la sesión del deco para la API rtv de Orange. Nunca se registra. */
    fun cookie(context: Context, forceNew: Boolean = false): String = cookieHeader(cachedSession(context, forceNew).identity)

    /**
     * Enlaza el servicio, obtiene serial + cookie de sesión del deco y suelta el bind.
     * @throws OrangeException si el bind falla o la sesión viene vacía.
     */
    fun session(context: Context): Session {
        checkNotMain()
        val app = context.applicationContext
        val holder = AtomicReference<IAndroidTVA?>()
        val latch = CountDownLatch(1)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                holder.set(IAndroidTVA.Stub.asInterface(binder))
                latch.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                holder.set(null)
            }
            override fun onNullBinding(name: ComponentName?) {
                latch.countDown()
            }
        }
        val intent = Intent(ACTION).setPackage(PKG)
        val ok = try {
            app.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        } catch (se: SecurityException) {
            throw OrangeException("KAON: bind rechazado (SecurityException)")
        } catch (e: Exception) {
            throw OrangeException("KAON: bind falló (" + (e.javaClass.simpleName) + ")")
        }
        if (!ok) throw OrangeException("KAON: bindService=false (servicio no visible)")
        try {
            if (!latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                throw OrangeException("KAON: timeout de bind")
            }
            val svc = holder.get() ?: throw OrangeException("KAON: binder nulo")
            val serial = svc.getSerialNumber()?.trim().orEmpty()
            val fut = cookieExec.submit<String?> { svc.getCurrentCookie() }
            val identity = try { fut.get(COOKIE_TIMEOUT_MS, TimeUnit.MILLISECONDS)?.trim().orEmpty() }
                catch (_: java.util.concurrent.TimeoutException) { fut.cancel(true); throw OrangeException("KAON: la cookie del deco no llega (timeout " + (COOKIE_TIMEOUT_MS / 1000) + " s)") }
                catch (e: java.util.concurrent.ExecutionException) { throw OrangeException("KAON: getCurrentCookie falló (" + (e.cause?.javaClass?.simpleName ?: "?") + ")") }
            Log.i(TAG, "sesión deco: serial=" + shape(serial) + " cookie=" + shape(identity))
            if (serial.isEmpty()) throw OrangeException("KAON: serial vacío")
            if (identity.isEmpty()) throw OrangeException("KAON: cookie de sesión vacía (¿deco sin login?)")
            return Session(serial, identity)
        } finally {
            try { app.unbindService(conn) } catch (_: Exception) {}
        }
    }

    /**
     * Llama getLivePlayingInfo() del AIDL (el servicio pide canal fijo 50001 y solo
     * devuelve playingUrl). Útil como prueba de extremo a extremo; sin casToken.
     */
    fun aidlLivePlayingUrl(context: Context): String? {
        checkNotMain()
        val app = context.applicationContext
        val holder = AtomicReference<IAndroidTVA?>()
        val latch = CountDownLatch(1)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                holder.set(IAndroidTVA.Stub.asInterface(binder))
                latch.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) { holder.set(null) }
            override fun onNullBinding(name: ComponentName?) { latch.countDown() }
        }
        if (!app.bindService(Intent(ACTION).setPackage(PKG), conn, Context.BIND_AUTO_CREATE)) return null
        try {
            if (!latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)) return null
            val url = holder.get()?.getLivePlayingInfo()?.trim().orEmpty()
            Log.i(TAG, "AIDL getLivePlayingInfo: " + shape(url))
            return url.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            Log.w(TAG, "AIDL getLivePlayingInfo: " + e.javaClass.simpleName)
            return null
        } finally {
            try { app.unbindService(conn) } catch (_: Exception) {}
        }
    }

    /**
     * GetLivePlayingInfo autenticado con la sesión del deco (serial + identity),
     * para el channel_external_id pedido. No usa credenciales de ZapTV.
     */
    fun livePlayback(context: Context, channelId: String, programId: String? = null): OttPlayback {
        checkNotMain()
        val s = session(context)
        val cookie = cookieHeader(s.identity)
        val extra = if (programId != null)
            "&time_shifting_service=catchup&program_external_id=" + enc(programId)
            else ""
        var lastErr: String? = null
        for (base in BCG_BASES) {
            val url = base + "GetLivePlayingInfo?client=json&include_cas_token=true" + extra +
                "&channel_external_id=" + enc(channelId) + "&serial_number=" + enc(s.serial)
            try {
                val body = httpGet(url, cookie)
                val root = JSONObject(body)
                val r = root.optJSONObject("response")
                    ?: throw OrangeException("respuesta sin response")
                if (r.optString("status") == "FAILURE") {
                    lastErr = r.optString("message").ifBlank { "FAILURE" }
                    continue
                }
                val playing = r.optString("playingUrl").ifBlank {
                    // a veces response es string JSON anidado (como en OrangeCheckService)
                    val nested = root.optString("response")
                    if (nested.startsWith("{")) JSONObject(nested).optString("playingUrl") else ""
                }
                if (playing.isBlank()) {
                    lastErr = "sin playingUrl"
                    continue
                }
                val token = r.optString("casToken").ifBlank {
                    val nested = root.optString("response")
                    if (nested.startsWith("{")) JSONObject(nested).optString("casToken") else ""
                }.ifBlank { null }
                val sourceType = r.optString("sourceType").ifBlank {
                    val nested = root.optString("response")
                    if (nested.startsWith("{")) JSONObject(nested).optString("sourceType") else ""
                }
                Log.i(TAG, "livePlayback canal=" + channelId + " via=" + hostOf(base) +
                    " url=" + shape(playing) + " token=" + shape(token) + " type=" + sourceType)
                return OttPlayback(playing, token, sourceType)
            } catch (e: Exception) {
                lastErr = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "livePlayback " + hostOf(base) + ": " + lastErr)
            }
        }
        // Último recurso: URL del AIDL (canal fijo 50001 del servicio; sin casToken).
        // Solo si el canal pedido es 50001 — demuestra el camino AIDL extremo a extremo.
        if (channelId == "50001") {
            val aidlUrl = aidlLivePlayingUrl(context)
            if (!aidlUrl.isNullOrBlank()) {
                Log.i(TAG, "fallback AIDL getLivePlayingInfo para 50001 url=" + shape(aidlUrl))
                return OttPlayback(aidlUrl, null, "")
            }
        }
        throw OrangeException("KAON GetLivePlayingInfo: " + (lastErr ?: "sin respuesta"))
    }

    /** Cabecera Cookie como el servicio: identity=…; timestamp=… (ms). */
    private fun cookieHeader(identityOrCookie: String): String {
        if (identityOrCookie.contains("identity=")) return identityOrCookie
        val ts = System.currentTimeMillis()
        return "identity=" + identityOrCookie + "; timestamp=" + ts
    }

    private fun httpGet(url: String, cookie: String): String {
        val u = URL(url)
        if (u.protocol != "https") throw OrangeException("solo https")
        val host = u.host
        if (host != "orangetv.orange.es" && !host.endsWith(".orangetv.orange.es"))
            throw OrangeException("host no permitido")
        val conn = (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 12000; instanceFollowRedirects = true; useCaches = false
            OrangeApi.HEADERS.forEach { (k, v) -> setRequestProperty(k, v) }
            setRequestProperty("Cookie", cookie)
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val body = stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            if (code !in 200..299) throw OrangeException("HTTP " + code)
            return body
        } finally { conn.disconnect() }
    }

    private fun hostOf(base: String) = try { URL(base).host } catch (_: Exception) { "?" }

    private fun checkNotMain() {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            throw IllegalStateException("KaonOrangeCheck: llamar fuera del hilo principal")
        }
    }
}
