package es.davidparamo.zaptv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.tv.TvContentRating
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.media.tv.TvTrackInfo
import android.media.tv.TvView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import java.util.Locale

/**
 * Reproductor propio de ZapTV, al estilo de Live Channels de Google: TvView a pantalla completa contra el input TIF del
 * decodificador (IPTV), ExoPlayer + Widevine propio para OTT, cortina de carga propia, banner, miniguía, rejilla,
 * opciones, timeshift con las teclas multimedia y PiP OTT. No usa sesión ni credenciales del decodificador.
 *
 * Mapa de teclas (mando Orange Infinity: flechas, OK, Atrás, Inicio, CH±, números y multimedia):
 *   directo:  OK = miniguía · OK largo = opciones · ARRIBA = banner · ABAJO/IZQ./DER. = banner con foco en sus botones
 *             PLAY/PAUSA = pausa · AVANCE/RETROCESO (y STEP) = ±10 s (mantenido ±30 s) · SKIP/NEXT/PREV = ±60 s
 *             CH+/CH- y números = cambiar canal · Atrás = cierra la capa abierta (aviso, banner; el PiP solo con Atrás largo); NUNCA sale
 *   PiP en modo control: flechas = esquina · OK = intercambiar · Atrás largo = cerrar (Atrás corto no cierra el PiP)
 *   Solo Inicio (HOME) sale de ZapTV.
 */
@androidx.media3.common.util.UnstableApi
class PlayerActivity : Activity(), OttPlayer.Listener {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var tv: TvView
    private lateinit var ottSurface: android.view.SurfaceView
    private var ottP: OttPlayer? = null
    /** OTT: se crea al primer uso (no en onCreate: arranque más rápido). */
    private val ott: OttPlayer get() = ottP ?: OttPlayer(this, ottSurface, this).also { ottP = it }
    private var ottMode = false
    /** OTT en directo: cuenta ZapTV (Infinity / camino clásico) o sesión del deco en KAON (0.9.1). */
    private fun canPlayOtt() = OrangeSession.available(this)
    private var inputId: String? = null
    private var channels: List<Channel> = emptyList()
    private var idx = 0
    private var ready = false
    private var pendingGrid = false
    private var started = false
    private var t0 = 0L
    private var perfVideoLogged = false

    private lateinit var banner: BannerView
    private lateinit var status: StatusPill
    private lateinit var clock: ClockPill
    private lateinit var clockBox: FrameLayout
    private lateinit var curtain: Curtain
    private lateinit var seekOsd: SeekOsd
    private lateinit var liveShiftView: LiveShiftView
    private lateinit var hint: HintPill
    private lateinit var subs: TextView
    private var panel: View? = null
    private var homeBar: ZapBarView? = null
    private var homeSig = ""
    private var miniGuide: ZapGuideView? = null
    private var guidePick: (Channel) -> Unit = {}
    private var pendingRestart: Pair<String, Long>? = null
    /** Programa de Últimos 7 días en reproducción (fuente catchup de Orange); null = directo o diferido normal. */
    private var u7d: Program? = null
    private var u7dSeekPending = false
    /** Audio/subtítulos pedidos desde la ficha de OTRO canal: se abre el selector cuando ese canal tenga imagen. */
    private var pendingPicker: Pair<String, Int>? = null
    /** 0.9.0.1: PiP diferido (intercambio, prueba adb o restaurar tras un zapping). Solo vale para el principal
     *  [mainId] y durante [PIP_PENDING_MS]: en la 0.9.0 un pedido viejo arrancaba un PiP solo, en otro zapping. */
    private data class PendingPip(val id: String, val mainId: String?, val at: Long, val why: String)
    private var pendingPip: PendingPip? = null
    private var capture = false
    /** IPTV con reason 9 (CAS sin derechos) repetido: el canal se reproduce por su emisión OTT de forma transparente. */
    private var casOtt = false
    private var casRetries = 0
    /** 0.8.12: canales UHD con reason 9 tras tener imagen: se mantiene IPTV (comportamiento de la app de Orange). */
    private val UHD_KEEP_IPTV_ON_CAS = true
    /** Pista de audio por defecto del canal actual (la elegida al sintonizar): el botón de audio se marca si cambia. */
    private var defaultAudio: String? = null
    private var lastOttZap = 0L

    // PiP: siempre OTT (ExoPlayer sin tunneling, silenciado, pista ≤ 540p, decodificador seguro si hay DRM)
    private var pip: PipWindow? = null
    private var pipPlayer: OttPlayer? = null
    private var pipChannel: Channel? = null
    private var pipReady = false
    private var audioOnPip = false

    /**
     * 0.9.0.1: ciclo de vida ÚNICO del PiP. Toda entrada y salida pasa por [startPip] / [pipReadyNow] / [failPip] /
     * [stopPip] y cambia de estado con [pipTo] (log «ZapTV-PIP estado A -> B (motivo)»).
     *  IDLE -> STARTING (startPip) -> PLAYING (primera imagen) -> STOPPING (stopPip) -> IDLE
     *  STARTING/PLAYING -> FAILED (error, sin imagen) -> STOPPING -> IDLE, con aviso
     * Cada arranque lleva un número [pipGen]: los avisos de un reproductor de PiP anterior se ignoran.
     * Reglas: (1) un PiP solo arranca por una orden explícita (lista, ficha, intercambio, talla o prueba adb), nunca
     * durante un zapping: si el principal aún no tiene imagen se aplaza a su primera imagen (solo para ESE principal);
     * (2) antes de sintonizar otro principal se libera el decodificador del PiP (vuelve con la imagen del nuevo);
     * (3) si el principal se queda sin imagen o su decodificador falla con un PiP abierto, se cierra el PiP y se
     * recupera el principal; (4) los reintentos del PiP (textura -> SurfaceView, seguro <-> no seguro) solo con el
     * principal con imagen, y como mucho uno por arranque.
     */
    private enum class PipState { IDLE, STARTING, PLAYING, FAILED, STOPPING }
    private var pipState = PipState.IDLE
    private var pipGen = 0
    private var pipRetried = false
    private fun pipTo(s: PipState, why: String) {
        if (pipState != s) Log.i(PIP_TAG, "estado ${pipState.name} -> ${s.name} ($why)")
        pipState = s
    }
    /** El principal tiene imagen (tuneCurrent la pone a false en cada zapping): solo entonces puede arrancar un PiP. */
    private fun mainReady() = videoOk && !isFinishing
    /** Pedido de lista PiP en curso (la lista se carga en otro hilo): un zapping o un panel la invalidan. */
    private var pickerReq = 0
    private var mainDecoderRecovered = false
    /** 0.9.1.2 (B36): hora del último tuneCurrent. Durante [ZAP_QUIET_MS] no sale la pastilla «Cargando…» arriba. */
    private var zapAt = 0L
    private var topDiagPending = false
    /** 0.9.1.2 (B34): pares principal|PiP que en KAON no consiguen decodificador (sesión): no se reintentan. */
    private val pipNoDecPairs = HashSet<String>()
    private fun pipPair(pipId: String?) = "${channels.getOrNull(idx)?.id}|${pipId}"

    private val pipWatch = Runnable {
        if (pip != null && !pipReady) {
            if (mainReady() && !pipRetried && pipPlayer?.retryNonSecure() == true) { pipRetried = true; ui.postDelayed(pipWatch2, 9_000) }
            else failPip("Este canal no admite PiP (sin imagen)")
        }
    }
    private val pipWatch2 = Runnable { if (pip != null && !pipReady) failPip("Este canal no admite PiP (sin imagen)") }
    private val pipCtlEnd = Runnable { setPipControl(false) }

    private var tsAvailable = false
    /** Posiciones de timeshift del TvView SIEMPRE en hora de reloj (ms) para el resto del código. */
    private var tsStart = 0L
    private var tsCurrent = 0L
    /**
     * El input de Sagemcom NO da hora de reloj (como dice la API de TIF) sino ms relativos al inicio de su búfer:
     * start = 0 y current = 5824, 14960… En la 0.8.4 se mezclaban con System.currentTimeMillis(): el retroceso veía
     * "inicio de ventana" al primer paso y paraba a los 250 ms, y los saltos iban fuera de rango. Se detecta la base
     * (valor < 2001-09-09 en ms) y se convierte con relBase = hora de reloj del punto 0 (mínimo de now − current,
     * que es cuando se está en directo).
     */
    private var tsStartRaw = 0L
    private var tsCurrentRaw = 0L
    private var tsRelative = false
    private var relBase = Long.MAX_VALUE

    private fun normalizeTs() {
        val now = System.currentTimeMillis()
        tsRelative = tsCurrentRaw in 1 until 1_000_000_000_000L || (tsStartRaw in 0 until 1_000_000_000_000L && tsCurrentRaw in 1 until 1_000_000_000_000L)
        if (tsRelative) {
            if (tsCurrentRaw > 0 && trick == 0 && !paused) relBase = minOf(relBase, now - tsCurrentRaw)
            if (relBase == Long.MAX_VALUE) return
            tsStart = tsStartRaw + relBase
            if (trick == 0) tsCurrent = tsCurrentRaw + relBase
        } else {
            tsStart = tsStartRaw
            if (trick == 0) tsCurrent = tsCurrentRaw
        }
    }

    /** Salto del TvView a la hora de reloj [wallMs], en la base que use el input. */
    private fun tsSeek(wallMs: Long) {
        val v = if (tsRelative && relBase != Long.MAX_VALUE) (wallMs - relBase).coerceAtLeast(tsStartRaw) else wallMs
        try { tv.timeShiftSeekTo(v) } catch (e: Exception) { Log.w(KEY, "timeShiftSeekTo: ${e.message}") }
    }
    private var paused = false
    private var failedOnce = false
    private var videoOk = false
    private var denied = false
    /** IPTV: sin imagen 9 s tras el tune, o atascada en TUNING/BUFFERING 9 s después de haberla tenido (congelada):
     *  1 re-tune; si sigue, OTT del mismo canal (si hay cuenta) o aviso. TvView no da contador de fotogramas. */
    private var tvStallRetries = 0
    private val tvStall = Runnable {
        val ch = channels.getOrNull(idx)
        if (ch != null && !ottMode && !denied && !tvVideoNow && trick == 0 && !paused) {
            if (pip != null) {
                // 0.9.0.1: el principal sin imagen con un PiP abierto: primero se libera el decodificador del PiP
                Log.w(PIP_TAG, "principal ${ch.id} sin imagen con PiP ${pipChannel?.id}: cierro el PiP y libero su decodificador")
                stopPip(animated = false); hint.show("PiP cerrado para recuperar ${ch.name}", 3000)
            }
            // 0.9.3.2 (HDR «se quedan con el Cargando»): si el input no ha dicho nada desde el tune (StbTvInputSession
            // «channel not found») o el canal ya falló en IPTV, no se repite el tune: OTT directo si hay cuenta
            val miss = !tvCbSeen || Prefs.iptvMiss(this, ch.id)
            if (tvStallRetries < 1 && !(miss && canPlayOtt())) {
                tvStallRetries++
                Log.w("ZapTV", "IPTV ${ch.id} ${ch.name}: sin imagen ${TV_STALL_MS} ms; re-tune")
                retune(ch); armTvStall()
            } else if (canPlayOtt()) {
                Log.w("ZapTV", "IPTV ${ch.id} ${ch.name}: sin imagen (callback=$tvCbSeen); paso a OTT")
                Prefs.setIptvMiss(this, ch.id, true)
                casOtt = true; ottRetries = 1; playOtt(ch)
            } else curtain.message("No llega imagen de ${ch.name}") // 0.9.2 (#11)
        }
    }
    private var tvVideoNow = false
    private var tvCbSeen = false
    private fun armTvStall(ms: Long = TV_STALL_MS) { ui.removeCallbacks(tvStall); ui.postDelayed(tvStall, ms) }

    private val watchdog = Runnable {
        if (!videoOk && !denied) channels.getOrNull(idx)?.let { delegateToOrange(it, "sin vídeo en 10 s") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        t0 = SystemClock.uptimeMillis()
        // 0.9.1.2 (B34): el bloqueo global del PiP en KAON (0.9.1.1) se retira: ahora es por par y por sesión
        if (Prefs.pipBlockedKaon(this)) { Prefs.setPipBlockedKaon(this, false); Log.i(PIP_TAG, "bloqueo global de PiP en KAON (0.9.1.1) retirado") }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        // Ventana translúcida como en la 0.7.0 (plano de vídeo hardware + tunneling): nada opaco en la ventana; la carga
        // la tapa una VISTA (Curtain) que desaparece en el primer fotograma.
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        // RGBA_8888 explícito (con alfa: la ventana sigue siendo translúcida sobre el plano de vídeo) y degradados con tramado
        window.setFormat(android.graphics.PixelFormat.RGBA_8888)
        root = FullRedrawFrame(this).apply { clipChildren = false }
        tv = TvView(this)
        root.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        capture = intent.getBooleanExtra("capture", false) // diagnóstico: superficies no seguras para poder hacer screencap
        ottSurface = android.view.SurfaceView(this).apply { setSecure(!capture); visibility = View.GONE }
        root.addView(ottSurface, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        subs = Ui.text(this, "", 22f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(dp(14), dp(6), dp(14), dp(6)); maxWidth = dp(760)
            background = Ui.rounded(0x99000000.toInt(), dpf(8f)); setShadowLayer(dpf(2f), 0f, dpf(1f), Color.BLACK); visibility = View.GONE
        }
        root.addView(subs, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(56) })
        curtain = Curtain(this)
        root.addView(curtain, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        banner = BannerView(this, bannerActions)
        banner.catchupProgress = { if (u7d != null) position().second else shiftPos()?.let { (p, d) -> if (d > 0) p.toFloat() / d else 0f } }
        banner.catchupPos = {
            val o = ottP; val p = u7d
            if (p == null) shiftPos()
            else if (o == null || !ottMode) null else {
                val (lo, hi) = catchupBounds(o, p)
                (o.positionMs() - lo).coerceIn(0, (hi - lo).coerceAtLeast(0)) to (hi - lo).coerceAtLeast(0)
            }
        }
        // lista de canales de Orange (caché de 24 h) en segundo plano: marca los canales sin Últimos 7 días (HLS externos)
        if (OrangeSession.available(this)) Thread { try { OrangeApi(this).channels() } catch (_: Exception) {} }.apply { priority = Thread.MIN_PRIORITY; start() }
        banner.onFavoritesChanged = { onFavChanged() }
        root.addView(banner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        // Reloj: contenedor a todo el ancho; "arriba centro" = gravedad center_horizontal (centrado exacto, sin calcular x)
        clockBox = FrameLayout(this)
        clock = ClockPill(this)
        clockBox.addView(clock, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(clockBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { topMargin = dp(28) })
        placeClock()
        status = StatusPill(this)
        root.addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { setMargins(0, V092.px(this@PlayerActivity, V092.SAFE_Y), V092.px(this@PlayerActivity, V092.SAFE_X), 0) }) // 0.9.2.1: Figma 258-674
        seekOsd = SeekOsd(this)
        seekOsd.compactWhen = { u7d == null } // 0.8.13: en directo, solo la pastilla del Figma 28-1002
        // 0.8.14: diferido en directo con el marco del Figma 28-933 (358 px anclado abajo, sobresale 24 px = 12 dp)
        liveShiftView = LiveShiftView(this)
        root.addView(liveShiftView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)) // 0.9.2.1: Figma 261-822 (zona segura 96/54 dentro)
        liveShiftView.goLive.onPress { goLive() }
        liveShiftView.u7dPos = { banner.catchupPos?.invoke() }
        liveShiftView.fromStart.onPress { if (u7d != null) { startCatchupAt(); return@onPress }; channels.getOrNull(idx)?.let { ch -> (shiftProg ?: programAt(ch, liveWall())).let { seekToStart(it.startMs) } } }
        root.addView(seekOsd, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(72) })
        // la pastilla de velocidad/posición nunca tapa la miniguía, la barra o el banner: se coloca por encima
        root.viewTreeObserver.addOnGlobalLayoutListener { liftOsd() }
        hint = HintPill(this)
        root.addView(hint, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(36) })
        setContentView(root)
        curtain.startup()
        tv.setCallback(callbacks)
        tv.setTimeShiftPositionCallback(object : TvView.TimeShiftPositionCallback() {
            override fun onTimeShiftStartPositionChanged(inputId: String, timeMs: Long) { tsStartRaw = timeMs; normalizeTs() }
            override fun onTimeShiftCurrentPositionChanged(inputId: String, timeMs: Long) { tsCurrentRaw = timeMs; normalizeTs() }
        })
        // Nada de E/S en onCreate: primero se pinta la cortina; inputs, canales y EPG se leen en segundo plano.
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                Log.i(PERF, "onCreate -> primer fotograma de UI: ${SystemClock.uptimeMillis() - t0} ms")
                loadAsync()
                return true
            }
        })
    }

    private fun loadAsync() {
        val app = applicationContext
        Thread {
            val tim = app.getSystemService(TV_INPUT_SERVICE) as TvInputManager
            val list: List<TvInputInfo> = try { tim.tvInputList } catch (_: Exception) { emptyList() }
            val inp = list.firstOrNull { it.id.contains("com.sagemcom.stb.tvinput") }?.id
                ?: list.firstOrNull { it.id.contains("net.quber.tvinput") && it.id.endsWith("/HW1") }?.id
                ?: list.firstOrNull { it.id.contains("net.quber.tvinput") }?.id
            val chs = ChannelStore.load(app).filter { it.usable && it.id.toLongOrNull() != null }.sortedBy { it.lcn ?: Int.MAX_VALUE }
            EpgStore.warm(app)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                inputId = inp; channels = chs
                banner.setChannels(channels)
                ready = true
                Log.i(PERF, "datos listos (inputs + canales + EPG): ${SystemClock.uptimeMillis() - t0} ms")
                handleIntent(intent, first = true)
                if (started) startPlayback()
                if (pendingGrid) { pendingGrid = false; if (panel == null && channels.isNotEmpty()) { Log.i(KEY, "Guía encolada: abro"); openGrid() } }
                ui.postDelayed({ EpgDetails.refreshIfStale(app); EpgJob.schedule(app) }, 4000)
                CacheJanitor.start(app) // 0.8.12: limpieza de caché al arrancar (a los 8 s) y cada 2 h
            }
        }.apply { name = "zaptv-init"; start() }
        Thread { OttPlayer.logDecoderLimits() }.apply { priority = Thread.MIN_PRIORITY; start() }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent != null && ready) handleIntent(intent, first = false)
    }

    /** Pruebas automáticas (adb): --ez probe true registra cada 2 s el estado real de reproducción (ZapTV-PROBE). */
    private var probe = false
    private val probeTick = object : Runnable {
        override fun run() {
            if (!probe) return
            val ch = channels.getOrNull(idx)
            val o = ottP
            val main = if (ottMode && o != null) "OTT pos=${o.positionMs()} reloj=${o.wallClockOf(o.positionMs())} detrás=${o.behindMs()} ventana=${o.windowMs()} startover=${o.startOver != null} fotogramas=${o.framesRendered()}${u7d?.let { " u7d=«${it.title}» ${Ui.hm(it.startMs)} live=${o.isLiveWindow()} inicio=${o.windowStartWallMs()} pos=${posLabel(0)}" } ?: ""}"
                else "IPTV vídeo=$tvVideoNow ts=$tsAvailable tsCurrent=$tsCurrent"
            val pp = pipPlayer
            val pipS = if (pip != null) "PiP ${pipChannel?.id} listo=$pipReady fotogramas=${pp?.framesRendered()} audioEnPip=$audioOnPip control=${pip?.controlling} esquina=${pip?.corner} talla=${if (Prefs.pipSmall(this@PlayerActivity)) "S" else "M"} estado=${pipState.name}" else "sin PiP estado=${pipState.name}"
            Log.i("ZapTV-PROBE", "${ch?.id} ${ch?.name} | $main | trick=x$trick paused=$paused | $pipS | panel=${panel?.javaClass?.simpleName}")
            ui.postDelayed(this, 2000)
        }
    }

    /**
     * 0.8.18: canal de arranque. Antes, si la primera intención que llegaba era de prueba (vodProbe, pip…), se salía
     * antes de elegir canal y quedaba el índice 0 (1010 La 1 UHD, 4K con CAS denegado): tras instalar arrancaba ahí.
     * Ahora: el pedido, si no el último visto, y si no el primer favorito que no sea UHD.
     */
    private fun selectInitial(i: Intent) {
        val want = i.getStringExtra("channelId") ?: Prefs.current(this)
        var k = channels.indexOfFirst { it.id == want }
        if (k < 0) k = channels.indexOfFirst { it.favorite && !it.name.contains("UHD", true) }
        if (k < 0) k = channels.indexOfFirst { !it.name.contains("UHD", true) }.coerceAtLeast(0)
        idx = k
        Log.i(KEY, "canal de arranque: ${channels.getOrNull(k)?.let { "${it.id} ${it.name}" }} (pedido=${i.getStringExtra("channelId")}, último=${Prefs.current(this)})")
    }

    private fun handleIntent(i: Intent, first: Boolean) {
        if (first) selectInitial(i)
        if (i.hasExtra("probe")) { probe = i.getBooleanExtra("probe", false); ui.removeCallbacks(probeTick); if (probe) ui.post(probeTick) }
        i.getStringExtra("pip")?.let { id ->
            // PiP de prueba: si el canal pedido ya está en grande, se abre al momento; si no, al primer fotograma
            if (!i.hasExtra("channelId") && mainReady()) channels.firstOrNull { it.id == id }?.let { ch -> ui.postDelayed({ startPip(ch, origin = "prueba") }, 300) }
            else pendingPip = PendingPip(id, i.getStringExtra("channelId") ?: channels.getOrNull(idx)?.id, SystemClock.uptimeMillis(), "prueba")
        }
        // 0.8.16: sonda VOD de solo lectura (adb: --es vodProbe "TVPLAY_14028,SKY_10016")
        i.getStringExtra("vodProbe")?.let { ids -> Thread { try { OrangeApi(applicationContext).vodProbe(ids.split(',').map { it.trim() }.filter { it.isNotEmpty() }) } catch (e: Exception) { Log.w("ZapTV-VOD", "sonda: ${e.message}") } }.start(); return }
        // 0.9.0.1: pruebas adb: --es vod S|C abre Series o Cine sin teclas (VodActivity no está exportada)
        i.getStringExtra("vod")?.firstOrNull()?.let { sec -> closePanel(animated = false); openVod(sec); return }
        if (i.getBooleanExtra("pipClose", false)) { stopPip(animated = true); return }
        if (i.getBooleanExtra("pipControl", false)) { setPipControl(true); return } // pruebas adb: modo control sin teclas
        if (i.getBooleanExtra("pipSwap", false)) { swapPip(); return }
        // talla de prueba: --es pipSize S|M (lo mismo que INFO/verde en modo control del PiP)
        i.getStringExtra("pipSize")?.let { z -> if ((z == "S") != Prefs.pipSmall(this)) togglePipSize(); return }
        // U7D de prueba: --es u7d <canal> abre su guía; --es u7dPlay <canal>:<inicio ms> reproduce ese programa; --ez u7dExit true
        i.getStringExtra("u7d")?.let { id -> channels.firstOrNull { it.id == id }?.let { ch -> ui.postDelayed({ openCatchup(ch) }, 300) }; return }
        i.getStringExtra("u7dPlay")?.let { arg ->
            val id = arg.substringBefore(':'); val st = arg.substringAfter(':').toLongOrNull()
            val ch = channels.firstOrNull { it.id == id }
            if (ch != null && st != null) EpgDetails.lookup(this, id, st) { d ->
                if (d == null || d.pid == null) Log.w(KEY, "U7D prueba: sin programa ${id} @ $st") else { closePanel(animated = false); playCatchup(ch, CatchupStore.toProgram(d)) }
            }
            return
        }
        if (i.getBooleanExtra("u7dExit", false)) { exitCatchup(); return }
        if (i.hasExtra("pip") && !i.hasExtra("channelId")) return
        if (first) return
        val want = i.getStringExtra("channelId") ?: Prefs.current(this)
        var k = channels.indexOfFirst { it.id == want }
        if (k < 0) k = channels.indexOfFirst { it.favorite && !it.name.contains("UHD", true) }.coerceAtLeast(0)
        val same = k == idx && (videoOk || ottMode)
        idx = k
        if (!first && ZapState.zapFront) {
            if (!(same && i.getBooleanExtra("home", false))) tuneCurrent()
            if (i.getBooleanExtra("home", false)) openHome()
        }
    }

    override fun onStart() {
        super.onStart()
        placeClock()
        updateClock()
        ZapState.frontStart()
        started = true
        if (ready) startPlayback()
    }

    private fun startPlayback() {
        if (channels.isEmpty() || inputId == null) { curtain.message("No hay canales o input de TV"); fallbackToOrange("No hay canales o input de TV"); return }
        if (!intent.hasExtra("channelId") && channels.getOrNull(idx)?.ott == true && !canPlayOtt() && !intent.getBooleanExtra("novideo", false)) {
            startActivity(Intent(this, MainActivity::class.java).putExtra("standalone", true)); finish(); return
        }
        if (intent.getBooleanExtra("novideo", false)) { // solo para capturas de la interfaz (sin sintonizar)
            curtain.reveal()
            channels.getOrNull(idx)?.let { banner.show(it, 60_000) }
            when (intent.getStringExtra("panel")) { "menu" -> openMenu(); "grid" -> openGrid(); "options" -> openOptions(); "home" -> openHome() }
            return
        }
        tuneCurrent()
        val back = ZapState.wantHome; ZapState.wantHome = false
        if ((back || intent.getBooleanExtra("home", false)) && panel == null) { if (back) Log.i(KEY, "vuelta de VOD/Ajustes: pantalla de inicio"); openHome() }
        else homeBar?.let { b -> if (panel === b) { val n = b.signature(); if (n != homeSig) { homeSig = n; b.rebuild() } } }
    }

    override fun onStop() {
        started = false
        ui.removeCallbacksAndMessages(null)
        stopPip(animated = false)
        try { tv.reset() } catch (_: Exception) {}
        ottP?.stop() // ottMode se conserva: al volver, tuneCurrent/leaveOtt restauran la vista correcta
        tsAvailable = false; paused = false; trick = 0; shiftOtt = false; pendingShift = 0
        subs.visibility = View.GONE
        seekOsd.out()
        ZapState.frontStop()
        super.onStop()
    }

    override fun onDestroy() {
        // 0.8.18: liberar SIEMPRE los decodificadores (TvView y ExoPlayer, también el PiP) al destruir la actividad
        try { stopPip(animated = false) } catch (_: Exception) {}
        try { tv.reset() } catch (_: Exception) {}
        try { ottP?.stop() } catch (_: Exception) {}
        Log.i(KEY, "onDestroy: decodificadores liberados")
        super.onDestroy()
    }

    /** Atrás nunca cierra la actividad (red de seguridad si un panel no consumiera la tecla). */
    @Deprecated("Atrás no sale de ZapTV")
    override fun onBackPressed() { backLive() }

    // ---------- reproducción ----------
    private val callbacks = object : TvView.TvInputCallback() {
        override fun onConnectionFailed(inputId: String) { Log.i("ZapTV", "tv.onConnectionFailed"); if (!ottMode) fallbackToOrange("onConnectionFailed") }
        override fun onVideoAvailable(inputId: String) {
            Log.i("ZapTV", "tv.onVideoAvailable")
            videoOk = true; denied = false; ui.removeCallbacks(watchdog); status.videoReady(); failedOnce = false
            tvVideoNow = true; ui.removeCallbacks(tvStall); tvCbSeen = true
            if (!ottMode) channels.getOrNull(idx)?.let { Prefs.setIptvMiss(this@PlayerActivity, it.id, false) }
            firstFrame()
            applyPendingRestart()
        }
        override fun onVideoUnavailable(inputId: String, reason: Int) {
            Log.i("ZapTV", "tv.onVideoUnavailable reason=$reason")
            tvVideoNow = false; tvCbSeen = true
            if (ottMode) return
            if (pipMainLost("IPTV reason=" + reason)) return
            if (reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING || reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_BUFFERING) armTvStall()
            when (reason) {
                TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING, TvInputManager.VIDEO_UNAVAILABLE_REASON_BUFFERING ->
                    if (videoOk) showBuffering("tv reason=${reason}") // la primera carga la cubre la cortina
                // 9 = VIDEO_UNAVAILABLE_REASON_CAS_NO_LICENSE (API 30+). El input de Sagemcom lo manda cuando Viaccess
                // responde DENIED_NO_RIGHT (eVA_UI_DESCRAMBLING_KO_NO_RIGHT_EVENT) para la emisión IPTV, aunque el canal
                // esté contratado en OTT. No es inequívoco: reintento y, si sigue, OTT transparente.
                9 -> onCasDenied()
                else -> { Log.w("ZapTV", "sin señal: motivo $reason"); curtain.message("No llega imagen de ${channels.getOrNull(idx)?.name ?: "este canal"}") } // 0.9.2 (#11): el código solo al log
            }
        }
        override fun onTimeShiftStatusChanged(inputId: String, status: Int) { tsAvailable = status == TvInputManager.TIME_SHIFT_STATUS_AVAILABLE; if (tsAvailable) applyPendingRestart() }
        override fun onContentBlocked(inputId: String, rating: TvContentRating) { curtain.message("Contenido bloqueado por control parental") }
        override fun onTracksChanged(inputId: String, tracks: MutableList<TvTrackInfo>?) { refreshActiveStates() }
        override fun onTrackSelected(inputId: String, type: Int, trackId: String?) {
            if (type == TvTrackInfo.TYPE_AUDIO && defaultAudio == null && trackId != null) defaultAudio = trackId
            refreshActiveStates()
        }
    }

    /**
     * 0.9.1.2 (B34, r908 «principal IPTV vídeo=false mientras PiP»): en KAON, si el principal IPTV se queda sin imagen
     * con un PiP abierto (el PiP le quitó el decodificador), se cierra el PiP, se recuerda el par y se resintoniza el
     * principal: la pantalla grande no se queda en negro por el PiP. Una vez por zapping.
     */
    private fun pipMainLost(why: String): Boolean {
        if (!Deco.isKaon || pip == null || mainDecoderRecovered || !videoOk) return false
        if (SystemClock.uptimeMillis() - zapAt < ZAP_QUIET_MS) return false
        val ch = channels.getOrNull(idx) ?: return false
        mainDecoderRecovered = true
        val pid = pipChannel?.id
        Log.w(PIP_TAG, "principal " + ch.id + " sin imagen (" + why + ") con PiP " + pid + ": cierro el PiP y resintonizo el principal")
        pipNoDecPairs += pipPair(pid)
        pipTo(PipState.FAILED, "principal sin imagen")
        stopPip(animated = false)
        hint.show("PiP cerrado: este deco no puede mostrar " + ch.name + " y el PiP a la vez", 3500)
        ui.postDelayed({ if (!ottMode && channels.getOrNull(idx)?.id == ch.id) retune(ch) }, 600)
        return true
    }

    /** CAS sin derechos en IPTV: 1 reintento del tune; después la emisión OTT del mismo canal (o su variante HD). */
    private fun onCasDenied() {
        val ch = channels.getOrNull(idx) ?: return
        // 0.8.12 (Tarea 5): la app de Orange IGNORA reason 9 (TvViewPlayer.getStatusFromReason no lo trata y su paso a
        // OTT solo salta con reason 2, señal débil). En La 1 UHD el input da ~10 s de imagen y luego reason 9, y el
        // timeshift sigue avanzando: el flujo no se corta. Si el canal UHD YA tenía imagen, se hace como Orange: se
        // mantiene IPTV (UHD) sin re-tune ni OTT. Si nunca tuvo imagen, sigue el camino de siempre (re-tune y OTT).
        if (UHD_KEEP_IPTV_ON_CAS && ch.name.contains("UHD", true) && videoOk) {
            Log.i("ZapTV", "CAS reason 9 en ${ch.id} ${ch.name} con imagen previa: se mantiene IPTV UHD (como la app de Orange), sin OTT")
            return
        }
        // la imagen ya se ha perdido (La 1 UHD da ~8 s de imagen y luego reason 9): sin esto el reintento no se hacía
        denied = true; videoOk = false; ui.removeCallbacks(watchdog); ui.removeCallbacks(tvStall)
        if (casRetries < 1) {
            casRetries++
            Log.i("ZapTV", "CAS sin derechos (reason 9) en ${ch.id} ${ch.name}: reintento del tune")
            ui.postDelayed({ if (channels.getOrNull(idx)?.id == ch.id && !videoOk && !ottMode) retune(ch) }, 1500)
            return
        }
        if (canPlayOtt()) {
            Log.i("ZapTV", "CAS sin derechos en IPTV para ${ch.name}: paso transparente a OTT")
            casOtt = true; ottRetries = 1
            playOtt(ch)
            return
        }
        if (!casVariant(ch)) notIncluded(ch)
    }

    private fun retune(ch: Channel) {
        val inp = inputId ?: return
        try { tv.tune(inp, TvContract.buildChannelUri(ch.id.toLong()), bundle()) } catch (_: Exception) {}
    }

    /** La 1 UHD sin derechos ni OTT: se prueba la variante HD del mismo canal. */
    private fun casVariant(ch: Channel): Boolean {
        if (!ch.name.contains("UHD", true)) return false
        val base = ch.name.replace("UHD", "", true).trim()
        val k = channels.indexOfFirst { it.id != ch.id && it.name.replace("HD", "", true).trim().equals(base, true) }
        if (k < 0) return false
        Log.i("ZapTV", "${ch.name} sin derechos: variante ${channels[k].name}")
        zapTo(k)
        status.show("${ch.name} no disponible: ${channels[k].name}", autoClearMs = 3000)
        return true
    }

    /** Primer fotograma del principal (IPTV u OTT): fuera la cortina y lo que estuviera pendiente. */
    private fun firstFrame() {
        curtain.reveal()
        status.videoReady()
        if (topDiagPending) { topDiagPending = false; ui.postDelayed({ if (!isFinishing) logTopOverlays("zapping " + channels.getOrNull(idx)?.id) }, 1500) }
        if (!perfVideoLogged) { perfVideoLogged = true; Log.i(PERF, "onCreate -> primer fotograma de vídeo: ${SystemClock.uptimeMillis() - t0} ms") }
        pendingPicker?.let { (id, type) ->
            pendingPicker = null
            if (channels.getOrNull(idx)?.id == id) ui.postDelayed({ if (panel == null) openTrackPicker(type) }, 900)
        }
        pendingPip?.let { pp ->
            pendingPip = null
            val main = channels.getOrNull(idx)
            val age = SystemClock.uptimeMillis() - pp.at
            val ch = channels.firstOrNull { it.id == pp.id }
            when {
                ch == null || ch.id == main?.id -> Log.i(PIP_TAG, "pendiente ${pp.id} (${pp.why}) descartado: es el principal")
                pp.mainId != main?.id -> Log.i(PIP_TAG, "pendiente ${pp.id} (${pp.why}) descartado: era para ${pp.mainId}, principal ${main?.id}")
                age > PIP_PENDING_MS -> Log.i(PIP_TAG, "pendiente ${pp.id} (${pp.why}) descartado: caducado (${age} ms)")
                Deco.isKaon && pipPair(pp.id) in pipNoDecPairs -> Log.i(PIP_TAG, "pendiente " + pp.id + " descartado: par sin decodificador en KAON")
                else -> {
                    val g = pipGen
                    ui.postDelayed({ if (pipGen == g && pip == null && channels.getOrNull(idx)?.id == pp.mainId) startPip(ch, origin = pp.why) }, 400)
                }
            }
        }
    }

    private fun bundle() = Bundle().apply { putBoolean("isIptv", true); putBoolean("com.sagemcom.stb.TvInput.tune.pip", false) }

    private fun tuneCurrent() {
        val ch = channels.getOrNull(idx) ?: return
        val inp = inputId ?: return
        paused = false; tsAvailable = false; videoOk = false; denied = false
        startOverLoading = false; startOverTrick = 0; pendingTrick = 0; trickWallValid = false
        clearCatchup()
        cancelTrick(); shiftOtt = false; pendingShift = 0; casOtt = false; casRetries = 0; defaultAudio = null
        tsStart = 0; tsCurrent = 0; tsStartRaw = 0; tsCurrentRaw = 0; tsRelative = false; relBase = Long.MAX_VALUE
        ui.removeCallbacks(watchdog)
        seekOsd.out(); subs.visibility = View.GONE
        // 0.9.1.2 (B36): fuera cualquier pastilla del canal anterior («Cargando…», «Canal N», errores) al sintonizar
        zapAt = SystemClock.uptimeMillis(); status.show(null); topDiagPending = true
        curtain.channel(ch)
        pipBeforeTune(ch)
        if (ch.ott) { // el input de Sagemcom no resuelve canales OTT: SIEMPRE reproductor propio
            ottRetries = 0
            if (canPlayOtt()) playOttDebounced(ch)
            else { leaveOtt(); banner.show(ch); curtain.message("${ch.name}: inicia sesión de Orange TV en Ajustes de ZapTV") }
            return
        }
        leaveOtt()
        tvVideoNow = false; tvStallRetries = 0; tvCbSeen = false
        armTvStall(if (Prefs.iptvMiss(this, ch.id) && canPlayOtt()) TV_MISS_MS else TV_STALL_MS)
        if (ch.source == null) ui.postDelayed(watchdog, 10_000)
        Prefs.setCurrent(this, ch.id); Prefs.pushRecent(this, ch.id)
        try { tv.setCaptionEnabled(false) } catch (_: Exception) {} // 0.8.22: subtítulos desactivados por defecto
        try { tv.tune(inp, TvContract.buildChannelUri(ch.id.toLong()), bundle()) }
        catch (e: Exception) { fallbackToOrange("tune: ${e.javaClass.simpleName}") }
        if (audioOnPip) tv.setStreamVolume(0f)
        banner.show(ch)
    }

    // ---------- OTT (ExoPlayer + Widevine) ----------
    /** Zapping rápido por canales OTT: solo se resuelve el canal en el que se para (antirrebote 250 ms). */
    private var pendingOtt: Runnable? = null
    private fun playOttDebounced(ch: Channel) {
        val now = SystemClock.uptimeMillis()
        val fast = now - lastOttZap < 400
        lastOttZap = now
        pendingOtt?.let { ui.removeCallbacks(it) }; pendingOtt = null
        if (!fast) { playOtt(ch); return }
        if (ottMode) ottP?.stop() // el anterior se para ya; no se pide manifiesto hasta que el zapping se detenga
        banner.show(ch)
        val r = Runnable { pendingOtt = null; if (channels.getOrNull(idx)?.id == ch.id) playOtt(ch) }
        pendingOtt = r; ui.postDelayed(r, 250)
    }

    private fun playOtt(ch: Channel, startOverPid: String? = null) {
        if (startOverPid == null) clearCatchup()
        try { tv.reset() } catch (_: Exception) {}
        tv.visibility = View.GONE; ottSurface.visibility = View.VISIBLE
        ottMode = true
        Prefs.setCurrent(this, ch.id); Prefs.pushRecent(this, ch.id)
        banner.show(ch)
        ott.muted = audioOnPip // el principal suena siempre, salvo que el sonido se haya pasado al PiP
        ott.play(ch.id, startOverPid)
    }

    /**
     * "Desde el principio" del programa que se emitía a la hora [wall]: fuente startover de Orange (catchup con el
     * referenceProgramId de la EPG, como el addon). Al estar lista salta a [wall] y, si [resumeTrick] != 0, sigue el
     * barrido a esa velocidad. Devuelve false si no hay programa/cuenta (el llamante decide).
     */
    private var startOverTrick = 0
    private fun startOverAt(ch: Channel?, wall: Long, resumeTrick: Int, seekWall: Long = wall): Boolean {
        if (ch == null || !OrangeSession.available(this)) return false
        val p = EpgStore.programs(this, ch.id).firstOrNull { it.startMs <= wall && wall < it.endMs } ?: return false
        if (wall - p.startMs < 5_000) return false // ya en el principio del programa
        clearCatchup()
        Log.i(KEY, "startover ${ch.id} ${ch.name}: «${p.title}» desde ${Ui.hm(p.startMs)}, salto a ${Ui.hm(wall)} y barrido x$resumeTrick")
        trick = 0; ui.removeCallbacks(trickTick)
        startOverLoading = true; startOverPause = false
        ui.removeCallbacks(startOverGuard); ui.postDelayed(startOverGuard, 20_000)
        // 0.8.15: en un barrido (retroceso en directo) no es "desde el principio": la pastilla sigue con la velocidad y
        // nada más (sin texto de carga encima ni debajo); la hora del marco se queda quieta hasta tener imagen.
        if (resumeTrick != 0) { status.videoReady(); seekOsd.showLoading(if (resumeTrick > 0) R.drawable.ic_ff else R.drawable.ic_rew, "x${Math.abs(resumeTrick)}", "No se pudo seguir retrocediendo") }
        else seekOsd.showLoading(R.drawable.ic_restart, "Cargando desde el principio…", "No se pudo cargar desde el principio")
        if (resumeTrick != 0) showLiveShiftBar("carga")
        EpgDetails.complete(this, ch.id, p) { full ->
            val pid = full.pid
            if (channels.getOrNull(idx)?.id != ch.id) { seekOsd.doneLoading(); return@complete }
            if (pid.isNullOrBlank()) { startOverLoading = false; trickWallValid = false; Log.w(KEY, "startover: sin referenceProgramId"); seekOsd.show(R.drawable.ic_info, "Este programa no está disponible desde el principio", null, false); return@complete }
            if (!ottMode) { shiftOtt = true; ottRetries = 1; curtain.channel(ch) }
            pendingRestart = ch.id to seekWall; startOverTrick = resumeTrick
            playOtt(ch, pid)
        }
        return true
    }

    /** Fin del diferido desde startover: vuelta a la fuente del directo (IPTV si el canal es IPTV). */
    private fun backToLiveSource() {
        val ch = channels.getOrNull(idx) ?: return
        paused = false
        if (shiftOtt && !ch.ott) { shiftOtt = false; tuneCurrent() } else ott.play(ch.id)
    }

    private fun leaveOtt() {
        pendingOtt?.let { ui.removeCallbacks(it) }; pendingOtt = null
        if (!ottMode) return
        ottP?.stop(); ottMode = false
        ottSurface.visibility = View.GONE; tv.visibility = View.VISIBLE
    }

    override fun onOttReady() {
        videoOk = true; status.videoReady(); if (!startOverLoading) seekOsd.doneLoading()
        OrangeAccount.setLastError(this, null)
        firstFrame()
        applyPendingRestart()
        if (pendingShift != 0) ui.postDelayed({ applyPendingShift() }, 400)
        if (u7d != null && u7dSeekPending) {
            u7dSeekPending = false
            channels.getOrNull(idx)?.let { CatchupStore.markOk(this, it.id) }
            ui.postDelayed({ startCatchupAt() }, 300)
        }
    }
    override fun onOttEnded() {
        if (u7d != null) { exitCatchup("Fin del programa"); return }
        // 0.8.10: la fuente "desde el principio" es un manifiesto cerrado; al llegar a su final se volvía a quedar parada
        if (ottP?.startOver != null) { cancelTrick(); paused = false; Log.i(KEY, "fin de la fuente desde el principio: vuelta al directo"); backToLiveSource(); seekOsd.show(R.drawable.ic_live, "En directo", 1f, false) }
    }
    override fun onOttPlaying() { videoOk = true; status.videoReady(); if (!startOverLoading) seekOsd.doneLoading(); firstFrame() }
    override fun onOttTracks() { if (defaultAudio == null) defaultAudio = ottP?.audioTracks()?.firstOrNull { it.selected }?.let { "${it.group}:${it.index}" }; refreshActiveStates() }
    override fun onOttBuffering() { if (videoOk && !paused && trick == 0 && !startOverLoading && pendingShift == 0) showBuffering("ott") }

    /**
     * 0.9.1.2 (B36, «barra negra traslúcida arriba al cambiar de canal»): la pastilla «Cargando…» (StatusPill, negro 70 %,
     * arriba a la derecha) salía en los zappings por los avisos de búfer que llegan justo después del primer fotograma
     * (o tardíos del canal anterior). Ya no se enseña mientras la cortina tapa la pantalla ni en los primeros
     * [ZAP_QUIET_MS] tras sintonizar: solo un búfer real con el canal ya asentado.
     */
    private fun showBuffering(why: String) {
        val quiet = SystemClock.uptimeMillis() - zapAt < ZAP_QUIET_MS
        if (quiet || (curtain.visibility == View.VISIBLE && !curtain.revealed)) { Log.i(KEY, "búfer (${why}) en zapping: sin pastilla"); return }
        status.show("Cargando…", autoClearMs = 6000, loading = true)
    }

    /** 0.9.1.2 (B36): diagnóstico tras cada zapping: qué vistas quedan visibles en la franja superior (log ZapTV-TOP). */
    private fun logTopOverlays(why: String) {
        val lim = dp(160)
        val vis = ArrayList<String>()
        for (i in 0 until root.childCount) {
            val v = root.getChildAt(i)
            if (v.visibility != View.VISIBLE || v.alpha < 0.02f || v.height <= 0 || v.top >= lim) continue
            if (v === tv || v === ottSurface) continue
            val bg = (v.background as? android.graphics.drawable.ColorDrawable)?.color?.let { Integer.toHexString(it) } ?: v.background?.javaClass?.simpleName ?: "-"
            val txt = if (v is TextView) " «" + v.text.toString().take(24) + "»" else ""
            vis += v.javaClass.simpleName + "[" + v.left + "," + v.top + "-" + v.right + "," + v.bottom + " a=" + String.format(Locale.ROOT, "%.2f", v.alpha) + " bg=" + bg + txt + "]"
        }
        Log.i(TOP_TAG, why + ": " + (if (vis.isEmpty()) "nada arriba" else vis.joinToString(" ")) + " cortina=" + curtain.visibility + "/" + String.format(Locale.ROOT, "%.2f", curtain.alpha))
    }
    override fun onOttCues(text: CharSequence?) {
        if (text == null) { subs.visibility = View.GONE; return }
        subs.text = text; subs.visibility = View.VISIBLE
    }
    override fun onOttError(msg: String) {
        seekOsd.doneLoading()
        val ch = channels.getOrNull(idx) ?: return
        Log.w("ZapTV", "OTT ${ch.name}: $msg")
        u7d?.let { p ->
            Log.w(KEY, "U7D no disponible para ${ch.name} «${p.title}»: $msg")
            if (u7dSeekPending) p.pid?.let { CatchupStore.markFail(this, ch.id, it) } // solo si nunca llegó a reproducirse
            exitCatchup("Este programa no está disponible en Últimos 7 días")
            return
        }
        if (ottP?.startOver != null) {
            Log.w(KEY, "startover no disponible para ${ch.name}: $msg; vuelvo al directo")
            val sweep = startOverTrick; val wasSweep = startOverLoading && trickWallValid
            pendingRestart = null; startOverTrick = 0; startOverLoading = false; trickWallValid = false
            // 0.8.18: solo si Orange dice que no hay catch-up; un fallo de decodificador no marca el canal
            if (!msg.contains("DECODER", true) && !msg.contains("Decoder")) { val k = soKey(ch, programAt(ch, System.currentTimeMillis())); noStartOver += k; Log.i(KEY, "sin desde el principio: $k") }
            if (wasSweep && sweep < 0) {
                // 0.8.15: canal sin startover (p. ej. La Séptima): se sigue retrocediendo en la ventana del directo OTT
                Log.i(KEY, "sin startover en ${ch.name}: barrido x$sweep en la ventana del directo")
                paused = false
                pendingShift = -2; pendingTrick = sweep; ott.play(ch.id)
                return
            }
            backToLiveSource()
            ui.postDelayed({ seekOsd.show(R.drawable.ic_info, "Este programa no está disponible desde el principio", null, false) }, 600)
            return
        }
        if (shiftOtt && !ch.ott) { shiftSourceFailed(msg); return }
        if (casOtt && !ch.ott) {
            Log.w("ZapTV", "OTT de respaldo (CAS) no disponible para ${ch.name}: $msg")
            casOtt = false
            if (!casVariant(ch)) { leaveOtt(); notIncluded(ch) }
            return
        }
        if (ottMode && pip != null && !mainDecoderRecovered && (msg.contains("DECODER", true) || msg == OttPlayer.FROZEN)) {
            // 0.9.0.1: fallo del decodificador del principal con un PiP abierto (0.9.0: Neox negro con La 1 UHD en el PiP):
            // se cierra el PiP (libera su decodificador) y se recupera el principal una vez, sin ir a Orange
            mainDecoderRecovered = true
            if (Deco.isKaon) pipNoDecPairs += pipPair(pipChannel?.id)
            Log.w(PIP_TAG, "principal ${ch.id} falla ($msg) con PiP ${pipChannel?.id}: cierro el PiP y recupero el principal")
            stopPip(animated = false)
            status.show("Recuperando ${ch.name}…", loading = true)
            ui.postDelayed({ if (ottMode && channels.getOrNull(idx)?.id == ch.id) ott.play(ch.id) }, 800)
            return
        }
        OrangeAccount.setLastError(this, "${ch.lcn ?: ""} ${ch.name}: ${msg.removePrefix(OttPlayer.SOURCE_PREFIX)}")
        if (ottRetries < 1 && ottMode) {
            ottRetries++
            if (!videoOk) curtain.channel(ch) else status.show("Reintentando ${ch.name}…", loading = true)
            ui.postDelayed({ if (ottMode && channels.getOrNull(idx)?.id == ch.id) ott.play(ch.id) }, 1500)
        } else if (!videoOk) curtain.message("No se pudo reproducir ${ch.name}")
        else status.show(if (msg == OttPlayer.FROZEN) "${ch.name}: la imagen se ha congelado" else "No se pudo reproducir ${ch.name}: ${msg.removePrefix(OttPlayer.SOURCE_PREFIX)}", sticky = true)
    }
    private var ottRetries = 0

    /** Solo canales IPTV que el input TIF no sintoniza: los reproduce la app de Orange (VoicePortal). Nunca OTT. */
    private fun delegateToOrange(ch: Channel, why: String) {
        Log.i("ZapTV", "delegando ${ch.name} en Orange: $why")
        if (Zapper.switchChannel(this, ch)) {
            OverlayController.showBanner(this, ch, 7000)
            finish()
        } else curtain.message("No se pudo abrir ${ch.name}")
    }

    private fun fallbackToOrange(why: String) {
        Log.w("ZapTV", "reproductor propio no disponible: $why")
        if (failedOnce) return
        failedOnce = true
        channels.getOrNull(idx)?.let { if (!it.ott) delegateToOrange(it, why) }
    }

    private var prevIdx = -1

    /**
     * 0.9.2 (#11/M13): error con salida. El canal no contratado deja de ser un callejón: aviso con
     * «Siguiente canal» (foco) y «Volver» (canal anterior). Solo si no hay otro panel abierto; CH +/− lo cierran.
     */
    private fun notIncluded(ch: Channel) {
        curtain.message("Este canal no está en tu suscripción")
        if (panel != null || isFinishing) return
        val here = idx
        val prev = channels.getOrNull(prevIdx)?.takeIf { prevIdx >= 0 && prevIdx != here }
        // 0.9.2.1: Figma 6.4 «Canal no incluido: error con salida» (patrón de error a pantalla completa)
        val v = ErrorPanel(this, "Este canal no está en tu suscripción",
            "Tu oferta de Orange no incluye ${ch.name}. Puedes seguir zapeando o verlo en la app de Orange TV si lo tienes contratado allí.",
            "CH + / − sigue funcionando", onBack = { closePanel(); if (idx == here && prev != null) zapTo(prevIdx) })
        v.action("Siguiente canal", R.drawable.ic_skip_next) { closePanel(); if (idx == here) zapTo(here + 1) }
        v.action("Abrir en Orange TV", R.drawable.ic_open) { if (Zapper.openOrange(this)) finish() }
        if (prev != null) v.action("Volver a ${prev.name}", R.drawable.ic_back) { closePanel(); if (idx == here) zapTo(prevIdx) }
        v.tag = TAG_NOT_INCLUDED
        addPanel(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        Log.i(KEY, "no incluido: ${ch.id} ${ch.name} -> aviso con acción")
    }

    /** 0.9.2 (M14): lo que necesita la cuenta lo dice y lleva a Ajustes (antes, texto de 4,5 s sin salida). */
    private fun accountNotice(title: String, detail: String) {
        if (isFinishing) return
        banner.setInteractive(false)
        // 0.9.2.1 (Figma B2 256-387 «Aviso con acción»): panel de 1100 px en x = 350, y = 296; candado 36 px, título 40,
        // texto 24, «Abrir Ajustes de cuenta» (foco) y «Ahora no»; relleno 40/32, hueco 16
        val v = ActionNotice(this, R.drawable.ic_lock, 36f, title, detail, 1100f, 40f, 32f, 16f, onBack = { closePanel() }) { lp ->
            lp.gravity = Gravity.TOP or Gravity.START; lp.leftMargin = V092.px(this, 350f); lp.topMargin = V092.px(this, 296f)
        }
        v.action("Abrir Ajustes de cuenta", R.drawable.ic_settings) { closePanel(); startActivity(Intent(this, SettingsActivity::class.java)) }
        v.action("Ahora no", R.drawable.ic_close) { closePanel() }
        addPanel(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private fun zapTo(i: Int) {
        if (channels.isEmpty()) return
        val n = ((i % channels.size) + channels.size) % channels.size
        if (n != idx) prevIdx = idx
        if (panel?.tag == TAG_NOT_INCLUDED) closePanel(animated = false)
        idx = n
        tuneCurrent()
    }

    // ---------- teclas ----------
    private var swallowOk = false
    private var okLongFired = false

    private fun isOk(k: Int) = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER

    private fun isMedia(k: Int) = k in MEDIA

    private fun bannerButtons() { channels.getOrNull(idx)?.let { banner.show(it); banner.setInteractive(true) } }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down) clock.poke()
        if (panel != null) pokePanelIdle()
        if (down && event.repeatCount == 0 && k !in KNOWN)
            Log.i(KEY, "tecla desconocida keyCode=$k (${KeyEvent.keyCodeToString(k)}) scan=${event.scanCode} disp=${event.device?.name}")
        if (!ready) {
            // 0.8.10: Guía pulsada antes de tener canales/EPG: se encola y se abre en cuanto estén listos
            if ((k == KeyEvent.KEYCODE_GUIDE || k == KeyEvent.KEYCODE_PROG_RED) && down && event.repeatCount == 0) { pendingGrid = true; Log.i(KEY, "Guía pulsada antes de estar listo: encolada") }
            return if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_GUIDE || k == KeyEvent.KEYCODE_PROG_RED) true else super.dispatchKeyEvent(event)
        }
        if (swallowOk && isOk(k)) { if (!down) swallowOk = false; return true }
        // timeshift en las teclas multimedia (también con la miniguía o el banner abiertos; no en una confirmación)
        if (isMedia(k) && panel !is ConfirmView) { if (down) mediaKey(k, event.repeatCount); return true }
        // OK o Atrás durante el avance/retroceso: reanuda a x1 en ese punto
        if (trick != 0 && (isOk(k) || k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE)) { if (!down) endTrick(resume = true); return true }
        // 0.9.2: el aviso «no incluido» no bloquea el zapping: CH +/− lo cierran y siguen
        if (panel?.tag == TAG_NOT_INCLUDED && (k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_CHANNEL_DOWN)) closePanel(animated = false)
        if (panel != null) return super.dispatchKeyEvent(event) // los paneles gestionan sus teclas (Atrás cierra)
        val p = pip
        // 0.9.3 (Figma U 296-2128): una tecla dirigida al PiP (OK, Atrás, INFO/verde o cualquiera en modo control) vuelve
        // a mostrar la cabecera y las pistas otros 10 s
        val pipChrome = p?.chromeShown == true
        if (p != null && down && event.repeatCount == 0 && (p.controlling || isOk(k) || k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE || k == KeyEvent.KEYCODE_INFO || k == KeyEvent.KEYCODE_PROG_GREEN)) p.wake()
        // 0.8.22: tras un OK largo (talla del PiP) el PiP se recrea fuera del modo control: su OK (repeticiones y
        // soltar) no debe llegar a nada más
        if (pipOkLong && isOk(k)) { if (!down) { pipOkLong = false; p?.let { setPipControl(true) } }; return true }
        if (p != null && p.controlling && pipControlKey(event)) return true
        // 0.8.25 (B15): Atrás corto no cierra el PiP (tampoco fuera del modo control); solo Atrás largo
        if ((p != null || pipBackLong) && (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) && pipBackKey(event)) return true
        if (banner.interactive) {
            banner.touch()
            when (k) {
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { if (!down) banner.back(); return true }
                // 0.9.3 (Figma I · 1.4): INFO abre y cierra la sinopsis completa dentro del banner («INFO Sinopsis breve»)
                KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_GREEN -> { if (!down) banner.toggleSynopsis(); return true }
                KeyEvent.KEYCODE_DPAD_UP -> { if (down && event.repeatCount == 0) banner.back(); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> return true
            }
            return super.dispatchKeyEvent(event)
        }
        // 0.9.2 (M1): con dígitos en curso, OK confirma el canal al momento
        if (isOk(k) && digits.isNotEmpty() && p == null) { if (!down) { ui.removeCallbacks(commitDigits); commitDigits.run() }; return true }
        if (isOk(k)) {
            // 0.8.26 (B8): con el PiP visible, OK largo cambia la talla aunque no estemos en modo control
            // (antes abría el menú de opciones). También cuenta un UP ≥ 400 ms sin repeticiones (mando / adb).
            val longOk = event.eventTime - event.downTime >= 400 || event.isLongPress
            if (p != null) {
                if (down) {
                    if (event.repeatCount == 0) { okLongFired = false; ringArm(p) }
                    else if (!okLongFired && longOk) {
                        okLongFired = true; swallowOk = true; pipOkLong = true; ring.done()
                        togglePipSize(); setPipControl(true)
                    }
                } else {
                    if (!okLongFired) ring.cancel()
                    if (!okLongFired && longOk) {
                        okLongFired = true; pipOkLong = true
                        togglePipSize(); setPipControl(true)
                    } else if (!okLongFired) {
                        // 0.9.3: con la cabecera y las pistas del PiP a la vista, OK hace lo que dice la pista («OK Intercambiar»)
                        if (pipChrome) swapPip() else if (u7d != null) u7dOk() else openMenu()
                    }
                    if (!down) pipOkLong = false
                }
                return true
            }
            // M9: umbral único 400 ms con anillo (antes 450 ms sin indicación)
            if (down) {
                if (event.repeatCount == 0) { okLongFired = false; ringArm(null) }
                else if (!okLongFired && event.eventTime - event.downTime >= V092.LONG_PRESS_MS) { okLongFired = true; swallowOk = true; ring.done(); openOptions() }
            } else if (!okLongFired) {
                // 0.8.9b: en Últimos 7 días, OK enseña la barra del boceto (antes abría la miniguía del directo)
                if (event.eventTime - event.downTime >= V092.LONG_PRESS_MS) { ring.done(); openOptions() } else { ring.cancel(); if (u7d != null) u7dOk() else openMenu() }
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) { if (!down && !event.isCanceled) backLive(); return true }
        if (!down) return k in HANDLED || super.dispatchKeyEvent(event)
        when (k) {
            // 0.8.9b: en U7D, IZQ./DER./ARRIBA enseñan la barra del boceto (sin entrar en los botones)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { if (event.repeatCount == 0) { if (u7d != null) showCatchupBar("flecha") else bannerButtons() }; return true }
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_GREEN,
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                // 0.9.2.1 (Figma 2.1): con la barra de pausa a la vista, ▼ = «Ir al directo» (botón principal)
                if (k == KeyEvent.KEYCODE_DPAD_DOWN && liveShiftView.showing && shiftProg != null) { if (event.repeatCount == 0) goLive(); return true }
                // 0.9.3 (Figma 3.5b): en Últimos 7 días con la barra a la vista, ▼ = «Desde el principio» (botón principal)
                if (k == KeyEvent.KEYCODE_DPAD_DOWN && liveShiftView.showing && u7d != null) { if (event.repeatCount == 0) startCatchupAt(); return true }
                if (event.repeatCount == 0) bannerButtons(); return true }
            KeyEvent.KEYCODE_DPAD_UP -> { if (event.repeatCount == 0) { if (u7d != null) showCatchupBar("arriba") else channels.getOrNull(idx)?.let { banner.show(it) } }; return true }
        }
        when (k) {
            KeyEvent.KEYCODE_CHANNEL_UP -> zapTo(idx + 1)
            KeyEvent.KEYCODE_CHANNEL_DOWN -> zapTo(idx - 1)
            KeyEvent.KEYCODE_PROG_YELLOW -> openMenu()
            KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_PROG_RED -> { Log.i(KEY, "Guía (tecla $k)"); openGrid() }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_PROG_BLUE, KeyEvent.KEYCODE_SETTINGS -> openOptions()
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> numberKey(k - KeyEvent.KEYCODE_0)
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }

    /** Atrás en directo: cierra la capa de arriba (el PiP solo con Atrás largo, ver [pipBackKey]). Nunca finish(). */
    private fun backLive() {
        when {
            u7d != null -> exitCatchup() // en Últimos 7 días, Atrás vuelve al directo (aunque se vea el banner o el aviso)
            // 0.9.2.1 (David, 12/12 23:17): en pausa/diferido, Atrás = «Ir al directo» (cierra la barra y vuelve al punto en directo)
            shiftProg != null && (paused || liveShiftView.showing) -> { Log.i(KEY, "Atrás en pausa: ir al directo"); goLive() }
            seekOsd.showing && !paused -> seekOsd.out()
            banner.visibility == View.VISIBLE -> banner.hideSoft()
            // 0.8.18: Atrás sin capas abre la pantalla de inicio (5-122); repetir Atrás siempre acaba ahí
            else -> { Log.i(KEY, "Atrás en directo: pantalla de inicio"); openHome() }
        }
    }

    /** 0.8.18: Atrás en la pantalla de inicio: primer toque avisa, segundo (en 2,5 s) sale a Orange TV. */
    private var homeBackAt = 0L
    private fun homeBack() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - homeBackAt < 2500) {
            Log.i(KEY, "Atrás x2 en inicio: salir a Orange TV")
            homeBackAt = 0
            if (Zapper.openOrange(this)) finish()
        } else {
            homeBackAt = now
            Log.i(KEY, "Atrás en inicio: aviso de salida")
            hint.show("Pulsa Atrás otra vez para salir a Orange TV")
        }
    }

    private fun openVod(section: Char) {
        Log.i(KEY, "pestaña VOD ${VodActivity.sectionName(section)}")
        startActivity(Intent(this, VodActivity::class.java).putExtra(VodActivity.EXTRA_SECTION, section.toString()))
    }

    private var digits = ""
    private val commitDigits = Runnable {
        val n = digits.toIntOrNull(); digits = ""
        val k = channels.indexOfFirst { it.lcn == n }
        if (k >= 0) zapTo(k) else status.show("No hay canal ${n ?: ""}", autoClearMs = 2000)
    }
    private fun numberKey(d: Int) {
        if (digits.length >= 4) digits = ""
        digits += d
        // 0.9.2 (M1): «Canal 8 · Telemadrid» y confirmación automática si ningún LCN más largo empieza así
        val exact = channels.firstOrNull { it.lcn?.toString() == digits }
        val longer = channels.any { val s = it.lcn?.toString(); s != null && s.length > digits.length && s.startsWith(digits) }
        status.show("Canal $digits" + (exact?.let { " · ${it.name}" } ?: ""))
        ui.removeCallbacks(commitDigits)
        ui.postDelayed(commitDigits, if (exact != null && !longer) 600 else 1500)
    }

    // ---------- timeshift (teclas multimedia: solo pausa, avance y retroceso) ----------
    /** Velocidad de avance/retroceso: 0 = normal; ±2..±64 (como Movistar). */
    private var trick = 0
    /** Posición del barrido: OTT = ms dentro de la ventana; IPTV (TvView) = hora de reloj. */
    private var trickPos = 0L
    private val trickTick = object : Runnable {
        override fun run() { if (trick != 0) { stepTrick(); if (trick != 0) ui.postDelayed(this, TRICK_TICK_MS) } }
    }
    /** Canal IPTV que se está viendo por su emisión OTT para poder pausar/retroceder (TvView sin timeshift). */
    private var shiftOtt = false
    /** Acción a aplicar cuando la fuente OTT esté lista: 1 pausa, ±1 de velocidad (FF/REW). */
    private var pendingShift = 0

    private fun mediaKey(k: Int, repeat: Int) {
        if (repeat > 0) return // mantener pulsado no acelera: cada pulsación sube un nivel
        Log.i(KEY, "multimedia ${KeyEvent.keyCodeToString(k)} trick=x$trick paused=$paused ott=$ottMode shiftOtt=$shiftOtt ts=$tsAvailable")
        val action = when (k) {
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> 2
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> -2
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PAUSE -> 1
            else -> 0
        }
        // IPTV: el timeshift del input de Sagemcom (búfer de 1 min, timeShiftSeekTo sin efecto real en la imagen) no
        // sirve para avanzar/retroceder: FF/REW pasan SIEMPRE a la fuente OTT del canal (y de ahí a startover).
        // 0.8.15: mientras se carga la fuente del barrido (OTT o startover) las teclas solo cambian la velocidad o el
        // estado pendiente; antes una segunda pulsación relanzaba la carga (cortina de canal, parecía un zapping) o
        // decía "no permite avanzar" y el play no hacía nada (el barrido seguía al terminar la carga).
        if (action != 0 && (startOverLoading || (pendingShift != 0 && shiftOtt))) { keyWhileLoading(action); return }
        if (action == -2 && trick == 0 && u7d == null && directStartOver()) return
        if (action != 0 && (!canShift() || (!ottMode && action != 1)) && switchToShiftSource(action)) return
        when (k) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (trick != 0) endTrick(resume = true) else togglePause()
            KeyEvent.KEYCODE_MEDIA_PLAY -> when { trick != 0 -> endTrick(resume = true); paused -> togglePause(); else -> showPosition(R.drawable.ic_play) }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> when { trick != 0 -> endTrick(resume = false); !paused -> togglePause() }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> trickPress(1)
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> trickPress(-1)
            KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT -> seekBy(60_000)
            KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> seekBy(-60_000)
        }
    }

    /** Velocidad que se aplicará al terminar la carga (startover o fuente OTT): 0 = x1. */
    private var pendingTrick = 0
    private var startOverLoading = false
    /** Seguro: si la carga no termina nunca, las teclas vuelven a su función normal. */
    private val startOverGuard = Runnable { if (startOverLoading) { Log.w(KEY, "startover: carga sin terminar en 20 s"); startOverLoading = false; trickWallValid = false; startOverTrick = 0 } }
    private var startOverPause = false
    /**
     * Programas cuyo startover ha fallado en esta sesión (no se intenta el atajo directo otra vez y el botón "Ver desde el
     * principio" sale desactivado). 0.8.22: la marca es por PROGRAMA (canal + programa en emisión), no por canal: antes,
     * un fallo dejaba el canal entero sin "desde el principio" hasta reiniciar, aunque el programa siguiente sí lo tuviera,
     * y el botón seguía activo para el programa que había fallado.
     */
    private val noStartOver = HashSet<String>()
    private fun soKey(ch: Channel, p: Program) = "${ch.id}@${p.pid ?: p.startMs}"

    private fun nextSpeed(cur: Int, dir: Int) = when {
        cur == 0 -> 2 * dir
        Integer.signum(cur) == dir -> (Math.abs(cur) * 2).coerceAtMost(64) * dir
        Math.abs(cur) > 2 -> cur / 2
        else -> 0
    }

    private fun keyWhileLoading(action: Int) {
        val so = startOverLoading
        var sp = if (so) startOverTrick else pendingTrick
        when (action) {
            1 -> if (sp != 0) sp = 0 else if (so) startOverPause = !startOverPause // play/pausa: x1; sin barrido, pausa sí/no
            2 -> sp = nextSpeed(sp, 1)
            -2 -> sp = nextSpeed(sp, -1)
        }
        if (so) startOverTrick = sp else { pendingTrick = sp; pendingShift = if (sp == 0) 3 else Integer.signum(sp) * 2 }
        Log.i(KEY, "tecla durante la carga (${if (so) "startover" else "fuente OTT"}): acción $action -> x$sp")
        val icon = when { sp > 0 -> R.drawable.ic_ff; sp < 0 -> R.drawable.ic_rew; else -> R.drawable.ic_play }
        seekOsd.showLoading(icon, if (sp != 0) "x${Math.abs(sp)}" else "", "No se pudo seguir")
    }

    /**
     * 0.8.15: retroceso en directo con ventana corta (OTT del directo ~20 s, o IPTV sin timeshift): directamente a la
     * fuente "desde el principio" en la posición actual, en un solo cambio (antes: OTT del directo, y a los pocos
     * segundos, segundo corte a negro para startover). Si no hay EPG o cuenta, sigue el camino de antes.
     */
    private fun directStartOver(): Boolean {
        val ch = channels.getOrNull(idx) ?: return false
        if (soKey(ch, programAt(ch, System.currentTimeMillis())) in noStartOver) return false
        val o = ottP
        val shortWindow = if (ottMode) (o != null && o.startOver == null && o.windowMs() in 1 until 120_000L) else (!ch.ott && !tsUsableForSweep())
        if (!shortWindow) return false
        val wall = realWall()
        trickWall = wall; trickWallValid = true
        if (ottMode) o?.setTrick(false)
        if (!startOverAt(ch, wall, -2)) { trickWallValid = false; return false }
        Log.i(KEY, "retroceso en directo: directo a startover desde ${Ui.hm(wall)} (ventana corta)")
        showLiveShiftBar("velocidad")
        return true
    }

    /** El timeshift del input IPTV no sirve para barrer (ver mediaKey): siempre false. */
    private fun tsUsableForSweep() = false

    /**
     * IPTV sin timeshift en TvView: cambio transparente a la emisión OTT del mismo canal (ExoPlayer, ventana de
     * retroceso del manifiesto) con la cortina de carga. La acción pendiente se aplica al primer fotograma.
     */
    private fun switchToShiftSource(action: Int): Boolean {
        val ch = channels.getOrNull(idx) ?: return false
        if (ottMode || ch.ott) return false
        if (!OrangeSession.available(this)) { accountNotice("Pausar requiere tu cuenta de Orange TV", "Para pausar o retroceder en ${ch.name}, inicia sesión de Orange TV en Ajustes de ZapTV."); return true } // 0.9.2 (M14)
        Log.i(KEY, "IPTV ${ch.id} ${ch.name}: TvView sin timeshift -> fuente OTT para timeshift (acción $action)")
        shiftOtt = true; pendingShift = action; pendingTrick = if (action == 1) 0 else action; videoOk = false; ottRetries = 1 // sin reintento: si falla se vuelve a IPTV
        curtain.channel(ch)
        seekOsd.out()
        playOtt(ch)
        return true
    }

    /** La fuente OTT de timeshift no sirve: vuelta a IPTV (TvView) sin perder el canal. */
    private fun shiftSourceFailed(why: String) {
        val ch = channels.getOrNull(idx) ?: return
        Log.w(KEY, "fuente OTT de timeshift no disponible para ${ch.name}: $why; vuelvo a IPTV")
        shiftOtt = false; pendingShift = 0
        tuneCurrent()
        ui.postDelayed({ seekOsd.show(R.drawable.ic_info, "Este canal no permite pausa ni retroceso", null, false) }, 600)
    }

    private fun applyPendingShift() {
        val a = pendingShift
        if (a == 0 || !ottMode) return
        if (!(ottP?.seekable ?: false)) { ui.postDelayed({ if (pendingShift != 0) { if (ottP?.seekable == true) applyPendingShift() else shiftSourceFailed("ventana no desplazable") } }, 1500); return }
        pendingShift = 0
        Log.i(KEY, "fuente OTT lista (ventana ${ottP?.windowMs()?.div(1000)} s): aplico acción $a")
        val sp = pendingTrick; pendingTrick = 0
        when {
            sp != 0 -> if (canShift()) { beginTrick(); trick = sp; Log.i(KEY, "velocidad x$trick (pulsada durante la carga)"); showTrick(true) } else trickPress(Integer.signum(sp))
            a == 1 -> togglePause()
            a == 3 -> showPosition(R.drawable.ic_play) // play pulsado durante la carga: x1 en directo
            a == 2 -> trickPress(1)
            a == -2 -> trickPress(-1)
        }
    }

    /** FF/REW: cada pulsación en el mismo sentido dobla la velocidad (x2…x64, tope x64); en sentido contrario la baja o invierte. */
    private fun trickPress(dir: Int) {
        val icon = if (dir > 0) R.drawable.ic_ff else R.drawable.ic_rew
        if (!canShift()) { seekOsd.show(icon, "Este canal no permite avanzar ni retroceder", null, false); return }
        if (dir > 0 && trick == 0 && position().first < LIVE_EDGE_MS && !paused) {
            if (u7d != null) seekOsd.show(R.drawable.ic_ff, "Final del programa", 1f, false) else seekOsd.show(R.drawable.ic_live, "En directo", 1f, false)
            return
        }
        val next = when {
            trick == 0 -> 2 * dir
            Integer.signum(trick) == dir -> (Math.abs(trick) * 2).coerceAtMost(64) * dir
            Math.abs(trick) > 2 -> trick / 2
            else -> 2 * dir
        }
        if (trick == 0) beginTrick()
        else if (ottMode) ottP?.let { o ->
            // 0.8.15: cambio de velocidad continuo: se sigue desde la imagen que se ve, sin re-seek al objetivo adelantado
            val real = o.positionMs()
            if (Math.abs(trickPos - real) > 1_000) Log.i(KEY, "cambio de velocidad: objetivo ${trickPos} -> imagen ${real} (${(real - trickPos) / 1000} s)")
            trickPos = real
        }
        trick = next
        Log.i(KEY, "velocidad x$trick")
        showTrick(true)
    }

    private var trickTicks = 0
    /** 0.8.15: hora mostrada durante el barrido: reloj virtual monótono (inicio + velocidad × tiempo), no la posición
     *  real del reproductor, que con los saltos a fotograma clave, el búfer y el cambio de fuente iba y volvía. */
    private var trickWall = 0L
    private var trickWallValid = false

    private fun realWall(): Long {
        val o = ottP
        return if (ottMode && o != null) o.wallClockOf(o.positionMs()).coerceAtMost(System.currentTimeMillis())
        else System.currentTimeMillis() - position().first
    }

    private fun beginTrick() {
        trickTicks = 0
        if (!trickWallValid) { trickWall = realWall(); trickWallValid = true }
        paused = false
        if (ottMode) {
            val o = ottP ?: return; o.setTrick(true); trickPos = o.positionMs()
            Log.i(KEY, "trick OTT inicio pos=${trickPos} directo=${o.livePositionMs()} ventana=${o.windowMs()} detrás=${o.behindMs()}")
        } else {
            if (!paused) tv.timeShiftPause()
            val now = System.currentTimeMillis()
            // tsCurrent solo vale si es hora de reloj plausible (el input puede no haberla mandado aún)
            trickPos = if (tsCurrent in (now - 6 * 3_600_000L)..now) tsCurrent else now
            Log.i(KEY, "trick IPTV inicio pos=${trickPos} tsStart=${tsStart} tsCurrent=${tsCurrent} now=${now} (input: start=$tsStartRaw current=$tsCurrentRaw relativo=$tsRelative)")
        }
        ui.removeCallbacks(trickTick); ui.postDelayed(trickTick, TRICK_TICK_MS)
    }

    /**
     * Un paso del barrido (cada 250 ms avanza trick×250 ms). El directo solo corta el AVANCE y el inicio de la ventana
     * solo el RETROCESO (0.8.4 comparaba ambos límites en los dos sentidos con referencias desfasadas y el retroceso
     * terminaba al primer paso: "fin velocidad x-2 -> x1/directo" a los 250 ms).
     */
    private fun stepTrick() {
        val d = trick * TRICK_TICK_MS
        trickTicks++
        if (ottMode) {
            val o = ottP ?: return endTrick(resume = true)
            val live = o.livePositionMs()
            // 0.8.15: el objetivo no se adelanta más de ~2 pasos a la imagen (antes llegaba a ir 30 s por delante y, al
            // cambiar de velocidad o al soltar, la imagen pegaba un salto); la hora sale de la imagen y nunca vuelve atrás.
            val real = o.positionMs()
            val lead = (trickPos - real) * Integer.signum(trick)
            val maxLead = maxOf(3_000L, 2 * Math.abs(d))
            val t = if (lead > maxLead) trickPos else trickPos + d
            val w = o.wallClockOf(real).coerceAtMost(System.currentTimeMillis())
            trickWall = if (trick < 0) minOf(trickWall, w) else maxOf(trickWall, w)
            if (trickTicks % 4 == 1) Log.i(KEY, "trick OTT x$trick objetivo=$t real=${o.positionMs()} reloj=${o.wallClockOf(o.positionMs())} directo=$live ventana=${o.windowMs()} startover=${o.startOver != null} u7d=${u7d != null}")
            val cu = u7d
            if (cu != null) {
                // U7D: el barrido se queda dentro del programa (sin saltar al directo ni a otra fuente)
                val (lo, hi) = catchupBounds(o, cu)
                when {
                    trick > 0 && t >= hi - 2_000 -> { trickPos = (hi - 2_000).coerceAtLeast(lo); endTrick(resume = true); o.seekTo(trickPos); return }
                    trick < 0 && t <= lo -> { trickPos = lo; endTrick(resume = true); o.seekTo(lo); return }
                    else -> { if (t != trickPos) { trickPos = t; o.trickSeek(t) } }
                }
                showTrick(false); return
            }
            when {
                trick > 0 && t >= live - LIVE_EDGE_MS -> { endTrick(resume = true, live = true); return }
                trick < 0 && t <= 0 -> {
                    // inicio de la ventana del directo: se sigue retrocediendo en la fuente "desde el principio"
                    if (o.startOver == null && startOverAt(channels.getOrNull(idx), o.wallClockOf(0) - 1000, trick, seekWall = trickWall.coerceAtMost(o.wallClockOf(0) - 1000))) return
                    trickPos = 0; o.trickSeek(0); endTrick(resume = true); return
                }
                else -> { if (t != trickPos) { trickPos = t; o.trickSeek(t) } }
            }
        } else {
            trickWall = (trickWall + d).coerceAtMost(System.currentTimeMillis())
            val now = System.currentTimeMillis()
            // inicio de la ventana: el que diga el input si es plausible y anterior a la posición; si no, 2 h atrás
            // (el input recorta solo: si timeShiftSeekTo cae fuera, el siguiente tsCurrent lo dirá)
            val start = if (tsStart in (now - 6 * 3_600_000L) until trickPos) tsStart else now - 2 * 3_600_000L
            val t = trickPos + d
            if (trickTicks <= 3) Log.i(KEY, "trick IPTV x$trick t=$t start=$start tsStart=$tsStart tsCurrent=$tsCurrent now=$now")
            when {
                trick > 0 && t >= now - LIVE_EDGE_MS -> { endTrick(resume = true, live = true); return }
                trick < 0 && t <= start -> { trickPos = start; tsSeek(start); tsCurrent = start; endTrick(resume = true); return }
                else -> { trickPos = t; tsSeek(t); tsCurrent = t }
            }
        }
        showTrick(false)
    }

    /** Fin del avance/retroceso: reanuda a x1 en esa posición (o en directo), o se queda en pausa. */
    private fun endTrick(resume: Boolean, live: Boolean = false) {
        if (trick == 0) return
        Log.i(KEY, "fin velocidad x$trick -> ${if (live) "directo" else if (resume) "x1" else "pausa"}")
        trick = 0; trickWallValid = false
        ui.removeCallbacks(trickTick)
        if (ottMode) {
            val o = ottP
            o?.setTrick(false)
            if (live && o?.startOver != null) { backToLiveSource(); seekOsd.show(R.drawable.ic_live, "En directo", 1f, false); return }
            if (live) o?.goLive()
            paused = !resume
            o?.setPaused(paused)
        } else {
            if (live) tsSeek(System.currentTimeMillis())
            paused = !resume
            if (resume) tv.timeShiftResume() else tv.timeShiftPause()
        }
        if (live) seekOsd.show(R.drawable.ic_live, "En directo", 1f, false)
        else showPosition(if (paused) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun cancelTrick() { trickWallValid = false; trick = 0; ui.removeCallbacks(trickTick); ottP?.setTrick(false) }

    private fun showTrick(first: Boolean) {
        val (behind, f) = position()
        val pos = posLabel(behind)
        val icon = if (trick > 0) R.drawable.ic_ff else R.drawable.ic_rew
        // 0.8.9: con la barra de U7D abajo, la pastilla solo dice la velocidad (sin segunda barra ni posición)
        if (panel == null) seekOsd.show(icon, "x${Math.abs(trick)}", null, sticky = true, crossfade = first)
        else seekOsd.show(icon, "x${Math.abs(trick)}  ·  $pos", f, sticky = true, crossfade = first)
        showCatchupBar(if (first) "velocidad" else "tick")
    }

    /** U7D: la barra del boceto acompaña al avance/retroceso y a la pausa (la pastilla de velocidad va encima). */
    /** 0.9.3 (Figma 3.5b «OK Pausa»): con la barra de Últimos 7 días a la vista, OK pausa o reanuda; si no, la enseña. */
    private fun u7dOk() { if (liveShiftView.showing) togglePause() else showCatchupBar("OK") }

    private fun showCatchupBar(why: String = "tecla") {
        if (u7d == null) { showLiveShiftBar(why); return }
        val ch = channels.getOrNull(idx) ?: return
        if (panel != null) return
        // 0.8.9b: en pausa o avance/retroceso la barra del boceto se queda fija; si no, 6 s
        val hold = if (trick != 0 || paused) 3_600_000L else 6_000L
        // 0.8.10: si el banner está a la vista pero SIN la barra (p. ej. el de canal), se vuelve a montar con ella
        // 0.9.3 (Figma 3.5b 289-1788): la reproducción de Últimos 7 días usa la barra de la pausa (LiveShiftView)
        val cu = u7d!!
        val pp = banner.catchupPos?.invoke()
        val poke = liveShiftView.showing
        if (banner.visibility == View.VISIBLE && why != "tick") banner.hideNow()
        liveShiftView.bindU7d(ch.name, EpgStore.clean(cu.title), pp?.first ?: 0L, pp?.second ?: (cu.endMs - cu.startMs), trick, paused)
        liveShiftView.showNow(); pillOverLiveShift(true)
        if (trick == 0 && !paused) liveShiftView.hideAfter(hold)
        if (!(poke && why == "tick")) Log.i(KEY, "barra U7D ${if (poke) "refresco" else "mostrar"} (${why}) hold=${hold / 1000}s trick=x$trick paused=$paused vis=${banner.visibility == View.VISIBLE} alpha=${"%.2f".format(Locale.US, banner.alpha)} barra=${liveShiftView.showing}")
    }

    private fun canShift() = if (ottMode) ottP?.seekable == true else tsAvailable

    /** Retraso respecto al directo (ms) y fracción de la ventana (1 = directo). */
    private fun position(): Pair<Long, Float?> {
        val cu = u7d; val oc = ottP
        if (cu != null && ottMode && oc != null) {
            val (lo, hi) = catchupBounds(oc, cu)
            val pos = oc.positionMs()
            return (hi - pos).coerceAtLeast(0) to (if (hi > lo) ((pos - lo).toFloat() / (hi - lo)).coerceIn(0f, 1f) else null)
        }
        if (ottMode) {
            val o = ottP ?: return 0L to null
            val w = o.windowMs(); val behind = o.behindMs()
            return behind to (if (w > 0) (1f - behind.toFloat() / w).coerceIn(0f, 1f) else null)
        }
        val now = System.currentTimeMillis()
        val cur = if (tsCurrent > 0) tsCurrent else now
        val behind = (now - cur).coerceAtLeast(0)
        val w = if (tsStart > 0) now - tsStart else 0
        return behind to (if (w > 0) (1f - behind.toFloat() / w).coerceIn(0f, 1f) else null)
    }

    private fun fmtBehind(ms: Long): String {
        val s = (ms / 1000).toInt()
        if (s < 3) return "En directo"
        val h = s / 3600; val m = (s % 3600) / 60; val ss = s % 60
        return if (h > 0) String.format(Locale.US, "−%d:%02d:%02d", h, m, ss) else String.format(Locale.US, "−%d:%02d", m, ss)
    }

    private fun showPosition(icon: Int) {
        if (trick != 0) { showTrick(false); return }
        if (!canShift()) { seekOsd.show(icon, "En directo", null, false); return }
        val (behind, f) = position()
        val lbl = if (u7d != null) posLabel(behind) else fmtBehind(behind)
        if (u7d == null && panel == null) seekOsd.show(icon, "", null, sticky = paused) // 0.8.15: solo el icono (la hora va bajo el tirador)
        else if (u7d != null && panel == null) seekOsd.show(icon, if (paused) "En pausa" else "Reproduciendo", null, sticky = paused)
        else seekOsd.show(icon, if (paused) "En pausa · ${lbl.removePrefix("En directo")}".trimEnd(' ', '·') else lbl, f, sticky = paused)
        showCatchupBar(if (paused) "pausa" else "reanudar")
    }

    private fun togglePause() {
        if (!canShift()) { seekOsd.show(R.drawable.ic_pause, "Este canal no permite pausa", null, false); return }
        paused = !paused
        if (ottMode) ott.setPaused(paused) else if (paused) tv.timeShiftPause() else tv.timeShiftResume()
        showPosition(if (paused) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun seekBy(deltaMs: Long) {
        val icon = if (deltaMs > 0) R.drawable.ic_ff else R.drawable.ic_rew
        if (!canShift()) { seekOsd.show(icon, "Este canal no permite avanzar ni retroceder", null, false); return }
        if (trick != 0) cancelTrick()
        if (ottMode) ott.seekBy(deltaMs)
        else {
            val now = System.currentTimeMillis()
            val target = ((if (tsCurrent > 0) tsCurrent else now) + deltaMs).coerceIn(if (tsStart > 0) tsStart else now - 60_000, now)
            tsSeek(target); tsCurrent = target
        }
        showPosition(icon)
    }

    private fun goLive() {
        if (u7d != null) { exitCatchup(); return }
        cancelTrick()
        if (ottMode) { ott.goLive(); ott.setPaused(false) } else { tsSeek(System.currentTimeMillis()); tv.timeShiftResume() }
        paused = false
        endLiveShiftBar("directo")
        seekOsd.show(R.drawable.ic_live, "En directo", 1f, false)
    }

    // ---------- paneles ----------
    /** M10 (Figma 259-652): todo panel interactivo se cierra tras 12 s sin teclas. No los errores (fijos hasta una acción)
     *  ni el inicio sin vídeo (no hay nada detrás). */
    private val panelIdle = Runnable {
        val p = panel ?: return@Runnable
        if (p is ErrorPanel || (p === homeBar && !(videoOk || ottMode))) return@Runnable
        Log.i(KEY, "panel ${p.javaClass.simpleName}: 12 s sin teclas, se cierra")
        closePanel()
    }
    private fun pokePanelIdle() { ui.removeCallbacks(panelIdle); if (panel != null) ui.postDelayed(panelIdle, V092.PANEL_IDLE_MS) }

    private fun addPanel(v: View, lp: FrameLayout.LayoutParams) {
        closePanel(animated = false)
        panel = v
        pokePanelIdle()
        (v.parent as? ViewGroup)?.removeView(v)
        root.addView(v, lp)
        banner.hideNow()
        if (pip?.controlling == true) setPipControl(false)
        updateClock()
        v.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (panel === v) updateClock() }
    }

    /** Arriba izquierda (48/28 dp) o arriba centro (contenedor a todo el ancho con gravedad center_horizontal). */
    private fun placeClock() {
        val center = Prefs.clockCenter(this)
        val lp = clock.layoutParams as FrameLayout.LayoutParams
        lp.gravity = Gravity.TOP or (if (center) Gravity.CENTER_HORIZONTAL else Gravity.START)
        lp.leftMargin = if (center) 0 else dp(48); lp.rightMargin = 0
        clock.layoutParams = lp
    }

    private fun updateClock() {
        val p = panel
        val clockBottom = dp(28) + clock.height.coerceAtLeast(dp(28)) + dp(8)
        val blocked = p is GridGuideView || p is GuideView || p is U7dGuideView || (p is TopBound && p.height > 0 && p.contentTop() < clockBottom)
        val v = if (Prefs.showClock(this) && !blocked) View.VISIBLE else View.GONE
        if (clockBox.visibility != v) clockBox.visibility = v
    }

    private fun closePanel(animated: Boolean = true) {
        val p = panel ?: return
        panel = null
        val end = { if (panel !== p) root.removeView(p) }
        when {
            !animated -> { p.animate().cancel(); root.removeView(p) }
            p is ZapBarView -> { p.release(); p.animateOut(end) }
            p is ZapGuideView -> { p.release(); p.animateOut(end) }
            p is OptionsView -> p.animateOut(end)
            else -> { p.animate().alpha(0f).setStartDelay(0).setDuration(140).withEndAction { end(); p.alpha = 1f }.start() }
        }
        (p as? GridGuideView)?.release(); (p as? GuideView)?.release()
        (p as? U7dGuideView)?.release()
        updateClock()
        tv.requestFocus()
    }

    private fun openHome() {
        val b = homeBar ?: ZapBarView(this,
            onZap = { ch ->
                closePanel()
                val k = channels.indexOfFirst { it.id == ch.id }
                when {
                    k >= 0 && k == idx && (videoOk || ottMode) -> channels.getOrNull(idx)?.let { banner.show(it) }
                    k >= 0 -> zapTo(k)
                    Zapper.switchChannel(this, ch) -> { OverlayController.showBanner(this, ch); finish() } // canal fuera del TIF
                    else -> status.show("No se pudo cambiar a ${ch.name}")
                }
            },
            onClose = { closePanel() },
            onOrange = { if (Zapper.openOrange(this)) finish() },
            onSettings = { ZapState.wantHome = true; startActivity(Intent(this, SettingsActivity::class.java)) },
            onGuide = { closePanel(); openGrid() },
            autoHideMs = 0,
            actions = bannerActions,
            onFavoritesChanged = { onFavChanged() },
            onVod = { openVod(it) },
            // B42 (David, 12/12 23:18): Atrás en el inicio sale como antes (doble Atrás → Orange TV), también con un canal
            onBack = { homeBack() },
        ).also { homeBar = it; homeSig = it.signature() }
        val n = b.signature(); if (n != homeSig) { homeSig = n; b.rebuild() }
        b.liveId = channels.getOrNull(idx)?.id
        addPanel(b, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        b.animateIn()
    }

    private fun openMenu() = openChannelMenu { ch ->
        val k = channels.indexOfFirst { it.id == ch.id }
        closePanel(); if (k >= 0) zapTo(k)
    }

    private fun openChannelMenu(pick: (Channel) -> Unit) {
        guidePick = pick
        if (miniGuide?.favVersion != ChannelStore.favVersion) miniGuide = null
        val g = miniGuide ?: ZapGuideView(this, onZap = { guidePick(it) }, onClose = { closePanel() },
            actions = bannerActions, onFavoritesChanged = { onFavChanged() }).also { miniGuide = it }
        g.prepare()
        addPanel(g, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        g.animateIn()
    }

    private fun openGrid() {
        // 0.8.9: guía por canal y día (estilo Últimos 7 días), de 7 días atrás al último día con EPG; abre al instante
        // con filas esqueleto mientras llega la programación
        val g = GuideView(this, channels, channels.getOrNull(idx), bannerActions,
            onPlay = { c, p -> closePanel(); playCatchup(c, p) },
            onLive = { ch -> val k = channels.indexOfFirst { it.id == ch.id }; closePanel(); if (k >= 0 && k != idx) zapTo(k) },
            onInfo = { status.show(it, autoClearMs = 3000) },
            onClose = { closePanel() }, onFavoritesChanged = { onFavChanged() })
        addPanel(g, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        Ui.fadeIn(g, 0f, 160)
        g.start()
    }

    private fun sidePanel(o: OptionsView) {
        o.onClose = { closePanel() }
        addPanel(o, FrameLayout.LayoutParams(dp(380), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))
        o.animateIn()
    }

    private fun openOptions() {
        val o = OptionsView(this)
        // 0.9.3 (Figma 3.6 290-1490): Guía · Ficha · Pausa · Volver al directo · Audio · Subtítulos · PiP · Ajustes · Abrir Orange TV
        o.row(R.drawable.ic_guide, "Guía de programación") { closePanel(); openGrid() }
        o.row(R.drawable.ic_info, "Ficha del programa", { "Favorito, PiP, audio, subtítulos, grabar" }) { closePanel(); bannerButtons() }
        if (canShift()) {
            o.row(R.drawable.ic_pause, { if (paused) "Reanudar" else "Pausa" }) { togglePause() }
            o.row(R.drawable.ic_live, "Volver al directo", { val b = position().first; if (b > 60_000) "Vas ${b / 60_000} min por detrás" else if (paused || b > 3000) "Vas menos de 1 min por detrás" else "" }) { goLive() }
        }
        o.row(R.drawable.ic_audio, "Audio", { audioLabel() }) { closePanel(); openTrackPicker(0) }
        o.row(R.drawable.ic_subs, "Subtítulos", { subsLabel() }) { closePanel(); openTrackPicker(1) }
        o.row(R.drawable.ic_pip, "Imagen en imagen (PiP)", { pipChannel?.let { "${it.name} · OK para cambiar de canal" } ?: "Elegir canal" }) { closePanel(); openPipPicker("opciones") }
        if (pip != null) {
            o.row(R.drawable.ic_swap, "Intercambiar PiP ↔ principal", { pipChannel?.name ?: "" }) { closePanel(); swapPip() }
            o.row(R.drawable.ic_volume, "Sonido", { if (audioOnPip) "En el PiP" else "En la pantalla grande" }) { togglePipAudio() }
            o.row(R.drawable.ic_move, "Mover PiP", { CORNERS[pip?.corner ?: 1] + "  ·  flechas" }) { closePanel(); setPipControl(true) }
            o.row(R.drawable.ic_pip, "Tamaño del PiP", { if (Prefs.pipSmall(this)) "S (pequeño)  ·  OK para M" else "M (normal)  ·  OK para S" }) { closePanel(); togglePipSize() }
            o.row(R.drawable.ic_close, "Cerrar PiP") { closePanel(); stopPip(animated = true) }
        }
        o.row(R.drawable.ic_settings, "Ajustes de OrangeZap") { closePanel(); startActivity(Intent(this, SettingsActivity::class.java)) }
        o.row(R.drawable.ic_open, "Abrir Orange TV") { if (Zapper.openOrange(this)) finish() }
        sidePanel(o)
        o.focusFirst()
    }

    // ---------- audio y subtítulos (pistas reales: TvView en IPTV, Media3 en OTT) ----------
    private fun langName(code: String?): String {
        if (code.isNullOrBlank() || code == "und") return ""
        return Locale.forLanguageTag(code).getDisplayLanguage(Locale("es", "ES")).replaceFirstChar { it.uppercase() }
    }

    private fun tvTrackLabel(t: TvTrackInfo, n: Int): String {
        val parts = ArrayList<String>(3)
        langName(t.language).takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        t.description?.toString()?.takeIf { it.isNotBlank() && parts.none { p -> p.equals(it, true) } }?.let { parts.add(it) }
        if (t.type == TvTrackInfo.TYPE_AUDIO) when { t.audioChannelCount >= 6 -> parts.add("5.1"); t.audioChannelCount == 2 -> parts.add("Estéreo"); t.audioChannelCount == 1 -> parts.add("Mono") }
        return if (parts.isEmpty()) "Pista $n" else parts.joinToString(" · ")
    }

    /** Código corto de idioma para la etiqueta del botón ("ES", "EN"); "" si no se conoce. */
    private fun shortLang(code: String?): String {
        if (code.isNullOrBlank() || code == "und") return ""
        val l = Locale.forLanguageTag(code).language.ifBlank { code }
        val two = when (l) { "spa" -> "es"; "eng" -> "en"; "cat" -> "ca"; "fre", "fra" -> "fr"; "ger", "deu" -> "de"; "ita" -> "it"; "por" -> "pt"; "qaa", "qad", "ads" -> "AD"; else -> l }
        return two.take(3).uppercase(Locale.ROOT)
    }

    /** Audio distinto del de por defecto: etiqueta con su idioma; null si es el de por defecto. */
    private fun audioState(): String? {
        if (ottMode) {
            val o = ottP ?: return null
            val sel = o.audioTracks().firstOrNull { it.selected } ?: return null
            if (defaultAudio == null || "${sel.group}:${sel.index}" == defaultAudio) return null
            return shortLang(sel.lang)
        }
        val sel = try { tv.getSelectedTrack(TvTrackInfo.TYPE_AUDIO) } catch (_: Exception) { null } ?: return null
        if (defaultAudio == null || sel == defaultAudio) return null
        return shortLang(tv.getTracks(TvTrackInfo.TYPE_AUDIO)?.firstOrNull { it.id == sel }?.language)
    }

    /** Subtítulos activados: etiqueta con su idioma; null si están desactivados. */
    private fun subsState(): String? {
        if (ottMode) {
            val o = ottP ?: return null
            if (!o.textEnabled()) return null
            return shortLang(o.textTracks().firstOrNull { it.selected }?.lang)
        }
        val sel = try { tv.getSelectedTrack(TvTrackInfo.TYPE_SUBTITLE) } catch (_: Exception) { null } ?: return null
        return shortLang(tv.getTracks(TvTrackInfo.TYPE_SUBTITLE)?.firstOrNull { it.id == sel }?.language)
    }

    /** PiP, audio o subtítulos cambiados: botones de banner, miniguía, barra y rejilla al día (sin reconstruir). */
    private fun refreshActiveStates() {
        banner.refreshStates()
        when (val p = panel) { is ZapGuideView -> p.refreshStates(); is ZapBarView -> p.refreshStates(); is GridGuideView -> p.refreshStates(); is GuideView -> p.refreshStates() }
    }

    private fun audioLabel(): String = if (ottMode) ottP?.audioLabel() ?: "—" else {
        val sel = tv.getSelectedTrack(TvTrackInfo.TYPE_AUDIO)
        val l = tv.getTracks(TvTrackInfo.TYPE_AUDIO) ?: emptyList()
        l.indexOfFirst { it.id == sel }.let { i -> if (i >= 0) tvTrackLabel(l[i], i + 1) else "—" }
    }

    private fun subsLabel(): String = if (ottMode) ottP?.textLabel() ?: "Desactivados" else {
        val sel = tv.getSelectedTrack(TvTrackInfo.TYPE_SUBTITLE)
        val l = tv.getTracks(TvTrackInfo.TYPE_SUBTITLE) ?: emptyList()
        l.indexOfFirst { it.id == sel }.let { i -> if (i >= 0) tvTrackLabel(l[i], i + 1) else "Desactivados" }
    }

    /** Selector compacto con las pistas reales; [type] 0 = audio, 1 = subtítulos. */
    private fun openTrackPicker(type: Int) {
        val audio = type == 0
        val o = OptionsView(this, if (audio) "Audio" else "Subtítulos")
        o.closeOnPick = true
        // 0.9.3 (Figma 3.6b 290-1517): nota, filas con icono de tipo, la elegida con relleno y ✓, «OK Usar»
        o.note("Pistas de este canal. La elegida lleva ✓.")
        o.hints("Usar")
        fun trackRow(label: String, isSel: Boolean, icon: Int, act: () -> Unit) {
            val parts = label.split(" · ", limit = 2)
            o.row(icon, { parts[0] }, { parts.getOrElse(1) { "" } }, { isSel }, act)
        }
        val kindIcon = if (audio) R.drawable.ic_audio else R.drawable.ic_subs
        var focus = 0; var n = 0
        if (ottMode) {
            val o2 = ott
            val list = if (audio) o2.audioTracks() else o2.textTracks()
            val textOn = o2.textEnabled()
            if (!audio) { trackRow("Desactivados", !textOn, R.drawable.ic_close) { o2.disableText(); closePanel(); hint.show("Subtítulos desactivados") }; if (!textOn) focus = n; n++ }
            for (t in list) {
                val sel = t.selected && (audio || textOn)
                if (sel) focus = n
                trackRow(t.label, sel, kindIcon) { o2.select(t); closePanel(); hint.show((if (audio) "Audio: " else "Subtítulos: ") + t.label) }
                n++
            }
            if (list.isEmpty()) { o.row(R.drawable.ic_info, if (audio) "Este canal solo tiene una pista de audio" else "Este canal no emite subtítulos") { closePanel() }; n++ }
        } else {
            val tt = if (audio) TvTrackInfo.TYPE_AUDIO else TvTrackInfo.TYPE_SUBTITLE
            val list = tv.getTracks(tt) ?: emptyList()
            val sel = tv.getSelectedTrack(tt)
            if (!audio) { if (sel == null) focus = n; trackRow("Desactivados", sel == null, R.drawable.ic_close) { tv.setCaptionEnabled(false); tv.selectTrack(tt, null); closePanel(); hint.show("Subtítulos desactivados") }; n++ }
            list.forEachIndexed { i, t ->
                val isSel = t.id == sel
                if (isSel) focus = n
                val label = tvTrackLabel(t, i + 1)
                trackRow(label, isSel, kindIcon) {
                    if (!audio) tv.setCaptionEnabled(true)
                    tv.selectTrack(tt, t.id); closePanel(); hint.show((if (audio) "Audio: " else "Subtítulos: ") + label)
                }
                n++
            }
            if (list.isEmpty()) { o.row(R.drawable.ic_info, if (audio) "Este canal solo tiene una pista de audio" else "Este canal no emite subtítulos") { closePanel() }; n++ }
        }
        sidePanel(o)
        o.focusIndex(focus)
    }

    /** Un favorito cambió: lista de zapping y paneles reutilizables al día. */
    private fun onFavChanged() {
        val cur = channels.getOrNull(idx)?.id
        channels = ChannelStore.load(this).filter { it.usable && it.id.toLongOrNull() != null }.sortedBy { it.lcn ?: Int.MAX_VALUE }
        idx = channels.indexOfFirst { it.id == cur }.coerceAtLeast(0)
        banner.setChannels(channels)
        homeBar?.let { b -> if (panel === b) homeSig = b.signature() }
    }

    // ---------- atajos de la ficha: desde el principio, grabar, PiP, audio, subtítulos ----------
    private val bannerActions = object : BannerActions {
        override fun canRestart(ch: Channel, p: Program): Boolean {
            if (!p.airing()) return false
            val cur = channels.getOrNull(idx)
            // el búfer local (timeshift o ventana OTT) llega al inicio: siempre se puede
            if (cur?.id == ch.id && (if (ottMode) ottP?.canSeekToWallClock(p.startMs) == true else tsAvailable && tsStart > 0 && p.startMs >= tsStart)) return true
            // 0.8.22: si Orange ya dijo que este programa no tiene "desde el principio", el botón sale desactivado
            if (soKey(ch, p) in noStartOver) return false
            if (cur?.id == ch.id) return OrangeSession.available(this@PlayerActivity)
            return ch.ott && OrangeSession.available(this@PlayerActivity)
        }
        override fun restart(ch: Channel, p: Program) {
            val cur = channels.getOrNull(idx)
            if (cur?.id == ch.id) { seekToStart(p.startMs); banner.setInteractive(false); if (panel is GridGuideView || panel is GuideView) closePanel(); return }
            val k = channels.indexOfFirst { it.id == ch.id }
            if (k < 0) return
            pendingRestart = ch.id to p.startMs
            closePanel(); zapTo(k)
        }
        override fun record(ch: Channel, p: Program) = confirmRecording(ch, p)
        override fun canPip(ch: Channel) = ch.usable && OrangeSession.available(this@PlayerActivity)
        /** Botón PiP como interruptor: activo = cerrar; en el canal de la pantalla grande sin PiP = elegir canal. */
        override fun pip(ch: Channel) {
            val isMain = ch.id == channels.getOrNull(idx)?.id
            closePanel(); banner.setInteractive(false)
            when {
                pip != null && (isMain || pipChannel?.id == ch.id) -> stopPip(animated = true)
                isMain -> openPipPicker("ficha")
                else -> startPip(ch, origin = "ficha")
            }
        }
        override fun pipActive(ch: Channel) = pip != null && (pipChannel?.id == ch.id || ch.id == channels.getOrNull(idx)?.id)
        override fun audioBadge(ch: Channel): String? = if (ch.id == channels.getOrNull(idx)?.id) audioState() else null
        override fun subsBadge(ch: Channel): String? = if (ch.id == channels.getOrNull(idx)?.id) subsState() else null
        override fun audio(ch: Channel) = tracksFor(ch, 0)
        override fun subtitles(ch: Channel) = tracksFor(ch, 1)
        override fun canCatchup(ch: Channel) = CatchupStore.offered(this@PlayerActivity, ch)
        override fun catchup(ch: Channel) = openCatchup(ch)
    }

    // ---------- Últimos 7 días (U7D) ----------
    private fun openCatchup(ch: Channel) {
        banner.setInteractive(false)
        val g = U7dGuideView(this, ch,
            onPlay = { c, p -> closePanel(); playCatchup(c, p) },
            onInfo = { status.show(it, autoClearMs = 3000) },
            onClose = { closePanel() },
            onChannel = { d -> // 0.9.3 (Figma 3.5): canal anterior/siguiente que ofrezca Últimos 7 días
                val offered = channels.filter { CatchupStore.offered(this, it) }
                val i = offered.indexOfFirst { it.id == ch.id }
                if (offered.size > 1) { val n = offered[((if (i < 0) 0 else i) + d + offered.size) % offered.size]; closePanel(); openCatchup(n) }
            })
        addPanel(g, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        Ui.fadeIn(g, 0f, 160)
        g.start()
    }

    /**
     * Reproduce un programa ya emitido: GetLivePlayingInfo con time_shifting_service=catchup y su referenceProgramId
     * (get_u7d_playing_info del addon) en el reproductor propio con Widevine. Al estar listo salta al inicio del
     * programa; avance/retroceso x2…x64 dentro del programa; Atrás, "Volver al directo" o el final vuelven al directo
     * (IPTV si el canal es IPTV). Si el programa está en emisión, es "desde el principio".
     */
    private fun playCatchup(ch: Channel, p: Program) {
        val k = channels.indexOfFirst { it.id == ch.id }
        if (k < 0) { status.show("Este canal no está en tu lista de ZapTV", autoClearMs = 3000); return }
        if (p.airing()) { bannerActions.restart(ch, p); return }
        val pid = p.pid ?: run { status.show("Este programa no está disponible en Últimos 7 días", autoClearMs = 3000); return }
        Log.i(KEY, "U7D ${ch.id} ${ch.name}: «${p.title}» ${CatchupStore.dayShort(p.startMs)} ${Ui.hm(p.startMs)}–${Ui.hm(p.endMs)} pid=$pid")
        cancelTrick(); paused = false; pendingShift = 0; pendingTrick = 0; pendingRestart = null; startOverTrick = 0; startOverLoading = false
        ui.removeCallbacks(watchdog); ui.removeCallbacks(tvStall)
        if (pipChannel?.id == ch.id) stopPip(animated = true)
        idx = k
        shiftOtt = !ch.ott // al volver al directo: IPTV (TvView) si el canal es IPTV
        casOtt = false; videoOk = false; ottRetries = 1 // sin reintento genérico: si falla se avisa y se vuelve al directo
        u7d = p; u7dSeekPending = true
        banner.liveShift = false; shiftProg = null; liveShiftView.hideNow(); pillOverLiveShift(false)
        banner.catchup = ch.id to p
        curtain.channel(ch)
        playOtt(ch, pid)
        seekOsd.showLoading(R.drawable.ic_history, "Últimos 7 días · ${CatchupStore.dayShort(p.startMs)} ${Ui.hm(p.startMs)} · ${p.title}", "Este programa no está disponible en Últimos 7 días")
    }

    private fun clearCatchup() { liveShiftView.hideNow(); pillOverLiveShift(false); u7d = null; u7dSeekPending = false; banner.catchup = null; banner.liveShift = false; shiftProg = null }

    // ---- 0.8.12: directo en pausa / retroceso / avance con la interfaz de U7D (Figma 28-933) ----
    /** Programa del directo en diferido que muestra la barra U7D (el que se emitía en la posición de reproducción). */
    private var shiftProg: Program? = null

    /** Directo (no U7D) en pausa o con velocidad, en una fuente que permite desplazarse. */
    private fun liveShiftActive() = u7d == null && (((paused || trick != 0) && canShift()) || startOverLoading)

    /** Hora real de lo que se ve (reloj menos el retraso respecto al directo). */
    private fun liveWall(): Long = if ((trick != 0 || startOverLoading) && trickWallValid) trickWall else realWall()

    /** Posición y duración dentro del programa en diferido, para la barra U7D. */
    private fun shiftPos(): Pair<Long, Long>? {
        val p = shiftProg ?: return null
        if (u7d != null) return null
        val d = (p.endMs - p.startMs).coerceAtLeast(1)
        return (liveWall() - p.startMs).coerceIn(0, d) to d
    }

    /** Programa de la EPG que se emitía a la hora [wall]; sin EPG, la ventana de diferido hasta ahora con el nombre del canal. */
    private fun programAt(ch: Channel, wall: Long): Program {
        EpgStore.programs(this, ch.id).firstOrNull { it.startMs <= wall && wall < it.endMs }?.let { return it }
        val now = System.currentTimeMillis()
        val w = (ottP?.takeIf { ottMode }?.windowMs() ?: 0L).coerceAtLeast(now - wall + 60_000)
        return Program(ch.name, now - w, now, null)
    }

    private fun showLiveShiftBar(why: String) {
        val ch = channels.getOrNull(idx) ?: return
        if (panel != null) return
        if (!liveShiftActive()) { endLiveShiftBar(why); return }
        val wall = liveWall()
        val old = shiftProg
        val p = if (old != null && wall >= old.startMs && wall < old.endMs) old else programAt(ch, wall)
        shiftProg = p
        // 0.8.13 (David): en directo en pausa/retroceso SOLO la pastilla del Figma 28-1002 (SeekOsd compacta): ni barra
        // U7D, ni cabecera, ni progreso. El banner, si estaba a la vista, se quita.
        if (banner.visibility == View.VISIBLE && why != "tick") banner.hideNow()
        // 0.9.2.1 (Figma 2.1): el estado va en la píldora de la barra (sustituye a la pastilla SeekOsd)
        when {
            trick < 0 -> liveShiftView.setState("Retroceso ×" + (-trick), R.drawable.ic_rew)
            trick > 0 -> liveShiftView.setState("Avance ×" + trick, R.drawable.ic_ff)
            paused -> liveShiftView.setState("En pausa", R.drawable.ic_pause)
            else -> liveShiftView.setState("Reproduciendo", R.drawable.ic_play)
        }
        liveShiftView.setTrick(trick)
        liveShiftView.bind(ch.lcn, ch.name, p.title, p.startMs, p.endMs, wall)
        liveShiftView.showNow(); pillOverLiveShift(true)
        if (why != "tick") Log.i(KEY, "diferido en directo: marco 28-933 + pastilla ($why) ${p.title} pos=${Ui.hm(wall)} trick=x$trick paused=$paused ott=$ottMode")
    }

    /** Vuelta a x1 o al directo: la barra se queda 3 s y el banner vuelve a ser el normal en la siguiente apertura. */
    private fun endLiveShiftBar(why: String) {
        if (shiftProg == null || u7d != null) return
        shiftProg = null
        liveShiftView.hideAfter(3000)
        ui.postDelayed({ if (shiftProg == null) pillOverLiveShift(false) }, 3600)
        Log.i(KEY, "diferido en directo: fin ($why)")
    }

    /** Pastilla 28-1002 en y=800 px de 1080 (y=54 dentro del marco 28-933): margen inferior 214 px = 107 dp; si no, 72 dp. */
    private var pillFixed = false
    private fun pillOverLiveShift(on: Boolean) {
        // 0.8.15 (David): posición ABSOLUTA del Figma 28-933: x=874 px (437 dp) desde la izquierda, y=800 px de 1080
        // (107 dp sobre el borde inferior), caja de 152x66 px (76x33 dp). No sigue al tirador ni se recentra por el texto.
        seekOsd.alpha = if (on) 0f else 1f // 0.9.2.1: con la barra de pausa del Figma 2.1 la pastilla no se ve (su estado va en la barra)
        val lp = seekOsd.layoutParams as FrameLayout.LayoutParams
        if (pillFixed == on) return
        pillFixed = on
        if (on) { lp.gravity = Gravity.BOTTOM or Gravity.START; lp.leftMargin = dp(437); lp.bottomMargin = dp(107); lp.width = ViewGroup.LayoutParams.WRAP_CONTENT; lp.height = dp(33) }
        else { lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; lp.leftMargin = 0; lp.bottomMargin = dp(72); lp.width = ViewGroup.LayoutParams.WRAP_CONTENT; lp.height = ViewGroup.LayoutParams.WRAP_CONTENT }
        seekOsd.setFixed(on)
        seekOsd.layoutParams = lp
        // subtítulos propios (OTT) por encima de la pastilla mientras está el marco 28-933 (antes los tapaba)
        val sl = subs.layoutParams as FrameLayout.LayoutParams
        val sm = dp(if (on) 148 else 56)
        if (sl.bottomMargin != sm) { sl.bottomMargin = sm; subs.layoutParams = sl }
    }

    /** Fin de U7D (Atrás, "Volver al directo", final del programa o error): directo del mismo canal. */
    private fun exitCatchup(note: String? = null) {
        val p = u7d ?: return
        Log.i(KEY, "U7D fin «${p.title}»: vuelta al directo${note?.let { " ($it)" } ?: ""}")
        clearCatchup()
        cancelTrick()
        ottRetries = 0
        backToLiveSource()
        seekOsd.show(R.drawable.ic_live, note?.let { "$it · En directo" } ?: "En directo", 1f, false)
    }

    /** Programa U7D listo: salto a su inicio (hora de reloj si el manifiesto la da; si no, inicio del contenido). */
    private fun startCatchupAt() {
        val o = ottP ?: return; val p = u7d ?: return
        val (lo, hi) = catchupBounds(o, p)
        Log.i(KEY, "U7D listo: ${o.windowInfo()} -> inicio del programa en pos=$lo (fin en $hi)")
        o.seekTo(lo); o.setPaused(false); paused = false
        seekOsd.show(R.drawable.ic_history, "${p.title} · ${CatchupStore.dayShort(p.startMs)} ${Ui.hm(p.startMs)}", 0f, false)
    }

    /** Límites del programa dentro de la ventana (ms): inicio y final (o el directo si la ventana aún crece). */
    private fun catchupBounds(o: OttPlayer, p: Program): Pair<Long, Long> {
        val dur = o.windowMs()
        val ws = o.windowStartWallMs()
        val lo = if (ws != null && p.startMs > ws && p.startMs - ws < dur) p.startMs - ws else 0L
        var hi = if (ws != null && p.endMs > ws) minOf(p.endMs - ws, dur) else dur
        if (o.isLiveWindow()) hi = minOf(hi, o.livePositionMs())
        return lo to maxOf(hi, lo)
    }

    private fun clockOf(ms: Long): String {
        val s0 = (ms.coerceAtLeast(0) / 1000).toInt(); val h = s0 / 3600; val m = (s0 % 3600) / 60; val ss = s0 % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, ss) else String.format(Locale.US, "%d:%02d", m, ss)
    }

    /** Texto de posición: en U7D "12:34 / 58:00" (transcurrido / duración); si no, el retraso respecto al directo. */
    private fun liftOsd() {
        if (!::seekOsd.isInitialized) return
        var top = Int.MAX_VALUE
        val p = panel
        if ((p is ZapGuideView || p is ZapBarView) && p.visibility == View.VISIBLE && p.height > 0) top = minOf(top, (p as TopBound).contentTop())
        if (banner.visibility == View.VISIBLE && banner.height > 0) top = minOf(top, banner.contentTop())
        val base = dp(72)
        val want = if (top == Int.MAX_VALUE || root.height == 0) base else maxOf(base, root.height - top + dp(16))
        val lp = seekOsd.layoutParams as FrameLayout.LayoutParams
        if (lp.bottomMargin != want) { lp.bottomMargin = want; seekOsd.layoutParams = lp }
    }

    private fun posLabel(behind: Long): String {
        val o = ottP; val p = u7d
        if (p != null && o != null && ottMode) {
            val (lo, hi) = catchupBounds(o, p)
            return "${clockOf(o.positionMs() - lo)} / ${clockOf(hi - lo)}"
        }
        return fmtBehind(behind)
    }

    private fun tracksFor(ch: Channel, type: Int) {
        closePanel(); banner.setInteractive(false)
        if (ch.id == channels.getOrNull(idx)?.id) { openTrackPicker(type); return }
        val k = channels.indexOfFirst { it.id == ch.id }
        if (k < 0) return
        pendingPicker = ch.id to type
        zapTo(k)
    }

    private fun seekToStart(t: Long) {
        val ok = if (ottMode) ott.seekToWallClock(t)
        else if (tsAvailable && tsStart > 0 && t >= tsStart) { tsSeek(t); true } else false
        Log.i(KEY, "desde el principio: salto a ${Ui.hm(t)} ok=$ok (ott=$ottMode startover=${ottP?.startOver != null})")
        val wasLoading = startOverLoading; startOverLoading = false
        if (ok) {
            paused = false
            val tr = startOverTrick; startOverTrick = 0
            if (tr != 0 && ottMode) { beginTrick(); trick = tr; Log.i(KEY, "startover listo: sigo el barrido x$trick"); showTrick(true) }
            else if (wasLoading && startOverPause) { startOverPause = false; trickWallValid = false; paused = true; ott.setPaused(true); Log.i(KEY, "startover listo: en pausa (pulsada durante la carga)"); showPosition(R.drawable.ic_pause) }
            else if (wasLoading && trickWallValid) { trickWallValid = false; Log.i(KEY, "startover listo: x1 (play pulsado durante la carga)"); showPosition(R.drawable.ic_play) }
            else seekOsd.show(R.drawable.ic_restart, "Desde el principio · ${Ui.hm(t)}", position().second, false)
        } else if (!(ottMode && ottP?.startOver != null) && startOverAt(channels.getOrNull(idx), t + 5_500, 0, seekWall = t)) {
            Log.i(KEY, "desde el principio fuera de la ventana: fuente startover")
        } else status.show("Este programa no está disponible desde el principio")
    }

    private fun applyPendingRestart() {
        val (id, t) = pendingRestart ?: return
        if (channels.getOrNull(idx)?.id != id) { pendingRestart = null; return }
        if (!ottMode && !tsAvailable) return
        pendingRestart = null
        ui.postDelayed({ seekToStart(t) }, 300)
    }

    private fun confirmRecording(ch: Channel, p: Program) {
        // 0.9.1.2 (B35): nPVR exige la cuenta ZapTV (Ajustes); en KAON la sesión del deco NO basta (r908: «Please login»)
        if (!OrangeAccount.configured(this)) { Log.i(KEY, "Grabar sin cuenta ZapTV: aviso con acción"); accountNotice("Grabar requiere tu cuenta de Orange TV", "La sesión del decodificador sirve para ver, pausar y el PiP, pero no para grabar. Inicia sesión una vez en Ajustes de cuenta y podrás grabar desde el banner."); return } // 0.9.2 (M14)
        banner.setInteractive(false)
        val v = ConfirmView(this, "¿Grabar «${p.title}»?",
            // 0.9.3 (Figma 6.6): «3 · Antena 3 HD  ·  hoy 15:55 – 17:00. Se guarda en tus grabaciones de Orange TV.»; foco inicial en Grabar
            (ch.lcn?.let { "$it · " } ?: "") + ch.name + "  ·  " + CatchupStore.untilLabel(p.startMs) + " ${Ui.hm(p.startMs)} – ${Ui.hm(p.endMs)}. Se guarda en tus grabaciones de Orange TV.",
            "Grabar programa", R.drawable.ic_record,
            onYes = { closePanel(); doRecord(ch, p) },
            onNo = { closePanel() }, focusYes = true)
        addPanel(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        v.enter()
    }

    private fun doRecord(ch: Channel, p: Program) {
        status.show("Programando la grabación…", autoClearMs = 20_000)
        EpgDetails.complete(this, ch.id, p) { full ->
            val pid = full.pid
            if (pid.isNullOrBlank()) { status.show("No se pudo grabar: Orange no identifica este programa"); return@complete }
            Thread {
                val msg = try {
                    val m = OrangeApi(this).orderRecording(pid)
                    "Grabación programada: ${p.title}" + if (m.isNotBlank() && m.length < 80) " ($m)" else ""
                } catch (e: Exception) {
                    val em = e.message ?: e.javaClass.simpleName
                    if (em == OrangeApi.RECORD_LOGIN_MSG || em.contains("Please login", true) || em.contains("identification cookie", true)) OrangeApi.RECORD_LOGIN_MSG
                    else "No se pudo grabar: ${em}"
                }
                ui.post { if (!isFinishing) status.show(msg, autoClearMs = 5000) }
            }.start()
        }
    }

    // ---------- PiP ----------
    /**
     * Ventana pequeña SIEMPRE por OTT (ExoPlayer propio, sin tunneling, sin sonido, pista ≤ 960×540 y ≤ 2,5 Mb/s,
     * decodificador seguro c2.bcm.decoder.avc.secure si el canal lleva Widevine). Sirve sobre un principal IPTV (TvView)
     * o OTT (tunnel.secure). El TvView NO se usa como ventana pequeña: en la 0.8.3 el input de Sagemcom no dio una
     * segunda sesión IPTV (solo onVideoUnavailable reason=1). Un canal "IPTV" se pide a Orange por OTT con su id; si
     * Orange no lo da o el decodificador falla dos veces, se cierra con aviso (nunca queda una ventana negra).
     */
    private fun startPip(ch: Channel, surfaceOnly: Boolean = false, origin: String) {
        if (!OrangeSession.available(this)) { accountNotice("El PiP requiere tu cuenta de Orange TV", "Para ver ${ch.name} en la ventana pequeña, inicia sesión de Orange TV en Ajustes de ZapTV."); return } // 0.9.2 (M14)
        val main = channels.getOrNull(idx)
        // 0.9.1.2 (B34): ya no se bloquea el PiP de todo el deco tras un fallo; solo el par principal|PiP que lo dio
        if (Deco.isKaon && pipPair(ch.id) in pipNoDecPairs) { pipUnavailable(main?.name); return } // 0.9.2 (#15) · 0.9.2.1: aviso D2
        if (ch.id == main?.id) { hint.show("${ch.name} ya está en la pantalla grande"); return }
        val retry = origin == RETRY
        if (!mainReady()) {
            // 0.9.0.1: nunca durante un zapping (el principal aún no tiene imagen): una orden explícita se aplaza a la
            // primera imagen de ESTE principal; un reintento interno se abandona con aviso
            if (retry) { failPip("Este canal no admite PiP ahora"); return }
            Log.i(PIP_TAG, "pedido $origin de ${ch.id} aplazado: el principal ${main?.id} aún no tiene imagen")
            stopPip(animated = false)
            pendingPip = PendingPip(ch.id, main?.id, SystemClock.uptimeMillis(), origin)
            return
        }
        stopPip(animated = false)
        if (!retry) pipRetried = false
        val gen = ++pipGen
        pipTo(PipState.STARTING, "$origin ${ch.id}")
        Log.i(PIP_TAG, "inicio ($origin): canal ${ch.id} ${ch.name} (ott=${ch.ott}) sobre principal ${main?.id} ${if (ottMode) "OTT tunnel" else "IPTV TvView"}")
        // 0.8.9: sin decodificador seguro -> TextureView (lo compone la GPU dentro de la interfaz, sin ventana de vídeo
        // de hardware: el principal ya no se pone verde). Con decodificador seguro -> SurfaceView (lo único que admite
        // contenido protegido). El canal se marca como "seguro" la primera vez que el reproductor elige uno.
        val texture = !surfaceOnly && !Prefs.pipSecure(this, ch.id)
        val sv: View = if (texture) android.view.TextureView(this).apply { isOpaque = true }
            else android.view.SurfaceView(this).apply { setSecure(!capture); setZOrderMediaOverlay(true) }
        Log.i(PIP_TAG, "salida del PiP: ${if (texture) "TextureView (GPU)" else "SurfaceView (ventana de vídeo)"}")
        val small = Prefs.pipSmall(this)
        val w = PipWindow(this, sv, ch.name, small)
        w.mainName = channels.getOrNull(idx)?.name // D1: «…con Antena 3 en grande» // 0.8.23: Figma 54:1033 muestra solo el nombre («Antena 3 HD»)
        root.addView(w, root.indexOfChild(curtain), FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        pip = w; pipChannel = ch; pipReady = false; audioOnPip = false
        w.place(Prefs.pipCorner(this), animate = false)
        // 0.8.23: programa en emisión bajo el nombre del canal (Figma 54:1033); sin EPG queda vacío
        val nowMs = System.currentTimeMillis()
        EpgStore.programs(this, ch.id).firstOrNull { it.startMs <= nowMs && nowMs < it.endMs }?.let { w.setProgram(it.title) }
        w.enter()
        w.setLoading(true)
        val player = OttPlayer(this, sv, object : OttPlayer.Listener {
            override fun onOttReady() { if (gen == pipGen) pipReadyNow(ch) }
            override fun onOttPlaying() { if (gen == pipGen) pipReadyNow(ch) }
            override fun onOttBuffering() {}
            override fun onOttError(msg: String) {
                if (gen != pipGen) { Log.i(PIP_TAG, "error de un PiP anterior (canal ${ch.id}): $msg; ignorado"); return }
                Log.w(PIP_TAG, "error canal ${ch.id}: $msg")
                // 0.9.0.1: sin decodificador libre (BERR_OUT_OF_DEVICE_MEMORY): ni reintento ni SurfaceView, se cierra limpio
                if (msg == OttPlayer.PIP_NO_DECODER) {
                    if (Deco.isKaon) {
                        Log.w(PIP_TAG, "KAON HW: el 2.º reproductor no obtiene decodificador (límite Broadcom/Quber); no es el candado de cuenta")
                        // 0.9.1.2: UN reintento a los 1,5 s (el decodificador del PiP anterior o del zapping puede tardar en
                        // liberarse); si repite, se recuerda el par en esta sesión. Nunca se bloquea el PiP de todo el deco.
                        if (!pipRetried && mainReady() && pipChannel?.id == ch.id) {
                            pipRetried = true
                            Log.i(PIP_TAG, "KAON: reintento del PiP " + ch.id + " en 1,5 s")
                            stopPip(animated = false)
                            val g = pipGen
                            ui.postDelayed({ if (pipGen == g && pip == null && mainReady()) startPip(ch, surfaceOnly = !texture, origin = RETRY) }, 1500)
                            return
                        }
                        pipNoDecPairs += pipPair(ch.id)
                    }
                    failPip(if (Deco.isKaon) "No hay un segundo decodificador libre con este canal en grande · Prueba con otro canal en el PiP" else "PiP no disponible ahora: el decodificador de vídeo está ocupado · Prueba de nuevo en unos segundos"); return // 0.9.2 (#15)
                }
                if (msg == OttPlayer.FROZEN) { failPip("PiP cerrado: la imagen de ${ch.name} se ha congelado"); return }
                if (texture && !pipRetried && mainReady() && !msg.startsWith(OttPlayer.SOURCE_PREFIX) && msg != OttPlayer.FROZEN && pipChannel?.id == ch.id) {
                    // con textura, un contenido que exige decodificador seguro falla: se reintenta UNA vez en SurfaceView
                    Log.i(PIP_TAG, "canal ${ch.id}: fallo con textura; reintento en SurfaceView")
                    pipRetried = true
                    Prefs.setPipSecure(this@PlayerActivity, ch.id)
                    ui.post { if (gen == pipGen && pipChannel?.id == ch.id) startPip(ch, surfaceOnly = true, origin = RETRY) }
                    return
                }
                // "no disponible por Internet" solo si Orange no da la fuente; un fallo del reproductor/decodificador
                // (p. ej. sin decodificador seguro libre con otro canal con DRM en grande) es "no admite PiP ahora"
                if (Deco.isKaon && !msg.startsWith(OttPlayer.SOURCE_PREFIX)) Log.w(PIP_TAG, "KAON HW: fallo del reproductor/decodificador del PiP (canal " + ch.id + "): " + msg)
                failPip(if (msg.startsWith(OttPlayer.SOURCE_PREFIX)) "PiP: ${ch.name} no está disponible por Internet" else "Este canal no admite PiP ahora")
            }
        }, tunneling = false, muted = true, pip = true)
        player.pipSmall = small
        if (texture) player.onSecureOnTexture = {
            ui.post {
                if (gen == pipGen && pipChannel?.id == ch.id && pipPlayer === player) {
                    Log.i(PIP_TAG, "canal ${ch.id}: decodificador seguro; paso a SurfaceView")
                    Prefs.setPipSecure(this, ch.id)
                    pipRetried = true
                    startPip(ch, surfaceOnly = true, origin = RETRY)
                }
            }
        }
        pipPlayer = player
        player.play(ch.id)
        ui.postDelayed(pipWatch, 8_000)
        setPipControl(true)
        refreshActiveStates()
    }

    private fun pipReadyNow(ch: Channel) {
        if (pipReady || pipChannel?.id != ch.id) return
        pipReady = true
        pipTo(PipState.PLAYING, "primera imagen ${ch.id}")
        ui.removeCallbacks(pipWatch); ui.removeCallbacks(pipWatch2)
        pip?.setLoading(false)
        Log.i(PIP_TAG, "imagen: canal ${ch.id} drm=${pipPlayer?.drm}")
        // el principal sigue sonando: se reafirma su volumen al abrir el PiP (y a los 2 s, cuando el decodificador del
        // PiP ya ha arrancado del todo) y se deja constancia en el log para las pruebas automáticas
        if (!audioOnPip) { mainVolume(1f); ui.postDelayed({ if (pip != null && !audioOnPip) { mainVolume(1f); Log.i(PIP_TAG, "audio principal reafirmado (ott=$ottMode)") } }, 2000) }
    }

    private fun pipTitle(ch: Channel) = (ch.lcn?.let { "$it · " } ?: "") + ch.name

    /** 0.9.2.1 (Figma D2, B34): aviso con salida en lugar de un texto de 5 s. Solo si no hay otro panel abierto. */
    private fun pipUnavailable(mainName: String?) {
        val text = "No hay un segundo decodificador libre con " + (mainName ?: "este canal") + " en grande. Prueba otro canal en el PiP o vuelve a intentarlo cuando cambies de canal."
        if (panel != null || isFinishing) { hint.show(text, 5000); return }
        Log.i(PIP_TAG, "aviso PiP no disponible (D2)")
        // Figma D2 258-653: 760 px abajo a la derecha (zona segura), icono PiP 32, relleno 36/28, hueco 14
        val v = ActionNotice(this, R.drawable.ic_pip, 32f, "PiP no disponible con este canal", text, 760f, 36f, 28f, 14f, onBack = { closePanel() }) { lp ->
            lp.gravity = Gravity.BOTTOM or Gravity.END; lp.rightMargin = V092.px(this, V092.SAFE_X); lp.bottomMargin = V092.px(this, V092.SAFE_Y)
        }
        v.action("Entendido", R.drawable.ic_check) { closePanel() }
        v.action("Elegir otro canal", R.drawable.ic_pip) { closePanel(); openPipPicker("aviso") }
        addPanel(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private fun failPip(msg: String) {
        Log.i(PIP_TAG, "cierre con aviso: $msg")
        pipTo(PipState.FAILED, msg)
        stopPip(animated = true)
        if (Deco.isKaon && msg.startsWith("No hay un segundo decodificador")) pipUnavailable(channels.getOrNull(idx)?.name) else hint.show(msg, 3000)
    }

    private fun stopPip(animated: Boolean) {
        val w = pip ?: run { if (pipState != PipState.IDLE) pipTo(PipState.IDLE, "sin ventana"); return }
        pipTo(PipState.STOPPING, "canal ${pipChannel?.id}")
        pipGen++ // cualquier aviso tardío del reproductor que se libera ya no es del PiP actual
        pip = null
        ui.removeCallbacks(pipWatch); ui.removeCallbacks(pipWatch2); ui.removeCallbacks(pipCtlEnd)
        // release del PiP: listeners fuera antes de liberar, espera máx. 250 ms (el decodificador seguro termina de
        // liberarse en el hilo de reproducción de ExoPlayer) y sus errores tardíos se ignoran: el principal no se toca
        pipPlayer?.let { try { it.dispose() } catch (e: Exception) { Log.w(PIP_TAG, "release PiP: ${e.message}") } }
        pipPlayer = null; pipChannel = null; pipReady = false
        if (audioOnPip) { audioOnPip = false; mainVolume(1f) }
        if (animated) w.exit { root.removeView(w) } else root.removeView(w)
        pipTo(PipState.IDLE, "liberado")
        refreshActiveStates()
    }

    /**
     * 0.9.0.1: antes de sintonizar el principal [next]. Se invalida la lista PiP en carga y los pedidos aplazados para
     * otro principal, y se libera el decodificador del PiP ANTES de que el principal pida el suyo. Si el PiP tenía imagen,
     * vuelve solo cuando el nuevo principal tenga imagen (restaurar); si estaba arrancando, se cancela.
     */
    private fun pipBeforeTune(next: Channel) {
        mainDecoderRecovered = false
        pickerReq++
        pendingPip?.let { if (it.mainId != next.id) { Log.i(PIP_TAG, "pendiente ${it.id} (${it.why}) descartado por zapping a ${next.id}"); pendingPip = null } }
        if ((panel as? OptionsView)?.tag == PIP_PICKER) closePanel(animated = false)
        val ch = pipChannel ?: return
        val wasPlaying = pipState == PipState.PLAYING
        Log.i(PIP_TAG, "zapping a ${next.id}: libero el PiP ${ch.id} (${pipState.name}) antes de sintonizar el principal")
        stopPip(animated = false)
        if (wasPlaying && ch.id != next.id) pendingPip = PendingPip(ch.id, next.id, SystemClock.uptimeMillis(), "restaurar")
    }

    private fun setPipControl(on: Boolean) {
        val w = pip ?: return
        ui.removeCallbacks(pipCtlEnd)
        if (w.controlling != on) w.setControl(on)
        if (on) ui.postDelayed(pipCtlEnd, 6000)
    }

    private var pipOkLong = false
    private var pipBackLong = false

    /**
     * 0.8.25 (B15): Atrás largo (≥ 400 ms o pulsación larga del sistema) cierra el PiP.
     * Atrás corto: si está el modo control, sale de él; si no, no toca el PiP (el resto de capas sigue en [backLive]).
     * @return true si el evento queda consumido (no hay que seguir con banner/inicio).
     */
    /** M9: anillo de pulsación larga, centrado en [anchor] (o en pantalla). */
    private val ring by lazy { LongPressRing(this).also { root.addView(it, FrameLayout.LayoutParams(V092.px(this, 96f), V092.px(this, 96f))) } }
    private fun ringArm(anchor: View?) {
        val r = ring; r.bringToFront()
        if (anchor != null && anchor.isShown) {
            val a = IntArray(2); val b = IntArray(2); anchor.getLocationInWindow(a); root.getLocationInWindow(b)
            r.arm(a[0] - b[0] + anchor.width / 2f, a[1] - b[1] + anchor.height / 2f)
        } else r.arm(root.width / 2f, root.height / 2f)
    }

    private fun pipBackKey(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down) {
            if (event.repeatCount == 0) { pipBackLong = false; if (pip != null) ringArm(pip) }
            else if (!pipBackLong && (event.isLongPress || event.eventTime - event.downTime >= 400)) {
                pipBackLong = true; ring.done()
                android.util.Log.i(PIP_TAG, "Atrás largo: cerrar PiP")
                if (pip != null) stopPip(animated = true)
            }
            return true
        }
        // soltar: si fue largo, se consume (el PiP ya se cerró; no abrir inicio)
        if (pipBackLong) { pipBackLong = false; return true }
        ring.cancel()
        if (pip?.controlling == true) {
            setPipControl(false)
            android.util.Log.i(PIP_TAG, "Atrás corto: sale del modo control, PiP sigue")
            return true
        }
        return false // el Atrás corto sigue a banner / inicio, sin cerrar el PiP
    }

    /** Modo control del PiP: flechas = esquina, OK = intercambiar, Atrás largo = cerrar; otra tecla sale del modo. */
    private fun pipControlKey(event: KeyEvent): Boolean {
        val w = pip ?: return false
        val k = event.keyCode; val down = event.action == KeyEvent.ACTION_DOWN
        when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (down && event.repeatCount == 0) {
                    val n = w.neighbour(k == KeyEvent.KEYCODE_DPAD_LEFT, k == KeyEvent.KEYCODE_DPAD_RIGHT, k == KeyEvent.KEYCODE_DPAD_UP, k == KeyEvent.KEYCODE_DPAD_DOWN)
                    if (n != w.corner) { w.place(n, animate = true); Prefs.setPipCorner(this, n) }
                    setPipControl(true)
                }
                return true
            }
            // 0.8.22: el mando Orange no tiene INFO ni colores: OK largo cambia la talla M <-> S (0.8.23: pulsación larga del
            // sistema o ≥ 0,4 s; con 0,6 s la pulsación larga de 400 ms no llegaba e intercambiaba);
            // OK corto intercambia como siempre
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (down) {
                    if (event.repeatCount == 0) pipOkLong = false
                    else if (!pipOkLong && (event.isLongPress || event.eventTime - event.downTime >= 400)) { pipOkLong = true; Log.i(PIP_TAG, "OK largo: talla"); togglePipSize() }
                } else if (!pipOkLong) swapPip()
                return true
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> return pipBackKey(event)
            // INFO / verde: cambia la talla M <-> S
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_GREEN -> { if (!down) togglePipSize(); return true }
        }
        setPipControl(false)
        return false
    }

    /** Intercambiar: el canal del PiP pasa a la pantalla grande y el antiguo principal al PiP cuando haya imagen. */
    private fun swapPip() {
        val p = pipChannel ?: return
        val main = channels.getOrNull(idx) ?: return
        val k = channels.indexOfFirst { it.id == p.id }
        if (k < 0) return
        Log.i(PIP_TAG, "intercambio: ${p.id} a la pantalla grande, ${main.id} al PiP")
        stopPip(animated = false)
        pendingPip = PendingPip(main.id, p.id, SystemClock.uptimeMillis(), "intercambio")
        zapTo(k)
    }

    /** Talla M <-> S: se recrea el PiP en el mismo canal (la pista fija se elige al arrancar según la talla). */
    private fun togglePipSize() {
        val small = !Prefs.pipSmall(this)
        Prefs.setPipSmall(this, small)
        val ch = pipChannel
        Log.i(PIP_TAG, "talla ${if (small) "S" else "M"}${ch?.let { " (canal ${it.id})" } ?: ""}")
        if (ch != null) { stopPip(animated = false); startPip(ch, origin = "talla") } // el sonido vuelve a la pantalla grande
        hint.show(if (small) "PiP pequeño (S)" else "PiP normal (M)")
    }

    private fun togglePipAudio() {
        val pl = pipPlayer ?: return
        audioOnPip = !audioOnPip
        pl.muted = !audioOnPip
        mainVolume(if (audioOnPip) 0f else 1f)
        pip?.setAudio(audioOnPip)
        hint.show(if (audioOnPip) "Sonido en el PiP" else "Sonido en la pantalla grande")
    }

    private fun mainVolume(v: Float) { if (ottMode) ottP?.muted = v == 0f else try { tv.setStreamVolume(v) } catch (_: Exception) {} }

    /** Elegir canal para el PiP: primero los que Orange da sin DRM (HLS en abierto, los más fiables), luego con DRM. */
    private fun openPipPicker(origin: String) {
        val app = applicationContext
        val list = channels
        val cur = channels.getOrNull(idx)?.id
        // 0.9.0.1: la lista se carga en otro hilo; solo se abre si sigue siendo la última petición, para el mismo
        // principal, en menos de PIP_PICKER_MAX_MS y sin otro panel (en la 0.9.0 apareció sola durante un zapping)
        val req = ++pickerReq
        val asked = SystemClock.uptimeMillis()
        Log.i(PIP_TAG, "lista PiP pedida ($origin) con principal $cur")
        Thread {
            val info = try { OrangeApi(app).channels() } catch (e: Exception) { Log.w(PIP_TAG, "lista OTT: ${e.message}"); emptyMap() }
            runOnUiThread {
                val late = SystemClock.uptimeMillis() - asked
                val why = when {
                    isDestroyed || isFinishing -> "actividad cerrada"
                    req != pickerReq -> "pedido anulado (zapping u otra lista)"
                    channels.getOrNull(idx)?.id != cur -> "cambió el principal"
                    late > PIP_PICKER_MAX_MS -> "llegó tarde (${late} ms)"
                    panel != null -> "hay otro panel (${panel?.javaClass?.simpleName})"
                    !hasWindowFocus() -> "sin foco"
                    else -> null
                }
                if (why != null) { Log.i(PIP_TAG, "lista PiP descartada: $why"); return@runOnUiThread }
                val o = OptionsView(this, "Canal para PiP")
                o.tag = PIP_PICKER
                o.closeOnPick = true
                // 0.9.3 (Figma 3.6c 290-1544): nota, icono de tele, número · nombre y el programa en emisión; «OK Ver en PiP»
                o.note("Se verá en la esquina sobre ${channels.getOrNull(idx)?.name ?: "el canal principal"}. Atrás corto no cierra el PiP; Atrás largo sí.")
                o.hints("Ver en PiP")
                val shown = SystemClock.uptimeMillis()
                fun pick(ch: Channel) {
                    // un OK que ya venía en cola al abrirse la lista no elige canal
                    if (SystemClock.uptimeMillis() - shown < 500) { Log.i(PIP_TAG, "lista PiP: OK ignorado (recién abierta)"); return }
                    Log.i(PIP_TAG, "lista PiP: elegido ${ch.id} ${ch.name}")
                    closePanel(); startPip(ch, origin = "lista")
                }
                fun free(ch: Channel) = info[ch.id]?.let { it.sourceType.equals("HLS", true) && it.externalUrl != null } == true
                // 0.8.8: en orden de número de canal (1 → 999), sin agrupar por DRM; el canal de la pantalla grande no
                // sale (es el principal: por eso no aparecía Antena 3 cuando estaba en grande)
                val cands = list.filter { it.id != cur }.sortedWith(compareBy<Channel> { it.lcn ?: Int.MAX_VALUE }.thenBy { it.name })
                Log.i(PIP_TAG, "lista PiP: ${cands.size} canales (principal $cur), primeros ${cands.take(4).joinToString { "${it.lcn}:${it.id}" }}")
                for (ch in cands) {
                    val known = info.isEmpty() || info.containsKey(ch.id)
                    val prog = EpgStore.nowNext(this, ch.id).first?.title?.let { EpgStore.clean(it) }
                    if (free(ch)) o.row(R.drawable.ic_tv, pipTitle(ch), { prog ?: "Sin DRM" }) { pick(ch) }
                    else o.row(R.drawable.ic_tv, pipTitle(ch), { prog ?: if (known) "Con DRM" else "Solo IPTV · puede no admitir PiP" }) { pick(ch) }
                }
                if (cands.isEmpty()) o.row(R.drawable.ic_info, "No hay otros canales") { closePanel() }
                sidePanel(o)
                o.focusFirst()
            }
        }.start()
    }

    companion object {
        private const val TAG_NOT_INCLUDED = "zaptv-not-included"
        private const val PERF = "ZapTV-PERF"
        private const val KEY = "ZapTV-KEY"
        private const val TRICK_TICK_MS = 250L
        private const val LIVE_EDGE_MS = 3_000L
        private const val PIP_TAG = "ZapTV-PIP"
        /** Un PiP aplazado (intercambio, prueba, restaurar) caduca si el principal no tiene imagen en este tiempo. */
        private const val PIP_PENDING_MS = 20_000L
        /** La lista de canales PiP se descarta si tarda más que esto en cargarse (0.9.0: se abrió sola, tarde). */
        private const val PIP_PICKER_MAX_MS = 4_000L
        private const val PIP_PICKER = "pipPicker"
        /** Origen de los reintentos internos del PiP (textura -> SurfaceView). */
        private const val RETRY = "reintento"
        private const val ZAP_QUIET_MS = 4_000L
        private const val TOP_TAG = "ZapTV-TOP"
        private const val TV_STALL_MS = 9_000L
        private const val TV_MISS_MS = 4_000L
        private val CORNERS = arrayOf("Arriba izquierda", "Arriba derecha", "Abajo izquierda", "Abajo derecha")
        private val MEDIA = setOf(
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
            KeyEvent.KEYCODE_MEDIA_STEP_FORWARD, KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD,
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        private val HANDLED = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_PROG_YELLOW, KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_PROG_BLUE, KeyEvent.KEYCODE_GUIDE,
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_GREEN, KeyEvent.KEYCODE_SETTINGS)
        /** Teclas conocidas (el resto se registra con la etiqueta ZapTV-KEY para ampliar el mapa). */
        private val KNOWN = HANDLED + MEDIA + setOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_POWER) +
            (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9).toSet()
    }
}
