package es.davidparamo.zaptv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/**
 * Ficha del canal enfocado (Figma "GuideItem" enfocado), DENTRO de la fila justo a la derecha de la tarjeta:
 * imagen del programa · título (máx. 2 líneas con elipsis) · horario · progreso · atajos (favorito, ficha, desde el
 * principio, grabar). El alto se ajusta al contenido, así la hora y el progreso se ven siempre aunque el título ocupe
 * dos líneas. Una instancia por fila: se mueve y se rellena al cambiar el foco (no se crean vistas al navegar).
 * Entrada escalonada por microsecciones (imagen → título → hora → progreso → atajos, 30 ms entre cada una).
 */
class FocusFicha(c: Context, private val actions: BannerActions?, private val onFavChanged: (Channel, Boolean) -> Unit,
                 /** 0.9.3: ancho del Figma (miniguía 3.1: 1015 px con atajos; inicio 1.1: 420 px sin atajos). */
                 private val widthFigPx: Float = 1015f) : LinearLayout(c) {
    private val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0x22FFFFFF) }
    // 0.9.3 (Figma 3.1 / 1.1): título Bold 40 en una línea (ticker si no cabe), horario 28 px blanco 80 % con línea 120 %
    private val title = V092.t(c, "", 40f, V092.TEXT, true).apply { maxLines = 1 }
    private val time = V092.t(c, "", 28f, V092.W80, true, 1.2f).apply { maxLines = 1; setHorizontallyScrolling(true) }
    /** 0.9.3.2 (David «falta los min»): con 420 px (Inicio) la línea partía y «· Quedan N min» caía a una 2.ª línea oculta. */
    private val timePx0 = time.textSize
    private val desc = Ui.text(c, "", 12f, Ui.TEXT_SOFT).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; visibility = GONE; setLineSpacing(0f, 1.1f) }
    private val bar = Ui.Progress(c, 3)
    private val bFav = Ui.Pill(c, "", R.drawable.ic_star_outline)
    private val bPip = Ui.Pill(c, "", R.drawable.ic_pip)
    private val bAudio = Ui.Pill(c, "", R.drawable.ic_audio)
    private val bSubs = Ui.Pill(c, "", R.drawable.ic_subs)
    private val bInfo = Ui.Pill(c, "", R.drawable.ic_info)
    private val bRestart = Ui.Pill(c, "", R.drawable.ic_restart)
    private val bRecord = Ui.Pill(c, "Grabar", R.drawable.ic_record, iconSizeDp = 16)
    private val bU7d = Ui.Pill(c, "", R.drawable.ic_history)
    /** Orden: estrella, PiP, audio, subtítulos y después ficha, desde el principio, últimos 7 días, grabar (pastillas solo-icono). */
    val buttons: List<Ui.Pill> = listOf(bFav, bPip, bAudio, bSubs, bInfo, bRestart, bU7d, bRecord)
    private val btnRow = LinearLayout(c)
    private val texts = LinearLayout(c)
    private val parts: List<View>
    private var token = 0
    private val ui = Handler(Looper.getMainLooper())
    private var pendingImg: Runnable? = null
    private var ch: Channel? = null
    private var now: Program? = null
    var inButtons = false; private set
    /** 0.9.3: atajos visibles (miniguía con foco en la tarjeta); en el inicio sin foco en la fila solo título, hora y progreso. */
    var showButtons = true

    init {
        orientation = HORIZONTAL
        gravity = Gravity.TOP
        isFocusable = false
        clipChildren = false; clipToPadding = false
        // 0.9.3 (Figma 3.1 «Ficha del canal enfocado», 1.1 «Programa en emisión»): sin imagen; título, horario, progreso
        // 420×6 px y, en la miniguía, atajos v092 de 64 px (solo icono 92 px, hueco 20 px); hueco vertical 8 px
        val px = { v: Float -> V092.px(c, v) }
        texts.orientation = VERTICAL
        texts.clipChildren = false; texts.clipToPadding = false
        texts.addView(title, LayoutParams(LayoutParams.MATCH_PARENT, px(48f)))
        texts.addView(time, LayoutParams(LayoutParams.WRAP_CONTENT, px(if (widthFigPx < 1015f) 34f else 36f)).apply { topMargin = px(8f) }) // Figma: 34 px en el inicio (1.1), 36 en la miniguía (3.1)
        texts.addView(desc, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = px(8f) })
        texts.addView(bar, LayoutParams(px(420f), px(6f)).apply { topMargin = px(8f) })
        btnRow.orientation = HORIZONTAL; btnRow.clipChildren = false; btnRow.clipToPadding = false
        listOf(bAudio, bSubs).forEach { it.visibility = GONE } // Figma 3.1: estrella, PiP, ficha, desde el principio, 7 días, grabar
        listOf(bFav, bPip, bInfo, bRestart, bU7d, bRecord).forEachIndexed { i, b ->
            b.isFocusable = false
            if (b === bRecord) { b.textSize = 14f; b.compoundDrawablePadding = c.dp(7) } else { b.minWidth = px(92f); b.minimumWidth = px(92f) }
            b.setPadding(c.dp(14), 0, c.dp(16), 0)
            btnRow.addView(b, LayoutParams(LayoutParams.WRAP_CONTENT, px(64f)).apply { if (i > 0) leftMargin = px(20f) })
        }
        listOf(bAudio, bSubs).forEach { btnRow.addView(it, LayoutParams(0, 0)) }
        texts.addView(btnRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = px(8f + 6f + 8f) })
        addView(texts, LayoutParams(px(widthFigPx), LayoutParams.WRAP_CONTENT))
        parts = listOf(img, title, time, bar, btnRow)
        bFav.onPress {
            val c0 = ch ?: return@onPress
            val v = ChannelStore.toggleFavorite(context, c0.id)
            setFav(v); onFavChanged(c0, v)
        }
        bInfo.onPress { toggleDesc() }
        bPip.onPress { ch?.let { actions?.pip(it) } }
        bAudio.onPress { ch?.let { actions?.audio(it) } }
        bSubs.onPress { ch?.let { actions?.subtitles(it) } }
        bRestart.onPress { val c0 = ch; val p = now; if (c0 != null && p != null) actions?.restart(c0, p) }
        bRecord.onPress { val c0 = ch; val p = now; if (c0 != null && p != null) actions?.record(c0, p) }
        bU7d.onPress { ch?.let { actions?.catchup(it) } }
        if (actions == null) listOf(bPip, bAudio, bSubs, bRestart, bU7d, bRecord).forEach { it.visibility = GONE }
    }

    fun refreshStates() { ch?.let { ActiveStates.apply(actions, it, bPip, bAudio, bSubs) } }

    private fun setFav(v: Boolean) { bFav.setIconRes(if (v) R.drawable.ic_star_filled else R.drawable.ic_star_outline) }

    private fun toggleDesc() {
        val c0 = ch ?: return; val p = now ?: return
        if (desc.visibility == VISIBLE) { desc.visibility = GONE; time.visibility = VISIBLE; title.maxLines = 2; return }
        title.maxLines = 1; time.visibility = GONE
        desc.text = p.desc ?: "Cargando sinopsis…"; desc.visibility = VISIBLE
        Ui.fadeIn(desc, 6f, 150)
        if (p.desc == null) { val t = token; EpgDetails.complete(context, c0.id, p) { full -> if (t == token) { now = full; desc.text = full.desc ?: "Sin sinopsis para este programa." } } }
    }

    /** Rellena con el programa en emisión; la imagen (1280×720 del CDN, decodificada a 640) llega con 120 ms de retardo. */
    fun bind(channel: Channel, animate: Boolean) {
        val t = ++token
        ch = channel
        val p = if (channel.usable) EpgStore.nowNext(context, channel.id).first else null
        now = p
        title.text = p?.title ?: if (channel.usable) channel.name else "Falta el id de este canal"
        title.maxLines = 1; desc.visibility = GONE; time.visibility = VISIBLE
        bRecord.requiresAccount = !OrangeAccount.configured(context)
        // 0.9.3 (Figma 3.1): «15:45 – 19:00 · Quedan 2 h 01 min» (Bold 28 blanco 80 %, «Quedan» en regular)
        time.text = p?.let {
            val sb = android.text.SpannableStringBuilder("${Ui.hm(it.startMs)} – ${Ui.hm(it.endMs)}")
            val nowMs = System.currentTimeMillis()
            if (nowMs in it.startMs until it.endMs) {
                val left = ((it.endMs - nowMs) / 60_000L).coerceAtLeast(0)
                sb.append(" · ")
                val s0 = sb.length; sb.append("Quedan")
                sb.setSpan(android.text.style.TypefaceSpan(Ui.font(context, false)), s0, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.append(" " + (if (left >= 60) "${left / 60} h %02d min".format(left % 60) else "$left min"))
            }
            sb
        } ?: "Guía no disponible"
        time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, timePx0)
        run { val avail = widthPx().toFloat(); val w = time.paint.measureText(time.text.toString()); if (w > avail) time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, timePx0 * avail / w * 0.97f) }
        bar.visibility = if (p != null) VISIBLE else INVISIBLE
        bar.set(Ui.progressOf(p), animate = animate, delayMs = 90)
        setFav(ChannelStore.isFavorite(context, channel.id))
        bInfo.enabledAction = p != null
        val act = actions
        bPip.enabledAction = act != null && act.canPip(channel)
        bAudio.enabledAction = channel.usable; bSubs.enabledAction = channel.usable
        bRestart.enabledAction = p != null && act != null && act.canRestart(channel, p)
        bRecord.enabledAction = p != null && p.endMs > System.currentTimeMillis() // 0.9.1.2: sin cuenta, el aviso sale al pulsar
        bU7d.enabledAction = act != null && act.canCatchup(channel)
        ActiveStates.apply(act, channel, bPip, bAudio, bSubs)
        if (!inButtons) buttons.forEach { it.isFocusable = false }
        btnRow.visibility = if (showButtons) VISIBLE else GONE
        img.setImageDrawable(null)
        pendingImg?.let { ui.removeCallbacks(it) }
        val url = p?.image?.let { Ui.programImage(context, it) } ?: ChannelStore.resolveImage(context, channel.logo)
        val r = Runnable { ImageCache.get(context, url, 640) { b -> if (t == token && b != null) { img.setImageBitmap(b); img.alpha = 0f; img.animate().alpha(1f).setStartDelay(0).setDuration(120).start() } } }
        pendingImg = r
        ui.postDelayed(r, 120)
        if (animate) Ui.stagger(parts, dxDp = 12f, dyDp = 0f, stepMs = 30, ms = 160) else Ui.settle(parts)
    }

    fun enterButtons(): Boolean {
        val first = buttons.firstOrNull { it.visibility == VISIBLE && it.enabledAction } ?: return false
        inButtons = true
        buttons.forEach { it.isFocusable = it.visibility == VISIBLE && it.enabledAction }
        first.requestFocus()
        return true
    }

    fun leaveButtons() { inButtons = false; buttons.forEach { it.isFocusable = false } }

    fun focusedButtonIndex() = buttons.indexOfFirst { it.isFocused }

    fun widthPx() = V092.px(context, widthFigPx)

    companion object { /** 8 pastillas de 32 dp + 7 huecos de 4 dp = 284 dp. */ const val TEXT_DP = 284 }
}

/**
 * Fila horizontal de tarjetas de canal con la ficha del enfocado (barra de zapping y miniguía). Bajo la tarjeta enfocada
 * aparece la pastilla "número + nombre del canal". Las tarjetas se crean una vez y se reutilizan mientras la fila exista;
 * los logos se cargan solo para las visibles y próximas.
 *
 * Navegación (0.8.2): en la tarjeta, IZQ. = canal anterior y DER. (o INFO/verde) = atajos de la ficha abierta a su
 * derecha (estrella, ficha, desde el principio, grabar). En los atajos IZQ./DER. se mueven, OK activa, IZQ. desde el
 * primero, ARRIBA o ATRÁS vuelven a la tarjeta y DER. desde el último pasa al canal siguiente. Mantener DER. pulsada
 * recorre canales seguidos. ABAJO = fila/botones de abajo. Scroll interpolado de 180 ms, cancelable.
 */
class CardRow(
    c: Context,
    private val channels: List<Channel>,
    private val showNumber: Boolean,
    private val radiusDp: Float,
    private val safeLeftPx: Int,
    private val onPick: (Channel) -> Unit,
    private val onFocusIdx: (Int) -> Unit = {},
    actions: BannerActions? = null,
    onFavChanged: (Channel, Boolean) -> Unit = { _, _ -> },
    /** Miniguía sobre el directo: DERECHA desde la tarjeta entra en los atajos. Pantalla 01: solo ABAJO entra. */
    private val rightEntersButtons: Boolean = true,
    /** 0.9.3 (Figma 3.1): nombre bajo la tarjeta «8 · Telemadrid» Bold 27 (miniguía); false = número en círculo (inicio 1.1). */
    private val dotName: Boolean = false,
    fichaWidthFigPx: Float = 1015f,
    /** 0.9.3: ficha del canal en directo aunque la fila no tenga el foco (inicio). */
    private val liveFicha: Boolean = false,
) : FrameLayout(c) {
    private val m = CardMetrics.of(c)
    private val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
    // 0.8.23 (foto de David, tarjeta «2 · La 2» cortada con una línea a la izquierda): el recorte iba 12 dp antes del margen
    // y el hueco entre tarjetas es de 10 dp: asomaban 2 dp de la tarjeta anterior. 8 dp bastan para la escala 1,12 del foco.
    val scroll = ManualScrollView(c, safeLeftPx, c.dp(8))
    private val ficha = FocusFicha(c, actions, onFavChanged, fichaWidthFigPx)
    val cards = ArrayList<ChannelCard>()
    private val labels = ArrayList<View>()
    private var fichaAt = -1
    var focusedIdx = -1; private set
    private var lastFocusAt = 0L
    /** Scroll interpolado reutilizable (un único animador; sin objetos nuevos por pulsación). */
    private val scroller = ValueAnimator().apply {
        duration = 180; interpolator = Ui.FOSI
        addUpdateListener { scroll.scrollTo(it.animatedValue as Int, 0) }
    }
    var liveId: String? = null
        set(v) {
            field = v; cards.forEach { it.setLive(it.channel.id == v) }
            // 0.9.2.1 (Figma 257-521): el canal actual lleva siempre su número en círculo y su nombre bajo la tarjeta
            cards.forEachIndexed { i, cd -> if (cd.channel.id == v) labels.getOrNull(i)?.visibility = VISIBLE else if (i != focusedIdx) hideLabel(i) }
            showLiveFicha()
        }
    val inButtons get() = ficha.inButtons

    private val focusWatcher = ViewTreeObserver.OnGlobalFocusChangeListener { _, newFocus ->
        if (ficha.inButtons && (newFocus == null || newFocus !in ficha.buttons)) ficha.leaveButtons()
        // 0.8.25 (B12): al salir de la fila (pestaña Recientes, otra fila…) se quita la ficha; si no, deja un hueco
        if (newFocus != null && !containsDesc(newFocus) && fichaAt >= 0) { hideFicha(); showLiveFicha() }
    }

    /**
     * 0.9.3 (Figma 1.1 Inicio, 257-521): sin foco en la fila, la ficha (título, hora y progreso, sin atajos) acompaña al
     * canal que se está viendo, a la derecha de su tarjeta.
     */
    fun showLiveFicha() {
        if (!liveFicha || hasFocus()) return
        val i = cards.indexOfFirst { it.channel.id == liveId }
        if (i < 0) { if (fichaAt >= 0) hideFicha(); return }
        ficha.showButtons = true
        if (fichaAt != i) {
            (ficha.parent as? LinearLayout)?.removeView(ficha)
            row.addView(ficha, i + 1, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = m.gap })
            fichaAt = i
        }
        ficha.showButtons = false
        ficha.bind(channels[i], animate = false)
    }
    private fun containsDesc(v: View): Boolean { var p: Any? = v; while (p is View) { if (p === this) return true; p = p.parent }; return false }
    private fun hideFicha() {
        (ficha.parent as? LinearLayout)?.removeView(ficha)
        fichaAt = -1
    }

    init {
        clipChildren = false
        scroll.setPadding(safeLeftPx - c.dp(12), c.dp(2), 0, c.dp(2))
        row.setPadding(c.dp(12), c.dp(12), m.step * 2, c.dp(4)) // holgura para la escala 1,12 y la sombra del foco
        scroll.addView(row)
        channels.forEachIndexed { i, ch ->
            val card = ChannelCard(c, ch, showNumber, radiusDp)
            card.onFocused = { _, f -> if (f) focus(i) else hideLabel(i) }
            card.setOnClickListener { Ui.press(card); onPick(ch) }
            val label = nameLabel(ch)
            val col = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
                addView(card, LinearLayout.LayoutParams(m.w, m.h))
                // 0.8.26 (B23): ancho FIJO de la tarjeta. WRAP_CONTENT + INVISIBLE dejaba el hueco
                // del nombre largo («Neox 28 HD» cabía, «Paramount Network» no: ocupaba más que la tarjeta).
                if (dotName) {
                    // 0.9.3 (Figma 3.1): la tarjeta enfocada crece hacia la derecha y abajo (218×122) y el nombre va 10 px debajo
                    card.pivotX = 0f; card.pivotY = 0f
                    addView(label, LinearLayout.LayoutParams(m.w, V092.px(c, 33f)).apply { topMargin = V092.px(c, 23f) })
                } else addView(label, LinearLayout.LayoutParams(m.w, V092.px(c, 41f)).apply { gravity = Gravity.CENTER_HORIZONTAL }) // Figma 1.1 «Nombre»: 41 px de alto justo bajo la tarjeta (y 921)
            }
            row.addView(col, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = m.gap })
            cards += card; labels += label
        }
        Ui.unclip(row)
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        scroll.onScrolled = { loadVisible() }
        post { loadVisible() }
    }

    /**
     * Entrada de las tarjetas visibles una a una (columna = tarjeta + etiqueta; la tarjeta conserva su propio alfa de
     * foco): 12 dp desde la derecha + alfa, 25 ms entre tarjetas, 160 ms con desaceleración. Solo las que se ven.
     */
    fun animateCards(baseDelayMs: Long = 0) {
        Ui.afterLayout(scroll) {
            val l = scroll.scrollX; val r = l + scroll.width
            val dx = context.dpf(12f)
            var i = 0
            for (k in 0 until row.childCount) {
                val v = row.getChildAt(k)
                // 0.8.25 (B12): la ficha no se anima (no es una tarjeta). Las que quedan fuera de pantalla
                // se dejan a alfa 1: una pasada anterior (o el foco que inserta la ficha y desplaza la fila)
                // podía dejar una columna a alfa 0 = hueco del tamaño de una tarjeta.
                if (v === ficha) continue
                if (v.right < l || v.left > r) { v.animate().cancel(); v.alpha = 1f; v.translationX = 0f; continue }
                v.animate().cancel()
                v.alpha = 0f; v.translationX = dx
                v.animate().alpha(1f).translationX(0f).setStartDelay(baseDelayMs + i * 25L).setDuration(160).setInterpolator(Ui.DECEL).start()
                i++
            }
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); viewTreeObserver.addOnGlobalFocusChangeListener(focusWatcher) }
    override fun onDetachedFromWindow() { viewTreeObserver.removeOnGlobalFocusChangeListener(focusWatcher); scroller.cancel(); super.onDetachedFromWindow() }

    private fun nameLabel(ch: Channel): View {
        val c = context
        if (dotName) return LinearLayout(c).apply {
            gravity = Gravity.CENTER_HORIZONTAL; visibility = INVISIBLE
            addView(V092.t(c, (ch.lcn?.let { "$it · " } ?: "") + ch.name, 27f, V092.TEXT, true).apply { maxLines = 1 }, LinearLayout.LayoutParams(-2, -2))
        }
        return LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = INVISIBLE
            // 0.8.9: sin el número en círculo junto al nombre (se cortaba); el número queda solo bajo el logo
            // 0.8.26 (B23): el nombre no ensancha la columna (elipsis o ticker dentro de m.w)
            gravity = Gravity.CENTER
            setPadding(0, V092.px(c, 8f), 0, 0) // Figma: 8 px arriba; el contenido (24 + 8 + nombre) va centrado en la caja de 195 px
            // 0.9.2.1 (Figma 257-521 GuideItem «Nombre»): número en círculo blanco 15 % + nombre Bold 26,88 px, hueco 8 px
            ch.lcn?.let { n ->
                addView(V092.t(c, n.toString(), 24f, 0xCCFFFFFF.toInt(), true).apply {
                    gravity = Gravity.CENTER; background = V092.pill(0x26FFFFFF)
                    minWidth = V092.px(c, 24f); minHeight = V092.px(c, 24f); setPadding(V092.px(c, 2f), 0, V092.px(c, 2f), 0); includeFontPadding = false // Figma «Frame 4»: círculo de 24 px
                }, LinearLayout.LayoutParams(-2, V092.px(c, 24f)).apply { rightMargin = V092.px(c, 8f) })
            }
            addView(Ui.text(c, ch.name, 13.44f, Color.WHITE, true).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun hideLabel(i: Int) {
        if (dotName) labels.getOrNull(i)?.let { l -> if (l.layoutParams.width != m.w) { l.layoutParams.width = m.w; l.requestLayout() } }
        if (cards.getOrNull(i)?.channel?.id == liveId) return; labels.getOrNull(i)?.let { it.animate().cancel(); it.visibility = INVISIBLE }
    }

    private fun focus(i: Int) {
        val t = android.os.SystemClock.uptimeMillis()
        // pulsación rápida (mantener el D-pad): sin entradas escalonadas, solo el estado final; así nunca se espera
        val fast = t - lastFocusAt < 140
        lastFocusAt = t
        focusedIdx = i
        onFocusIdx(i)
        labels[i].visibility = VISIBLE
        if (dotName) { val fw = Math.round(m.w * 1.12f); if (labels[i].layoutParams.width != fw) { labels[i].layoutParams.width = fw; labels[i].requestLayout() } }
        if (fast) Ui.settle(listOf(labels[i])) else Ui.fadeIn(labels[i], 4f, 140)
        if (fichaAt != i) {
            (ficha.parent as? LinearLayout)?.removeView(ficha)
            row.addView(ficha, i + 1, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = if (dotName) m.gap else context.dp(16) + m.gap })
            fichaAt = i
        }
        ficha.bind(channels[i], animate = !fast)
        post { ensureVisible(i) }
        loadVisible()
    }

    /** Desplazamiento mínimo e interpolado para que la tarjeta enfocada y su ficha queden dentro de la pantalla. */
    private fun ensureVisible(i: Int) {
        val col = cards[i].parent as View
        val left = col.left - context.dp(12)
        val right = col.right + ficha.widthPx()
        val w = scroll.width
        val sx = if (scroller.isRunning) (scroller.animatedValue as Int) else scroll.scrollX
        val viewL = sx; val viewR = sx + w - safeLeftPx
        val target = when {
            left < viewL -> left
            // 0.8.23: hacia la derecha, se ajusta a tarjetas enteras: la primera visible empieza justo en el margen (antes
            // quedaba media tarjeta cortada por el recorte, con el logo y el nombre partidos)
            right > viewR -> { val t = right - (w - safeLeftPx); val st = m.step; ((t + st - 1) / st) * st }
            else -> return
        }.coerceAtLeast(0)
        scroller.cancel()
        scroller.setIntValues(scroll.scrollX, target)
        scroller.start()
    }

    private fun loadVisible() {
        val sx = scroll.scrollX
        val first = (sx / m.step - 1).coerceAtLeast(0)
        for (k in first until minOf(cards.size, first + CardMetrics.VISIBLE + 6)) cards[k].load()
    }

    fun requestCard(i: Int) {
        if (cards.isEmpty()) return
        val k = i.coerceIn(0, cards.size - 1)
        scroll.post {
            val col = cards[k].parent as View
            scroller.cancel()
            scroll.scrollTo((col.left - context.dp(12) - (if (k > 0) m.step else 0)).coerceAtLeast(0), 0)
            cards[k].requestFocus()
        }
    }

    fun refreshStates() = ficha.refreshStates()

    fun refreshFicha() { if (focusedIdx >= 0) ficha.bind(channels[focusedIdx], animate = false) }

    /** Atrás estando en los atajos: vuelve a la tarjeta. */
    fun backFromButtons(): Boolean {
        if (!ficha.inButtons) return false
        ficha.leaveButtons(); cards.getOrNull(focusedIdx)?.requestFocus(); return true
    }

    /** Pasa a la tarjeta i (saliendo de los atajos si hace falta). Fuera de rango no hace nada. */
    private fun moveToCard(i: Int) {
        if (i !in cards.indices) return
        if (ficha.inButtons) ficha.leaveButtons()
        cards[i].requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        val onCard = cards.getOrNull(focusedIdx)?.isFocused == true
        if (onCard && !rightEntersButtons) {
            // Pantalla 01: IZQ./DER. mueven SIEMPRE exactamente a la tarjeta contigua de esta fila (la búsqueda de
            // foco de Android elegía a veces una vista de otra fila o un atajo de la ficha y saltaba del 1 al 114).
            // Mantener pulsado recorre seguido (una tarjeta por autorrepetición). ABAJO entra en los atajos.
            when (k) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) moveToCard(focusedIdx + 1); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) moveToCard(focusedIdx - 1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_GREEN ->
                    if (event.repeatCount == 0 && (!down || ficha.enterButtons())) return true
            }
        }
        if (ficha.inButtons && !rightEntersButtons) {
            val b = ficha.focusedButtonIndex()
            when (k) {
                KeyEvent.KEYCODE_DPAD_UP -> { if (down) backFromButtons(); return true }
                // ABAJO desde los atajos: a la fila siguiente (desde la tarjeta, ya sin atajos enfocables)
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (down) {
                        ficha.leaveButtons()
                        val card = cards.getOrNull(focusedIdx)
                        val next = card?.focusSearch(View.FOCUS_DOWN)
                        if (next != null && next !in ficha.buttons) next.requestFocus() else card?.requestFocus()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> { if (down && b > ficha.buttons.indexOfFirst { it.isFocusable }) ficha.buttons.subList(0, b).lastOrNull { it.isFocusable }?.requestFocus(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) ficha.buttons.drop(b + 1).firstOrNull { it.isFocusable }?.requestFocus(); return true }
            }
        }
        if (onCard) {
            when (k) {
                KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_GREEN -> { if (down && event.repeatCount == 0) ficha.enterButtons(); return true }
                // DERECHA entra en los atajos de la ficha (abierta a la derecha de la tarjeta). Mantenerla pulsada
                // (autorrepetición) recorre canales como antes.
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down) { if (event.repeatCount > 0 || !ficha.enterButtons()) moveToCard(focusedIdx + 1) }
                    return true
                }
            }
        }
        if (ficha.inButtons) {
            val b = ficha.focusedButtonIndex()
            when (k) {
                KeyEvent.KEYCODE_DPAD_UP -> { if (down) backFromButtons(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (b == ficha.buttons.indexOfFirst { it.isFocusable }) { if (down) backFromButtons(); return true }
                // DERECHA desde el último atajo (o mantenida) = siguiente canal
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (event.repeatCount > 0 || b == ficha.buttons.indexOfLast { it.isFocusable }) { if (down) moveToCard(focusedIdx + 1); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
