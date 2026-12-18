package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * 0.9.2.1: componentes de la página Figma «Propuesta 0.9.2» (ZapTV – UI), construidos tal cual:
 * v092/Pista tecla, v092/Chip, v092/Boton accion (+ «Requiere cuenta»), badge OTT, punto en directo,
 * v092/Aviso y el patrón de error. Las medidas van en px del Figma (lienzo 1920×1080) y se convierten
 * con [px]: en el Infinity (densidad 320 a 1920×1080) 1 px del Figma = 1 px de pantalla = 0,5 dp.
 */
object V092 {
    /**
     * Desplazamiento vertical de las listas de Guía y Últimos 7 días (Figma 3.2 / 3.5): la fila enfocada va centrada en la lista de
     * 720 px (y 296–1016) y 16 px más abajo (fila base en y 616). Se limita a 0 y al final de la lista (ScrollView).
     */
    fun listScrollY(c: Context, rowTop: Int, rowH: Int, viewportH: Int): Int =
        (rowTop - (viewportH - rowH) / 2 - px(c, 16f)).coerceAtLeast(0)

    // tokens de color (variables del Figma)
    const val TEXT = 0xFFF2F3F7.toInt()          // texto/principal
    const val W80 = 0xCCFFFFFF.toInt()           // texto/blanco-80
    const val DIM = 0xFF9AA0B4.toInt()           // texto/tenue
    const val SOFT = 0xFFD5D8E4.toInt()          // texto/suave
    const val ACCENT = 0xFFFF7900.toInt()        // acento/naranja
    const val ACCENT_ON_FOCUS = 0xFFB34700.toInt() // v092/acento/naranja-sobre-foco
    const val FILL20 = 0x33FFFFFF                // relleno/blanco-20
    const val FILL13 = 0x21FFFFFF                // relleno/blanco-13
    const val SEL12 = 0x1FFFFFFF                 // v092/seleccionado/relleno
    const val ROW8 = 0x14FFFFFF                  // relleno/blanco-8 (fila de guía)
    const val NOTICE = 0xE6101218.toInt()        // v092/aviso/fondo
    const val BLACK80 = 0xCC000000.toInt()       // relleno/negro-80
    const val BLACK60 = 0x99000000.toInt()
    const val ON_FOCUS_DIM = 0xFF3A3D4A.toInt()
    // movimiento (Sistema de foco, M4)
    const val FOCUS_IN_MS = 160L
    const val FOCUS_OUT_MS = 120L
    // 0.9.3: los botones y chips enfocados no crecen (en todos los marcos del Figma 0.9.2 miden lo mismo con y sin foco;
    // ninguna nota pide escala para ellos). Solo crecen las tarjetas (1,12) y las filas de lista (1,02).
    const val SCALE_BUTTON = 1f
    const val SCALE_CARD = 1.12f
    const val SCALE_ROW = 1.02f
    /** M10: paneles interactivos se cierran tras 12 s sin teclas. */
    const val PANEL_IDLE_MS = 12_000L
    const val LONG_PRESS_MS = 400L // M9: umbral único de pulsación larga
    // zona segura (96/54 px)
    const val SAFE_X = 96f
    const val SAFE_Y = 54f

    fun px(c: Context, v: Float): Int = Math.round(v * c.resources.displayMetrics.density / 2f)
    fun pxf(c: Context, v: Float): Float = v * c.resources.displayMetrics.density / 2f

    /** Texto con el tamaño del Figma en px (28 px → 14 sp). */
    fun t(c: Context, s: String, figPx: Float, color: Int = TEXT, bold: Boolean = false, line: Float = 0f): TextView =
        Ui.text(c, s, figPx / 2f, color, bold).apply {
            includeFontPadding = false
            // 0.9.3: interlineado exacto como en Figma (p. ej. 28 px al 130 % = 36,4 px por línea)
            if (line > 0f) setLineHeight(Math.round(pxf(c, figPx * line)).coerceAtLeast(1))
        }

    fun pill(color: Int, stroke: Int = 0, strokePx: Int = 0) = Ui.rounded(color, Ui.PILL, stroke, strokePx)

    /** Foco del sistema 0.9.2: entrada 160 ms FOSI, salida 120 ms, sin rebote ni sombra como señal. */
    fun focusAnim(v: View, scale: Float, onChange: ((Boolean) -> Unit)? = null) {
        v.setOnFocusChangeListener { _, f ->
            onChange?.invoke(f)
            v.animate().cancel()
            v.animate().scaleX(if (f) scale else 1f).scaleY(if (f) scale else 1f)
                .setDuration(if (f) FOCUS_IN_MS else FOCUS_OUT_MS).setInterpolator(Ui.FOSI).start()
        }
    }

    fun spinner(c: Context, sizePx: Float): View = SpinnerView(c).apply {
        layoutParams = LinearLayout.LayoutParams(px(c, sizePx), px(c, sizePx))
    }

    fun iconView(c: Context, res: Int, sizePx: Float, color: Int): ImageView = ImageView(c).apply {
        setImageDrawable(c.getDrawable(res)?.mutate()?.apply { setTint(color) })
        layoutParams = LinearLayout.LayoutParams(px(c, sizePx), px(c, sizePx))
    }

    /** Badge OTT del Figma: negro 60 %, radio 8 px, 8/2 px, Inter Bold 16 px blanco. */
    fun ottBadge(c: Context): TextView = t(c, "OTT", 16f, Color.WHITE, true).apply {
        background = Ui.rounded(BLACK60, pxf(c, 8f)); setPadding(px(c, 8f), px(c, 2f), px(c, 8f), px(c, 2f))
    }

    /** Punto «en directo» de la esquina de tarjeta: «●» naranja 18 px. */
    fun liveDot(c: Context): TextView = t(c, "●", 18f, ACCENT, true)
}

/** v092/Pista tecla: tecla con borde 2 px blanco 40 %, radio 8 px, 10/2 px, Bold 24 px + acción Regular 24 px blanco 80 %, hueco 10 px. */
class KeyHint(c: Context, key: String, action: String) : LinearLayout(c) {
    val keyText = V092.t(c, key, 24f, V092.TEXT, true)
    val actionText = V092.t(c, action, 24f, V092.W80)
    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        keyText.background = Ui.rounded(0, V092.pxf(c, 8f), 0x66FFFFFF, V092.px(c, 2f))
        keyText.setPadding(V092.px(c, 12f), V092.px(c, 2f), V092.px(c, 12f), V092.px(c, 2f)) // Figma «Tecla»: 2 px de borde + 10 px de relleno a cada lado (OK = 60 px)
        keyText.gravity = Gravity.CENTER
        addView(keyText, LayoutParams(-2, V092.px(c, 37f))) // 0.9.3: «Tecla» mide 37 px de alto en el Figma
        addView(actionText, LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 10f) })
    }
    companion object {
        /** Fila de pistas con hueco [gapPx] (vocabulario único: OK, ◀ ▶, ▲ ▼, Atrás, INFO). */
        fun row(c: Context, gapPx: Float, vararg hints: Pair<String, String>): LinearLayout = LinearLayout(c).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            hints.forEachIndexed { i, (k, a) -> addView(KeyHint(c, k, a), LayoutParams(-2, -2).apply { if (i > 0) leftMargin = V092.px(c, gapPx) }) }
        }
    }
}

/**
 * v092/Chip (pestaña / día / temporada): píldora 28 px de lado, 12/8 px arriba/abajo, texto Bold 28 px,
 * indicador 40×5 px radio 3 px bajo el texto (hueco 6 px). Reposo: blanco 13 %, texto blanco 80 %, sin indicador.
 * Seleccionado: relleno 12 % + indicador naranja. Foco: blanco, texto negro (indicador #B34700 si además está seleccionado).
 */
class ChipV(c: Context, label: String) : LinearLayout(c) {
    val label: TextView = V092.t(c, label, 28f, V092.W80, true)
    private val bar = View(c)
    var selectedChip = false
        set(v) { field = v; paint() }
    init {
        orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        setPadding(V092.px(c, 28f), V092.px(c, 12f), V092.px(c, 28f), V092.px(c, 8f))
        addView(this.label, LayoutParams(-2, -2)) // 0.9.3: ancho propio (con MATCH_PARENT medía el ancho del indicador, 40 px)
        addView(bar, LayoutParams(V092.px(c, 40f), V092.px(c, 5f)).apply { topMargin = V092.px(c, 6f) })
        isFocusable = true; isClickable = true
        V092.focusAnim(this, V092.SCALE_BUTTON) { paint() }
        paint()
    }
    private fun paint() {
        val f = isFocused
        background = V092.pill(if (f) Color.WHITE else if (selectedChip) V092.SEL12 else V092.FILL13)
        label.setTextColor(if (f) Color.BLACK else if (selectedChip) V092.TEXT else V092.W80)
        bar.background = Ui.rounded(if (f) V092.ACCENT_ON_FOCUS else V092.ACCENT, V092.pxf(context, 3f))
        bar.alpha = if (selectedChip) 1f else 0f
    }
    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect); paint()
    }
}

/**
 * v092/Boton accion: alto 64 px, relleno 28/32 px, hueco 14 px, icono 32 px, etiqueta Bold 28 px; reposo blanco 20 %,
 * foco blanco con texto/icono negro. [focusLabel]: solo icono en reposo, se expande con etiqueta al enfocar.
 * [requiresAccount]: añade el chip «Requiere cuenta» (negro 80 %, candado 20 px, Bold 24 px, 10/12/4 px).
 */
class ActionButton(c: Context, label: String, private var iconRes: Int, val focusLabel: String? = null) : LinearLayout(c) {
    private val icon = ImageView(c)
    val text: TextView = V092.t(c, label, 28f, V092.TEXT, true)
    private val chip = LinearLayout(c)
    private var onPress: (() -> Unit)? = null
    var requiresAccount = false
        set(v) { field = v; chip.visibility = if (v) VISIBLE else GONE }
    var enabledAction = true
        set(v) { field = v; isFocusable = v; alpha = if (v) 1f else 0.4f }
    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = V092.px(c, 64f)
        setPadding(V092.px(c, 28f), 0, V092.px(c, 32f), 0)
        addView(icon, LayoutParams(V092.px(c, 32f), V092.px(c, 32f)))
        addView(text, LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 14f) })
        chip.orientation = HORIZONTAL; chip.gravity = Gravity.CENTER_VERTICAL
        chip.background = V092.pill(V092.BLACK80)
        chip.setPadding(V092.px(c, 10f), V092.px(c, 4f), V092.px(c, 12f), V092.px(c, 4f))
        chip.addView(V092.iconView(c, R.drawable.ic_lock, 20f, V092.TEXT))
        chip.addView(V092.t(c, "Requiere cuenta", 24f, V092.TEXT, true), LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 6f) })
        chip.visibility = GONE
        addView(chip, LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 14f) })
        isFocusable = true; isClickable = true
        setOnClickListener { onPress?.invoke() }
        V092.focusAnim(this, V092.SCALE_BUTTON) { paint(it) }
        paint(false)
    }
    /** Acción principal de un aviso/barra sin foco real (se pinta como el foco del Figma). */
    var primary = false
        set(v) { field = v; paint(isFocused) }
    fun onPress(f: () -> Unit) { onPress = f }
    fun press() { onPress?.invoke() }
    fun setIconRes(r: Int) { iconRes = r; paint(isFocused) }
    fun setLabel(s: String) { text.text = s }
    private fun paint(focused: Boolean) {
        val f = focused || primary
        background = V092.pill(if (f) Color.WHITE else V092.FILL20)
        text.setTextColor(if (f) Color.BLACK else V092.TEXT)
        icon.setImageDrawable(context.getDrawable(iconRes)?.mutate()?.apply { setTint(if (f) Color.BLACK else V092.TEXT) })
        if (focusLabel != null) { text.text = focusLabel; text.visibility = if (f) VISIBLE else GONE }
        else text.visibility = if (text.text.isNullOrEmpty()) GONE else VISIBLE
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        if ((k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) && event.action == KeyEvent.ACTION_UP) { onPress?.invoke(); return true }
        return super.dispatchKeyEvent(event)
    }
}

/** v092/Aviso: píldora 100 px de alto, fondo aviso, 24/28 px, hueco 14 px; Cargando (indicador), Info (i) o Fijo (error + pista). */
class AvisoView(c: Context) : LinearLayout(c) {
    private companion object { const val ACCENT_SPIN = 0xFFFF7900.toInt() }
    enum class Kind { LOADING, INFO, FIXED }
    private val spin = V092.spinner(c, 28f)
    private val info = V092.iconView(c, R.drawable.ic_info, 28f, V092.TEXT)
    private val err = V092.iconView(c, R.drawable.ic_error, 28f, V092.TEXT)
    val text: TextView = V092.t(c, "", 24f, V092.TEXT, true)
    private val hint = KeyHint(c, "OK", "Reintentar")
    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = V092.pill(V092.NOTICE)
        setPadding(V092.px(c, 24f), V092.px(c, 14f), V092.px(c, 28f), V092.px(c, 14f))
        minimumHeight = V092.px(c, 100f)
        (spin as SpinnerView).color = ACCENT_SPIN // Figma «Indicador de carga»: naranja (acento) en todas las pastillas
        addView(spin); addView(info); addView(err)
        addView(text, LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 14f) })
        addView(hint, LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 14f) })
        set(Kind.LOADING, "Cargando…")
    }
    fun set(kind: Kind, msg: String, hintAction: String? = null) {
        spin.visibility = if (kind == Kind.LOADING) VISIBLE else GONE
        info.visibility = if (kind == Kind.INFO) VISIBLE else GONE
        err.visibility = if (kind == Kind.FIXED) VISIBLE else GONE
        hint.visibility = if (kind == Kind.FIXED && hintAction != null) VISIBLE else GONE
        if (hintAction != null) hint.actionText.text = hintAction
        text.text = msg
    }
    /** 0.9.3 (Figma 4.4a): el indicador de la pastilla de carga de Bajo demanda es naranja. */
    fun spinnerColor(col: Int) { (spin as SpinnerView).color = col }
}

/**
 * Patrón de error 0.9.2 (6.4 / 5.3): icono 72 px, título Bold 36 px (1,2), detalle Regular 28 px blanco 80 % (1,3),
 * 12 px, acciones (hueco 20 px, foco inicial en la primera) y nota Regular 24 px tenue. Ancho 1100 px, centrado.
 */
class ErrorPattern(c: Context, title: String, detail: String, footnote: String?, iconRes: Int = R.drawable.ic_error) : LinearLayout(c) {
    val actions = LinearLayout(c)
    val titleView: TextView = V092.t(c, title, 36f, V092.TEXT, true, 1.2f).apply { gravity = Gravity.CENTER }
    val detailView: TextView = V092.t(c, detail, 28f, V092.W80, false, 1.3f).apply { gravity = Gravity.CENTER }
    init {
        orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        val g = V092.px(c, 20f)
        addView(V092.iconView(c, iconRes, 72f, if (iconRes == R.drawable.ic_error) 0xFFFF5A4E.toInt() else V092.TEXT)) // Figma v092/ms/error: #FF5A4E
        addView(titleView, LayoutParams(-1, -2).apply { topMargin = g })
        addView(detailView, LayoutParams(-1, -2).apply { topMargin = g })
        actions.orientation = HORIZONTAL; actions.clipChildren = false; actions.clipToPadding = false
        addView(actions, LayoutParams(-2, -2).apply { topMargin = g + V092.px(c, 12f) + g })
        if (footnote != null) addView(V092.t(c, footnote, 24f, V092.DIM, false, 1.2f).apply { gravity = Gravity.CENTER }, LayoutParams(-1, -2).apply { topMargin = g })
        clipChildren = false; clipToPadding = false
    }
    fun addAction(b: ActionButton) {
        actions.addView(b, LayoutParams(-2, V092.px(context, 64f)).apply { if (actions.childCount > 0) leftMargin = V092.px(context, 20f) })
    }
}

/**
 * Pantalla de error con salida (Figma 6.4 / 5.3): fondo degradado #0E1016 → #07080C (55 %) → negro, [ErrorPattern]
 * centrado de 1100 px; foco inicial en la primera acción; Atrás = [onBack]. Entra con fundido 160 ms FOSI.
 */
class ErrorPanel(c: Context, title: String, detail: String, footnote: String?, private val onBack: () -> Unit, solidBlack: Boolean = false) : android.widget.FrameLayout(c) {
    val pattern = ErrorPattern(c, title, detail, footnote)
    /** M9: anillo del OK largo (detalles técnicos). */
    val ring = LongPressRing(c)
    private var firstAction: ActionButton? = null
    init {
        background = if (solidBlack) android.graphics.drawable.ColorDrawable(Color.BLACK)
            else android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF0E1016.toInt(), 0xFF07080C.toInt(), Color.BLACK))
        isClickable = true; clipChildren = false
        addView(pattern, LayoutParams(V092.px(c, 1100f), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(ring, LayoutParams(V092.px(c, 96f), V092.px(c, 96f)))
        alpha = 0f; animate().alpha(1f).setDuration(V092.FOCUS_IN_MS).setInterpolator(Ui.FOSI).start()
    }
    fun action(label: String, icon: Int, f: () -> Unit): ActionButton {
        val b = ActionButton(context, label, icon); b.onPress(f); pattern.addAction(b)
        if (firstAction == null) { firstAction = b; post { b.requestFocus() } }
        return b
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) { if (event.action == KeyEvent.ACTION_UP) onBack(); return true }
        return super.dispatchKeyEvent(event)
    }
}


/**
 * 0.9.2.1 (Figma D2 258-653 «PiP no disponible» y B2 256-387 «Aviso con acción (ActionNotice)»): panel de aviso con
 * acciones. Fondo aviso 90 %, borde 2 px blanco 20 %, radio 24; icono + título Bold 40 (hueco 14–16), texto Regular 24
 * blanco 80 %, fila de ActionButton (hueco 20). El primero recibe el foco. Atrás = [onBack]. Panel interactivo: se cierra
 * solo tras 12 s sin teclas (M10).
 */
class ActionNotice(c: Context, iconRes: Int, iconPx: Float, title: String, text: String, widthPx: Float, padX: Float, padY: Float,
                   gapPx: Float, private val onBack: () -> Unit, place: (android.widget.FrameLayout.LayoutParams) -> Unit) : android.widget.FrameLayout(c) {
    private val idle = Runnable { onBack() }
    private val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
    private var first: ActionButton? = null
    init {
        clipChildren = false
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
            background = Ui.rounded(0xE6101218.toInt(), V092.pxf(c, 24f), 0x33FFFFFF, V092.px(c, 2f))
            setPadding(V092.px(c, padX), V092.px(c, padY), V092.px(c, padX), V092.px(c, padY))
        }
        box.addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(V092.iconView(c, iconRes, iconPx, V092.TEXT))
            addView(V092.t(c, title, 40f, V092.TEXT, true), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = V092.px(c, gapPx) })
        })
        box.addView(V092.t(c, text, 24f, V092.W80, false, 1.2f).apply { maxLines = 4; setSingleLine(false) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = V092.px(c, gapPx) })
        box.addView(row, LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, gapPx) })
        val lp = LayoutParams(V092.px(c, widthPx), -2); place(lp)
        addView(box, lp)
        alpha = 0f; animate().alpha(1f).setDuration(V092.FOCUS_IN_MS).setInterpolator(Ui.FOSI).start()
        postDelayed(idle, V092.PANEL_IDLE_MS)
    }
    fun action(label: String, icon: Int, f: () -> Unit): ActionButton {
        val b = ActionButton(context, label, icon).apply { onPress(f) }
        row.addView(b, LinearLayout.LayoutParams(-2, V092.px(context, 64f)).apply { if (row.childCount > 0) leftMargin = V092.px(context, 20f) })
        if (first == null) { first = b; post { b.requestFocus() } }
        return b
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        removeCallbacks(idle); postDelayed(idle, V092.PANEL_IDLE_MS)
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) { if (event.action == KeyEvent.ACTION_UP) onBack(); return true }
        return super.dispatchKeyEvent(event)
    }
    override fun onDetachedFromWindow() { removeCallbacks(idle); super.onDetachedFromWindow() }
}

/**
 * 0.9.2.1 (Figma 259-652, M9): anillo de pulsación larga, 96 px. Umbral único de 400 ms: 0 ms vacío, 200 ms a la mitad,
 * 400 ms lleno → acción + confirmación (destello y fundido). Aparece a los 80 ms para no parpadear en las pulsaciones cortas.
 */
class LongPressRing(c: Context) : View(c) {
    private val track = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = V092.pxf(c, 8f); color = 0x33FFFFFF }
    private val arc = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = V092.pxf(c, 8f); color = V092.ACCENT; strokeCap = android.graphics.Paint.Cap.ROUND }
    private val disc = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val oval = android.graphics.RectF()
    private var p = 0f
    private var anim: android.animation.ValueAnimator? = null
    private var startAt = 0L
    init { visibility = GONE }
    override fun onDraw(cv: android.graphics.Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val sw = arc.strokeWidth
        cv.drawCircle(w / 2, h / 2, w / 2, disc)
        oval.set(sw, sw, w - sw, h - sw)
        cv.drawArc(oval, 0f, 360f, false, track)
        if (p > 0f) cv.drawArc(oval, -90f, 360f * p, false, arc)
    }
    /** Empieza a contar (DOWN sin repetición). [cx]/[cy]: centro en coordenadas del padre. */
    fun arm(cx: Float, cy: Float) {
        anim?.cancel(); animate().cancel()
        val s = V092.px(context, 96f)
        translationX = cx - s / 2f - left; translationY = cy - s / 2f - top
        p = 0f; alpha = 1f; scaleX = 1f; scaleY = 1f; visibility = INVISIBLE
        startAt = android.os.SystemClock.uptimeMillis()
        anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = V092.LONG_PRESS_MS; interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { p = it.animatedValue as Float; if (android.os.SystemClock.uptimeMillis() - startAt >= 80) visibility = VISIBLE; invalidate() }
            start()
        }
    }
    /** Pulsación corta: fuera sin acción. */
    fun cancel() { anim?.cancel(); anim = null; if (visibility == VISIBLE) animate().alpha(0f).setDuration(V092.FOCUS_OUT_MS).withEndAction { visibility = GONE }.start() else visibility = GONE }
    /** 400 ms: acción hecha → confirmación (lleno, destello 1,15 y fundido). */
    fun done() {
        anim?.cancel(); anim = null; p = 1f; visibility = VISIBLE; invalidate()
        animate().scaleX(1.15f).scaleY(1.15f).alpha(0f).setStartDelay(60).setDuration(220).setInterpolator(Ui.FOSI).withEndAction { visibility = GONE; scaleX = 1f; scaleY = 1f }.start()
    }
}
