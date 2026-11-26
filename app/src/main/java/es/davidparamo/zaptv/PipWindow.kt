package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/**
 * Ventana PiP (imagen en imagen): marco con borde y sombra, 320×180 dp de vídeo, en una de las 4 esquinas.
 * El vídeo es un TvView (IPTV) o un SurfaceView seguro (OTT) con setZOrderMediaOverlay(true): queda encima del vídeo
 * principal y debajo de la interfaz. El marco NO tiene relleno sobre el vídeo (solo trazos exteriores) para no tapar
 * el plano de vídeo; la "sombra" son anillos semitransparentes alrededor (una sombra por elevación se pintaría
 * también encima del vídeo, que es transparente para la ventana).
 * Animaciones: entrada escala 0,88→1 + marco en fundido (180 ms, desaceleración); cambio de esquina deslizando
 * translationX/Y (180 ms, FOSI). Con API 29+ la superficie sigue a la traslación/escala de la vista.
 * 0.8.22 (fallo del PiP al desplazarlo): con SurfaceView (ventana de vídeo de hardware, PiP con DRM) NO se anima: ni
 * deslizamiento ni escalas (entrada, salida, modo control). Cada fotograma de una animación movía/escalaba la capa de
 * vídeo seguro y el compositor la recolocaba a mitad (vídeo que se queda atrás, negro o error del decodificador).
 * El cambio de esquina es un salto directo. Con TextureView (lo pinta la GPU) se mantiene la animación. Además, el
 * modo control ya no relanza la escala con cada flecha (solo al entrar o salir del modo).
 */
class PipWindow(c: Context, val content: View, title: String, val small: Boolean = false) : FrameLayout(c) {
    /** Talla M 320×180 dp (la de siempre) o S 224×126 dp. */
    val wPx = c.dp(if (small) 224 else 320); val hPx = c.dp(if (small) 126 else 180)
    /** Bisel OPACO alrededor del vídeo (0.8.8): el marco ya no es solo un trazo fino sobre el vídeo principal. */
    private val bezel = c.dp(4)
    private val bezelColor = 0xFF14161B.toInt()
    private val inset = c.dp(6)
    /** Del borde de la ventana al vídeo: sombra (inset) + bisel opaco. */
    private val pad = inset + bezel
    private val frame = View(c)
    private val label = Ui.text(c, title, 11f, Color.WHITE, true).apply {
        setPadding(c.dp(10), c.dp(4), c.dp(10), c.dp(4)); background = Ui.rounded(0x99000000.toInt(), Ui.PILL)
    }
    private val audio = ImageView(c).apply {
        setImageDrawable(c.getDrawable(R.drawable.ic_volume)?.mutate()?.apply { setTint(Color.WHITE) })
        setPadding(c.dp(5), c.dp(5), c.dp(5), c.dp(5)); background = Ui.rounded(0x99000000.toInt(), Ui.PILL); visibility = GONE
    }
    private val hint = Ui.text(c, "", 11f, Color.WHITE, true).apply {
        setPadding(c.dp(12), c.dp(6), c.dp(12), c.dp(6)); background = Ui.rounded(0xCC000000.toInt(), Ui.PILL); visibility = GONE
    }
    /** Radio exterior del borde; el vídeo y el velo usan el interior (exterior − grosor del borde). */
    private val rOut = c.dpf(14f)
    private fun borderPx(focused: Boolean) = context.dp(if (focused) 3 else 1)
    private fun innerRadius(focused: Boolean) = rOut - borderPx(focused)
    /** Velo opaco con "Cargando…" mientras no hay primer fotograma (nunca una ventana negra vacía). */
    private val veil = Ui.text(c, "Cargando…", 11f, 0xB3FFFFFF.toInt(), true).apply {
        gravity = Gravity.CENTER; background = Ui.rounded(0xFF101218.toInt(), rOut - c.dp(4))
    }
    var corner = 1; private set   // 0 arriba-izq. · 1 arriba-der. · 2 abajo-izq. · 3 abajo-der.
    var controlling = false; private set
    /** Vídeo en ventana de hardware (SurfaceView): sin animaciones de posición ni de escala. */
    private val hwVideo = content is android.view.SurfaceView

    init {
        clipChildren = false; clipToPadding = false
        addView(content, LayoutParams(wPx, hPx).apply { setMargins(pad, pad, pad, pad) })
        // 0.8.8: SIN radio en la capa del vídeo (SurfaceControl.setCornerRadius). Ese radio obligaba a SurfaceFlinger a
        // componer por GPU (composición CLIENT) mientras había PiP: el vídeo del PiP se mezclaba con el principal (se veía
        // "transparente") y toda la interfaz cambiaba de color. Ahora el vídeo es un rectángulo opaco que va por el plano
        // hardware y las esquinas redondeadas las pinta la propia interfaz: unas máscaras del color del bisel encima.
        addView(veil, LayoutParams(wPx, hPx).apply { setMargins(pad, pad, pad, pad) })
        addView(CornerMask(c), LayoutParams(wPx, hPx).apply { setMargins(pad, pad, pad, pad) })
        frame.background = frameDrawable(false)
        addView(frame, LayoutParams(wPx + 2 * pad, hPx + 2 * pad))
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply { setMargins(pad + c.dp(8), 0, 0, pad + c.dp(8)) })
        addView(audio, LayoutParams(c.dp(26), c.dp(26), Gravity.TOP or Gravity.END).apply { setMargins(0, pad + c.dp(8), pad + c.dp(8), 0) })
        val hintLp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        hintLp.topMargin = hPx + 2 * pad + c.dp(8)
        addView(hint, hintLp)
    }

    /**
     * Radio del vídeo en su propia capa: 1) SurfaceView.setCornerRadius (API 31+, oculta pero sin restricción en el
     * aparato) o 2) SurfaceControl.Transaction.setCornerRadius sobre SurfaceView.getSurfaceControl() (API 29+). Ambas
     * recortan en SurfaceFlinger, así que valen también para superficies seguras (Widevine) sin TextureView.
     */
    /** Esquinas del vídeo pintadas por la interfaz (encima del agujero del SurfaceView): fuera del rectángulo redondeado
     *  interior se rellena con el color del bisel, así el vídeo se ve con esquinas redondas sin tocar su capa. */
    private inner class CornerMask(c: Context) : View(c) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = bezelColor }
        private val path = android.graphics.Path()
        override fun onDraw(cv: android.graphics.Canvas) {
            val r = (rOut - bezel).coerceAtLeast(2f)
            path.reset(); path.fillType = android.graphics.Path.FillType.EVEN_ODD
            path.addRect(0f, 0f, width.toFloat(), height.toFloat(), android.graphics.Path.Direction.CW)
            path.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, android.graphics.Path.Direction.CW)
            cv.drawPath(path, paint)
        }
    }

    @Suppress("unused")
    private fun applyVideoRadius() {
        val sv = content as? android.view.SurfaceView ?: return
        val r = innerRadius(controlling)
        // Android 14 bloquea por reflexión normal las API ocultas (NoSuchMethodException en 0.8.5): HiddenApiBypass.
        // Se aplican las dos: la de SurfaceView (persistente en sus transacciones) y la de la capa directamente.
        val ok = ArrayList<String>()
        val err = ArrayList<String>()
        try { org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(android.view.SurfaceView::class.java, sv, "setCornerRadius", r); ok += "SurfaceView" }
        catch (e: Throwable) { err += "SurfaceView ${e.javaClass.simpleName}: ${e.message}" }
        try {
            val sc = sv.surfaceControl
            if (sc != null && sc.isValid) {
                val t = android.view.SurfaceControl.Transaction()
                org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(android.view.SurfaceControl.Transaction::class.java, t, "setCornerRadius", sc, r)
                t.apply(); ok += "SurfaceControl"
            }
        } catch (e: Throwable) { err += "SurfaceControl ${e.javaClass.simpleName}: ${e.message}" }
        val how = if (ok.isNotEmpty()) ok.joinToString("+") + " (ocultas)" else "ninguno (${err.joinToString(" / ")})"
        if (how != lastRadiusHow) { lastRadiusHow = how; android.util.Log.i("ZapTV-PIP", "radio del vídeo ${r} px vía $how") }
    }
    private var lastRadiusHow = ""

    private fun frameDrawable(focused: Boolean): LayerDrawable {
        val c = context
        val r = rOut
        // anillos de "sombra" (exteriores al vídeo) + borde; sin relleno
        // sombra suave exterior + bisel opaco (tapa el borde del vídeo bezel px por cada lado) + aro fino o de foco
        val s1 = GradientDrawable().apply { cornerRadius = r + inset; setStroke(inset - c.dp(2), 0x50000000) }
        val bz = GradientDrawable().apply { cornerRadius = r; setStroke(bezel, bezelColor) }
        val ring = GradientDrawable().apply { cornerRadius = r + c.dp(if (focused) 3 else 1); setStroke(c.dp(if (focused) 3 else 1), if (focused) Color.WHITE else 0x59FFFFFF) }
        val ri = inset - c.dp(if (focused) 3 else 1)
        return LayerDrawable(arrayOf(s1, bz, ring)).apply {
            setLayerInset(1, inset, inset, inset, inset)
            setLayerInset(2, ri, ri, ri, ri)
        }
    }

    fun setLoading(on: Boolean) {
        veil.animate().cancel()
        if (on) { veil.visibility = VISIBLE; veil.alpha = 1f }
        else veil.animate().alpha(0f).setStartDelay(0).setDuration(160).withEndAction { veil.visibility = GONE }.start()
    }

    fun setTitle(t: String) { label.text = t }
    fun setAudio(on: Boolean) { audio.visibility = if (on) VISIBLE else GONE }

    private fun target(parentW: Int, parentH: Int, k: Int): Pair<Float, Float> {
        val m = context.dp(42); val mt = context.dp(64)
        val totalW = wPx + 2 * pad; val totalH = hPx + 2 * pad
        val x = if (k % 2 == 0) m else parentW - totalW - m
        val y = if (k < 2) mt else parentH - totalH - context.dp(56)
        return x.toFloat() to y.toFloat()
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

    /** Entrada: escala + fundido del marco y la etiqueta. */
    fun enter() {
        pivotX = (wPx / 2 + pad).toFloat(); pivotY = (hPx / 2 + pad).toFloat()
        if (!hwVideo) {
            scaleX = 0.88f; scaleY = 0.88f
            animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(180).setInterpolator(Ui.DECEL).start()
        }
        Ui.stagger(listOf(frame, label), dxDp = 0f, dyDp = 6f, stepMs = 30, ms = 160)
    }

    /** Salida: escala hacia abajo rápida (140 ms) y [end]. */
    fun exit(end: () -> Unit) {
        animate().cancel()
        if (hwVideo) { end(); return }
        animate().scaleX(0.86f).scaleY(0.86f).setStartDelay(0).setDuration(140).setInterpolator(Ui.FOSI).withEndAction(end).start()
    }

    /** Modo control (flechas mueven, OK intercambia, Atrás cierra): borde blanco y una pista de teclas. */
    fun setControl(on: Boolean) {
        if (controlling == on) return
        controlling = on
        frame.background = frameDrawable(on)
        if (on) {
            // 0.8.22: el mando Orange no tiene INFO: la talla se cambia con OK largo (o en Opciones > Tamaño del PiP)
            hint.text = "Flechas: mover · OK: intercambiar · OK largo: tamaño · Atrás: cerrar"
            hint.visibility = VISIBLE; hint.alpha = 0f; hint.translationY = -context.dpf(6f)
            hint.animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(160).setInterpolator(Ui.DECEL).start()
            if (!hwVideo) animate().scaleX(1.04f).scaleY(1.04f).setStartDelay(0).setDuration(180).setInterpolator(Ui.BOUNCE).start()
        } else {
            hint.animate().alpha(0f).setStartDelay(0).setDuration(120).withEndAction { hint.visibility = GONE }.start()
            if (!hwVideo) animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(150).setInterpolator(Ui.FOSI).start()
        }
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
