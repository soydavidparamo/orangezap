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
 * Panel lateral derecho (opciones, selector de audio/subtítulos, PiP). 0.9.3: maqueta de la Figma 3.6 / 3.6b / 3.6c
 * («Panel lateral 0.9.2», 760 px, fondo #101218 al 90 %, relleno 54/96/54/48): título Bold 40, nota opcional Regular 24,
 * filas «v092/Fila opciones» de 616×100 (radio 20, relleno 18/28, icono 32, hueco 20, título Bold 32 y valor Regular 24),
 * 12 px entre filas, fundido inferior de 80 px y pistas abajo («▲ ▼ Elegir · OK … · Atrás Cerrar», hueco 24).
 * Entrada escalonada por filas desde la derecha y salida inversa, más rápida.
 */
class OptionsView(private val a: android.content.Context, title: String = "Opciones") : FrameLayout(a) {
    private fun px(v: Float) = V092.px(a, v)
    private class Row(val view: LinearLayout, val icon: android.widget.ImageView?, val tTitle: TextView, val tValue: TextView, val check: android.widget.ImageView?,
                      val title: () -> String, val value: () -> String, val selected: () -> Boolean)
    private val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    private val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(px(8f), px(4f), px(8f), px(80f)) } // holgura para la escala 1,02 del foco
    private val rows = ArrayList<Row>()
    private val scroller = android.widget.ScrollView(a).apply { isVerticalScrollBarEnabled = false; clipChildren = true; clipToPadding = true; overScrollMode = OVER_SCROLL_NEVER }
    private val fade = View(a).apply {
        background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00101218, 0xF2101218.toInt()))
    }
    private val noteView = V092.t(a, "", 24f, V092.DIM, false).apply { visibility = GONE }
    private val hintBox = FrameLayout(a)
    var onClose: (() -> Unit)? = null
    var closeOnPick = false

    init {
        setBackgroundColor(0xE6101218.toInt())
        isClickable = true
        col.setPadding(px(48f), px(54f), px(96f), px(54f))
        col.addView(V092.t(a, title, 40f, V092.TEXT, true), LinearLayout.LayoutParams(-1, -2))
        col.addView(noteView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20f) })
        scroller.addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val listBox = FrameLayout(a).apply { clipChildren = true; clipToPadding = true }
        listBox.addView(scroller, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        listBox.addView(fade, LayoutParams(LayoutParams.MATCH_PARENT, px(80f), Gravity.BOTTOM).apply { leftMargin = px(8f); rightMargin = px(8f) })
        col.addView(listBox, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = px(20f - 4f); leftMargin = -px(8f); rightMargin = -px(8f) })
        col.addView(hintBox, LinearLayout.LayoutParams(-1, px(100f)).apply { topMargin = px(20f) })
        hints("Abrir")
        addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Nota bajo el título (Figma 3.6b «Pistas de este canal…», 3.6c «Se verá en la esquina…»). */
    fun note(text: String) { noteView.text = text; noteView.visibility = if (text.isEmpty()) GONE else VISIBLE }

    /** Pistas de abajo: «▲ ▼ Elegir · OK [ok] · Atrás Cerrar». */
    fun hints(ok: String) {
        hintBox.removeAllViews()
        hintBox.addView(KeyHint.row(a, 24f, "▲ ▼" to "Elegir", "OK" to ok, "Atrás" to "Cerrar"), LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.START))
    }

    fun row(icon: Int, title: String, value: () -> String = { "" }, action: () -> Unit) = row(icon, { title }, value, { false }, action)
    fun row(icon: Int, title: () -> String, value: () -> String = { "" }, action: () -> Unit) = row(icon, title, value, { false }, action)
    /** Fila con estado «elegida» (Figma 3.6b: relleno blanco 12 % y ✓ naranja a la derecha). */
    fun row(icon: Int, title: () -> String, value: () -> String, selected: () -> Boolean, action: () -> Unit) {
        val iv = if (icon != 0) V092.iconView(a, icon, 32f, V092.TEXT) else null
        val tT = V092.t(a, "", 32f, V092.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val tV = V092.t(a, "", 24f, V092.DIM, false).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val chk = V092.iconView(a, R.drawable.ic_check, 32f, V092.ACCENT)
        val texts = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            addView(tT, LinearLayout.LayoutParams(-1, -2))
            addView(tV, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(2f) })
        }
        val v = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(28f), 0, px(28f), 0) // Figma: 616×100 fijas, textos centrados
            isFocusable = true; isClickable = true
            if (iv != null) addView(iv, LinearLayout.LayoutParams(px(32f), px(32f)).apply { rightMargin = px(20f) })
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            addView(chk, LinearLayout.LayoutParams(px(32f), px(32f)).apply { leftMargin = px(20f) })
        }
        val r = Row(v, iv, tT, tV, chk, title, value, selected)
        v.setOnClickListener { Ui.press(v); action(); if (!closeOnPick) refresh() }
        v.setOnFocusChangeListener { _, f ->
            render(r, f)
            v.animate().cancel()
            // Figma 3.6 (nota 290-1818 #1/#2): fila enfocada = relleno blanco, texto negro, escala 1,02
            v.animate().scaleX(if (f) V092.SCALE_ROW else 1f).scaleY(if (f) V092.SCALE_ROW else 1f).alpha(1f).translationX(0f).translationY(0f).setStartDelay(0).setDuration(if (f) V092.FOCUS_IN_MS else V092.FOCUS_OUT_MS)
                .setInterpolator(Ui.FOSI).start()
            if (f) scroller.post {
                val y = (v.top - (scroller.height - v.height) / 2).coerceIn(0, (list.height - scroller.height).coerceAtLeast(0))
                if (y != scroller.scrollY) scroller.smoothScrollTo(0, y)
            }
        }
        rows += r
        list.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(100f)).apply { if (rows.size > 1) topMargin = px(12f) })
        render(r, false)
    }

    private fun render(r: Row, focused: Boolean) {
        val sel = r.selected()
        r.view.background = Ui.rounded(if (focused) Color.WHITE else if (sel) 0x1FFFFFFF else 0x14FFFFFF, V092.pxf(a, 20f))
        r.icon?.setColorFilter(if (focused) Color.BLACK else V092.TEXT)
        r.tTitle.text = r.title(); r.tTitle.setTextColor(if (focused) Color.BLACK else V092.TEXT)
        val v = r.value()
        r.tValue.text = v; r.tValue.visibility = if (v.isBlank()) GONE else VISIBLE
        r.tValue.setTextColor(if (focused) 0xFF3A3D4A.toInt() else V092.DIM)
        r.check?.visibility = if (sel) VISIBLE else GONE
        r.check?.setColorFilter(if (focused) Ui.ACCENT_ON_FOCUS else V092.ACCENT)
    }

    fun refresh() { for (r in rows) render(r, r.view.isFocused) }
    fun focusFirst() { post { rows.firstOrNull()?.view?.requestFocus() } }
    fun focusIndex(i: Int) { post { (rows.getOrNull(i) ?: rows.firstOrNull())?.view?.requestFocus() } }
    /** Sin esperar al siguiente fotograma (pruebas de captura). */
    fun focusNow(i: Int) { (rows.getOrNull(i) ?: rows.firstOrNull())?.view?.let { it.isFocusableInTouchMode = true; it.requestFocus() } }

    private fun animated() = (0 until col.childCount).map { col.getChildAt(it) }.filter { it !== col.getChildAt(2) } + rows.map { it.view }
    fun animateIn() = Ui.stagger(animated(), dxDp = 16f, dyDp = 0f, stepMs = 25, ms = 160)

    /** Salida escalonada inversa (de abajo arriba), más rápida que la entrada; después [end]. */
    fun animateOut(end: () -> Unit) {
        val vs = animated().reversed()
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

/**
 * Confirmación en pantalla (p. ej. grabar). 0.9.3: maqueta de la Figma 6.6 (nodo 297-2034, «Aviso con acción»): velo negro
 * 60 %, tarjeta de 1100 px (#101218 al 90 %, borde blanco 20 % de 2 px, radio 24, relleno 32/40, hueco 14), título con
 * icono 36 + Bold 40, detalle Regular 28/130 % blanco 80 % y botones v092 de 64 px (hueco 20). Atrás = cancelar.
 */
class ConfirmView(a: android.content.Context, title: String, detail: String, yes: String, yesIcon: Int, private val onYes: () -> Unit, private val onNo: () -> Unit,
                  no: String = "Cancelar", noIcon: Int = R.drawable.ic_close, private val focusYes: Boolean = false, titleIcon: Int = 0) : FrameLayout(a) {
    private fun px(v: Float) = V092.px(context, v)
    private val bYes = ActionButton(a, yes, yesIcon)
    private val bNo = ActionButton(a, no, noIcon)
    private val card = LinearLayout(a)
    private val tTitle = V092.t(a, title, 40f, V092.TEXT, true).apply { maxLines = 2 }
    private val tDetail = V092.t(a, detail, 28f, V092.W80, false, 1.3f)
    private val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
    init {
        setBackgroundColor(0x99000000.toInt())
        isClickable = true
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(px(40f), px(32f), px(40f), px(32f))
        card.background = Ui.rounded(0xE6101218.toInt(), V092.pxf(a, 24f), 0x33FFFFFF, px(2f))
        card.clipChildren = false; card.clipToPadding = false
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            if (titleIcon != 0 || yesIcon != 0) addView(V092.iconView(a, if (titleIcon != 0) titleIcon else yesIcon, 36f, V092.TEXT), LinearLayout.LayoutParams(px(36f), px(36f)).apply { rightMargin = px(14f) })
            addView(tTitle, LinearLayout.LayoutParams(0, -2, 1f))
        }
        card.addView(head)
        card.addView(tDetail, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14f) })
        row.addView(bYes, LinearLayout.LayoutParams(-2, px(64f)))
        row.addView(bNo, LinearLayout.LayoutParams(-2, px(64f)).apply { leftMargin = px(20f) })
        card.addView(row, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(14f + 6f + 14f) })
        bYes.onPress { onYes() }
        bNo.onPress { onNo() }
        addView(card, LayoutParams(px(1100f), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }
    fun enter() {
        alpha = 0f; animate().alpha(1f).setStartDelay(0).setDuration(140).start()
        card.scaleX = 0.96f; card.scaleY = 0.96f
        card.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(170).setInterpolator(Ui.DECEL).withLayer().start()
        Ui.stagger(listOf(tTitle, tDetail, row), dxDp = 0f, dyDp = 10f, stepMs = 30, ms = 160)
        post { focusNow() }
    }
    /** Foco inicial (Figma 6.6: en la acción cuando [focusYes]; si no, en Cancelar). */
    fun focusNow() { (if (focusYes) bYes else bNo).let { it.isFocusableInTouchMode = isInTouchMode; it.requestFocus() } }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) onNo()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
