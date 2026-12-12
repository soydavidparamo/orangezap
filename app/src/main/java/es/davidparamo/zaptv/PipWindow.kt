package es.davidparamo.zaptv

import android.widget.LinearLayout
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import es.davidparamo.zaptv.PipSpec as S

/**
 * 0.9.0: ventana PiP reescrita como UN componente que sigue el Figma (medidas en [PipSpec]).
 *
 * Capas, de atrás adelante, todas hijas directas de esta vista (sin cajas que recortan ni capas de software):
 *  1. Paneles canal < teclas < programa (TickerText). Se pintan recortados FUERA de la silueta de la ventana
 *     ([drawChild] + clipOutPath): asoman por arriba y por abajo, nunca encima del vídeo.
 *  2. Sombra (desenfoque 12, extensión 4, negro 31 %): mapa ALPHA_8 calculado una vez por radio, con el hueco de la
 *     ventana vaciado (no oscurece el vídeo). Se dibuja en hardware con drawBitmap.
 *  3. Vídeo (TvView / SurfaceView seguro / TextureView) y velo «Cargando…».
 *  4. Marco: UN trazado par-impar = rectángulo redondeado exterior (28 → 24 px) menos el del vídeo (20 px), relleno
 *     #14161B. Es a la vez el relleno de 8 px y la máscara de las esquinas del vídeo. Encima, el borde EXTERIOR
 *     (strokeAlign OUTSIDE del Figma): 6 px blanco en 6.1, 2 px blanco 35 % en 6.2; su radio exterior es R + borde.
 *  5. Botón de audio.
 *
 * Radio interior: máscara (no TextureView). Los canales con DRM solo se ven con el decodificador seguro, que exige
 * SurfaceView (ventana de hardware que no se puede recortar con redondeo desde la interfaz); un TextureView con
 * contenido protegido sale verde/negro. La máscara del mismo color del relleno (#14161B, plano) da exactamente el
 * radio 20 px en los dos caminos (SurfaceView y TextureView), sin coste por fotograma.
 *
 * Por qué antes los radios se veían «al revés» (0.8.25, B14): el borde se metió DENTRO del 656×376. En 6.1 el trazo de
 * 6 px acababa por dentro con radio 22 a 2 px del vídeo de radio 20 (el borde blanco abrazaba el vídeo y el exterior
 * quedaba más cerrado que el Figma, 28 en vez de 34). En el Figma el borde va por fuera: exterior 34/26, relleno 8 px,
 * vídeo 20.
 */
class PipWindow(c: Context, val content: View, title: String, val small: Boolean = false) : FrameLayout(c) {
    private val density = c.resources.displayMetrics.density
    private val sc = if (small) S.SMALL else 1f
    /** px del Figma → px del aparato, ventana (escala con la talla). */
    private fun fx(px: Float): Float = px * density / 2f * sc
    private fun fi(px: Float): Int = (fx(px) + 0.5f).toInt()
    /** px del Figma → px del aparato, textos y paneles (no escalan con la talla: legibles en S). */
    private fun tx(px: Float): Float = px * density / 2f
    private fun ti(px: Float): Int = (tx(px) + 0.5f).toInt()

    /** Talla del vídeo (la usa el reproductor para pedir la pista): M 640×360 px, S ×0,7. */
    val wPx = fi(S.VIDEO_W); val hPx = fi(S.VIDEO_H)
    private val pad = fi(S.PAD)
    private val winW = wPx + 2 * pad; private val winH = hPx + 2 * pad

    /** Lo que asoman los paneles por encima / debajo (máximo de los 4 estados, con el texto a 28 px). */
    private val k = S.TEXT_K
    private val keysVis = FloatArray(4) { S.KEYS_Y[it] + S.FIGMA_PANEL_H - S.WIN_H } // 10, −24, 44, 4
    private val peekAbove = ti(-S.CHANNEL_Y.minOrNull()!! * k)
    private val peekBelow = ti(keysVis.maxOrNull()!! * k)
    /** Margen para el borde exterior (6 px) + la sombra (4 + 12 px) y algo de holgura para el rebote del «back». */
    private val edge = ti(28f)
    private val winLeft = edge
    private val winTop = peekAbove + edge
    private val totalW = winW + 2 * edge
    private val totalH = winTop + winH + peekBelow + edge
    private val winRect = RectF(winLeft.toFloat(), winTop.toFloat(), (winLeft + winW).toFloat(), (winTop + winH).toFloat())
    private val vidRect = RectF(winRect.left + pad, winRect.top + pad, winRect.right - pad, winRect.bottom - pad)

    // ── paneles ──
    private val panelH = (winH * 0.6f).toInt()
    private val padX = ti(S.PANEL_PAD_X * k); private val padY = ti(S.PANEL_PAD_Y * k)
    private fun topRounded(color: Int) = GradientDrawable().apply {
        setColor(color); val r = tx(S.PANEL_R); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
    }
    /** D1: «…con {mainName} en grande» en el velo de espera larga. */
    var mainName: String? = null
    private val baseTitle = title
    // 0.9.2.1 (M8, Figma D1 258-640): una sola cabecera «canal · programa» (negro 80 %, Bold 28 #F2F3F7); la barra blanca
    // del programa ya no se muestra
    private val chTitle = Ui.text(c, title, S.TEXT_PX / density, V092.TEXT, true).apply {
        setSingleLine(true); setPadding(padX, padY, padX, 0); background = topRounded(S.PANEL_DARK)
    }
    private val prog = Ui.text(c, "", S.TEXT_PX / density, Color.BLACK, true).apply {
        setSingleLine(true); setPadding(padX, padY, padX, 0); background = topRounded(S.PANEL_LIGHT)
    }
    private val hint = Ui.text(c, "", S.KEY_PX / density, Color.WHITE, false).apply {
        setSingleLine(true); background = Ui.rounded(S.PANEL_DARK, tx(S.PANEL_R))
        // texto abajo del panel (como el Figma: relleno inferior 8) sin gravedad: relleno superior = alto − línea − relleno
        setPadding(padX, (panelH - padY - lineHeight).coerceAtLeast(0), padX, padY)
    }
    private val panels = arrayOf<View>(chTitle, hint, prog)

    // ── sombra, velo, marco, audio ──
    private val shadow = ShadowView(c)
    // 0.9.2.1 (Figma D1 «velo de carga»): fondo #101218, columna centrada con hueco 14 px: indicador 40 px, «Cargando…» /
    // «Sigue cargando…» Bold 28 #F2F3F7 y la explicación Regular 24 blanco 80 % (relleno lateral 40 px)
    private val veilTitle = Ui.text(c, "Cargando…", S.VEIL_TEXT_PX / density, V092.TEXT, true).apply { gravity = Gravity.CENTER }
    private val veilSub = Ui.text(c, "", 12f, V092.W80, false).apply { gravity = Gravity.CENTER; setSingleLine(false); maxLines = 3; visibility = GONE }
    private val veil = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        background = Ui.rounded(S.VEIL_COLOR, fx(S.R_VIDEO)); setPadding(V092.px(c, 40f), 0, V092.px(c, 40f), 0)
        addView(V092.spinner(c, 40f), LinearLayout.LayoutParams(V092.px(c, 40f), V092.px(c, 40f)))
        addView(veilTitle, LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 14f) })
        addView(veilSub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = V092.px(c, 14f) })
    }
    private val frame = FrameView(c)
    private val audio = ImageView(c).apply {
        setImageDrawable(c.getDrawable(R.drawable.ic_volume)?.mutate()?.apply { setTint(Color.WHITE) })
        val ap = fi(10f); setPadding(ap, ap, ap, ap); background = Ui.rounded(S.PANEL_DARK, Ui.PILL); visibility = GONE
    }

    /** Silueta exterior actual de la ventana (radio 28 ↔ 24): lo que los paneles no pueden pisar. */
    private val winPath = Path()
    private var radius = fx(S.R_FOCUS)
    /** 1 = enfocado (6.1), 0 = sobre el directo (6.2); con el rebote del «back» pasa un poco de [0, 1]. */
    private var focus = 1f
        set(v) {
            field = v
            radius = fx(lerp(S.R_LIVE, S.R_FOCUS, v.coerceIn(-0.3f, 1.3f)))
            winPath.reset(); winPath.addRoundRect(winRect, radius, radius, Path.Direction.CW)
            frame.invalidate(); shadow.invalidate(); invalidate()
        }

    var corner = 1; private set   // 0 arriba-izq. · 1 arriba-der. · 2 abajo-izq. · 3 abajo-der.
    var controlling = false; private set
    /** Vídeo en ventana de hardware (SurfaceView): sin animaciones de posición ni de escala (0.8.22). */
    private val hwVideo = content is android.view.SurfaceView

    init {
        clipChildren = false; clipToPadding = false
        setWillNotDraw(true)
        val full = { LayoutParams(totalW, totalH) }
        // 1. paneles (orden del Figma: canal < teclas < programa)
        addView(chTitle, LayoutParams(winW, panelH).apply { leftMargin = winLeft; topMargin = winTop })
        addView(hint, LayoutParams(winW, panelH).apply { leftMargin = winLeft; topMargin = winTop + winH - panelH })
        addView(prog, LayoutParams(winW, panelH).apply { leftMargin = winLeft; topMargin = winTop })
        // 2. sombra
        addView(shadow, full())
        // 3. vídeo y velo
        val vid = { LayoutParams(wPx, hPx).apply { leftMargin = vidRect.left.toInt(); topMargin = vidRect.top.toInt() } }
        addView(content, vid())
        addView(veil, vid())
        // 4. marco (relleno + máscara + borde exterior)
        addView(frame, full())
        // 5. audio, a 24 px del borde superior y derecho de la ventana
        val a = fi(S.AUDIO); val ai = fi(S.AUDIO_INSET)
        addView(audio, LayoutParams(a, a).apply { leftMargin = winLeft + winW - ai - a; topMargin = winTop + ai })
        hint.text = hintText()
        prog.visibility = GONE // M8: sin la barra blanca del programa (parecía foco)
        focus = 1f
        stage(0, false)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(MeasureSpec.makeMeasureSpec(totalW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(totalH, MeasureSpec.EXACTLY))
    }

    /** Los paneles se pintan solo fuera de la silueta de la ventana (sin cajas intermedias, sin capas). */
    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        if (child !== chTitle && child !== prog && child !== hint) return super.drawChild(canvas, child, drawingTime)
        val save = canvas.save()
        canvas.clipOutPath(winPath)
        val r = super.drawChild(canvas, child, drawingTime)
        canvas.restoreToCount(save)
        return r
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** Sombra del Figma en dos mapas ALPHA_8 (radio 28 y 24), con la ventana vaciada; se funden según [focus]. */
    private inner class ShadowView(c: Context) : View(c) {
        private var maps: Array<Bitmap>? = null
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = S.SHADOW_COLOR }
        private val reach = fx(S.SHADOW_SPREAD) + fx(S.SHADOW_BLUR) * 1.5f
        private fun build(r: Float): Bitmap {
            val w = (winW + 2 * reach).toInt() + 2; val h = (winH + 2 * reach).toInt() + 2
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
            val cv = Canvas(bmp) // lienzo de mapa de bits (una vez), no una capa de software de la vista
            val sigma = fx(S.SHADOW_BLUR) / 2f // Figma «blur 12» = 2σ
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                maskFilter = BlurMaskFilter(((sigma - 0.5f) / 0.57735f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
            }
            val sp = fx(S.SHADOW_SPREAD)
            val o = RectF(reach - sp, reach - sp, reach + winW + sp, reach + winH + sp)
            cv.drawRoundRect(o, r + sp, r + sp, p)
            val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
            cv.drawRoundRect(RectF(reach, reach, reach + winW, reach + winH), r, r, clear)
            return bmp
        }
        override fun onDraw(cv: Canvas) {
            val m = maps ?: arrayOf(build(fx(S.R_LIVE)), build(fx(S.R_FOCUS))).also { maps = it }
            val t = focus.coerceIn(0f, 1f)
            val x = winRect.left - reach; val y = winRect.top - reach
            if (t < 1f) { paint.alpha = ((1f - t) * 0x4F).toInt(); cv.drawBitmap(m[0], x, y, paint) }
            if (t > 0f) { paint.alpha = (t * 0x4F).toInt(); cv.drawBitmap(m[1], x, y, paint) }
        }
        override fun onDetachedFromWindow() { maps?.forEach { it.recycle() }; maps = null; super.onDetachedFromWindow() }
    }

    /** Relleno #14161B con el hueco del vídeo (radio 20) + borde exterior. Todo en hardware. */
    private inner class FrameView(c: Context) : View(c) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = S.FILL }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
        private val ring = Path().apply { fillType = Path.FillType.EVEN_ODD }
        private val r2 = RectF()
        override fun onDraw(cv: Canvas) {
            val f = focus.coerceIn(-0.3f, 1.3f)
            val rv = fx(S.R_VIDEO)
            ring.reset(); ring.fillType = Path.FillType.EVEN_ODD
            ring.addRoundRect(winRect, radius, radius, Path.Direction.CW)
            ring.addRoundRect(vidRect, rv, rv, Path.Direction.CW)
            cv.drawPath(ring, fill)
            // borde EXTERIOR: el trazo se centra en el rectángulo agrandado bw/2, radio R + bw/2
            val bw = fx(lerp(S.BORDER_LIVE, S.BORDER_FOCUS, f)).coerceAtLeast(0f)
            if (bw > 0f) {
                stroke.strokeWidth = bw
                stroke.alpha = (lerp(S.BORDER_LIVE_A, S.BORDER_FOCUS_A, f).coerceIn(0f, 1f) * 255).toInt()
                r2.set(winRect); r2.inset(-bw / 2f, -bw / 2f)
                cv.drawRoundRect(r2, radius + bw / 2f, radius + bw / 2f, stroke)
            }
        }
    }

    // ── estados del prototipo: 0 = 6.1A cargando, 1 = 6.1B (asoma el canal), 2 = 6.2A cargado, 3 = 6.2B recogido ──
    private var stage = -1
    private var loaded = false
    private var stageAt = 0L
    /** La entrada (6.1A → 6.2B) ya terminó: a partir de aquí el modo control despliega (6.2A) y recoge (6.2B). */
    private var introDone = false
    private val toTitle = Runnable { if (stage == 0 && !loaded) stage(1, true) }
    private val toLoaded = Runnable { if (loaded && stage < 2) { stage(2, true); scheduleFold() } }
    private val toFolded = Runnable { if (stage == 2 && (!introDone || !controlling)) { stage(3, true); introDone = true } }
    private var frameAnim: ValueAnimator? = null
    /** Desplazamiento vertical de la ventana en el estado actual (WIN_Y); se suma a la posición de la esquina. */
    private var settleDy = 0f

    private fun stage(s: Int, anim: Boolean) {
        stage = s; stageAt = android.os.SystemClock.uptimeMillis()
        val wy = fx(S.WIN_Y[s])
        val tTitle = tx(S.CHANNEL_Y[s] * k)
        val tProg = tx(S.PROGRAM_Y[s] * k)
        // teclas: borde inferior del panel = borde inferior de la ventana + lo que asoma en el Figma (× texto)
        val tHint = tx(keysVis[s] * k)
        // 6.1A/6.1B: borde blanco 6 px; 6.2: 2 px al 35 % (y blanco si se controla el PiP pasada la entrada)
        val target = if (s <= 1 || (s == 2 && controlling && introDone)) 1f else 0f
        listOf(chTitle, prog, hint).forEach { it.animate().cancel() }
        frameAnim?.cancel()
        if (!anim) {
            chTitle.translationY = tTitle; prog.translationY = tProg; hint.translationY = tHint; focus = target
            settleDy = wy
            return
        }
        chTitle.animate().translationY(tTitle).setStartDelay(0).setDuration(S.ANIM_MS).setInterpolator(S.BACK).start()
        prog.animate().translationY(tProg).setStartDelay(0).setDuration(S.ANIM_MS).setInterpolator(S.BACK).start()
        hint.animate().translationY(tHint).setStartDelay(0).setDuration(S.ANIM_MS).setInterpolator(S.BACK).start()
        if (focus != target) frameAnim = ValueAnimator.ofFloat(focus, target).apply {
            duration = S.ANIM_MS; interpolator = S.BACK; addUpdateListener { focus = it.animatedValue as Float }; start()
        }
        if (wy != settleDy) {
            val delta = wy - settleDy
            settleDy = wy
            // ventana de hardware: salto directo (0.8.22, el compositor movía la capa segura a medias); GPU: con rebote
            if (hwVideo) translationY += delta
            else animate().translationY(translationY + delta).setStartDelay(0).setDuration(S.ANIM_MS).setInterpolator(S.BACK).start()
        }
    }

    private fun scheduleFold() { removeCallbacks(toFolded); postDelayed(toFolded, S.ANIM_MS + S.T_HOLD) }

    /** 0.9.2 (#15/M7): la espera larga del PiP lo dice (antes «Cargando…» indefinido). */
    private val slowVeil = Runnable {
        if (veil.visibility == VISIBLE) {
            veilTitle.text = "Sigue cargando…" // 0.9.2.1: copia Figma D1
            veilSub.text = "Puede que este canal no pueda ir en el PiP con " + (mainName ?: "el canal principal") + " en grande."
            veilSub.visibility = VISIBLE
        }
    }

    fun setLoading(on: Boolean) {
        veil.animate().cancel()
        removeCallbacks(slowVeil)
        if (on) { veilTitle.text = "Cargando…"; veilSub.visibility = GONE; veil.visibility = VISIBLE; veil.alpha = 1f; postDelayed(slowVeil, 4000); return }
        // 6.1B → 6.2A: el velo (ausente en 6.2A) se funde mientras salen los paneles (lineal: alfa sin rebote)
        veil.animate().alpha(0f).setStartDelay(0).setDuration(S.ANIM_MS).setInterpolator(null)
            .withEndAction { veil.visibility = GONE }.start()
        if (loaded) return
        loaded = true
        val wait = if (stage == 1) (stageAt + S.ANIM_MS - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0) else 0L
        removeCallbacks(toTitle); removeCallbacks(toLoaded); postDelayed(toLoaded, wait)
    }

    fun setTitle(t: String) { chTitle.text = t }
    fun setProgram(t: String) {
        if (prog.text.toString() != t) prog.text = t
        val h = if (t.isBlank()) baseTitle else "$baseTitle · $t" // M8: cabecera única «canal · programa»
        if (chTitle.text.toString() != h) chTitle.text = h
    }
    fun setAudio(on: Boolean) { audio.visibility = if (on) VISIBLE else GONE }

    /** Posición de la vista para que la VENTANA quede como en 6.2A: 84 px al borde lateral, 80 px al inferior. */
    private fun target(parentW: Int, parentH: Int, k: Int): Pair<Float, Float> {
        val mx = fx(S.MARGIN_X) / sc; val my = fx(S.MARGIN_Y) / sc // márgenes de pantalla: no escalan con la talla
        val wl = if (k % 2 == 0) mx else parentW - mx - winW
        // arriba: que el panel del canal (6.2A) quepa entero con 24 px de aire
        val wt = if (k < 2) maxOf(my, peekAbove + tx(24f)) else parentH - my - winH
        return (wl - winLeft) to (wt - winTop + settleDy)
    }

    /** Coloca en la esquina [k]; [animate] desliza desde la posición actual. */
    fun place(k: Int, animate: Boolean) {
        corner = ((k % 4) + 4) % 4
        val p = parent as? View ?: return
        Ui.afterLayout(p) {
            val (x, y) = target(p.width, p.height, corner)
            animate().cancel()
            if (!animate || hwVideo) { translationX = x; translationY = y; return@afterLayout }
            animate().translationX(x).translationY(y).setStartDelay(0).setDuration(180).setInterpolator(Ui.FOSI).start()
        }
    }

    /** Entrada: escala (solo vídeo de GPU) y arranque de la secuencia del prototipo. */
    fun enter() {
        pivotX = winRect.centerX(); pivotY = winRect.centerY()
        if (!hwVideo) {
            scaleX = 0.88f; scaleY = 0.88f
            animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(180).setInterpolator(Ui.DECEL).start()
        }
        // 6.1A → 6.1B a los 0,8 s → 6.2A al tener imagen → 6.2B 2 s después
        loaded = false; introDone = false; settleDy = 0f; stage(0, false)
        removeCallbacks(toTitle); postDelayed(toTitle, S.T_TITLE)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(toTitle); removeCallbacks(toLoaded); removeCallbacks(toFolded); frameAnim?.cancel()
        super.onDetachedFromWindow()
    }

    /** Salida: escala hacia abajo rápida (140 ms) y [end]. */
    fun exit(end: () -> Unit) {
        animate().cancel()
        if (hwVideo) { end(); return }
        animate().scaleX(0.86f).scaleY(0.86f).setStartDelay(0).setDuration(140).setInterpolator(Ui.FOSI).withEndAction(end).start()
    }

    /** Modo control (flechas mueven, OK intercambia, Atrás largo cierra): borde blanco y los paneles desplegados. */
    fun setControl(on: Boolean) {
        if (controlling == on) return
        controlling = on
        if (hint.text.isNullOrEmpty()) hint.text = hintText()
        if (!introDone) return
        removeCallbacks(toFolded)
        if (on) stage(2, true) else stage(3, true)
    }

    /** Teclas como el Figma (140:1315): tecla en negrita, acción en regular, separadas por «| ». */
    private fun hintText(): CharSequence {
        val sb = android.text.SpannableStringBuilder()
        val bold = Ui.font(context, true); val reg = Ui.font(context, false)
        fun add(t: String, b: Boolean) {
            val st = sb.length; sb.append(t)
            sb.setSpan(android.text.style.TypefaceSpan(if (b) bold else reg), st, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(android.text.style.AbsoluteSizeSpan(ti(if (b) S.KEY_PX else S.ACTION_PX), false), st, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        // B15: solo Atrás largo cierra el PiP; B8: OK largo cambia la talla
        // 0.9.2.1 (Figma D1 «Pistas reales»): v092/Pista tecla (tecla con borde + acción Regular 24 blanco 80 %), hueco 24 px
        val items = listOf("OK" to "Intercambiar", "Atrás largo" to "Cerrar", "OK largo" to "Tamaño")
        items.forEachIndexed { i, (key, a) ->
            if (i > 0) { val s0 = sb.length; sb.append("  "); sb.setSpan(android.text.style.AbsoluteSizeSpan(V092.px(context, 24f), false), s0, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            val k0 = sb.length; sb.append(key); sb.setSpan(KeySpan(context, 24f), k0, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val a0 = sb.length; sb.append(" " + a)
            sb.setSpan(android.text.style.TypefaceSpan(reg), a0, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(android.text.style.AbsoluteSizeSpan(V092.px(context, 24f), false), a0, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(android.text.style.ForegroundColorSpan(V092.W80), a0, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (false) add("", bold != null)
        return sb
    }

    /** Esquina vecina según la flecha pulsada (izq./der. cambian de lado, arriba/abajo de altura). */
    fun neighbour(keyLeft: Boolean, keyRight: Boolean, keyUp: Boolean, keyDown: Boolean): Int {
        var c = corner
        if (keyLeft && c % 2 == 1) c -= 1
        if (keyRight && c % 2 == 0) c += 1
        if (keyUp && c >= 2) c -= 2
        if (keyDown && c < 2) c += 2
        return c
    }
}
