package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import es.davidparamo.zaptv.PipSpec as S

/**
 * 0.9.3: ventana PiP según el Figma «Propuesta 0.9.2» (U · 258-717 / 296-2098 / 296-2128 / 298-2017, D1 258-640).
 *
 * «PipWindow 0.9.2»: columna de 656×535 px sin hueco (en 6.2A en 1168,491: 96 px al borde derecho, 54 px al inferior):
 *  · cabecera única «canal · programa»: 656×58, negro 80 %, radios 24/24/0/0, relleno 12/24, ticker Inter Bold 28 #F2F3F7;
 *  · vídeo 656×369 con bisel #14161B de 8 px por dentro (velo de carga #101218: indicador 40 px naranja, Bold 28,
 *    Regular 24 blanco 80 %, hueco 14, relleno lateral 40);
 *  · pistas 656×108, negro 80 %, radios 0/0/24/24, relleno 12/18, hueco 24, dos filas (v092/Pista tecla):
 *    «OK Intercambiar · Atrás largo Cerrar» / «OK largo Tamaño».
 * 6.2C: a los 10 s se ocultan cabecera y pistas y queda solo el vídeo, EN EL MISMO SITIO (1168,549). Cualquier tecla
 * dirigida al PiP ([wake]) las vuelve a mostrar otros 10 s.
 * Talla S (6.2B): todo ×0,7, textos incluidos (19,6 / 16,8 px), arriba a la derecha en 1365,54 (459×374).
 * Márgenes de pantalla: 96 px laterales y 54 px arriba/abajo (zona segura del Figma; no escalan con la talla).
 */
class PipWindow(c: Context, val content: View, title: String, val small: Boolean = false) : FrameLayout(c) {
    private val sc = if (small) S.SMALL else 1f
    /** px del Figma → px del aparato, escalado con la talla. */
    private fun fx(p: Float): Float = V092.pxf(context, p) * sc
    private fun fi(p: Float): Int = (fx(p) + 0.5f).toInt()

    /** Vídeo 656×369 (16:9) a la talla actual. */
    val wPx = fi(656f); val hPx = fi(369f)
    private val headH = fi(58f); private val hintsH = fi(108f)
    private val totalW = wPx; private val totalH = headH + hPx + hintsH

    var mainName: String? = null
    var corner = 3; private set   // 0 arriba-izq. · 1 arriba-der. · 2 abajo-izq. · 3 abajo-der. (6.2A)
    var controlling = false; private set
    private val hwVideo = content is android.view.SurfaceView
    private val baseTitle = title

    private fun radii(top: Float, bottom: Float) = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)

    // ── cabecera ──
    private val header = FrameLayout(c).apply {
        background = GradientDrawable().apply { setColor(V092.BLACK80); cornerRadii = radii(fx(24f), 0f) }
        setPadding(fi(24f), fi(12f), fi(24f), fi(12f))
    }
    private val chTitle: TextView = TickerText(c).apply {
        textSize = 28f * sc / 2f; setTextColor(V092.TEXT); typeface = Ui.font(c, true)
        includeFontPadding = false; setSingleLine(true); gravity = Gravity.CENTER_VERTICAL
        text = title
    }

    // ── vídeo, velo, bisel, audio ──
    private val videoBox = FrameLayout(c).apply { setBackgroundColor(S.FILL) }
    private val veilTitle = V092.t(c, "Cargando…", 28f * sc, V092.TEXT, true).apply { gravity = Gravity.CENTER }
    private val veilSub = V092.t(c, "", 24f * sc, V092.W80).apply { gravity = Gravity.CENTER; visibility = GONE }
    private val veil = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        setBackgroundColor(S.VEIL_COLOR); setPadding(fi(40f), 0, fi(40f), 0)
        addView(V092.spinner(c, 40f * sc).also { (it as android.widget.ProgressBar).indeterminateTintList = android.content.res.ColorStateList.valueOf(V092.ACCENT) })
        addView(veilTitle, LinearLayout.LayoutParams(-2, -2).apply { topMargin = fi(14f) })
        addView(veilSub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = fi(14f) })
    }
    /** Bisel: trazo #14161B de 8 px por dentro del 656×369. */
    private val bevel = object : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = S.FILL; strokeWidth = fx(8f) }
        override fun onDraw(cv: Canvas) { val h = p.strokeWidth / 2f; cv.drawRect(h, h, width - h, height - h, p) }
    }
    private val audio = ImageView(c).apply {
        setImageResource(R.drawable.ic_volume); setColorFilter(Color.WHITE)
        background = Ui.rounded(V092.BLACK80, fx(S.AUDIO) / 2f); val pd = fi(12f); setPadding(pd, pd, pd, pd)
        visibility = GONE
    }

    // ── pistas ──
    private fun hintView(key: String, action: String): LinearLayout = LinearLayout(context).apply {
        val c = context
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        val k = V092.t(c, key, 24f * sc, V092.TEXT, true)
        k.background = Ui.rounded(0, fx(8f), 0x66FFFFFF, fi(2f)); k.setPadding(fi(10f), fi(2f), fi(10f), fi(2f))
        k.gravity = Gravity.CENTER
        addView(k, LinearLayout.LayoutParams(-2, fi(37f))); addView(V092.t(c, action, 24f * sc, V092.W80), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = fi(10f) })
    }
    private val hints = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply { setColor(V092.BLACK80); cornerRadii = radii(0f, fx(24f)) }
        setPadding(fi(18f), fi(12f), fi(18f), fi(12f))
        addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(hintView("OK", "Intercambiar"))
            addView(hintView("Atrás largo", "Cerrar"), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = fi(24f) })
        })
        addView(hintView("OK largo", "Tamaño"), LinearLayout.LayoutParams(-2, -2).apply { topMargin = fi(10f) })
    }

    init {
        clipChildren = false
        header.addView(chTitle, LayoutParams(-1, -1))
        addView(header, LayoutParams(totalW, headH))
        val inset = fi(8f)
        videoBox.addView(content, LayoutParams(-1, -1).apply { setMargins(inset, inset, inset, inset) })
        videoBox.addView(veil, LayoutParams(-1, -1))
        videoBox.addView(bevel, LayoutParams(-1, -1))
        val a = fi(S.AUDIO)
        videoBox.addView(audio, LayoutParams(a, a, Gravity.TOP or Gravity.END).apply { topMargin = fi(S.AUDIO_INSET); rightMargin = fi(S.AUDIO_INSET) })
        addView(videoBox, LayoutParams(totalW, hPx).apply { topMargin = headH })
        addView(hints, LayoutParams(totalW, hintsH).apply { topMargin = headH + hPx })
        minimumWidth = totalW; minimumHeight = totalH
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(MeasureSpec.makeMeasureSpec(totalW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(totalH, MeasureSpec.EXACTLY))
    }

    // ── cabecera y pistas: 10 s y fuera (6.2C) ──
    var chromeShown = true; private set
    private val hideChrome = Runnable { showChrome(false, true) }
    private fun showChrome(on: Boolean, animate: Boolean) {
        chromeShown = on
        for (v in arrayOf<View>(header, hints)) {
            v.animate().cancel()
            if (!animate) { v.alpha = if (on) 1f else 0f; v.visibility = if (on) VISIBLE else INVISIBLE; continue }
            if (on) { v.visibility = VISIBLE; v.animate().alpha(1f).setDuration(160).setInterpolator(Ui.FOSI).start() }
            else v.animate().alpha(0f).setDuration(300).setInterpolator(Ui.FOSI).withEndAction { v.visibility = INVISIBLE }.start()
        }
    }
    /** Tecla dirigida al PiP: cabecera y pistas otros [CHROME_MS]. */
    fun wake() {
        removeCallbacks(hideChrome)
        if (!chromeShown) showChrome(true, true)
        postDelayed(hideChrome, CHROME_MS)
    }
    /** Solo para renders y pruebas: estado 6.2C al momento. */
    fun hideChromeNow() { removeCallbacks(hideChrome); showChrome(false, false) }

    /** 0.9.2 (#15/M7, D1 258-640): la espera larga del PiP lo dice. */
    private val slowVeil = Runnable {
        if (veil.visibility == VISIBLE) {
            veilTitle.text = "Sigue cargando…"
            veilSub.text = "Puede que este canal no pueda ir en el PiP con " + (mainName ?: "el canal principal") + " en grande."
            veilSub.visibility = VISIBLE
        }
    }

    fun setLoading(on: Boolean) {
        veil.animate().cancel()
        removeCallbacks(slowVeil)
        if (on) { veilTitle.text = "Cargando…"; veilSub.visibility = GONE; veil.visibility = VISIBLE; veil.alpha = 1f; postDelayed(slowVeil, 4000); return }
        if (!isAttachedToWindow) { veil.visibility = GONE; return }
        veil.animate().alpha(0f).setStartDelay(0).setDuration(200).setInterpolator(null).withEndAction { veil.visibility = GONE }.start()
    }

    fun setTitle(t: String) { chTitle.text = t }
    fun setProgram(t: String) {
        val h = if (t.isBlank()) baseTitle else "$baseTitle · $t" // M8: cabecera única «canal · programa»
        if (chTitle.text.toString() != h) chTitle.text = h
    }
    fun setAudio(on: Boolean) { audio.visibility = if (on) VISIBLE else GONE }

    /** Zona segura del Figma: 96 px a los lados, 54 px arriba y abajo (no escala con la talla). Se coloca por gravedad. */
    private var slideFrom: Pair<Int, Int>? = null
    fun place(k: Int, animate: Boolean) {
        corner = ((k % 4) + 4) % 4
        val lp = (layoutParams as? FrameLayout.LayoutParams) ?: return
        val mx = V092.px(context, V092.SAFE_X); val my = V092.px(context, V092.SAFE_Y)
        lp.gravity = (if (corner % 2 == 0) Gravity.START else Gravity.END) or (if (corner < 2) Gravity.TOP else Gravity.BOTTOM)
        lp.setMargins(mx, my, mx, my)
        animate().cancel(); translationX = 0f; translationY = 0f
        slideFrom = if (animate && !hwVideo && isLaidOut) left to top else null
        layoutParams = lp
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val from = slideFrom ?: return
        slideFrom = null
        translationX = (from.first - l).toFloat(); translationY = (from.second - t).toFloat()
        animate().translationX(0f).translationY(0f).setStartDelay(0).setDuration(300).setInterpolator(OvershootInterpolator(1.15f)).start()
    }

    /** Entrada (M8): escala 0,92 → 1 con rebote 1,15 en 300 ms (solo vídeo de GPU); cabecera y pistas 10 s. */
    fun enter() {
        pivotX = totalW / 2f; pivotY = headH + hPx / 2f
        if (!hwVideo) {
            scaleX = 0.92f; scaleY = 0.92f; alpha = 0f
            animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(0).setDuration(300).setInterpolator(OvershootInterpolator(1.15f)).start()
        }
        showChrome(true, false); wake()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hideChrome); removeCallbacks(slowVeil)
        super.onDetachedFromWindow()
    }

    fun exit(end: () -> Unit) {
        animate().cancel()
        if (hwVideo) { end(); return }
        animate().scaleX(0.92f).scaleY(0.92f).alpha(0f).setStartDelay(0).setDuration(140).setInterpolator(Ui.FOSI).withEndAction(end).start()
    }

    /** Modo control (flechas mueven, OK intercambia, Atrás largo cierra): cabecera y pistas a la vista. */
    fun setControl(on: Boolean) {
        controlling = on
        wake()
    }

    fun neighbour(keyLeft: Boolean, keyRight: Boolean, keyUp: Boolean, keyDown: Boolean): Int {
        var c = corner
        if (keyLeft && c % 2 == 1) c -= 1
        if (keyRight && c % 2 == 0) c += 1
        if (keyUp && c >= 2) c -= 2
        if (keyDown && c < 2) c += 2
        return c
    }

    companion object { const val CHROME_MS = 10_000L }
}
