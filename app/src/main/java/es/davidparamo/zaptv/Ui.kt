package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

/**
 * Sistema visual de ZapTV (Figma "ZapTV – UI"). Medidas en dp = px del Figma (1920×1080) / 2; con la densidad del
 * decodificador (xhdpi, 1920×1080 lógicos) 1 dp = 2 px, y si algún día la UI se dibuja a 3840×2160 todo escala solo.
 * Tipografía única: Inter (res/font, licencia OFL en assets/licenses). Microinteracciones cortas (120-200 ms) sobre
 * propiedades de View (escala, alfa, translationZ) con capa hardware durante la animación.
 */
object Ui {
    const val BG_DARK = 0xFF0B0C12.toInt()
    const val TEXT = 0xFFF2F3F7.toInt()
    const val TEXT_DIM = 0xFF9AA0B4.toInt()
    const val TEXT_SOFT = 0xFFD5D8E4.toInt()
    const val ACCENT = 0xFFFF7900.toInt() // naranja Orange
    const val TAB_SELECTED = 0x66FFFFFF // pestaña elegida sin foco (blanco 40 %)
    const val FILL = 0x33FFFFFF          // blanco 20 %: botones, pistas de progreso, celdas
    const val STROKE = 0x33FFFFFF
    const val ANIM_MS = 160L
    // 0.9.2 (Figma «Propuesta 0.9.2», tokens v092/*)
    const val ACCENT_ON_FOCUS = 0xFFB34700.toInt() // naranja sobre la fila/botón blanco de foco (≈5,5:1)
    const val SELECTED_FILL = 0x1FFFFFFF          // seleccionado/actual sin foco (antes TAB_SELECTED 40 %, se confundía con el foco)
    const val NOTICE_BG = 0xE6101218.toInt()       // fondo del sistema de avisos y paneles de acción
    const val ERROR = 0xFFFF5A4E.toInt()
    const val FOCUS_OUT_MS = 120L
    const val LONG_PRESS_MS = 400L                 // umbral único de pulsación larga (M9)

    private var regular: Typeface? = null
    private var bold: Typeface? = null
    private val hhmm = SimpleDateFormat("HH:mm", Locale.getDefault())

    fun font(c: Context, isBold: Boolean): Typeface {
        if (isBold) bold?.let { return it } else regular?.let { return it }
        val t = try { c.resources.getFont(if (isBold) R.font.inter_bold else R.font.inter_regular) }
            catch (_: Exception) { Typeface.create("sans-serif", if (isBold) Typeface.BOLD else Typeface.NORMAL) }
        if (isBold) bold = t else regular = t
        return t
    }

    fun hm(t: Long): String = hhmm.format(Date(t))
    /** 0.8.22: duración/posición de vídeo: "09:42" (mm:ss con dos cifras) o "1:02:03" a partir de una hora. */
    fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60) }

    fun rounded(color: Int, radiusPx: Float, strokeColor: Int = 0, strokePx: Int = 0) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(color)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }

    fun text(c: Context, s: String, sp: Float, color: Int = TEXT, bold: Boolean = false) =
        TickerText(c).apply {
            text = s
            textSize = sp
            setTextColor(color)
            typeface = font(c, bold)
            fontFeatureSettings = TNUM
            includeFontPadding = false
        }

    /** Color estable por nombre para el "póster" de cada canal (sin logo todavía). */
    fun tint(name: String): Int {
        val h = (name.hashCode() and 0x7fffffff) % 360
        return Color.HSVToColor(floatArrayOf(h.toFloat(), 0.45f, 0.42f))
    }

    /** Marca de canal OTT (Figma: Inter Bold 16 px, negro 60 %, radio 8, relleno 8×2). */
    fun ottBadge(c: Context): View = text(c, "OTT", 8f, Color.WHITE, true).apply { // 0.9.2.1: Figma 257-521 Bold 16 px (= 8 sp)
        setPadding(c.dp(4), c.dp(1), c.dp(4), c.dp(1)); background = rounded(0x99000000.toInt(), c.dpf(4f))
    }

    /** Recorta el contenido a un rectángulo redondeado (imágenes de programa). */
    fun clipRound(v: View, radiusDp: Float) {
        val r = v.context.dpf(radiusDp)
        v.clipToOutline = true
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, o: Outline) { o.setRoundRect(0, 0, view.width, view.height, r) }
        }
    }

    /** Curvas compartidas (sin crear objetos por animación). */
    val DECEL: android.view.animation.Interpolator = DecelerateInterpolator(1.6f)
    val FOSI: android.view.animation.Interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
    /** Radio "Boton pastilla" (Figma: 100 px): GradientDrawable lo recorta a la mitad del alto, así es pastilla completa. */
    const val PILL = 9999f
    /** Cifras de ancho fijo de Inter (horas, números de canal, progreso, timeshift): se aplica a todo el texto de la app. */
    const val TNUM = "tnum"
    /** Logos de canal: una sola entrada de caché al tamaño exacto (ancho máx. en px) para tarjeta, banner y cortina. */
    const val LOGO_PX = 320

    val BOUNCE: android.view.animation.Interpolator = android.view.animation.OvershootInterpolator(2.2f)

    /**
     * Entrada escalonada de microsecciones: cada vista entra con un desplazamiento corto (dx/dy) y fundido, [stepMs]
     * después de la anterior. Cancela lo que hubiera en curso (navegación rápida: nunca espera a una animación).
     */
    fun stagger(views: List<View>, dxDp: Float = 0f, dyDp: Float = 10f, stepMs: Long = 30, ms: Long = 160) {
        if (views.isEmpty()) return
        val c = views[0].context
        val dx = c.dpf(dxDp); val dy = c.dpf(dyDp)
        var i = 0
        for (v in views) {
            if (v.visibility != View.VISIBLE) continue
            v.animate().cancel()
            v.alpha = 0f; v.translationX = dx; v.translationY = dy
            // capa hardware solo en vistas simples: en un ViewGroup la capa recorta a sus límites a los hijos escalados
            // por el foco (pastillas y tarjetas con esquinas cortadas durante la entrada).
            // 0.8.26 (B27): nunca withLayer en TickerText (buildLayer colgaba el compositor).
            val anim = v.animate().alpha(1f).translationX(0f).translationY(0f).setStartDelay(i * stepMs).setDuration(ms).setInterpolator(DECEL)
            if (v !is ViewGroup && v !is TickerText) anim.withLayer()
            anim.start()
            i++
        }
    }

    /** Ejecuta [r] cuando [v] ya tiene tamaño (tras su primer layout), sin bucles de espera. */
    fun afterLayout(v: View, r: () -> Unit) {
        if (v.isLaidOut && v.height > 0) { v.post(r); return }
        v.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(x: View, l: Int, t: Int, rr: Int, b: Int, ol: Int, ot: Int, orr: Int, ob: Int) {
                x.removeOnLayoutChangeListener(this); x.post(r)
            }
        })
    }

    /** Deja las vistas en su estado final al instante (p. ej. al pulsar rápido). */
    fun settle(views: List<View>) { for (v in views) { v.animate().cancel(); v.alpha = 1f; v.translationX = 0f; v.translationY = 0f } }

    /** Sombra del foco (Figma 0 8 24 negro 50 %): sombra nativa por elevación, color negro. */
    fun shadow(v: View) {
        v.outlineAmbientShadowColor = Color.BLACK
        v.outlineSpotShadowColor = Color.BLACK
    }

    /** Foco D-pad: escala + alfa + elevación (sombra) en [ANIM_MS] ms con capa hardware. */
    fun applyFocusAnim(v: View, scale: Float = 1.12f, dimmed: Float = 0.6f, liftDp: Float = 12f) {
        val c = v.context
        v.stateListAnimator = null
        shadow(v)
        v.setOnFocusChangeListener { view, has ->
            view.animate().cancel()
            view.animate()
                .scaleX(if (has) scale else 1f)
                .scaleY(if (has) scale else 1f)
                .alpha(if (has) 1f else dimmed)
                .translationZ(if (has) c.dpf(liftDp) else 0f)
                .setDuration(ANIM_MS)
                .setInterpolator(FOSI)
                .apply { if (view !is TickerText) withLayer() }
                .start()
            (view.tag as? FocusAware)?.onFocus(has)
        }
    }

    /** Microinteracción de entrada: fundido + desplazamiento corto (sin coste: propiedades de View). */
    fun fadeIn(v: View, dyDp: Float = 8f, ms: Long = ANIM_MS) {
        v.animate().cancel()
        v.alpha = 0f; v.translationY = v.context.dpf(dyDp)
        val anim = v.animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(ms).setInterpolator(DECEL)
        if (v !is ViewGroup && v !is TickerText) anim.withLayer()
        anim.start()
    }

    /** Pulsación: rebote breve de escala (OK sobre un botón o tarjeta). */
    fun press(v: View) {
        val s = v.scaleX
        v.animate().cancel()
        v.animate().scaleX(s * 0.94f).scaleY(s * 0.94f).setDuration(70).withEndAction {
            v.animate().scaleX(s).scaleY(s).setDuration(110).start()
        }.start()
    }

    fun icon(c: Context, res: Int, sizeDp: Int, color: Int): Drawable? =
        c.getDrawable(res)?.mutate()?.apply { setTint(color); setBounds(0, 0, c.dp(sizeDp), c.dp(sizeDp)) }

    /**
     * Botón píldora (Figma "Botón"): relleno blanco 20 %, foco blanco con texto negro y escala ligera; icono vectorial
     * Material Symbols Rounded a la izquierda. [large] = botones de la pantalla principal (alto 50 dp, pastilla).
     */
    class Pill(c: Context, label: String, private var iconRes: Int = 0, large: Boolean = false, iconSizeDp: Int = 0) : TextView(c) {
        private val radius = PILL
        private val iconDp = if (iconSizeDp > 0) iconSizeDp else if (large) 20 else 18 // Material Symbols: mismo tamaño óptico en toda la app
        /** Solo icono (estrella, PiP, audio, subtítulos…): el icono se pinta centrado en ambos ejes (no como compound a la izquierda). */
        private var iconOnly = label.isEmpty()
        private var centerIcon: Drawable? = null
        /** Estado activo (PiP en marcha, subtítulos activados, audio cambiado): null = inactivo, "" = punto de acento, texto = etiqueta breve ("ES"). */
        private var badge: String? = null
        private val badgePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT }
        private val badgeText = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = c.dpf(9f); typeface = font(c, true); fontFeatureSettings = TNUM; textAlign = android.graphics.Paint.Align.CENTER
        }
        private val badgeRect = android.graphics.RectF()
        /** 0.8.12: pestaña elegida sin foco (sistema de pestañas de la pantalla principal, Figma 5-122). */
        var selectedTab = false
            set(v) { field = v; if (!isFocused) background = rounded(if (v) SELECTED_FILL else FILL, radius); invalidate() }
        /** 0.9.2 (#3): botón solo-icono que enseña su etiqueta al enfocarse (se expande). */
        var focusLabel: String? = null
            set(v) { field = v; applyLabel(isFocused) }
        /** 0.9.2 (M14): marca «Requiere cuenta» con candado antes de pulsar (Grabar sin cuenta ZapTV). */
        var requiresAccount = false
            set(v) { if (field != v) { field = v; applyLabel(isFocused) } }
        private var baseLabel: String = label
        private val selPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        var enabledAction = true
            set(v) { field = v; isFocusable = v; alpha = if (v) 1f else 0.4f }

        init {
            text = label
            textSize = 14f
            typeface = font(c, true)
            fontFeatureSettings = TNUM
            includeFontPadding = false
            gravity = Gravity.CENTER
            setTextColor(TEXT)
            setPadding(c.dp(20), 0, c.dp(20), 0)
            minHeight = c.dp(if (large) 50 else 32)
            compoundDrawablePadding = if (label.isEmpty()) 0 else c.dp(8)
            background = rounded(FILL, radius)
            isFocusable = true
            isClickable = true
            stateListAnimator = null
            shadow(this)
            setIcon(false)
            setOnFocusChangeListener { v, f ->
                background = rounded(if (f) Color.WHITE else if (selectedTab) SELECTED_FILL else FILL, radius)
                setTextColor(if (f) Color.BLACK else TEXT)
                applyLabel(f)
                setIcon(f)
                // foco: rebote leve de escala y la sombra crece (elevación); al salir, vuelta suave
                // 0.8.9: sin capa hardware (recortaba el icono, la insignia y la sombra a los límites del botón mientras
                // duraba la animación y, si se cancelaba, se quedaba recortado) y con un crecimiento máximo de 3 dp por
                // lado: en las pastillas anchas ("Grabar", "Últimos 7 días") el 6 % era demasiado y se salían de su zona
                v.animate().cancel()
                val s = if (f) focusScale() else 1f
                v.animate().scaleX(s).scaleY(s)
                    .translationZ(if (f) context.dpf(10f) else 0f).setStartDelay(0).setDuration(if (f) ANIM_MS else FOCUS_OUT_MS)
                    .setInterpolator(FOSI).start() // 0.9.2 (M4): sin rebote, 160/120 ms

            }
        }

        private fun setIcon(focused: Boolean) {
            if (iconRes == 0) return
            val d = icon(context, iconRes, iconDp, if (focused) Color.BLACK else TEXT)
            if (iconOnly) { centerIcon = d; setCompoundDrawablesRelative(null, null, null, null); invalidate() }
            else { centerIcon = null; setCompoundDrawablesRelative(d, null, null, null); invalidate() } // 0.9.3.1 (David 21:24): al enfocar un botón de icono con etiqueta, el icono centrado ya no se pinta encima
        }

        /** Texto visible según foco: etiqueta de foco (#3) y marca «Requiere cuenta» (M14). */
        private fun applyLabel(focused: Boolean) {
            val fl = focusLabel
            if (fl != null) {
                iconOnly = !focused
                compoundDrawablePadding = if (focused) context.dp(7) else 0
                setPadding(context.dp(14), 0, context.dp(16), 0) // 0.9.2.1: Figma 28/32 px, igual en reposo y con foco
                text = if (focused) fl else ""
                setIcon(focused)
                return
            }
            if (!requiresAccount) { if (text.toString() != baseLabel) text = baseLabel; return }
            // 0.9.2.1: chip «Requiere cuenta» del Figma (negro 80 %, candado 20 px, Bold 24 px, 10/12/4 px, píldora)
            val sb = android.text.SpannableStringBuilder(baseLabel).append("  ")
            val st = sb.length
            sb.append("Requiere cuenta")
            sb.setSpan(AccountChipSpan(context), st, sb.length, 0)
            text = sb
        }

        fun setIconRes(r: Int) { if (r == iconRes) return; iconRes = r; setIcon(isFocused) }

        /** Activo/inactivo con icono [res] (relleno si está activo) y marca de acento ([label] breve o punto si es ""). */
        fun setActive(res: Int, label: String?) {
            setIconRes(res)
            if (badge == label) return
            val appear = badge == null && label != null
            badge = label
            invalidate()
            if (appear && isAttachedToWindow) { // la marca entra con un rebote corto (150 ms), sin mover el botón
                badgeScale = 0f
                android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 160; interpolator = BOUNCE
                    addUpdateListener { badgeScale = it.animatedValue as Float; invalidate() }
                }.start()
            } else badgeScale = 1f
        }
        private var badgeScale = 1f

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            if (selectedTab) { // 0.9.2 (#1/#10): seleccionado = barra naranja bajo el texto, nunca aro blanco
                selPaint.color = if (isFocused) ACCENT_ON_FOCUS else ACCENT
                val w = context.dpf(20f); val h = context.dpf(2.5f); val cx = width / 2f; val y = height - context.dpf(4f)
                canvas.drawRoundRect(cx - w / 2, y - h, cx + w / 2, y, h / 2, h / 2, selPaint)
            }
            centerIcon?.let { d ->
                val w = d.bounds.width(); val h = d.bounds.height()
                canvas.save()
                canvas.translate(((width - w) / 2).toFloat(), ((height - h) / 2).toFloat())
                d.draw(canvas)
                canvas.restore()
            }
            val b = badge ?: return
            val c = context
            canvas.save()
            if (b.isEmpty()) {
                val r = c.dpf(3f)
                val cx = width - c.dpf(9f); val cy = c.dpf(7f)
                canvas.scale(badgeScale, badgeScale, cx, cy)
                canvas.drawCircle(cx, cy, r, badgePaint)
            } else {
                val tw = badgeText.measureText(b)
                val h = c.dpf(12f); val w = maxOf(h, tw + c.dpf(7f))
                // etiqueta breve sobre la esquina superior derecha (sobresale un poco, como una insignia)
                // dentro del botón (antes sobresalía por la esquina y la recortaba la fila o el desplazamiento)
                badgeRect.set(width - w - c.dpf(3f), c.dpf(3f), width - c.dpf(3f), c.dpf(3f) + h)
                canvas.scale(badgeScale, badgeScale, badgeRect.centerX(), badgeRect.centerY())
                canvas.drawRoundRect(badgeRect, h / 2, h / 2, badgePaint)
                val fm = badgeText.fontMetrics
                canvas.drawText(b, badgeRect.centerX(), badgeRect.centerY() - (fm.ascent + fm.descent) / 2, badgeText)
            }
            canvas.restore()
        }

        fun onPress(action: () -> Unit) = setOnClickListener { if (enabledAction) { press(this); action() } }

        private fun focusScale(): Float = if (width <= 0) 1.06f else minOf(1.06f, 1f + context.dpf(6f) / width)
    }

    /** clipChildren=false solo afecta a los hijos que ya existen: se alterna para que ningún hijo recorte su dibujo (foco escalado). */
    fun unclip(g: ViewGroup) { g.clipChildren = true; g.clipChildren = false }

    fun spacer(c: Context, w: Int, h: Int) = View(c).apply { layoutParams = LinearLayout.LayoutParams(w, h) }

    fun matchWrap() = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    /** Barra de progreso fina (pista blanca 20 % + relleno naranja). El relleno es scaleX (sin layout al animar). */
    class Progress(c: Context, heightDp: Int = 3) : FrameLayout(c) {
        private val fill = View(c).apply { background = rounded(ACCENT, c.dpf(heightDp / 2f + 0.5f)); pivotX = 0f; scaleX = 0f }
        private var f = 0f
        init {
            background = rounded(FILL, c.dpf(heightDp / 2f + 0.5f))
            addView(fill, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        /** [animate]: se rellena desde 0 en 200 ms (entrada de la ficha / banner). */
        fun set(v: Float, animate: Boolean = false, delayMs: Long = 0) {
            f = v.coerceIn(0f, 1f)
            fill.animate().cancel()
            fill.pivotX = 0f
            if (!animate) { fill.scaleX = f; return }
            fill.scaleX = 0f
            fill.animate().scaleX(f).setStartDelay(delayMs).setDuration(200).setInterpolator(FOSI).start()
        }
    }

    fun progressOf(p: Program?, now: Long = System.currentTimeMillis()): Float =
        if (p == null || p.endMs <= p.startMs) 0f else ((now - p.startMs).toFloat() / (p.endMs - p.startMs)).coerceIn(0f, 1f)

    /** URL de la foto de programa a la mayor resolución que da el CDN de Orange (original 1280×720, sin parámetros). */
    fun programImage(c: Context, path: String?): String? = ChannelStore.resolveImage(c, path)
}

/**
 * Scroll horizontal sin desplazamiento automático por foco: el scroll lo gobierna ZapTV (tarjeta a tarjeta, sin saltos).
 * La vista ocupa todo el ancho de pantalla (sangra por ambos lados) y el contenido arranca en la zona segura izquierda
 * mediante padding. Con clipToPadding=false la tarjeta enfocada (escala 1.12 + elevación) puede crecer hacia el padding
 * sin recortarse: solo se recorta por la izquierda, a [safeLeftPx] menos un margen de escala, para que no asome la tarjeta anterior.
 */
class ManualScrollView(c: Context, private val safeLeftPx: Int = 0, private val scaleMarginPx: Int = 0) : android.widget.HorizontalScrollView(c) {
    var onScrolled: ((Int) -> Unit)? = null
    init { clipChildren = false; clipToPadding = false; isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER }
    override fun addView(child: android.view.View?) { super.addView(child); Ui.unclip(this) }
    override fun computeScrollDeltaToGetChildRectOnScreen(rect: android.graphics.Rect?): Int = 0
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        clipBounds = android.graphics.Rect((safeLeftPx - scaleMarginPx).coerceAtLeast(0), 0, w, h)
    }
    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) { super.onScrollChanged(l, t, oldl, oldt); onScrolled?.invoke(l) }
}

interface FocusAware { fun onFocus(focused: Boolean) }

/**
 * Tarjeta de canal 16:9 (Figma "ChannelCard"): fondo = color dominante del logo al 33 %, borde 1 dp blanco 20 %,
 * opacidad 60 %; con foco borde 4 dp (8 px) blanco, escala 1,12 y sombra. Número abajo centrado (opcional) y badge OTT.
 * El logo se carga de forma diferida ([load]) a resolución completa desde el CDN de Orange (caché en disco y memoria).
 */
class ChannelCard(c: Context, val channel: Channel, private val showNumber: Boolean = true, private val radiusDp: Float = 12f) : FrameLayout(c), FocusAware {
    private var base = CardMetrics.cached(c, channel.id) ?: ((0x54 shl 24) or (Ui.tint(channel.name) and 0xFFFFFF))
    private var normal = bg(false)
    private var focusedBg = bg(true)
    private var isF = false
    private var loaded = false
    private val nameView = Ui.text(c, channel.name, 13f, Color.WHITE, true).apply { gravity = Gravity.CENTER; maxLines = 2 }
    private val logoView = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = GONE }
    private val liveDot = View(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.ACCENT) }; visibility = GONE }
    var onFocused: ((ChannelCard, Boolean) -> Unit)? = null
    private var numView: View? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        numView?.let { n -> val lp = n.layoutParams as LayoutParams; val l = Math.round(w * 93f / 195f); if (lp.leftMargin != l) { lp.leftMargin = l; n.layoutParams = lp } }
    }

    private fun bg(f: Boolean) = Ui.rounded(if (f) base or 0x20000000 else base, context.dpf(radiusDp), if (f) Color.WHITE else Ui.STROKE, context.dp(if (f) 4 else 1))

    init {
        isFocusable = true
        isFocusableInTouchMode = false
        isClickable = true
        background = normal
        elevation = c.dpf(2f)
        alpha = if (channel.usable) 0.6f else 0.3f
        val bottomPad = if (showNumber && channel.lcn != null) 14 else 8
        addView(logoView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { setMargins(c.dp(16), c.dp(8), c.dp(16), c.dp(bottomPad)) })
        addView(nameView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply { setMargins(c.dp(6), 0, c.dp(6), c.dp(if (showNumber) 6 else 0)) })
        if (showNumber) channel.lcn?.let {
            // Figma 1.1 (257-521): el número (Bold 28 px) empieza a 93 de 195 px de ancho y su caja de 34 px sobresale 2 px bajo la tarjeta
            val nv = Ui.text(c, it.toString(), 14f, 0xCCFFFFFF.toInt(), true); numView = nv
            addView(nv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply { bottomMargin = -V092.px(c, 2f); leftMargin = V092.px(c, 93f) })
        }
        if (channel.ott) addView(Ui.ottBadge(c), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, c.dp(5), c.dp(4)) })
        if (!channel.usable) addView(Ui.text(c, "sin id", 9f, Ui.TEXT_DIM), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = c.dp(3) })
        // 0.9.2.1 (Figma 257-521 «Esquina en directo»): «●» naranja 18 px con 10 px a la derecha y 4 px arriba (punto ≈ 10 px)
        addView(liveDot, LayoutParams(V092.px(c, 10f), V092.px(c, 10f), Gravity.TOP or Gravity.END).apply { setMargins(0, V092.px(c, 10f), V092.px(c, 12f), 0) })
        tag = this
        Ui.applyFocusAnim(this)
    }

    fun setLive(live: Boolean) { liveDot.visibility = if (live) VISIBLE else GONE }

    /** Carga diferida del logo (solo las tarjetas visibles o próximas). */
    fun load() {
        if (loaded) return
        loaded = true
        ImageCache.get(context, ChannelStore.resolveImage(context, channel.logo), Ui.LOGO_PX) { bmp ->
            if (bmp != null) {
                logoView.setImageBitmap(bmp); logoView.visibility = VISIBLE; nameView.visibility = GONE
                CardMetrics.cardColor(context, channel.id, bmp)?.let { col ->
                    base = col; normal = bg(false); focusedBg = bg(true)
                    background = if (isF) focusedBg else normal
                }
            }
        }
    }

    override fun onFocus(focused: Boolean) {
        isF = focused
        background = if (focused) focusedBg else normal
        onFocused?.invoke(this, focused)
    }
}


/**
 * 0.8.23 (parpadeo, vídeo de David parpadeo-0822): raíz de las actividades con vídeo. En el Sagemcom, la interfaz con
 * redibujado parcial (solo la zona que cambia) deja en los otros búferes de la ventana restos de fotogramas antiguos
 * («Cargando…» y el título encima de la película, alternando al ritmo del reloj de la barra; antes, el vídeo "solo en la
 * mitad de abajo"). Cada vez que cambia algo dentro, se invalida también la raíz: el daño es la ventana entera y cada
 * búfer se repinta completo. Coste: un redibujado de 1920×1080 de la interfaz por cambio (el vídeo va aparte).
 */
open class FullRedrawFrame(c: android.content.Context) : android.widget.FrameLayout(c) {
    private var inFull = false
    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        // 0.8.26 (B24/B27): el ticker se invalida a 60 Hz. Rehacer toda la pantalla 1920×1080
        // en cada fotograma saturaba el hilo principal y el compositor (PiP colgado, OSD VOD congelado).
        if (target is TickerText) return
        if (!inFull) { inFull = true; try { invalidate() } finally { inFull = false } }
    }
}

/** 0.9.2.1: chip «Requiere cuenta» dentro de un botón (Figma v092/Boton accion · Requiere cuenta). */
class AccountChipSpan(private val c: Context) : android.text.style.ReplacementSpan() {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Ui.font(c, true); textSize = V092.pxf(c, 24f) * c.resources.configuration.fontScale; color = V092.TEXT
    }
    private val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = V092.BLACK80 }
    private val lock = c.getDrawable(R.drawable.ic_lock)?.mutate()?.apply { setTint(V092.TEXT) }
    private fun w(text: CharSequence, s: Int, e: Int) = V092.pxf(c, 10f + 20f + 6f + 12f) + p.measureText(text, s, e)
    override fun getSize(paint: android.graphics.Paint, text: CharSequence, start: Int, end: Int, fm: android.graphics.Paint.FontMetricsInt?): Int = w(text, start, end).toInt()
    override fun draw(canvas: android.graphics.Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: android.graphics.Paint) {
        val h = V092.pxf(c, 4f) * 2 + (p.descent() - p.ascent())
        val cy = (top + bottom) / 2f
        val r = android.graphics.RectF(x, cy - h / 2, x + w(text, start, end), cy + h / 2)
        canvas.drawRoundRect(r, h / 2, h / 2, bg)
        val ls = V092.px(c, 20f); val lx = (x + V092.pxf(c, 10f)).toInt()
        lock?.setBounds(lx, (cy - ls / 2).toInt(), lx + ls, (cy + ls / 2).toInt()); lock?.draw(canvas)
        canvas.drawText(text, start, end, lx + ls + V092.pxf(c, 6f), cy - (p.ascent() + p.descent()) / 2, p)
    }
}


/** 0.9.2.1 (v092/Pista tecla dentro de un texto): tecla con borde 2 px #66FFFFFF, radio 8, relleno 10/2 px, Bold [figPx]. */
class KeySpan(private val c: Context, figPx: Float) : android.text.style.ReplacementSpan() {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.font(c, true); textSize = V092.pxf(c, figPx); color = V092.TEXT }
    private val st = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = V092.pxf(c, 2f); color = 0x66FFFFFF }
    private fun w(t: CharSequence, s: Int, e: Int) = V092.pxf(c, 20f) + p.measureText(t, s, e)
    override fun getSize(paint: android.graphics.Paint, text: CharSequence, start: Int, end: Int, fm: android.graphics.Paint.FontMetricsInt?): Int = w(text, start, end).toInt()
    override fun draw(canvas: android.graphics.Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: android.graphics.Paint) {
        val h = V092.pxf(c, 4f) + (p.descent() - p.ascent()); val cy = (top + bottom) / 2f; val sw = st.strokeWidth / 2
        canvas.drawRoundRect(android.graphics.RectF(x + sw, cy - h / 2 + sw, x + w(text, start, end) - sw, cy + h / 2 - sw), V092.pxf(c, 8f), V092.pxf(c, 8f), st)
        canvas.drawText(text, start, end, x + V092.pxf(c, 10f), cy - (p.ascent() + p.descent()) / 2, p)
    }
}
