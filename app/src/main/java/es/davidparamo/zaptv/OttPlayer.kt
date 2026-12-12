package es.davidparamo.zaptv

import android.content.Context
import android.media.MediaDrm
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

/** Nivel Widevine del aparato (MediaDrm). Sin identificadores únicos. */
object DrmInfo {
    val WIDEVINE: UUID = C.WIDEVINE_UUID
    fun read(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var d: MediaDrm? = null
        try {
            d = MediaDrm(WIDEVINE)
            for (p in listOf("vendor", "version", "securityLevel", "hdcpLevel", "maxHdcpLevel", "systemId", "maxNumberOfSessions"))
                out[p] = try { d.getPropertyString(p) } catch (_: Exception) { "?" }
        } catch (e: Exception) { out["error"] = e.toString() } finally { try { d?.close() } catch (_: Exception) {} }
        return out
    }
    fun summary(): String = read().entries.joinToString("  ·  ") { "${it.key}=${it.value}" }

    @Volatile private var cached: Map<String, String>? = null
    /** Lectura en segundo plano (MediaDrm tarda decenas de ms): nunca en el hilo de UI. Resultado cacheado. */
    fun async(cb: (Map<String, String>) -> Unit) {
        cached?.let { cb(it); return }
        val main = Handler(Looper.getMainLooper())
        Thread { val m = read(); cached = m; main.post { cb(m) } }.apply { priority = Thread.MIN_PRIORITY; start() }
    }

    /** "L1 · v16.x · HDCP v2.3" para Ajustes > Información. */
    fun short(m: Map<String, String>): String = m["error"]?.let { "no disponible ($it)" }
        ?: listOfNotNull(m["securityLevel"]?.let { "nivel $it" }, m["version"]?.let { "versión $it" },
            m["hdcpLevel"]?.let { "HDCP $it" + (m["maxHdcpLevel"]?.takeIf { x -> x != it }?.let { x -> " (máx. $x)" } ?: "") }).joinToString("  ·  ")
}

/**
 * Reproductor OTT de ZapTV: ExoPlayer (Media3) + Widevine con la lógica del addon plugin.video.orange.spain:
 * GetLivePlayingInfo (casToken) -> resolución del manifiesto -> licencia en widevinedrm?token=… con el
 * certificado de servicio; si la CDM pide otra licencia con un token ya usado, se pide uno nuevo (como el proxy del addon).
 */
@UnstableApi
class OttPlayer(context: Context, private val surface: android.view.View, private val listener: Listener, private val tunneling: Boolean = true,
                muted: Boolean = false, private val pip: Boolean = false) {
    companion object {
        /** 0.8.12: PiP no seguro con decodificador software primero (pantalla verde por memoria de nexus). */
        const val PIP_SOFTWARE_FIRST = true
        // Por defecto en Media3 1.4.1: 50000 / 50000 / 2500 / 5000 ms, prioritizeTimeOverSize=false; offset del manifiesto.
        // 0.8.8: arranque directo en la pista máxima con algo más de colchón (antes 30000/50000/3000/6000)
        const val MIN_BUFFER_MS = 40_000
        const val MAX_BUFFER_MS = 60_000
        const val BUFFER_FOR_PLAYBACK_MS = 4_000
        const val BUFFER_AFTER_REBUFFER_MS = 8_000
        const val EXTRA_LIVE_OFFSET_MS = 1_500L
        const val PIP_MAX_W = 960
        const val PIP_MAX_H = 540
        /** PiP talla S: pista fija ≤ 640×360. */
        const val START_SLACK_MS = 15 * 60_000L
        const val PIP_S_MAX_W = 640
        const val PIP_S_MAX_H = 360
        /** Sin fotogramas nuevos durante este tiempo reproduciendo = imagen congelada. */
        const val FREEZE_MS = 5000L
        const val FROZEN = "FROZEN"
        /** Tope inicial del principal (segunda mejor pista típica de Orange: 1280×720 bajo 1920×1080). */
        const val START_MAX_H = 720
        const val UPGRADE_DELAY_MS = 3_500L
        /** Búfer mínimo por delante para subir de calidad sin vaciarlo (el directo va ~11,5 s por detrás). */
        const val UPGRADE_MIN_BUFFER_MS = 5_000L
        const val PIP_MAX_BITRATE = 2_500_000
        const val PIP_UNSUPPORTED = "PIP_UNSUPPORTED"
        /** 0.9.0.1: el decodificador del PiP no se pudo crear (nexus BERR_OUT_OF_DEVICE_MEMORY: c2.bcm.decoder.avc.secure
         *  reserva SIEMPRE 3840×2160 ×10 búferes, 164 MB, sea cual sea la pista; otra app u otro decodificador los tiene). */
        const val PIP_NO_DECODER = "PIP_NO_DECODER"
        /** Prefijo de los errores al obtener la fuente (Orange no da el canal por Internet), frente a errores del reproductor. */
        const val SOURCE_PREFIX = "SRC:"
        const val NOT_INCLUDED = "No está incluido en los paquetes que tienes contratados en Orange."

        /** Capacidades reales del hardware (instancias simultáneas por decodificador AVC), para el log ZapTV-PIP. */
        fun logDecoderLimits() {
            try {
                for (ci in android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos) {
                    if (ci.isEncoder || !ci.supportedTypes.contains(MimeTypes.VIDEO_H264)) continue
                    val caps = ci.getCapabilitiesForType(MimeTypes.VIDEO_H264)
                    Log.i("ZapTV-PIP", "${ci.name}: maxInstancias=${caps.maxSupportedInstances} secure=${caps.isFeatureSupported(android.media.MediaCodecInfo.CodecCapabilities.FEATURE_SecurePlayback)} " +
                        "tunnel=${caps.isFeatureSupported(android.media.MediaCodecInfo.CodecCapabilities.FEATURE_TunneledPlayback)} hw=${ci.isHardwareAccelerated}")
                }
            } catch (e: Exception) { Log.w("ZapTV-PIP", "lista de codecs: ${e.message}") }
        }
    }
    interface Listener {
        fun onOttReady()
        fun onOttBuffering()
        fun onOttError(msg: String)
        /** Reproduciendo de verdad (isPlaying): con tunneling onRenderedFirstFrame puede no llegar. */
        fun onOttPlaying() {}
        /** Subtítulos OTT (Media3 onCues): texto a pintar o null para ocultar. */
        fun onOttCues(text: CharSequence?) {}
        /** Han cambiado las pistas disponibles/seleccionadas (audio o subtítulos). */
        fun onOttTracks() {}
        /** Fin del contenido (programa de Últimos 7 días terminado). */
        fun onOttEnded() {}
    }

    /** Pista de audio o subtítulos para el selector (TrackPicker). */
    data class Track(val label: String, val selected: Boolean, val group: Int, val index: Int, val lang: String? = null)

    var muted: Boolean = muted
        set(v) {
            field = v; player?.volume = if (v) 0f else 1f
            // PiP: sin sonido NO se abre AudioTrack (pista de audio desactivada). En el decodificador, una segunda salida
            // PCM mientras suena el principal (TvView o OTT en tunneling) dejaba la HDMI sin sonido (0.8.4).
            if (pip) tsel?.let { t -> t.setParameters(t.buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, v)) }
        }
    private var tsel: DefaultTrackSelector? = null
    private var playerListener: Player.Listener? = null
    /** Arranque escalonado (principal): segunda mejor pista y subida a la máxima ~3,5 s después del primer fotograma. */
    private val upgrade = Runnable { upgradeQuality(0) }
    private var capped = false
    private var liveTargetMs = 11_500L

    private val c = context.applicationContext
    private val tag = if (pip) "ZapTV-PIP" else OrangeApi.TAG
    private var lastSource: Source? = null
    /** PiP: tras un DECODING_FAILED se fuerza la pista de menor bitrate (un solo reintento). */
    private var lowest = false
    /** La fuente actual lleva Widevine (DASH con casToken) o es HLS en abierto. */
    var drm = false; private set
    private val api = OrangeApi(c)
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var gen = 0
    private var readySent = false
    var channelId: String? = null; private set

    private data class Source(val url: String, val mime: String, val token: String?)

    /** referenceProgramId si la fuente actual es "desde el principio" (startover) en vez del directo. */
    var startOver: String? = null; private set

    /** PiP talla S (pista fija más pequeña). */
    var pipSmall = false
    /** PiP en TextureView que acaba con decodificador seguro (no se puede pintar por GPU): hay que pasar a SurfaceView. */
    var onSecureOnTexture: (() -> Unit)? = null
    /** Medida del arranque: petición del canal -> fuente -> primer fotograma (log). */
    private var t0 = 0L
    private var tSrc = 0L
    private var ffLogged = false

    /** 0.8.18: licencia de la reproducción VOD en curso (URL de Orange) por id "vod:<externalId>". */
    private val vodLicense = HashMap<String, String?>()

    /** 0.8.18: vídeo bajo demanda (GetVideoPlayingInfo con el dispositivo propio) por el mismo camino que el directo. */
    /** 0.8.23: posición de arranque del siguiente start() (VOD reanudado: sin fotograma de 00:00 y salto). */
    private var startAtMs = 0L

    fun playVod(videoId: String, services: List<String> = emptyList(), startMs: Long = 0L) {
        val g = ++gen
        startAtMs = startMs.coerceAtLeast(0)
        t0 = android.os.SystemClock.elapsedRealtime()
        startOver = null; lowest = false; frozenRetried = false
        releasePlayer()
        val id = "vod:$videoId"
        channelId = id
        io.execute {
            if (g != gen) return@execute
            try {
                if (!Deco.isKaon && !OrangeAccount.deviceRegistered(c)) api.ensureDevice()
                val pb = try { api.vodPlayback(videoId) } catch (e: OrangeException) {
                    if (e.message?.contains("ticket", true) != true) throw e
                    // Sin ticket: se pide bajo suscripción solo si el título está en un SVOD contratado
                    val ent = try { api.entitlements() } catch (x: Exception) { Log.w("ZapTV-VOD", "servicios: ${x.message}"); emptySet() }
                    val hit = services.filter { it in ent }
                    Log.i("ZapTV-VOD", "VOD $videoId sin ticket: servicios del título ${services.joinToString(",")}; contratados que coinciden: ${hit.joinToString(",").ifBlank { "ninguno" }} (SVOD contratados: ${ent.size})")
                    if (hit.isEmpty()) throw OrangeException(NOT_INCLUDED)
                    val m = api.vodOrder(videoId)
                    try { api.vodPlayback(videoId) } catch (e2: OrangeException) { throw OrangeException(api.clean(e2.message ?: "") + if (m.isNotBlank()) " (OrderVideo: $m)" else "") }
                }
                vodLicense[id] = pb.licenseUrl
                val (u, code) = resolve(pb.url, 2)
                val url = u ?: throw OrangeException("Orange rechaza el manifiesto VOD (HTTP $code)")
                val mime = pb.mime ?: if (".m3u8" in url) MimeTypes.APPLICATION_M3U8 else MimeTypes.APPLICATION_MPD
                Log.i(OrangeApi.TAG, "VOD $videoId: $mime ${describe(url)} drm=${pb.token != null}")
                main.post { if (g == gen) start(id, Source(url, mime, pb.token)) }
            } catch (e: Exception) {
                Log.w("ZapTV-VOD", "VOD $videoId: ${api.clean(e.message ?: "")}")
                main.post { if (g == gen) listener.onOttError(SOURCE_PREFIX + (e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    fun durationMs(): Long = player?.duration?.takeIf { it != C.TIME_UNSET } ?: 0

    fun play(id: String, startOverPid: String? = null) {
        val g = ++gen
        startAtMs = 0L
        t0 = android.os.SystemClock.elapsedRealtime()
        startOver = startOverPid
        lowest = false
        frozenRetried = false
        releasePlayer()
        channelId = id
        io.execute {
            // zapping rápido: si ya se pidió otro canal, no se resuelve este (antes se encolaban ~12 manifiestos)
            if (g != gen) return@execute
            try {
                Log.i(OrangeApi.TAG, "play $id deco=" + Deco.label())
                if (!Deco.isKaon && !OrangeAccount.deviceRegistered(c)) api.ensureDevice()
                if (g != gen) return@execute
                val info = try { api.channels()[id] } catch (e: Exception) { Log.w(OrangeApi.TAG, "lista de canales: ${e.message}"); null }
                val src = if (startOverPid == null && info != null && info.sourceType.equals("HLS", true) && info.externalUrl != null) {
                    Source(info.externalUrl, MimeTypes.APPLICATION_M3U8, null) // HLS externo sin DRM (igual que el addon)
                } else {
                    if (g != gen) return@execute
                    liveSource(id, info, startOverPid)
                }
                Log.i(OrangeApi.TAG, "canal $id: ${src.mime} host=${try { URL(src.url).host } catch (_: Exception) { "?" }} drm=${src.token != null}")
                main.post { if (g == gen) start(id, src) }
            } catch (e: Exception) {
                Log.w(OrangeApi.TAG, "canal $id: ${e.message}", e)
                main.post { if (g == gen) listener.onOttError(SOURCE_PREFIX + (e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    /**
     * URL de manifiesto del directo con reintentos de raíz (sin abrir nunca la app de Orange):
     *  1) GetLivePlayingInfo con la sesión propia (+ bpkio "live" solo si channelDAS, igual que el addon);
     *  2) si el manifiesto falla y se añadieron parámetros bpkio, la misma URL sin ellos;
     *  3) sesión NUEVA de ZapTV (login con las credenciales guardadas en Ajustes), comprobación del terminal propio y
     *     GetLivePlayingInfo otra vez (URL/token frescos; el 403 típico es URL o token caducado/ya usado).
     */
    private fun liveSource(id: String, info: OttChannelInfo?, pid: String? = null): Source {
        fun playback(): OttPlayback = try { api.livePlayback(id, pid) } catch (e: OrangeException) {
            // En KAON no hay terminal ZapTV: no forzar ensureDevice/cuenta.
            if (Deco.isKaon) throw e
            // Si Orange ya no reconoce el terminal propio, se vuelve a comprobar/registrar y se reintenta una vez.
            OrangeAccount.setDeviceRegistered(c, false); api.ensureDevice(); api.livePlayback(id, pid)
        }
        fun mime(pb: OttPlayback, url: String) = when {
            pb.sourceType.equals("MPEGDash", true) -> MimeTypes.APPLICATION_MPD
            pb.sourceType.equals("HLS", true) -> MimeTypes.APPLICATION_M3U8
            ".mpd" in url -> MimeTypes.APPLICATION_MPD
            ".m3u8" in url -> MimeTypes.APPLICATION_M3U8
            else -> MimeTypes.APPLICATION_SS
        }
        val bpk = info?.bpkioServiceId?.takeIf { info.das && pid == null }
        fun withBpk(url: String): String {
            if (bpk == null) return url
            val serial = OrangeAccount.serial(c)
            return url + (if ('?' in url) "&" else "?") + "bpkio_serviceid=${java.net.URLEncoder.encode(bpk, "UTF-8")}&channelId=$id&serviceType=LIVE&accountId=$serial&bpkio_did=$serial"
        }
        var lastCode = 0
        for (round in 0..1) {
            if (round == 1) {
                if (Deco.isKaon) break // sin cuenta ZapTV que refrescar
                Log.i(OrangeApi.TAG, "canal $id: manifiesto rechazado ($lastCode); sesión nueva de ZapTV y URL fresca")
                api.cookie(forceNew = true)
                OrangeAccount.setDeviceRegistered(c, false); api.ensureDevice()
            }
            val pb = playback()
            // 0.9.1: HLS externo (canales FAST: BBC Series, Runtime…). Orange devuelve el marcador «…/std/externalURL» en
            // live-hls-ntc.cdns.cdn.orangetv.orange.es, que no tiene registro DNS (tampoco en DNS públicos). La URL real
            // viene en GetChannelList (extrafield externalStreamingUrl), que en KAON ya se pide con la sesión del deco.
            if (pid == null && pb.sourceType.equals("HLS", true) && pb.url.substringBefore('?').endsWith("/externalURL")) {
                val ext = info?.externalUrl ?: try { api.channels(force = true)[id]?.externalUrl } catch (e: Exception) {
                    Log.w(OrangeApi.TAG, "canal " + id + ": lista de canales para HLS externo: " + e.message); null
                }
                if (ext != null) {
                    Log.i(OrangeApi.TAG, "canal " + id + ": HLS externo vía GetChannelList " + describe(ext))
                    return Source(ext, MimeTypes.APPLICATION_M3U8, null)
                }
                throw OrangeException("Canal HLS externo: Orange solo da el marcador externalURL (host sin DNS) y la lista de canales no trae la URL")
            }
            Log.i(OrangeApi.TAG, "canal $id: ${pb.sourceType} ${describe(pb.url)} das=${info?.das} bpk=${bpk != null}")
            val candidates = if (bpk != null) listOf(withBpk(pb.url), pb.url) else listOf(pb.url)
            for (u in candidates) {
                val r = resolve(u, if (round == 0) 2 else 3)
                if (r.first != null) return Source(r.first!!, mime(pb, u), pb.token)
                lastCode = r.second
            }
        }
        throw OrangeException("Orange rechaza el manifiesto" + if (lastCode > 0) " (HTTP $lastCode)" else "")
    }

    /** host + ruta, sin parámetros (no se registran tokens). */
    private fun describe(u: String) = try { URL(u).let { it.host + it.path } } catch (_: Exception) { "?" }

    /** Sigue redirecciones (también http<->https) y devuelve la URL final si responde 200, como resolve_manifest del addon. */
    private fun resolve(start: String, tries: Int = 3): Pair<String?, Int> {
        var url = start
        var last = 0
        for (attempt in 0 until tries) {
            try {
                var hops = 0
                while (hops++ < 6) {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000; readTimeout = 8000; instanceFollowRedirects = false
                        setRequestProperty("User-Agent", OrangeApi.UA)
                        setRequestProperty("Origin", "https://orangetv.orange.es"); setRequestProperty("Referer", "https://orangetv.orange.es/")
                    }
                    try {
                        val code = conn.responseCode
                        if (code in 300..399) { url = URL(URL(url), conn.getHeaderField("Location") ?: return null to code).toString(); continue }
                        if (code == 200) return url to 200
                        last = code
                        val body = try { (conn.errorStream ?: conn.inputStream)?.bufferedReader()?.use { it.readText().take(200) } } catch (_: Exception) { null }
                        Log.w(OrangeApi.TAG, "manifiesto #$attempt HTTP $code ${describe(url)} ${body?.replace('\n', ' ') ?: ""}")
                        break
                    } finally { conn.disconnect() }
                }
            } catch (e: Exception) { Log.w(OrangeApi.TAG, "manifiesto #$attempt: ${e.message}") }
            url = start
            if (attempt < tries - 1) Thread.sleep(600)
        }
        return null to last
    }

    private inner class OrangeDrmCallback(private val id: String, @Volatile private var token: String?, dsf: DefaultHttpDataSource.Factory) : MediaDrmCallback {
        private val provisioning = HttpMediaDrmCallback(null, dsf)
        private val used = HashSet<String>()
        override fun executeProvisionRequest(uuid: UUID, request: ExoMediaDrm.ProvisionRequest): ByteArray =
            provisioning.executeProvisionRequest(uuid, request)
        override fun executeKeyRequest(uuid: UUID, request: ExoMediaDrm.KeyRequest): ByteArray {
            var t = token
            if (id.startsWith("vod:")) {
                if (t == null || t in used) { val pb = api.vodPlayback(id.removePrefix("vod:")); vodLicense[id] = pb.licenseUrl; t = pb.token ?: throw OrangeException("Sin token VOD"); token = t }
                used += t
                return api.vodLicense(t, vodLicense[id], request.data)
            }
            if (t == null || t in used) { t = api.livePlayback(id).token ?: throw OrangeException("Sin casToken"); token = t }
            used += t
            return api.license(t, request.data)
        }
    }

    private fun start(id: String, src: Source) {
        readySent = false
        ffLogged = false
        tSrc = android.os.SystemClock.elapsedRealtime()
        if (pip && Deco.isKaon && !lowest) {
            // 0.9.1.1: en KAON arrancar ya en la pista mínima del PiP (menos memoria de vídeo; r907 pasó con 854x480 software,
            // pero el by-eye de David chocó con DECODER_INIT_FAILED en otros pares principal/PiP).
            lowest = true
        }
        if (pip) Log.i(tag, "canal $id: inicio PiP ${src.mime} drm=${src.token != null} pistaMinima=$lowest")
        val dsf = DefaultHttpDataSource.Factory()
            .setUserAgent(OrangeApi.UA)
            .setDefaultRequestProperties(mapOf("Origin" to "https://orangetv.orange.es", "Referer" to "https://orangetv.orange.es/", "Accept-Language" to "es-ES,es;q=0.9"))
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8000).setReadTimeoutMs(12000)
        val cert = Base64.decode(OrangeApi.SERVICE_CERT_B64, Base64.DEFAULT)
        val drm: DrmSessionManager = if (src.token != null) DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID) { uuid ->
                FrameworkMediaDrm.newInstance(uuid).also { d ->
                    try { d.setPropertyByteArray("serviceCertificate", cert) } catch (e: Exception) { Log.w(OrangeApi.TAG, "serviceCertificate: ${e.message}") }
                }
            }
            .build(OrangeDrmCallback(id, src.token, dsf)) else DrmSessionManager.DRM_UNSUPPORTED
        // Tunneling: el vídeo (protegido) va por el plano de vídeo hardware, como el TvView de IPTV, y no se recompone
        // por GPU al pintar el banner/la barra encima (evita el negro y los destellos). Si el decodificador no lo
        // soporta, ExoPlayer reproduce sin tunneling.
        // Máxima calidad (reproductor principal): pista de vídeo y de audio de mayor bitrate que el aparato soporte, sin
        // limitar por tamaño de vista y sin pasar de sus capacidades. El PiP (sin tunneling) usa la selección adaptativa normal.
        val hq = tunneling
        val ts = DefaultTrackSelector(c).apply {
            setParameters(buildUponParameters().setTunnelingEnabled(tunneling).apply {
                if (hq) {
                    setForceHighestSupportedBitrate(true)
                    setViewportSize(Int.MAX_VALUE, Int.MAX_VALUE, false)
                    setExceedRendererCapabilitiesIfNecessary(false)
                    // 0.8.8: arranque directamente en la pista máxima (sin la rampa 720p -> 1080p de la 0.8.5)
                }
                // PiP: pista limitada (≤ 960×540, ≤ 2,5 Mb/s; si ninguna cabe, la menor) para no competir con el principal
                // por el decodificador; en el reintento tras DECODING_FAILED, directamente la de menor bitrate.
                if (pip) {
                    if (muted) setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    val mw = if (pipSmall) PIP_S_MAX_W else PIP_MAX_W; val mh = if (pipSmall) PIP_S_MAX_H else PIP_MAX_H
                    setMaxVideoSize(mw, mh).setMaxVideoBitrate(PIP_MAX_BITRATE).setExceedVideoConstraintsIfNecessary(true)
                    setViewportSize(mw, mh, false)
                    // PiP: pista FIJA desde el primer segmento (un cambio de pista a mitad, 360p -> 480p, tumbaba el
                    // decodificador seguro). 0.8.8: la MEJOR que cabe en la talla (M ≤ 540p, S ≤ 360p) en vez de la
                    // mínima (240p/360p se veía borrosa); forceHighest desactiva la adaptación, así que no cambia.
                    // Tras un DECODING_FAILED, el reintento sí va a la de menor bitrate.
                    if (lowest) setForceLowestBitrate(true) else setForceHighestSupportedBitrate(true)
                }
                setPreferredAudioLanguage("es")
                // 0.8.22 (David): subtítulos DESACTIVADOS al empezar; solo se activan si se elige una pista (select)
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            })
        }
        tsel = ts
        capped = false // 0.8.8: sin arranque escalonado
        main.removeCallbacks(upgrade)
        // Búfer propio (antes: DefaultLoadControl por defecto 50000/50000/2500/5000 ms, prioridad tamaño): más colchón
        // al arrancar y tras un corte para sostener la calidad máxima; prioriza tiempo sobre bytes.
        val lc = DefaultLoadControl.Builder()
            .setBufferDurationsMs(MIN_BUFFER_MS, MAX_BUFFER_MS, BUFFER_FOR_PLAYBACK_MS, BUFFER_AFTER_REBUFFER_MS)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        // Arranca ya en la pista alta (sin escalar desde la baja); el directo se ajusta con suavidad.
        val bw = DefaultBandwidthMeter.Builder(c).setInitialBitrateEstimate(if (hq) 60_000_000L else if (pip) 1_500_000L else 8_000_000L).build()
        val live = DefaultLivePlaybackSpeedControl.Builder()
            .setFallbackMinPlaybackSpeed(0.98f).setFallbackMaxPlaybackSpeed(1.02f)
            .setProportionalControlFactor(0.05f)
            .setTargetLiveOffsetIncrementOnRebufferMs(1000)
            .build()
        lastSource = src
        this.drm = src.token != null
        // PiP con DRM: SOLO decodificadores seguros (c2.bcm.decoder.avc.secure, sin tunneling). En la 0.8.3 Media3 eligió
        // c2.bcm.decoder.avc (feature-secure-playback=0) con contenido Widevine a 1080p y fallaba con error 0xc a los ~8 s.
        // 0.8.10: el PiP configura el decodificador al tamaño de SU pista (KEY_MAX_WIDTH/HEIGHT y búfer de entrada), no al
        // de la mayor del manifiesto (1080p): menos memoria de dispositivo al reservarlo (BERR_OUT_OF_DEVICE_MEMORY en nexus).
        val rf = (if (pip) PipRenderersFactory(c, tag, id) else androidx.media3.exoplayer.DefaultRenderersFactory(c)).setEnableDecoderFallback(true)
        // 0.8.12 (pantalla verde): el PiP no seguro usa PRIMERO el decodificador software (c2.android.avc.decoder, 8
        // instancias, sin memoria de vídeo de nexus). Su pista es como mucho 854x480, asumible por la CPU, y así no
        // compite con el principal por la memoria del dispositivo (BERR_OUT_OF_DEVICE_MEMORY en nexus_dtu dejaba el
        // principal en verde con La 1 UHD en el PiP). Si el software falla, Media3 pasa al hardware (fallback activo).
        if (pip && pipNonSecure && PIP_SOFTWARE_FIRST) rf.setMediaCodecSelector { mime, secureDec, tunnelingDec ->
            val l = androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, secureDec, tunnelingDec)
            if (!mime.startsWith("video/") || secureDec) l
            else l.sortedBy { if (it.softwareOnly || it.name.startsWith("c2.android.") || it.name.startsWith("OMX.google.")) 0 else 1 }
        }
        if (pip && this.drm && !pipNonSecure) rf.setMediaCodecSelector { mime, _, tunnelingDec ->
            val secure = androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, true, tunnelingDec)
            if (mime.startsWith("video/") && secure.isNotEmpty()) secure
            else androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, false, tunnelingDec)
        }
        val p = ExoPlayer.Builder(c, rf)
            .setTrackSelector(ts)
            .setLoadControl(lc)
            .setBandwidthMeter(bw)
            .setLivePlaybackSpeedControl(live)
            // release no bloqueante: el PiP espera como mucho 250 ms (el hilo de reproducción sigue liberando el
            // decodificador seguro en segundo plano) y sus errores de timeout se ignoran (ya no hay nadie escuchando)
            .setReleaseTimeoutMs(if (pip) 250 else 800)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dsf).setDrmSessionManagerProvider { drm })
            .build()
        // 0.8.9: el PiP sin decodificador seguro va a un TextureView (la GPU lo pinta dentro de la capa de la interfaz).
        // En SurfaceView el compositor de Broadcom le asigna una ventana de vídeo propia (image feeder) y, al reservarla,
        // nexus da BERR_OUT_OF_DEVICE_MEMORY: la ventana del principal se queda en verde en algunos canales.
        if (surface is android.view.TextureView) p.setVideoTextureView(surface) else p.setVideoSurfaceView(surface as SurfaceView)
        p.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onVideoDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, name: String, initMs: Long, dur: Long) {
                Log.i(tag, "canal $id: decodificador $name (secure=${name.contains("secure")}, tunnel=${name.contains("tunnel")}, drm=${this@OttPlayer.drm}, salida=${if (surface is android.view.TextureView) "textura" else "superficie"})")
                if (name.contains("secure") && surface is android.view.TextureView) onSecureOnTexture?.invoke()
            }
            override fun onVideoInputFormatChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, f: androidx.media3.common.Format, r: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                Log.i(tag, "canal $id: pista ${f.width}x${f.height} ${f.codecs ?: f.sampleMimeType} ${f.bitrate / 1000} kb/s")
            }
        })
        if (muted) p.volume = 0f
        var liveAdjusted = false
        var tracksSeen = false
        val pl = object : Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (liveAdjusted || timeline.isEmpty) return
                val w = timeline.getWindow(p.currentMediaItemIndex, androidx.media3.common.Timeline.Window())
                val lc0 = w.liveConfiguration ?: return
                if (!w.isLive()) return
                liveAdjusted = true
                if (lc0.targetOffsetMs == C.TIME_UNSET) return
                val target = lc0.targetOffsetMs + EXTRA_LIVE_OFFSET_MS
                liveTargetMs = target
                Log.i(OrangeApi.TAG, "directo: offset ${lc0.targetOffsetMs} -> $target ms")
                try {
                    val item = p.currentMediaItem ?: return
                    p.replaceMediaItem(p.currentMediaItemIndex, item.buildUpon().setLiveConfiguration(
                        lc0.buildUpon().setTargetOffsetMs(target)
                            .setMaxOffsetMs(if (lc0.maxOffsetMs != C.TIME_UNSET) maxOf(lc0.maxOffsetMs, target) else C.TIME_UNSET)
                            .setMinPlaybackSpeed(0.98f).setMaxPlaybackSpeed(1.02f).build()).build())
                } catch (e: Exception) { Log.w(OrangeApi.TAG, "liveConfiguration: ${e.message}") }
            }
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> listener.onOttBuffering()
                    Player.STATE_ENDED -> if (player === p) { Log.i(tag, "canal $id: fin del contenido (pos=${p.currentPosition} dur=${p.duration})"); listener.onOttEnded() }
                    Player.STATE_READY -> {
                        trickPending?.let { t -> trickPending = null; if (trickOn) p.seekTo(t.coerceIn(0, p.duration.coerceAtLeast(0))) }
                        if (!readySent) { readySent = true; firstFrameAt(id); listener.onOttReady() }
                    }
                    else -> {}
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) { logFirstFrame(id, p); if (!readySent) { readySent = true; firstFrameAt(id); listener.onOttReady() }; listener.onOttPlaying() } }
            override fun onRenderedFirstFrame() {
                logFirstFrame(id, p)
                if (!readySent) { readySent = true; firstFrameAt(id); listener.onOttReady() }
            }
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                if (cueGroup.cues.isEmpty()) { listener.onOttCues(null); return }
                val sb = StringBuilder()
                for (cue in cueGroup.cues) { val t = cue.text ?: continue; if (sb.isNotEmpty()) sb.append('\n'); sb.append(t) }
                listener.onOttCues(if (sb.isEmpty()) null else sb)
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (!tracksSeen && capped && !tracks.isEmpty) { tracksSeen = true; refineStartCap(id, tracks) }
                listener.onOttTracks()
            }
            override fun onPlayerError(error: PlaybackException) {
                // Errores de un reproductor ya liberado (p. ej. "Player release timed out"): no son del canal actual.
                // En la 0.8.4 se trataban como fallo del canal nuevo y encadenaban reintentos en todos los zapping.
                val rc = error.cause
                if (player !== p || (rc is androidx.media3.exoplayer.ExoTimeoutException && rc.timeoutOperation == androidx.media3.exoplayer.ExoTimeoutException.TIMEOUT_OPERATION_RELEASE)) {
                    Log.i(tag, "canal $id: ${error.errorCodeName} de un reproductor liberado; ignorado"); return
                }
                Log.w(tag, "ExoPlayer ${error.errorCodeName} canal $id", error)
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) { p.seekToDefaultPosition(); p.prepare(); return }
                // PiP: un fallo de decodificador se reintenta UNA vez con la pista mínima; si repite, se avisa (sin negro)
                if (pip && error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED) {
                    // 0.9.0.1: sin reintento con la pista mínima (el seguro pide la misma memoria con 640×360 que con
                    // 854×480: 0.9.0, La 2 falló dos veces seguidas); se avisa y el PiP se cierra limpio
                    Log.w(tag, "canal $id: el decodificador del PiP no arranca (memoria de vídeo ocupada); sin reintento")
                    listener.onOttError(PIP_NO_DECODER); return
                }
                if (pip && error.errorCode in 4002..4006 /* ERROR_CODE_DECODER_QUERY_FAILED, DECODING_* */) {
                    if (!lowest) {
                        lowest = true
                        Log.i(tag, "canal $id: ${error.errorCodeName} -> reintento con la pista de menor bitrate")
                        val s0 = lastSource ?: return
                        main.post { if (channelId == id) { releasePlayer(); start(id, s0) } }
                        return
                    }
                    listener.onOttError(PIP_UNSUPPORTED); return
                }
                var cause: Throwable? = error.cause; var detail = ""
                while (cause != null) { cause.message?.let { detail = it }; cause = cause.cause }
                listener.onOttError(error.errorCodeName + if (detail.isNotBlank()) ": ${detail.take(160)}" else "")
            }
        }
        playerListener = pl
        p.addListener(pl)
        val item = MediaItem.Builder().setUri(src.url).setMimeType(src.mime).build()
        if (startAtMs > 0) { Log.i(tag, "canal $id: arranque en ${startAtMs / 1000} s"); p.setMediaItem(item, startAtMs) } else p.setMediaItem(item)
        p.prepare()
        p.playWhenReady = true
        player = p
        lastFrames = -1; lastFrameChange = android.os.SystemClock.elapsedRealtime()
        main.removeCallbacks(watchdog); main.postDelayed(watchdog, 1000)
    }

    /** Vigilante de imagen congelada: si el reproductor dice estar reproduciendo y no sale ningún fotograma nuevo
     *  en FREEZE_MS, se reintenta UNA vez (mismo canal, reproductor nuevo); si se repite, onOttError(FROZEN). */
    private var lastFrames = -1
    private var lastFrameChange = 0L
    private var frozenRetried = false
    private val watchdog = object : Runnable {
        override fun run() {
            val p = player ?: return
            main.postDelayed(this, 1000)
            val playing = p.playWhenReady && p.playbackState == Player.STATE_READY && p.playbackParameters.speed > 0f
            val c = p.videoDecoderCounters
            val n = c?.let { it.ensureUpdated(); it.renderedOutputBufferCount + it.skippedOutputBufferCount } ?: -1
            val now = android.os.SystemClock.elapsedRealtime()
            if (!playing || n != lastFrames || !readySent) { lastFrames = n; lastFrameChange = now; return }
            if (now - lastFrameChange < FREEZE_MS) return
            val id = channelId ?: return
            lastFrameChange = now
            if (!frozenRetried && !pip) { // 0.9.0.1: el PiP no recrea su decodificador por su cuenta (lo decide PlayerActivity)
                frozenRetried = true
                Log.w(tag, "canal $id: imagen congelada ${FREEZE_MS} ms (fotogramas=$n); reintento con un reproductor nuevo")
                val s0 = lastSource ?: return
                releasePlayer(); start(id, s0)
            } else {
                Log.w(tag, "canal $id: imagen congelada${if (frozenRetried) " otra vez" else ""}; se avisa")
                listener.onOttError(FROZEN)
            }
        }
    }

    /** Tiempo hasta el primer fotograma (con tunneling puede llegar solo isPlaying): total, fuente y reproductor. */
    private fun logFirstFrame(id: String, p: ExoPlayer) {
        if (ffLogged) return
        ffLogged = true
        val now = android.os.SystemClock.elapsedRealtime()
        val f = p.videoFormat
        Log.i(tag, "canal $id: primer fotograma en ${now - t0} ms (fuente ${tSrc - t0} ms + reproductor ${now - tSrc} ms) pista ${f?.width}x${f?.height} ${f?.bitrate?.div(1000)} kb/s búfer ${p.totalBufferedDuration} ms")
    }

    private fun releasePlayer() {
        main.removeCallbacks(upgrade)
        main.removeCallbacks(watchdog)
        val p = player ?: return
        player = null // antes de release: cualquier callback tardío ve player !== p y se ignora
        playerListener?.let { try { p.removeListener(it) } catch (_: Exception) {} }
        playerListener = null
        try { p.release() } catch (e: Exception) { Log.w(tag, "release: ${e.message}") }
    }

    /** Primeras pistas conocidas: el tope pasa a la segunda mejor altura real (si solo hay una, sin tope). */
    private fun refineStartCap(id: String, tracks: androidx.media3.common.Tracks) {
        val hs = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { g.getTrackFormat(it).height } }
            .filter { it > 0 }.distinct().sortedDescending()
        val t = tsel ?: return
        if (hs.size < 2) { capped = false; t.setParameters(t.buildUponParameters().clearVideoSizeConstraints()); Log.i(tag, "canal $id: una sola pista de vídeo, sin arranque escalonado"); return }
        val second = hs[1]
        Log.i(tag, "canal $id: pistas ${hs.joinToString("/")}p; arranque en ${second}p y subida a ${hs[0]}p tras el primer fotograma")
        if (second != START_MAX_H) t.setParameters(t.buildUponParameters().setMaxVideoSize(Int.MAX_VALUE, second))
    }

    private fun firstFrameAt(id: String) {
        if (!capped) return
        val f = player?.videoFormat
        Log.i(tag, "canal $id: primer fotograma con pista inicial ${f?.width}x${f?.height} ${f?.bitrate?.div(1000)} kb/s; subida en ${UPGRADE_DELAY_MS} ms")
        main.removeCallbacks(upgrade); main.postDelayed(upgrade, UPGRADE_DELAY_MS)
    }

    /** Quita el tope si el búfer va sano (sin seek: el ABR cambia de pista en el siguiente segmento, sin vaciar el búfer). */
    private fun upgradeQuality(attempt: Int) {
        val p = player ?: return
        val t = tsel ?: return
        if (!capped) return
        val ahead = p.totalBufferedDuration
        if (ahead < UPGRADE_MIN_BUFFER_MS && attempt < 6 && p.playbackState != Player.STATE_IDLE) {
            Log.i(tag, "canal $channelId: subida aplazada (búfer ${ahead} ms)")
            main.postDelayed({ upgradeQuality(attempt + 1) }, 1000); return
        }
        capped = false
        Log.i(tag, "canal $channelId: subida a la pista máxima a las ${java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())} (búfer ${ahead} ms)")
        t.setParameters(t.buildUponParameters().clearVideoSizeConstraints().setMaxVideoBitrate(Int.MAX_VALUE))
    }

    /** PiP con DRM: el decodificador seguro a veces no saca ni un fotograma (SecureCopy-Dma error en BcmC2, 0.8.6 r1).
     *  Segundo intento con el no seguro a la pista mínima (el principal OTT con DRM ya usa c2.bcm.decoder.avc.tunnel). */
    private var pipNonSecure = true   // 0.8.6 r2: el no seguro saca imagen a la primera (seguro: 0 fotogramas en 3/3 canales)
    private var pipAltTried = false
    fun retryNonSecure(): Boolean {
        val id = channelId ?: return false
        val s0 = lastSource ?: return false
        if (!pip || !drm || pipAltTried) return false
        pipAltTried = true
        pipNonSecure = !pipNonSecure
        Log.i(tag, "canal $id: sin imagen; reintento con el decodificador ${if (pipNonSecure) "no seguro" else "seguro"}")
        releasePlayer(); start(id, s0); return true
    }

    fun stop() { gen++; releasePlayer(); channelId = null }

    /** Fin definitivo (PiP): libera y cierra su hilo de red. */
    fun dispose() { stop(); io.shutdown() }

    // ---------- timeshift (ventana del manifiesto) ----------
    val seekable get() = player?.let { it.isCurrentMediaItemSeekable && it.duration != C.TIME_UNSET && it.duration > 0 } ?: false
    val paused get() = player?.playWhenReady == false

    fun setPaused(v: Boolean) { player?.playWhenReady = !v }

    /** Devuelve los ms de retraso respecto al directo tras el salto (o null si no hay ventana). */
    fun seekBy(deltaMs: Long): Long? {
        val p = player ?: return null
        if (!seekable) return null
        val target = (p.currentPosition + deltaMs).coerceIn(0, p.duration)
        p.seekTo(target)
        val off = p.currentLiveOffset
        return if (off == C.TIME_UNSET) (p.duration - target).coerceAtLeast(0) else (off - deltaMs).coerceAtLeast(0)
    }

    fun goLive() { player?.seekToDefaultPosition() }

    /** Posición actual dentro de la ventana (ms). */
    fun positionMs(): Long = player?.currentPosition ?: 0

    /**
     * Punto de directo (donde se reproduce "en directo", con el offset objetivo) en ms dentro de la ventana ACTUAL.
     * 0.8.4 usaba window.defaultPositionMs, que se calcula al refrescar el manifiesto y se queda atrás mientras la
     * reproducción avanza: el retroceso "llegaba al directo" al primer paso. Ahora: posición + offset real - objetivo.
     */
    fun livePositionMs(): Long {
        val p = player ?: return 0
        val off = p.currentLiveOffset
        if (off == C.TIME_UNSET) return p.duration.coerceAtLeast(0)
        return (p.currentPosition + off - liveTargetMs).coerceIn(0, p.duration.coerceAtLeast(0))
    }

    /** Salto absoluto dentro de la ventana (avance/retroceso por velocidades). */
    fun seekTo(ms: Long) { val p = player ?: return; p.seekTo(ms.coerceIn(0, p.duration.coerceAtLeast(0))) }

    /** Modo avance/retroceso rápido: en pausa y saltando al fotograma clave más cercano (muestra imagen en cada paso). */
    /**
     * Avance/retroceso por velocidades. Antes: en pausa + seek cada 250 ms -> con tunneling un seek en pausa NO pinta
     * fotograma y cada seek cancelaba el anterior: la UI marcaba x8 pero la imagen no se movía. Ahora: reproduciendo
     * sin sonido, saltos al fotograma clave y un seek nuevo solo cuando el anterior ha terminado (se pinta cada paso).
     */
    var trickOn = false; private set
    private var trickPending: Long? = null
    fun setTrick(on: Boolean) {
        val p = player ?: return
        trickOn = on; trickPending = null
        p.setSeekParameters(if (on) androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC else androidx.media3.exoplayer.SeekParameters.DEFAULT)
        if (on) { p.volume = 0f; p.playWhenReady = true } else p.volume = if (muted) 0f else 1f
    }

    /** Seek del barrido: si hay uno en curso se guarda el último destino y se aplica al terminar. */
    fun trickSeek(ms: Long) {
        val p = player ?: return
        if (p.playbackState == Player.STATE_BUFFERING) { trickPending = ms; return }
        trickPending = null
        p.seekTo(ms.coerceIn(0, p.duration.coerceAtLeast(0)))
    }

    private val window = androidx.media3.common.Timeline.Window()

    /** Retraso respecto al punto de directo (posición por defecto del manifiesto), en ms; 0 = en directo. */
    fun behindMs(): Long {
        val p = player ?: return 0
        val off = p.currentLiveOffset
        if (off == C.TIME_UNSET) {
            // 0.8.10: la fuente "desde el principio" llega como manifiesto estático (sin desfase de directo): el retraso es
            // la hora real menos la de la posición; antes daba 0 y AVANZAR tras retroceder decía "En directo" sin moverse
            if (startOver == null) return 0
            val wc = wallClockOf(p.currentPosition)
            return (System.currentTimeMillis() - wc - liveTargetMs).coerceAtLeast(0)
        }
        return (off - liveTargetMs).coerceAtLeast(0)
    }

    /** Posición (ms dentro de la ventana) que corresponde a la hora de reloj [t], o null si queda fuera de la ventana. */
    private fun positionFor(t: Long): Long? {
        val p = player ?: return null
        if (!seekable) return null
        val tl = p.currentTimeline
        if (tl.isEmpty) return null
        val w = tl.getWindow(p.currentMediaItemIndex, androidx.media3.common.Timeline.Window())
        val pos = if (w.windowStartTimeMs != C.TIME_UNSET) t - w.windowStartTimeMs else p.duration - (System.currentTimeMillis() - t)
        // 0.8.8: la ventana de startover/U7D de Orange empieza unos segundos (o minutos) después de la hora de la EPG:
        // pedir el principio exacto daba una posición negativa y no se saltaba (se quedaba en el directo)
        // 0.8.9: solo en ventanas largas (startover/U7D); con la ventana corta del directo (~20 s) un inicio de programa
        // de hace 9 min no es "un poco antes de la ventana" (daba "Desde el principio" por disponible y saltaba al borde)
        if (pos in -START_SLACK_MS..-1 && (startOver != null || p.duration >= 10 * 60_000L)) { Log.i(OrangeApi.TAG, "salto a ${pos} ms antes de la ventana: al principio"); return 0 }
        // 0.8.15: retroceso desde el directo pasado a startover: la ventana de startover acaba unos segundos antes que
        // el directo; pedir "ahora" caía fuera y daba "no disponible". Hasta 90 s pasado el final: al final de la ventana.
        if (startOver != null && pos > p.duration && pos - p.duration <= 90_000L) return (p.duration - 1_000L).coerceAtLeast(0)
        return if (pos in 0..p.duration) pos else null
    }

    /** ¿Se puede saltar a la hora de reloj [t] (inicio del programa) dentro de la ventana de timeshift? */
    fun canSeekToWallClock(t: Long): Boolean = positionFor(t) != null

    /** Hora de reloj de la posición [pos] de la ventana (para seguir el barrido al cambiar de fuente). */
    fun wallClockOf(pos: Long): Long {
        val p = player ?: return System.currentTimeMillis()
        val tl = p.currentTimeline
        if (!tl.isEmpty) {
            val w = tl.getWindow(p.currentMediaItemIndex, androidx.media3.common.Timeline.Window())
            if (w.windowStartTimeMs != C.TIME_UNSET) return w.windowStartTimeMs + pos
        }
        return System.currentTimeMillis() - (p.duration.coerceAtLeast(0) - pos)
    }

    /** "Ver desde el principio": salta a la hora de reloj [t]. Devuelve false si queda fuera de la ventana. */
    fun seekToWallClock(t: Long): Boolean {
        val pos = positionFor(t) ?: return false
        player?.seekTo(pos); player?.playWhenReady = true
        return true
    }

    /** Hora de reloj del inicio de la ventana (null si el manifiesto no la da, p. ej. MPD estático). */
    fun windowStartWallMs(): Long? {
        val p = player ?: return null
        val tl = p.currentTimeline
        if (tl.isEmpty) return null
        val w = tl.getWindow(p.currentMediaItemIndex, androidx.media3.common.Timeline.Window())
        return w.windowStartTimeMs.takeIf { it != C.TIME_UNSET }
    }

    /** Ventana de directo (manifiesto dinámico) o contenido cerrado (estático: catch-up ya terminado). */
    fun isLiveWindow(): Boolean = player?.isCurrentMediaItemLive == true

    /** Diagnóstico U7D: tipo de ventana, inicio de reloj y duración. */
    fun windowInfo(): String = "live=${isLiveWindow()} inicio=${windowStartWallMs()} dur=${windowMs()} pos=${positionMs()} seekable=$seekable"

    fun framesRendered(): Int = player?.videoDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount } ?: -1

    fun windowMs(): Long = player?.duration?.takeIf { it != C.TIME_UNSET } ?: 0

    // ---------- pistas de audio y subtítulos (datos reales de Media3) ----------
    private fun lang(code: String?): String {
        if (code.isNullOrBlank() || code == "und") return ""
        val l = java.util.Locale.forLanguageTag(code)
        return l.getDisplayLanguage(java.util.Locale("es", "ES")).replaceFirstChar { it.uppercase() }
    }

    private fun describe(f: androidx.media3.common.Format, type: Int, n: Int): String {
        val parts = ArrayList<String>(4)
        lang(f.language).takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        f.label?.takeIf { it.isNotBlank() && parts.none { p -> p.equals(it, true) } }?.let { parts.add(it) }
        if (type == C.TRACK_TYPE_AUDIO) {
            when { f.channelCount >= 6 -> parts.add("5.1"); f.channelCount == 2 -> parts.add("Estéreo"); f.channelCount == 1 -> parts.add("Mono") }
            when (f.sampleMimeType) { MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_AC3 -> parts.add("Dolby"); MimeTypes.AUDIO_AAC -> parts.add("AAC") }
            if (f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0) parts.add("Audiodescripción")
        } else if (f.selectionFlags and C.SELECTION_FLAG_FORCED != 0) parts.add("Forzados")
        return if (parts.isEmpty()) "Pista $n" else parts.joinToString(" · ")
    }

    fun tracks(type: Int): List<Track> {
        val p = player ?: return emptyList()
        val out = ArrayList<Track>()
        p.currentTracks.groups.forEachIndexed { gi, g ->
            if (g.type != type || !g.isSupported) return@forEachIndexed
            for (i in 0 until g.length) if (g.isTrackSupported(i)) out.add(Track(describe(g.getTrackFormat(i), type, out.size + 1), g.isTrackSelected(i), gi, i, g.getTrackFormat(i).language))
        }
        return out
    }

    fun audioTracks() = tracks(C.TRACK_TYPE_AUDIO)
    fun textTracks() = tracks(C.TRACK_TYPE_TEXT)
    fun textEnabled(): Boolean = player?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) != true && textTracks().any { it.selected }

    fun select(t: Track) {
        val p = player ?: return
        val g = p.currentTracks.groups.getOrNull(t.group) ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(g.type, false)
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, t.index)).build()
    }

    fun disableText() {
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        listener.onOttCues(null)
    }

    fun audioLabel(): String = audioTracks().firstOrNull { it.selected }?.label ?: "—"
    fun textLabel(): String = if (!textEnabled()) "Desactivados" else textTracks().firstOrNull { it.selected }?.label ?: "Desactivados"
}

/** 0.8.10: fábrica de renderizadores del PiP: el de vídeo dimensiona el códec a la pista elegida (fija), no a la mayor. */
@UnstableApi
private class PipRenderersFactory(c: Context, private val tag: String, private val id: String) : androidx.media3.exoplayer.DefaultRenderersFactory(c) {
    override fun buildVideoRenderers(
        context: Context, extensionRendererMode: Int, mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
        enableDecoderFallback: Boolean, eventHandler: android.os.Handler,
        eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener, allowedVideoJoiningTimeMs: Long,
        out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>,
    ) {
        out.add(PipVideoRenderer(context, codecAdapterFactory, mediaCodecSelector, allowedVideoJoiningTimeMs, enableDecoderFallback,
            eventHandler, eventListener, MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY, tag, id))
    }
}

@UnstableApi
private class PipVideoRenderer(
    c: Context, f: androidx.media3.exoplayer.mediacodec.MediaCodecAdapter.Factory, s: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
    joining: Long, fallback: Boolean, h: android.os.Handler, l: androidx.media3.exoplayer.video.VideoRendererEventListener, drops: Int,
    private val tag: String, private val id: String,
) : androidx.media3.exoplayer.video.MediaCodecVideoRenderer(c, f, s, joining, fallback, h, l, drops) {
    override fun getCodecMaxValues(
        codecInfo: androidx.media3.exoplayer.mediacodec.MediaCodecInfo, format: androidx.media3.common.Format,
        streamFormats: Array<out androidx.media3.common.Format>,
    ): CodecMaxValues {
        // solo la pista actual (el PiP no cambia de pista); si no se conoce su tamaño, el cálculo normal
        val v = if (format.width > 0 && format.height > 0) super.getCodecMaxValues(codecInfo, format, arrayOf(format))
                else super.getCodecMaxValues(codecInfo, format, streamFormats)
        val big = streamFormats.maxOfOrNull { it.width * it.height } ?: 0
        Log.i(tag, "canal $id: PiP códec máx ${v.width}x${v.height} entrada=${v.inputSize / 1024} KiB (pista ${format.width}x${format.height}, mayor del manifiesto ${streamFormats.maxByOrNull { it.width * it.height }?.let { "${it.width}x${it.height}" } ?: "-"}, ${streamFormats.size} pistas, $big px)")
        return v
    }
}
