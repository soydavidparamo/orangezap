package es.davidparamo.zaptv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Cortina de carga propia (sustituye al aviso "Cargando…"/"Sintonizando…" y evita que se vea Orange detrás).
 * Es una vista opaca DENTRO de la ventana del reproductor, encima del TvView/SurfaceView: la ventana sigue siendo
 * translúcida como en la 0.7.0 (el plano de vídeo hardware y el tunneling no cambian), solo se tapa con una vista.
 *  - Arranque: degradado oscuro + marca OrangeZap (idéntica a la ventana de arranque res/drawable/splash) + barra fina
 *    indeterminada + "Cargando…" (Inter Bold 11 sp).
 *  - Cambio de canal: fundido de entrada de 140 ms con el logo del canal; la barra y el texto solo aparecen si el
 *    canal tarda más de 600 ms.
 *  - Primer fotograma: fundido de salida de 180 ms y GONE (nada queda sobre el vídeo).
 * La barra se anima con un único ValueAnimator reutilizado que mueve translationX (sin asignaciones por fotograma).
 */
class Curtain(c: Context) : FrameLayout(c) {
    private val mark = FrameLayout(c)
    private val logo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = GONE }
    private val name = Ui.text(c, "", 22f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; visibility = GONE }
    // 0.8.22: barra indeterminada + "Cargando…" en una vista común (LoadingBar), compartida con el reproductor VOD
    private val loaderBox = LoadingBar(c)
    // 0.9.3 (Figma 6.3 297-2017): cortina de cambio de canal = marca OrangeZap (60 px) · 24 · «3 · Antena 3 HD» (Bold 28
    // naranja) · 20 · programa (Bold 44) · 20 · horario (Bold 28 blanco 80 %), centrado
    private val chLine = V092.t(c, "", 28f, V092.ACCENT, true).apply { gravity = Gravity.CENTER }
    private val progLine = V092.t(c, "", 44f, V092.TEXT, true).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val timeLine = V092.t(c, "", 28f, V092.W80, true, 1.2f).apply { gravity = Gravity.CENTER }
    private val chLogo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(V092.px(c, 16f), V092.px(c, 8f), V092.px(c, 16f), V092.px(c, 8f)) }
    private val chLoader = LoadingBar(c, V092.px(c, 280f), V092.px(c, 88f), V092.px(c, 4f), V092.px(c, 28f))
    private val chCol = android.widget.LinearLayout(c).apply {
        orientation = android.widget.LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; visibility = GONE
        // 0.9.3.2 (Figma 297-2017): logo del canal (FIT, márgenes 16/8, 263×160) en lugar de la marca OrangeZap
        addView(chLogo, android.widget.LinearLayout.LayoutParams(V092.px(c, 263f), V092.px(c, 160f)))
        addView(chLine, android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 20f) })
        // cargador: pista 280×4, barrido 88×4 (1,1 s) y «Cargando…»
        addView(chLoader, android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 18f) })
        addView(progLine, android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 20f) })
        addView(timeLine, android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 20f) })
    }
    private val track get() = loaderBox.track
    private val label get() = loaderBox.label
    private var token = 0
    var revealed = false; private set
    private val showLoader = Runnable { loaderIn() }

    init {
        background = DitherGradient(intArrayOf(0xFF0E1016.toInt(), 0xFF07080C.toInt(), 0xFF000000.toInt()), floatArrayOf(0f, 0.55f, 1f)) // sin franjas (tramado)
        isClickable = false; isFocusable = false
        // 0.8.12: marca OrangeZap (Figma 42-445), mismas medidas que la ventana de arranque
        mark.addView(View(c).apply { background = c.getDrawable(R.drawable.ic_orangezap_mark) }, LayoutParams(c.dp(72), c.dp(72), Gravity.CENTER))
        addView(mark, LayoutParams(c.dp(72), c.dp(72), Gravity.CENTER))
        addView(logo, LayoutParams(c.dp(200), c.dp(96), Gravity.CENTER))
        addView(name, LayoutParams(c.dp(420), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(chCol, LayoutParams(V092.px(c, 1000f), LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = V092.px(c, 332f) })
        addView(loaderBox, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply { topMargin = c.dp(120) })
    }

    /** Arranque de la app: todo visible desde el primer fotograma (sin fundido: continúa la ventana de arranque). */
    fun startup() {
        token++
        revealed = false
        animate().cancel(); alpha = 1f; visibility = VISIBLE
        mark.visibility = VISIBLE; mark.alpha = 1f; logo.visibility = GONE; name.visibility = GONE; chCol.visibility = GONE
        label.text = "Cargando…"
        loaderBox.alpha = 1f; loaderBox.visibility = VISIBLE; sweepOn()
    }

    /** Cambio de canal: logo del canal (o su nombre); la barra solo si tarda más de 600 ms. */
    fun channel(ch: Channel) {
        val t = ++token
        revealed = false
        removeCallbacks(showLoader)
        val wasVisible = visibility == VISIBLE && alpha > 0.5f
        animate().cancel(); visibility = VISIBLE
        if (!wasVisible) { alpha = 0f; animate().alpha(1f).setStartDelay(0).setDuration(140).setInterpolator(Ui.DECEL).start() } else alpha = 1f
        // la marca deja paso al canal con un fundido cruzado corto
        mark.animate().cancel(); mark.visibility = GONE // 0.9.3: la marca ya va en la cabecera de la cortina (Figma 6.3)
        chLine.text = (ch.lcn?.let { "$it · " } ?: "") + ch.name
        val p = try { EpgStore.nowNext(context, ch.id).first } catch (_: Exception) { null }
        progLine.text = p?.title?.let { EpgStore.clean(it) } ?: ""
        progLine.visibility = if (p == null) GONE else VISIBLE
        timeLine.text = p?.let { Ui.hm(it.startMs) + " – " + Ui.hm(it.endMs) } ?: ""
        timeLine.visibility = if (p == null) GONE else VISIBLE
        name.visibility = GONE; logo.visibility = GONE
        chLogo.setImageDrawable(null); chLogo.visibility = if (ch.logo.isNullOrBlank()) GONE else VISIBLE
        if (!ch.logo.isNullOrBlank()) ImageCache.get(context, ChannelStore.resolveImage(context, ch.logo), Ui.LOGO_PX) { b ->
            if (t == token && b != null) chLogo.setImageBitmap(b) else if (t == token) chLogo.visibility = GONE
        }
        if (t > 0) crossIn(chCol)
        // 0.9.3.2: el cargador va en la columna, bajo el canal (Figma 297-2017); el central queda para arranque y avisos
        loaderBox.visibility = INVISIBLE; loaderBox.stop()
        track.visibility = VISIBLE
        label.text = "Cargando…"
        chLoader.visibility = VISIBLE; chLoader.track.visibility = VISIBLE; chLoader.label.text = "Cargando…"; chLoader.start()
    }

    private fun crossIn(v: View) {
        v.visibility = VISIBLE; v.alpha = 0f; v.translationY = context.dpf(8f)
        v.animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(160).setInterpolator(Ui.DECEL).start()
    }

    private fun loaderIn() {
        if (revealed) return
        loaderBox.visibility = VISIBLE; loaderBox.alpha = 0f; loaderBox.translationY = context.dpf(6f)
        loaderBox.animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(160).setInterpolator(Ui.DECEL).start()
        sweepOn()
    }

    private fun sweepOn() = loaderBox.start()

    /** Error o aviso (sin derechos, sin señal, sin sesión): la barra se para y queda el mensaje. */
    fun message(msg: String) {
        removeCallbacks(showLoader)
        // 0.9.1.2: si llegaba durante el fundido de salida (revealed), la salida seguía y el mensaje acababa GONE
        if (visibility != VISIBLE || revealed) {
            val from = if (visibility == VISIBLE) alpha else 0f
            revealed = false; token++
            animate().cancel(); visibility = VISIBLE; alpha = from
            animate().alpha(1f).setStartDelay(0).setDuration(140).start()
        }
        loaderBox.stop(); chLoader.stop(); chLoader.visibility = INVISIBLE
        track.visibility = INVISIBLE
        loaderBox.visibility = VISIBLE; loaderBox.alpha = 1f
        if (label.text.toString() != msg) {
            label.animate().cancel()
            label.animate().alpha(0f).setStartDelay(0).setDuration(70).withEndAction { label.text = msg; label.animate().alpha(1f).setDuration(120).start() }.start()
        }
        label.maxWidth = context.dp(560); label.maxLines = 3
    }

    /** Primer fotograma: fuera la cortina (180 ms) y GONE. */
    fun reveal() {
        if (revealed) return
        revealed = true
        token++
        removeCallbacks(showLoader)
        animate().cancel()
        animate().alpha(0f).setStartDelay(0).setDuration(180).setInterpolator(Ui.FOSI).withEndAction {
            visibility = GONE; loaderBox.stop(); chLoader.stop(); track.visibility = VISIBLE; label.text = "Cargando…"
        }.start()
    }

    override fun onDetachedFromWindow() { loaderBox.stop(); chLoader.stop(); super.onDetachedFromWindow() }
}

/**
 * 0.8.22: barra fina indeterminada (pista 140×2 dp blanca al 15 %, tramo de 44 dp que la recorre en 1,1 s) y
 * "Cargando…" (Inter Bold 11 sp, blanco 70 %) 12 dp debajo. La usan la cortina del directo y el reproductor VOD
 * (Figma 54-1019). Un único ValueAnimator reutilizado que mueve translationX (sin asignaciones por fotograma).
 */
class LoadingBar(c: Context, private val trackW: Int = c.dp(140), private val segW: Int = c.dp(44), barH: Int = c.dp(2), labelGap: Int = c.dp(12)) : LinearLayout(c) {
    val track = FrameLayout(c)
    private val seg = View(c)
    val label = Ui.text(c, "Cargando…", 11f, 0xB3FFFFFF.toInt(), true).apply { gravity = Gravity.CENTER }
    private val sweep = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { seg.translationX = -segW + it.animatedFraction * (trackW + segW) }
    }

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        track.background = Ui.rounded(0x26FFFFFF, Ui.PILL)
        track.clipChildren = true
        seg.background = Ui.rounded(Color.WHITE, Ui.PILL)
        track.addView(seg, FrameLayout.LayoutParams(segW, FrameLayout.LayoutParams.MATCH_PARENT))
        Ui.clipRound(track, 1f)
        addView(track, LayoutParams(trackW, barH))
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = labelGap })
    }

    fun start() { if (!sweep.isStarted) sweep.start() }
    fun stop() { sweep.cancel() }
    override fun onDetachedFromWindow() { sweep.cancel(); super.onDetachedFromWindow() }
}

/**
 * Indicador premium de pausa / avance / retroceso (teclas multimedia): píldora centrada abajo con icono Material,
 * texto con cifras tabulares ("−1:20", "En directo") y barra fina con la posición dentro de la ventana de timeshift.
 * Entra con desplazamiento + alfa (160 ms) y sale sola a los 2,2 s (en pausa se queda).
 */
class SeekOsd(c: Context) : LinearLayout(c) {
    private val icon = ImageView(c)
    private val text = Ui.text(c, "", 15f, Ui.TEXT, true)
    private val bar = Ui.Progress(c, 3)
    private val hide = Runnable { out() }
    private var lastIcon = 0

    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(c.dp(18), c.dp(10), c.dp(22), c.dp(10))
        background = Ui.rounded(0xCC0B0C12.toInt(), Ui.PILL, 0x33FFFFFF, c.dp(1))
        elevation = c.dpf(10f); Ui.shadow(this)
        addView(icon, LayoutParams(c.dp(24), c.dp(24)))
        addView(text, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = c.dp(10) })
        addView(bar, LayoutParams(c.dp(180), c.dp(3)).apply { leftMargin = c.dp(16) })
        visibility = GONE
    }

    /** Aviso de carga en curso ("Cargando desde el principio…"): se quita con [doneLoading] al primer fotograma o
     *  pasa a error a los [LOADING_TIMEOUT_MS] (antes se quedaba fijo para siempre si no llegaba el aviso de listo). */
    var loading = false; private set
    private var loadingFail = ""
    private val loadingTimeout = Runnable { if (loading) { loading = false; show(R.drawable.ic_info, loadingFail, null, false) } }

    fun showLoading(iconRes: Int, msg: String, failMsg: String) {
        show(iconRes, msg, null, sticky = true)
        loading = true; loadingFail = failMsg
        removeCallbacks(loadingTimeout); postDelayed(loadingTimeout, LOADING_TIMEOUT_MS)
    }

    /** Primer fotograma o error: fuera el aviso de carga (si sigue siendo el de carga). */
    fun doneLoading() {
        removeCallbacks(loadingTimeout)
        if (!loading) return
        loading = false
        out()
    }

    /**
     * 0.8.13: en directo (no U7D) la pastilla es EXACTAMENTE el nodo 28-1002 del Figma ("Boton pastilla"): fondo negro
     * 60 %, borde blanco de 1 px, radio 100 px, relleno 40×16 px (20×8 dp), icono de 32 px (16 dp), separación 4 px y
     * texto Inter Bold 28 px (14 sp). Sin barra de progreso ni nada más (petición de David).
     */
    var compactWhen: () -> Boolean = { false }
    /** 0.8.15: caja fija del Figma 28-1002 dentro del marco 28-933 (ancho fijo, contenido centrado): no se mueve ni
     *  cambia de ancho al pasar de x2 a x4 o a la pausa; solo cambia el texto. */
    private var fixed = false
    fun setFixed(on: Boolean) {
        if (fixed == on) return
        fixed = on; compactNow = null
        gravity = if (on) Gravity.CENTER else Gravity.CENTER_VERTICAL
        minimumWidth = if (on) context.dp(76) else 0 // borde izquierdo fijo; un texto largo ("En directo") crece a la derecha
        applyStyle(compactWhen())
    }
    private var compactNow: Boolean? = null
    private fun applyStyle(compact: Boolean) {
        if (compactNow == compact) return
        compactNow = compact
        val c = context
        if (compact) {
            val h = if (fixed) c.dp(12) else c.dp(20)
            setPadding(h, c.dp(8), h, c.dp(8))
            background = Ui.rounded(0x99000000.toInt(), Ui.PILL, Color.WHITE, c.dpf(0.5f).toInt().coerceAtLeast(1))
            icon.layoutParams = LayoutParams(c.dp(16), c.dp(16))
            text.textSize = 14f; text.setTextColor(Ui.TEXT)
            (text.layoutParams as LayoutParams).leftMargin = c.dp(2)
        } else {
            setPadding(c.dp(18), c.dp(10), c.dp(22), c.dp(10))
            background = Ui.rounded(0xCC0B0C12.toInt(), Ui.PILL, 0x33FFFFFF, c.dp(1))
            icon.layoutParams = LayoutParams(c.dp(24), c.dp(24))
            text.textSize = 15f
            (text.layoutParams as LayoutParams).leftMargin = c.dp(10)
        }
        requestLayout()
    }

    /** [fraction] = posición en la ventana (1 = directo) o null si no se conoce. */
    fun show(iconRes: Int, msg: String, fraction0: Float?, sticky: Boolean, crossfade: Boolean = true) {
        removeCallbacks(hide)
        val compact = compactWhen()
        applyStyle(compact)
        val fraction = if (compact) null else fraction0
        if (loading) { loading = false; removeCallbacks(loadingTimeout) }
        val res = osdIcon(iconRes)
        if (res != lastIcon) { lastIcon = res; icon.setImageDrawable(context.getDrawable(res)?.mutate()?.apply { setTint(Color.WHITE) }) }
        if (crossfade && visibility == VISIBLE && alpha > 0.9f && text.text.toString() != msg) {
            text.animate().cancel(); text.alpha = 0.35f
            text.animate().alpha(1f).setStartDelay(0).setDuration(110).start()
        }
        text.text = msg
        text.visibility = if (msg.isEmpty()) GONE else VISIBLE // 0.8.15: pastilla solo icono (pausa)
        bar.visibility = if (fraction != null) VISIBLE else GONE
        fraction?.let { bar.set(it) }
        if (visibility != VISIBLE || alpha < 1f) {
            animate().cancel(); visibility = VISIBLE; alpha = 0f; translationY = context.dpf(12f); scaleX = 0.96f; scaleY = 0.96f
            animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(170).setInterpolator(Ui.DECEL).start()
        }
        if (!sticky) postDelayed(hide, 2200)
    }

    fun out() {
        removeCallbacks(hide)
        loading = false; removeCallbacks(loadingTimeout)
        if (visibility != VISIBLE) return
        animate().cancel()
        animate().alpha(0f).translationY(context.dpf(8f)).setStartDelay(0).setDuration(120).setInterpolator(Ui.FOSI).withEndAction { visibility = GONE }.start()
    }

    val showing get() = visibility == VISIBLE && alpha > 0f

    companion object {
        const val LOADING_TIMEOUT_MS = 15_000L
        /** Iconos de los avisos (24 dp): versión Material Symbols de tamaño óptico 24 (trazo pensado para 24 dp, nítido)
         *  en vez de la de 40 reducida, que a 24 dp quedaba fina y borrosa. */
        fun osdIcon(r: Int): Int = when (r) {
            R.drawable.ic_restart -> R.drawable.ic_osd_restart
            R.drawable.ic_history -> R.drawable.ic_osd_history
            R.drawable.ic_play -> R.drawable.ic_osd_play
            R.drawable.ic_pause -> R.drawable.ic_osd_pause
            R.drawable.ic_ff -> R.drawable.ic_osd_ff
            R.drawable.ic_rew -> R.drawable.ic_osd_rew
            R.drawable.ic_live -> R.drawable.ic_osd_live
            else -> r
        }
    }
}

/** Aviso sutil centrado abajo (p. ej. "Para salir de ZapTV, pulsa Inicio"): aparece y se va solo. */
class HintPill(c: Context) : TextView(c) {
    private val hide = Runnable { animate().alpha(0f).setStartDelay(0).setDuration(140).withEndAction { visibility = GONE }.start() }
    init {
        textSize = 12f; typeface = Ui.font(c, true); fontFeatureSettings = Ui.TNUM; includeFontPadding = false
        setTextColor(0xE6FFFFFF.toInt())
        setPadding(c.dp(16), c.dp(8), c.dp(16), c.dp(8))
        background = Ui.rounded(0xB3000000.toInt(), Ui.PILL)
        visibility = GONE
    }
    fun show(msg: String, ms: Long = 2200) {
        removeCallbacks(hide)
        text = msg
        animate().cancel(); visibility = VISIBLE; alpha = 0f; translationY = context.dpf(8f)
        animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(160).setInterpolator(Ui.DECEL).start()
        postDelayed(hide, ms)
    }
}
