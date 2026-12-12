package es.davidparamo.zaptv

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Panel lateral derecho (opciones, selector de audio/subtítulos, PiP): filas pastilla con icono Material Symbols a la
 * izquierda, título y valor actual (más pequeño y atenuado). OK ejecuta y refresca. Entrada escalonada por filas desde
 * la derecha (25 ms, 16 dp, 160 ms) y salida escalonada inversa, más rápida (12 ms, 110 ms).
 */
class OptionsView(private val a: Activity, title: String = "Opciones") : FrameLayout(a) {
    private class Row(val view: TextView, val icon: Drawable?, val title: () -> String, val value: () -> String)
    private val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(28), a.dp(40), a.dp(28), a.dp(48)); clipChildren = false; clipToPadding = false }
    private val rows = ArrayList<Row>()
    // 0.8.8: la fila enfocada crece (escala 1,03 y relleno blanco) y se cortaba contra el borde de la lista: margen sin
    // recorte alrededor y desplazamiento que la deja centrada (nunca pegada arriba/abajo)
    private val scroller = android.widget.ScrollView(a).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; clipChildren = false; clipToPadding = false; overScrollMode = OVER_SCROLL_NEVER }
    private val valueSize = a.resources.displayMetrics.scaledDensity.let { (12.5f * it).toInt() }
    var onClose: (() -> Unit)? = null
    var closeOnPick = false

    init {
        background = DitherGradient(intArrayOf(0xB0000000.toInt(), 0xF2000000.toInt()), vertical = false)
        list.addView(Ui.text(a, title, 24f, Ui.TEXT, true))
        list.addView(Ui.spacer(a, 1, a.dp(16)))
        scroller.addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroller, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun row(icon: Int, title: String, value: () -> String = { "" }, action: () -> Unit) = row(icon, { title }, value, action)
    fun row(icon: Int, title: () -> String, value: () -> String = { "" }, action: () -> Unit) {
        val d = if (icon != 0) a.getDrawable(icon)?.mutate()?.apply { setTint(Ui.TEXT); setBounds(0, 0, a.dp(20), a.dp(20)) } else null
        val tvw = Ui.text(a, "", 16f, Ui.TEXT).apply {
            setPadding(a.dp(18), a.dp(10), a.dp(18), a.dp(10)); isFocusable = true; setLineSpacing(0f, 1.1f)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = a.dp(44)
            compoundDrawablePadding = a.dp(14)
            setCompoundDrawablesRelative(d, null, null, null)
            background = Ui.rounded(0x22FFFFFF, Ui.PILL)
            stateListAnimator = null
            setOnClickListener { Ui.press(this); action(); if (!closeOnPick) refresh() }
        }
        val r = Row(tvw, d, title, value)
        tvw.setOnFocusChangeListener { v, f ->
            v.background = Ui.rounded(if (f) Color.WHITE else 0x22FFFFFF, Ui.PILL)
            r.icon?.setTint(if (f) Color.BLACK else Ui.TEXT)
            render(r, f)
            // 0.8.8: el foco inicial llega durante la entrada escalonada; antes se cancelaba esa animación y la primera
            // fila se quedaba con alfa ~0 (invisible: por eso no se veía La 1 en la lista del PiP ni la primera opción)
            v.animate().cancel()
            // 0.9.2.1 (M4, Figma 259-652): fila = 1,02, 160 ms FOSI de entrada y 120 ms de salida, sin rebote
            v.animate().scaleX(if (f) V092.SCALE_ROW else 1f).scaleY(if (f) V092.SCALE_ROW else 1f).alpha(1f).translationX(0f).translationY(0f).setStartDelay(0).setDuration(if (f) V092.FOCUS_IN_MS else V092.FOCUS_OUT_MS)
                .setInterpolator(Ui.FOSI).start()
            if (f) scroller.post {
                val y = (v.top - (scroller.height - v.height) / 2).coerceIn(0, (list.height - scroller.height).coerceAtLeast(0))
                if (y != scroller.scrollY) scroller.smoothScrollTo(0, y)
            }
        }
        rows += r
        list.addView(tvw, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = a.dp(8) })
        render(r, false)
    }

    private fun render(r: Row, focused: Boolean) {
        val t = r.title(); val v = r.value()
        r.view.setTextColor(if (focused) Color.BLACK else Ui.TEXT)
        if (v.isBlank()) { r.view.text = t; return }
        val sb = SpannableStringBuilder(t).append('\n')
        val s = sb.length
        sb.append(v)
        sb.setSpan(AbsoluteSizeSpan(valueSize), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(ForegroundColorSpan(if (focused) 0x99000000.toInt() else Ui.TEXT_DIM), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        r.view.text = sb
    }

    fun refresh() { for (r in rows) render(r, r.view.isFocused) }
    fun focusFirst() { post { rows.firstOrNull()?.view?.requestFocus() } }
    fun focusIndex(i: Int) { post { (rows.getOrNull(i) ?: rows.firstOrNull())?.view?.requestFocus() } }

    fun animateIn() = Ui.stagger((0 until list.childCount).map { list.getChildAt(it) }, dxDp = 16f, dyDp = 0f, stepMs = 25, ms = 160)

    /** Salida escalonada inversa (de abajo arriba), más rápida que la entrada; después [end]. */
    fun animateOut(end: () -> Unit) {
        val vs = (0 until list.childCount).map { list.getChildAt(it) }.reversed()
        var i = 0
        for (v in vs) {
            v.animate().cancel()
            v.animate().alpha(0f).translationX(a.dpf(16f)).setStartDelay(i * 12L).setDuration(110).setInterpolator(Ui.FOSI).start()
            i++
        }
        animate().alpha(0f).setStartDelay(minOf(i * 12L, 120L)).setDuration(110).withEndAction { end(); alpha = 1f }.start()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_MENU || event.keyCode == KeyEvent.KEYCODE_PROG_BLUE || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) onClose?.invoke()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

/** Confirmación en pantalla (p. ej. grabar): título, detalle y dos píldoras; Atrás = cancelar. */
class ConfirmView(a: Activity, title: String, detail: String, yes: String, yesIcon: Int, private val onYes: () -> Unit, private val onNo: () -> Unit,
                  no: String = "Cancelar", noIcon: Int = R.drawable.ic_close, private val focusYes: Boolean = false, titleIcon: Int = 0) : FrameLayout(a) {
    private val bYes = Ui.Pill(a, yes, yesIcon, large = true)
    private val bNo = Ui.Pill(a, no, noIcon, large = true)
    private val card = LinearLayout(a)
    private val tTitle = Ui.text(a, title, 24f, Ui.TEXT, true).apply { maxLines = 2 }
    private val tDetail = Ui.text(a, detail, 14f, Ui.TEXT_DIM).apply { setPadding(0, a.dp(6), 0, a.dp(20)) }
    private val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
    init {
        setBackgroundColor(0x99000000.toInt())
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(a.dp(32), a.dp(28), a.dp(32), a.dp(28))
        card.background = Ui.rounded(0xF214161C.toInt(), a.dpf(20f), Ui.STROKE, a.dp(1))
        card.elevation = a.dpf(16f); Ui.shadow(card)
        card.clipChildren = false; card.clipToPadding = false
        if (titleIcon != 0) { tTitle.setCompoundDrawablesRelative(Ui.icon(a, titleIcon, 22, Ui.TEXT), null, null, null); tTitle.compoundDrawablePadding = a.dp(10) }
        card.addView(tTitle)
        card.addView(tDetail)
        row.addView(bYes)
        row.addView(bNo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = a.dp(12) })
        card.addView(row)
        bYes.onPress { onYes() }
        bNo.onPress { onNo() }
        addView(card, LayoutParams(a.dp(600), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }
    fun enter() {
        alpha = 0f; animate().alpha(1f).setStartDelay(0).setDuration(140).start()
        card.scaleX = 0.96f; card.scaleY = 0.96f
        card.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(170).setInterpolator(Ui.DECEL).withLayer().start()
        Ui.stagger(listOf(tTitle, tDetail, row), dxDp = 0f, dyDp = 10f, stepMs = 30, ms = 160)
        post { if (focusYes) bYes.requestFocus() else bNo.requestFocus() } // por seguridad, el foco empieza en Cancelar (0.9.2: los avisos con acción, en la acción)
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) onNo()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
