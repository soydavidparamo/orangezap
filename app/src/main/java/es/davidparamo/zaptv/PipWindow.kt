package es.davidparamo.zaptv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * Ventana PiP (imagen en imagen), 320×180 dp de vídeo, en una de las 4 esquinas.
 * El vídeo es un TvView (IPTV) o un SurfaceView seguro (OTT) con setZOrderMediaOverlay(true): queda encima del vídeo
 * principal y debajo de la interfaz. Nada de la interfaz se pinta sobre el rectángulo del vídeo (solo sus esquinas).
 * 0.8.22: con SurfaceView (ventana de vídeo de hardware, PiP con DRM) la ventana NO se anima (ni desliza ni escala): el
 * compositor recolocaba la capa de vídeo seguro a mitad de animación. Los saltos de posición son directos.
 *
 * 0.8.23: aspecto y animación EXACTOS del prototipo de David (Figma y0Ke8OA8ASO40F2dMqZZQ7, página 49:374, flujo desde
 * 140:1299). Diseño a 1920×1080 px = 960×540 dp (1 dp = 2 px):
 *  · Ventana 656×376 px (328×188 dp): relleno #14161B, 8 px (4 dp) hasta el vídeo 640×360 (radio 20 px = 10 dp),
 *    sombra paralela 0/0, desenfoque 12 px, extensión 4 px, negro 31 %. Borde EXTERIOR:
 *      enfocado / cargando (6.1A, 6.1B): 6 px (3 dp) blanco 100 %, radio 28 px (14 dp);
 *      sobre el directo (6.2A, 6.2B): 2 px (1 dp) blanco 35 %, radio 24 px (12 dp).
 *  · Velo «Cargando…» #101218, Inter Bold 22 px (11 sp) blanco 70 %. Audio: círculo 52 px negro 60 %, icono 32 px,
 *    a 24 px del borde superior y derecho.
 *  · Detrás de la ventana, tres paneles de 656×267 px (328×133,5 dp) que asoman por arriba y por abajo:
 *      «Nombre del canal» negro 60 %, Inter Bold 20 px (10 sp) blanco, relleno 20/8 px;
 *      «Nombre del programa» blanco 100 %, Inter Bold 20 px negro, relleno 20/8 px (encima del anterior);
 *      teclas: negro 60 %, radio 16 px, texto blanco 20 px abajo (y = 232 px), relleno 20 px.
 *  · Prototipo: 6.1A →(0,8 s)→ 6.1B →(2,4 s)→ 6.2A →(2 s)→ 6.2B, todo Smart Animate «Ease in and out back» 500 ms.
 *    En la app 6.1A/6.1B es «cargando» y el paso a 6.2A llega con la primera imagen (velo fuera); 6.2B, 2 s después.
 */
class PipWindow(c: Context, val content: View, title: String, val small: Boolean = false) : FrameLayout(c) {
    /** Talla M 320×180 dp (la de siempre, la del Figma) o S 224×126 dp. */
    val wPx = c.dp(if (small) 224 else 320); val hPx = c.dp(if (small) 126 else 180)
    /**
     * 0.8.23: el Figma solo dibuja la talla M (320×180 dp). La S (224×126 dp) es la misma especificación escalada ×0,7
     * (224/320): ventana, relleno, bordes, radios, sombra, paneles, desplazamientos y textos. Misma animación y tiempos.
     */
    private val sc = if (small) 224f / 320f else 1f
    /** px del Figma (1920×1080) → px del aparato, con la escala de la talla. */
    private fun fx(px: Float): Float = px * context.resources.displayMetrics.density / 2f * sc
    private fun fi(px: Float): Int = (fx(px) + 0.5f).toInt()
    /**
     * 0.8.23 (David: «no se lee»): textos y franjas de canal/programa/teclas SIN escalar en ninguna talla: tamaños del
     * Figma (Inter Bold 20 px = 10 sp; teclas 22/20 px) y sus rellenos/desplazamientos respecto al borde de la ventana.
     * Solo la ventana (vídeo, relleno, borde, radio, sombra, audio) cambia con la talla.
     */
    private fun tx(px: Float): Float = px * context.resources.displayMetrics.density / 2f
    private fun ti(px: Float): Int = (tx(px) + 0.5f).toInt()
    /** Relleno de la ventana hasta el vídeo: 8 px = 4 dp. */
    private val bezel = fi(8f)
    private val bezelColor = 0xFF14161B.toInt()
    /** Margen de la vista hasta el borde de la ventana (cabe el borde exterior de 3 dp + la sombra). */
    private val inset = fi(12f)
    private val pad = inset + bezel
    private val winW = wPx + 2 * bezel; private val winH = hPx + 2 * bezel
    private val totalW = wPx + 2 * pad; private val totalH = hPx + 2 * pad
    private val frame = WindowFrame(c)
    private val audio = ImageView(c).apply {
        setImageDrawable(c.getDrawable(R.drawable.ic_volume)?.mutate()?.apply { setTint(Color.WHITE) })
        val ap = fi(10f); setPadding(ap, ap, ap, ap); background = Ui.rounded(0x99000000.toInt(), Ui.PILL); visibility = GONE
    }
    // paneles detrás de la ventana (cada caja recorta en el borde de la ventana: nunca se pintan sobre el vídeo)
    private val panelH = ti(267f)
    /** Paneles de canal y programa: esquinas superiores 16 px (las inferiores, 100 px, quedan tapadas por la ventana). */
    private fun topRounded(color: Int) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color); val r = tx(16f); val b = tx(100f); cornerRadii = floatArrayOf(r, r, r, r, b, b, b, b)
    }
    // 0.8.25 (B20): textos más grandes que el Figma 20 px (10 sp), que en la tele no se leían; si no caben, ticker (B21)
    private val chTitle = Ui.text(c, title, 14f, Color.WHITE, true).apply {
        maxLines = 1; includeFontPadding = false; setPadding(ti(20f), ti(10f), ti(20f), ti(10f)); background = topRounded(0x99000000.toInt())
        gravity = Gravity.TOP or Gravity.START
        setLayerType(LAYER_TYPE_NONE, null)
    }
    private val prog = Ui.text(c, "", 14f, Color.BLACK, true).apply {
        maxLines = 1; includeFontPadding = false
        setPadding(ti(20f), ti(10f), ti(20f), ti(10f)); background = topRounded(Color.WHITE); gravity = Gravity.TOP or Gravity.START
        setLayerType(LAYER_TYPE_NONE, null)
    }
    private val hint = Ui.text(c, "", 13f, Color.WHITE, false).apply {
        setSingleLine(true); includeFontPadding = false; setPadding(ti(20f), 0, ti(20f), ti(10f))
        background = Ui.rounded(0x99000000.toInt(), tx(16f)); gravity = Gravity.BOTTOM or Gravity.START
        setLayerType(LAYER_TYPE_NONE, null)
    }
    /**
     * 0.8.23 (fallo en la tele, foto de David): las cajas recortan ELLAS MISMAS a sus límites. clipChildren=true de una
     * caja solo recorta a cada hijo a SUS propios límites; el recorte de la caja depende del padre, y PipWindow tiene
     * clipChildren=false: los paneles (267 px de alto) se pintaban dentro de la ventana, encima del vídeo.
     */
    /**
     * Caja que recorta a sus límites y además fuera del rectángulo redondeado de la ventana ([winTop] = borde superior
     * de la ventana en coordenadas de la caja): los paneles asoman también por las esquinas redondeadas de la ventana,
     * como en el Figma, pero nunca se pintan dentro de ella (ni encima del vídeo).
     */
    private inner class ClipBox(c: Context, private val winTopOf: (Int) -> Float) : FrameLayout(c) {
        private val path = android.graphics.Path(); private val rr = RectF()
        var radius = 0f
            set(v) { field = v; invalidate() }
        override fun dispatchDraw(canvas: Canvas) {
            canvas.save(); canvas.clipRect(0, 0, width, height)
            val t = winTopOf(height)
            rr.set(0f, t, width.toFloat(), t + winH); path.reset(); path.addRoundRect(rr, radius, radius, android.graphics.Path.Direction.CW)
            canvas.clipOutPath(path)
            super.dispatchDraw(canvas); canvas.restore()
        }
    }
    /** Lo que entra la caja dentro de la ventana (para ver los paneles en sus esquinas): radio máximo, 28 px. */
    private val overlap = fi(28f)
    // «above» acaba [overlap] px dentro de la ventana; «below» empieza [overlap] px antes de su borde inferior
    private val above = ClipBox(c) { h -> (h - overlap).toFloat() }
    private val below = ClipBox(c) { _ -> (overlap - winH).toFloat() }
    /** Velo opaco con "Cargando…" mientras no hay primer fotograma (nunca una ventana negra vacía). */
    private val veil = Ui.text(c, "Cargando…", 11f, 0xB3FFFFFF.toInt(), true).apply {
        gravity = Gravity.CENTER; background = Ui.rounded(0xFF101218.toInt(), fx(20f))
    }
    var corner = 1; private set   // 0 arriba-izq. · 1 arriba-der. · 2 abajo-izq. · 3 abajo-der.
    var controlling = false; private set
    /** Vídeo en ventana de hardware (SurfaceView): sin animaciones de posición ni de escala. */
    private val hwVideo = content is android.view.SurfaceView

    private companion object {
        /** Alto de las cajas que recortan los paneles, en px del Figma (asoman como mucho 83 px arriba y 44 abajo). */
        // 0.8.26 (B25): 110 px para que canal+programa a 14 sp + relleno 20/10 quepan enteros encima de la ventana
        // (el Figma era 88 px pensado para 10 sp). Teclas, 56 px.
        const val ABOVE_H = 110f; const val BELOW_H = 56f
        /** Figma «Ease in and out back» = cubic-bezier(0.7, −0.4, 0.4, 1.4); Smart Animate de 500 ms. */
        val BACK: android.view.animation.Interpolator = android.view.animation.PathInterpolator(0.7f, -0.4f, 0.4f, 1.4f)
        const val MS = 500L
        /** 6.1A → 6.1B: «After delay» 800 ms; 6.2A → 6.2B: 2000 ms. */
        const val T_TITLE = 800L; const val T_HOLD = 2000L
        /**
         * Borde superior de cada panel respecto al borde superior de la ventana, en px del Figma, por estado
         * (6.1A, 6.1B, 6.2A, 6.2B). Canal: 617−622, 578−624, 541−624, 589−592. Programa: 622−622, 638−624, 578−624,
         * 602−592. Teclas: 741−622, 709−624, 777−624, 705−592. Ventana: 622, 624, 624, 592 (sube 32 px al final).
         */
        val TITLE_Y = floatArrayOf(-5f, -46f, -83f, -52f)
        val PROG_Y = floatArrayOf(0f, 14f, -46f, 10f)
        val HINT_Y = floatArrayOf(119f, 85f, 153f, 113f)
        val WIN_Y = floatArrayOf(0f, 2f, 2f, -30f)
    }

    init {
        clipChildren = false; clipToPadding = false
        addView(content, LayoutParams(wPx, hPx).apply { setMargins(pad, pad, pad, pad) })
        // 0.8.8: SIN radio en la capa del vídeo: el vídeo es un rectángulo opaco por el plano de hardware y las esquinas
        // redondeadas (10 dp = 20 px del Figma) las pinta la interfaz encima.
        addView(veil, LayoutParams(wPx, hPx).apply { setMargins(pad, pad, pad, pad) })
        addView(CornerMask(c), LayoutParams(wPx, hPx).apply { setMargins(pad, pad, pad, pad) })
        // paneles por DEBAJO de la ventana (orden del Figma: canal, teclas, programa, ventana)
        // 0.8.26 (B25): alto WRAP, no 267 px. El texto se mide con su relleno; no se pinta a ras ni se recorta la última letra.
        val strip = LayoutParams(winW, LayoutParams.WRAP_CONTENT)
        above.setLayerType(LAYER_TYPE_NONE, null)
        below.setLayerType(LAYER_TYPE_NONE, null)
        above.addView(chTitle, strip)
        above.addView(prog, LayoutParams(winW, LayoutParams.WRAP_CONTENT))
        addView(above, LayoutParams(winW, ti(ABOVE_H) + overlap).apply { leftMargin = inset; topMargin = inset - ti(ABOVE_H) })
        below.addView(hint, LayoutParams(winW, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        addView(below, LayoutParams(winW, ti(BELOW_H) + overlap).apply { leftMargin = inset; topMargin = inset + winH - overlap })
        // marco (sombra + relleno + borde): ocupa la vista más 6 dp por lado para que quepa la sombra
        val sh = c.dp(6)
        addView(frame, LayoutParams(totalW + 2 * sh, totalH + 2 * sh).apply { setMargins(-sh, -sh, -sh, -sh) })
        addView(audio, LayoutParams(fi(52f), fi(52f), Gravity.TOP or Gravity.END).apply { setMargins(0, inset + fi(24f), inset + fi(24f), 0) })
        hint.text = hintText()
        stage(0, false)
    }

    /** Esquinas del vídeo pintadas por la interfaz: fuera del rectángulo redondeado (10 dp) se rellena con #14161B. */
    private inner class CornerMask(c: Context) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bezelColor }
        private val path = android.graphics.Path()
        override fun onDraw(cv: Canvas) {
            val r = fx(20f)
            path.reset(); path.fillType = android.graphics.Path.FillType.EVEN_ODD
            path.addRect(0f, 0f, width.toFloat(), height.toFloat(), android.graphics.Path.Direction.CW)
            path.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, android.graphics.Path.Direction.CW)
            cv.drawPath(path, paint)
        }
    }

    /**
     * Marco de la ventana: sombra (desenfoque 12 px, extensión 4 px, negro 31 %), relleno #14161B y borde exterior. [f]
     * interpola entre «sobre el directo» (0: 1 dp, blanco 35 %, radio 12 dp) y «enfocado» (1: 3 dp, blanco 100 %,
     * radio 14 dp). Recorta fuera el rectángulo del vídeo: no tapa la capa de vídeo.
     */
    private inner class WindowFrame(c: Context) : View(c) {
        var f = 1f
            set(v) {
                field = v; invalidate()
                // las cajas de los paneles siguen el radio de la ventana (24 → 28 px)
                val r = fx(24f + 4f * v.coerceIn(-0.3f, 1.3f)); above.radius = r; below.radius = r
            }
        private val sh = c.dpf(6f) // margen extra de la vista del marco (layout), no del diseño
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bezelColor }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
        // Figma «blur 12» = desviación típica 6 px = 3 dp; radio de Skia = (σ − 0,5) / 0,57735
        private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x4F000000
            val sigma = fx(6f) // desenfoque 12 px = σ 6 px
            maskFilter = android.graphics.BlurMaskFilter(((sigma - 0.5f) / 0.57735f).coerceAtLeast(1f), android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        private val win = RectF(); private val r2 = RectF(); private val vid = RectF()
        init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // BlurMaskFilter solo en software
        override fun onDraw(cv: Canvas) {
            val k = f.coerceIn(-0.3f, 1.3f) // el rebote del «back» se deja pasar un poco, como en el Figma
            // radio 24 → 28 px, borde 2 → 6 px (escalados con la talla)
            val radius = fx(24f + 4f * k)
            val bw = fx(2f + 4f * k).coerceAtLeast(0f)
            val ba = (0.35f + 0.65f * k).coerceIn(0f, 1f)
            win.set(sh + inset, sh + inset, sh + inset + winW, sh + inset + winH)
            vid.set(win.left + bezel, win.top + bezel, win.right - bezel, win.bottom - bezel)
            cv.save()
            cv.clipOutRect(vid)
            // sombra (extensión 2 dp) — Figma pinta la sombra de la ventana fuera de ella
            val spread = fx(4f)
            r2.set(win); r2.inset(-spread, -spread)
            cv.save(); cv.clipOutPath(android.graphics.Path().apply { addRoundRect(win, radius, radius, android.graphics.Path.Direction.CW) })
            cv.drawRoundRect(r2, radius + spread, radius + spread, shadow); cv.restore()
            cv.drawRoundRect(win, radius, radius, fill)
            // borde EXTERIOR: el trazo va centrado en un rectángulo agrandado bw/2
            if (bw > 0f) {
                stroke.strokeWidth = bw; stroke.alpha = (ba * 255).toInt()
                // 0.8.25 (B14): el borde va por DENTRO del rectángulo 656×376, no lo agranda
                r2.set(win); r2.inset(bw / 2f, bw / 2f)
                cv.drawRoundRect(r2, (radius - bw / 2f).coerceAtLeast(0f), (radius - bw / 2f).coerceAtLeast(0f), stroke)
            }
            cv.restore()
        }
    }

    /**
     * Estados del prototipo: 0 = 6.1A cargando, 1 = 6.1B (asoma el canal), 2 = 6.2A cargado (canal, programa y teclas),
     * 3 = 6.2B recogido (la ventana sube 32 px = 16 dp).
     */
    private var stage = -1
    private var loaded = false
    private var stageAt = 0L
    /** La entrada (6.1A → 6.2B) ya terminó: a partir de aquí el modo control despliega (6.2A) y recoge (6.2B). */
    private var introDone = false
    private val toTitle = Runnable { if (stage == 0 && !loaded) stage(1, true) }
    private val toLoaded = Runnable { if (loaded && stage < 2) { stage(2, true); scheduleFold() } }
    // en la entrada se recoge a los 2 s aunque siga el modo control (como el prototipo); después, solo al salir del modo
    private val toFolded = Runnable { if (stage == 2 && (!introDone || !controlling)) { stage(3, true); introDone = true } }
    private var frameAnim: ValueAnimator? = null
    /** Desplazamiento vertical de la ventana en el estado actual (WIN_Y); se suma a la posición de la esquina. */
    private var settleDy = 0f

    private fun stage(s: Int, anim: Boolean) {
        stage = s; stageAt = android.os.SystemClock.uptimeMillis()
        val aboveH = ti(ABOVE_H).toFloat()
        val wy = fx(WIN_Y[s])
        // posición relativa a la ventana; «above» acaba en el borde superior, «below» empieza en el inferior
        val tTitle = aboveH + tx(TITLE_Y[s])
        val tProg = aboveH + tx(PROG_Y[s])
        // teclas: respecto al borde INFERIOR de la ventana (376 px de alto en el Figma)
        val tHint = tx(HINT_Y[s] - 376f) + overlap
        // 6.1A/6.1B: borde blanco 6 px; 6.2: 2 px al 35 % (y blanco si se controla el PiP pasada la entrada)
        val focus = if (s <= 1 || (s == 2 && controlling && introDone)) 1f else 0f
        listOf(chTitle, prog, hint).forEach { it.animate().cancel() }
        frameAnim?.cancel()
        if (!anim) {
            chTitle.translationY = tTitle; prog.translationY = tProg; hint.translationY = tHint; frame.f = focus
            settleDy = wy
            return
        }
        chTitle.animate().translationY(tTitle).setStartDelay(0).setDuration(MS).setInterpolator(BACK).start()
        prog.animate().translationY(tProg).setStartDelay(0).setDuration(MS).setInterpolator(BACK).start()
        hint.animate().translationY(tHint).setStartDelay(0).setDuration(MS).setInterpolator(BACK).start()
        if (frame.f != focus) frameAnim = ValueAnimator.ofFloat(frame.f, focus).apply {
            duration = MS; interpolator = BACK; addUpdateListener { frame.f = it.animatedValue as Float }; start()
        }
        if (wy != settleDy) {
            val delta = wy - settleDy
            settleDy = wy
            // ventana de hardware: salto directo (0.8.22); de GPU (TextureView): Smart Animate con rebote
            if (hwVideo) translationY += delta
            else animate().translationY(translationY + delta).setStartDelay(0).setDuration(MS).setInterpolator(BACK).start()
        }
    }

    private fun scheduleFold() { removeCallbacks(toFolded); postDelayed(toFolded, MS + T_HOLD) }

    fun setLoading(on: Boolean) {
        veil.animate().cancel()
        if (on) { veil.visibility = VISIBLE; veil.alpha = 1f; return }
        // 6.1B → 6.2A (Smart Animate 500 ms): el velo (ausente en 6.2A) se funde mientras salen los paneles
        veil.animate().alpha(0f).setStartDelay(0).setDuration(MS).setInterpolator(BACK).withEndAction { veil.visibility = GONE }.start()
        if (loaded) return
        loaded = true
        // si el canal aún está asomando (6.1B), se espera a que acabe su animación
        val wait = if (stage == 1) (stageAt + MS - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0) else 0L
        removeCallbacks(toTitle); removeCallbacks(toLoaded); postDelayed(toLoaded, wait)
    }

    fun setTitle(t: String) { chTitle.text = t }
    fun setProgram(t: String) { if (prog.text.toString() != t) prog.text = t }
    fun setAudio(on: Boolean) { audio.visibility = if (on) VISIBLE else GONE }

    private fun target(parentW: Int, parentH: Int, k: Int): Pair<Float, Float> {
        // 0.8.25 (B14): márgenes del prototipo, 90 px = 45 dp en las 4 esquinas (antes 42/64/56 dp: la ventana
        // no coincidía con el Figma 656×376 a 90 px del borde).
        val m = fi(90f)
        val x = if (k % 2 == 0) m else parentW - totalW - m
        val y = if (k < 2) m else parentH - totalH - m
        return x.toFloat() to y.toFloat() + settleDy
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
        pivotX = (totalW / 2).toFloat(); pivotY = (totalH / 2).toFloat()
        if (!hwVideo) {
            scaleX = 0.88f; scaleY = 0.88f
            animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(180).setInterpolator(Ui.DECEL).start()
        }
        Ui.stagger(listOf(frame), dxDp = 0f, dyDp = 6f, stepMs = 30, ms = 160)
        // 6.1A → 6.1B a los 0,8 s → 6.2A al tener imagen → 6.2B 2 s después
        loaded = false; introDone = false; settleDy = 0f; stage(0, false)
        removeCallbacks(toTitle); postDelayed(toTitle, T_TITLE)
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
        // 0.8.22: el mando Orange no tiene INFO: la talla se cambia con OK largo. Formato del Figma «OK: Intercambiar | …»
        if (hint.text.isNullOrEmpty()) hint.text = hintText()
        // durante la entrada manda la secuencia del prototipo
        if (!introDone) return
        removeCallbacks(toFolded)
        if (on) stage(2, true) else stage(3, true)
    }

    /**
     * Teclas con el estilo del Figma (140:1315): tecla y separador Inter Bold 22 px (11 sp), acción Inter Regular 20 px
     * (10 sp), blanco; mismo orden y «| » final que el diseño («OK: Intercambiar | Atrás: … | … | »).
     */
    private fun hintText(): CharSequence {
        val sb = android.text.SpannableStringBuilder()
        val bold = Ui.font(context, true); val reg = Ui.font(context, false)
        fun add(t: String, b: Boolean) {
            val st = sb.length; sb.append(t)
            sb.setSpan(android.text.style.TypefaceSpan(if (b) bold else reg), st, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            // 0.8.25 (B20): teclas 28/26 px (14/13 sp), más que los 22/20 px del Figma; si no caben, ticker
            sb.setSpan(android.text.style.AbsoluteSizeSpan(ti(if (b) 28f else 26f), false), st, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        // 0.8.25 (B15): solo Atrás largo cierra el PiP
        val items = listOf("OK" to "Intercambiar", "Atrás largo" to "Cerrar", "OK largo" to "Tamaño")
        items.forEachIndexed { i, (k, a) -> add((if (i > 0) "| " else "") + "$k: ", true); add("$a ", false) }
        add("| ", true)
        return sb
    }

    /** Esquina vecina según la flecha pulsada (izq./der. cambian de lado, arriba/abajo de altura). */
    fun neighbour(keyLeft: Boolean, keyRight: Boolean, keyUp: Boolean, keyDown: Boolean): Int {
        var k = corner
        if (keyLeft && k % 2 == 1) k -= 1
        if (keyRight && k % 2 == 0) k += 1
        if (keyUp && k >= 2) k -= 2
        if (keyDown && k < 2) k += 2
        return k
    }
}
