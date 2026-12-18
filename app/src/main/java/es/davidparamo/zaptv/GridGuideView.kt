package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Guía en rejilla (Figma 05): panel de detalle arriba (imagen 16:9, canal, título, horario, sinopsis y atajos
 * Ver canal · Desde el principio · Grabar) y debajo una fila por canal con celdas proporcionales a su duración
 * (4 h desde la media hora actual) y la línea de "ahora". OK sobre una celda = sintonizar ese canal; INFO/verde =
 * ir a los atajos del detalle; Atrás desde los atajos = volver a la celda.
 */
class GridGuideView(
    context: Context,
    private val channels: List<Channel>,
    private val onPick: (Channel) -> Unit,
    private val onClose: () -> Unit,
    private val actions: BannerActions? = null,
    private val onFavoritesChanged: () -> Unit = {},
) : FrameLayout(context) {
    private val c = context
    private val ui = Handler(Looper.getMainLooper())
    private val rowViews = HashMap<String, View>()
    private val winMin = 240
    private val labelW = c.dp(150)
    private val pxPerMin: Float
    private val winStart: Long
    private val dImage = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0x22FFFFFF) }
    private val dHead = Ui.text(c, "", 14f, Ui.ACCENT, true)
    private val dTitle = Ui.text(c, "", 26f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val dTime = Ui.text(c, "", 13f, Ui.TEXT_DIM)
    private val dDesc = Ui.text(c, "", 14f, Ui.TEXT_SOFT).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }
    private val bFav = Ui.Pill(c, "", R.drawable.ic_star_outline)
    private val bPip = Ui.Pill(c, "", R.drawable.ic_pip)
    private val bAudio = Ui.Pill(c, "", R.drawable.ic_audio)
    private val bSubs = Ui.Pill(c, "", R.drawable.ic_subs)
    private val bView = Ui.Pill(c, "Ver canal", R.drawable.ic_play)
    private val allButtons by lazy { listOf(bFav, bPip, bAudio, bSubs, bView, bRestart, bU7d, bRecord) }
    private val bU7d = Ui.Pill(c, "", R.drawable.ic_history).apply { contentDescription = "Últimos 7 días" }
    private lateinit var rowsBox: LinearLayout
    private lateinit var scroller: ScrollView
    private var lastSelAt = 0L
    private val bRestart = Ui.Pill(c, "", R.drawable.ic_restart).apply { contentDescription = "Desde el principio" }
    private val bRecord = Ui.Pill(c, "", R.drawable.ic_record).apply { contentDescription = "Grabar" }
    private var selCh: Channel? = null
    private var selP: Program? = null
    private var lastCell: View? = null
    private var token = 0
    private var inButtons = false
    private val pending = Runnable { loadDetail() }

    init {
        setBackgroundColor(0xF4080A10.toInt())
        val dm = c.resources.displayMetrics
        pxPerMin = (dm.widthPixels - 2 * c.dp(48) - labelW) / winMin.toFloat()
        val now = System.currentTimeMillis()
        winStart = now - (now % (30 * 60_000L))
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(c.dp(48), c.dp(28), c.dp(48), c.dp(12)); clipChildren = false }
        col.addView(detail(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.dp(180)))
        col.addView(Ui.spacer(c, 1, c.dp(14)))
        val ruler = FrameLayout(c)
        for (m in 0 until winMin step 30) {
            val l = Ui.text(c, Ui.hm(winStart + m * 60_000L), 12f, Ui.TEXT_DIM, true)
            ruler.addView(l, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = labelW + (m * pxPerMin).toInt() })
        }
        col.addView(ruler, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.dp(20)))
        val rows = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        rowsBox = rows
        for (ch in channels) rows.addView(row(ch), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.dp(48)))
        val gridBox = FrameLayout(c)
        val sv = ScrollView(c).apply { isVerticalScrollBarEnabled = false; isSmoothScrollingEnabled = true; clipToPadding = false; overScrollMode = OVER_SCROLL_NEVER; addView(rows) }
        scroller = sv
        gridBox.addView(sv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val nowX = labelW + ((now - winStart) / 60_000f * pxPerMin).toInt()
        gridBox.addView(View(c).apply { setBackgroundColor(Ui.ACCENT); alpha = 0.85f }, LayoutParams(c.dp(2), LayoutParams.MATCH_PARENT).apply { leftMargin = nowX })
        col.addView(gridBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun detail(): View {
        Ui.clipRound(dImage, 12f)
        val texts = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(dHead)
            addView(dTitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(2) })
            addView(dTime, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(2) })
            addView(VScrollBox(c, 3, dDesc), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = c.dp(6) })
            val btns = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
            // estrella, PiP, audio y subtítulos: pastillas solo-icono de 56×32 dp; después los atajos con texto
            // todas solo-icono (44×32 dp) salvo "Ver canal": con Últimos 7 días ya no cabían las de texto y se salían del detalle
            listOf(bFav, bPip, bAudio, bSubs, bView, bRestart, bU7d, bRecord).forEachIndexed { i, b ->
                b.isFocusable = false
                if (b === bView) btns.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, c.dp(32)).apply { leftMargin = c.dp(8) })
                else { b.setPadding(0, 0, 0, 0); btns.addView(b, LinearLayout.LayoutParams(c.dp(44), c.dp(32)).apply { if (i > 0) leftMargin = c.dp(8) }) }
            }
            addView(btns)
            clipChildren = false
        }
        bView.onPress { selCh?.let(onPick) }
        bPip.onPress { selCh?.let { actions?.pip(it) } }
        bAudio.onPress { selCh?.let { actions?.audio(it) } }
        bSubs.onPress { selCh?.let { actions?.subtitles(it) } }
        if (actions == null) listOf(bPip, bAudio, bSubs).forEach { it.visibility = GONE }
        bFav.onPress {
            val ch = selCh ?: return@onPress
            val v = ChannelStore.toggleFavorite(c, ch.id)
            bFav.setIconRes(if (v) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
            onFavoritesChanged()
        }
        bRestart.onPress { val ch = selCh; val p = selP; if (ch != null && p != null) actions?.restart(ch, p) }
        bRecord.onPress { val ch = selCh; val p = selP; if (ch != null && p != null) actions?.record(ch, p) }
        bU7d.onPress { selCh?.let { actions?.catchup(it) } }
        if (actions == null) bU7d.visibility = GONE
        return LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; clipChildren = false
            addView(dImage, LinearLayout.LayoutParams(c.dp(320), c.dp(180)))
            addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = c.dp(20) })
        }
    }

    private fun row(ch: Channel): View {
        val r = FrameLayout(c)
        val label = Ui.text(c, (ch.lcn?.let { "$it  " } ?: "") + ch.name, 13f, Ui.TEXT, true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL
            setPadding(c.dp(10), 0, c.dp(8), 0)
            background = Ui.rounded(0x14FFFFFF, c.dpf(10f))
        }
        r.addView(label, LayoutParams(labelW - c.dp(6), c.dp(42)).apply { topMargin = c.dp(3) })
        val progs = EpgStore.programs(c, ch.id)
        val endWin = winStart + winMin * 60_000L
        var any = false
        for (p in progs) {
            val s = maxOf(p.startMs, winStart); val e = minOf(p.endMs, endWin)
            if (e <= s) continue
            any = true
            r.addView(cell(ch, p, p.title, s, e))
        }
        if (!any) r.addView(cell(ch, null, "Guía no disponible", winStart, endWin))
        rowViews[ch.id] = r
        return r
    }

    private fun cell(ch: Channel, p: Program?, text: String, s: Long, e: Long): View {
        val left = labelW + ((s - winStart) / 60_000f * pxPerMin).toInt()
        val w = maxOf(c.dp(36), ((e - s) / 60_000f * pxPerMin).toInt() - c.dp(4))
        val airing = p?.airing() == true
        val fill = if (airing) 0x33FFFFFF else 0x1AFFFFFF
        return Ui.text(c, text, 13f, Ui.TEXT, airing).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL
            setPadding(c.dp(10), 0, c.dp(6), 0)
            background = Ui.rounded(fill, c.dpf(10f))
            isFocusable = true
            tag = s // inicio (para enfocar el programa en emisión sin depender del layout)
            setOnClickListener { Ui.press(this); onPick(ch) }
            setOnFocusChangeListener { v, f ->
                v.background = Ui.rounded(if (f) Color.WHITE else fill, c.dpf(10f))
                (v as TextView).setTextColor(if (f) Color.BLACK else Ui.TEXT)
                v.animate().translationZ(if (f) c.dpf(6f) else 0f).setDuration(Ui.ANIM_MS).start()
                if (f) select(ch, p, v)
            }
            layoutParams = LayoutParams(w, c.dp(42)).apply { leftMargin = left; topMargin = c.dp(3) }
        }
    }

    fun refreshStates() { selCh?.let { ActiveStates.apply(actions, it, bPip, bAudio, bSubs) } }

    /** Detalle con antirrebote (90 ms): al mantener pulsado el D-pad no se descargan imágenes intermedias. */
    private fun select(ch: Channel, p: Program?, v: View) {
        selCh = ch; selP = p; lastCell = v
        dHead.text = (ch.lcn?.let { "$it · " } ?: "") + ch.name
        dTitle.text = p?.title ?: ch.name
        dTime.text = p?.let { "${Ui.hm(it.startMs)} – ${Ui.hm(it.endMs)}" + if (it.airing()) "  ·  En emisión" else "" } ?: ""
        dDesc.text = p?.desc ?: ""
        val act = actions
        bView.enabledAction = true
        bPip.enabledAction = act != null && act.canPip(ch)
        bAudio.enabledAction = ch.usable; bSubs.enabledAction = ch.usable
        bFav.setIconRes(if (ChannelStore.isFavorite(c, ch.id)) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
        ActiveStates.apply(act, ch, bPip, bAudio, bSubs)
        // cruce rápido del detalle (salvo al mantener pulsado el D-pad)
        val t = android.os.SystemClock.uptimeMillis()
        if (t - lastSelAt > 140) Ui.stagger(listOf(dHead, dTitle, dTime, dDesc), dxDp = 8f, dyDp = 0f, stepMs = 20, ms = 140)
        else Ui.settle(listOf(dHead, dTitle, dTime, dDesc))
        lastSelAt = t
        bRestart.enabledAction = p != null && act != null && act.canRestart(ch, p)
        bRecord.enabledAction = act != null && p != null && p.endMs > System.currentTimeMillis() // 0.9.1.2: sin cuenta, el aviso sale al pulsar
        bU7d.enabledAction = act != null && act.canCatchup(ch)
        if (!inButtons) allButtons.forEach { it.isFocusable = false }
        ui.removeCallbacks(pending); ui.postDelayed(pending, 90)
    }

    private fun loadDetail() {
        val ch = selCh ?: return
        val p = selP
        val t = ++token
        dImage.setImageDrawable(null)
        val url = p?.image?.let { Ui.programImage(c, it) } ?: ChannelStore.resolveImage(c, ch.logo)
        ImageCache.get(c, url, 1280) { b -> if (t == token && b != null) { dImage.setImageBitmap(b); dImage.alpha = 0f; dImage.animate().alpha(1f).setDuration(140).start() } }
        if (p != null && p.desc == null) EpgDetails.complete(c, ch.id, p) { full ->
            if (t == token) { selP = full; dDesc.text = full.desc ?: "" }
        }
    }

    private fun enterButtons() {
        if (actions == null || selCh == null) return
        inButtons = true
        allButtons.forEach { it.isFocusable = it.enabledAction && it.visibility == VISIBLE }
        bView.requestFocus()
    }

    private fun leaveButtons() {
        inButtons = false
        allButtons.forEach { it.isFocusable = false }
        lastCell?.requestFocus()
    }

    /**
     * Foco inicial: el programa EN EMISIÓN del canal que se está viendo. Antes se elegía por posición (v.left) en un
     * post previo al layout, con lo que todas las celdas tenían left = 0 y el foco caía en el último programa de la fila.
     * Ahora se elige por hora de inicio (tag) y la fila se centra en el scroll; después entran las filas visibles escalonadas.
     */
    fun focusCurrent(ch: Channel?) {
        val r = (ch?.let { rowViews[it.id] } ?: rowViews.values.firstOrNull()) as? FrameLayout ?: return
        val now = System.currentTimeMillis()
        var target: View? = null; var best = Long.MIN_VALUE
        for (i in 1 until r.childCount) {
            val v = r.getChildAt(i); val st = v.tag as? Long ?: continue
            if (target == null || (st <= now && st > best)) { target = v; if (st <= now) best = st }
        }
        target?.requestFocus()
        Ui.afterLayout(scroller) {
            scroller.scrollTo(0, (r.top - scroller.height / 2 + r.height / 2).coerceAtLeast(0))
            target?.let { if (!it.isFocused) it.requestFocus() }
            val top = scroller.scrollY; val bottom = top + scroller.height
            val visible = ArrayList<View>(12)
            for (i in 0 until rowsBox.childCount) { val v = rowsBox.getChildAt(i); if (v.bottom > top && v.top < bottom) visible.add(v) }
            Ui.stagger(visible, dxDp = 0f, dyDp = 10f, stepMs = 22, ms = 160)
        }
    }

    private var guideDown = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) { if (inButtons) leaveButtons() else onClose() }
            return true
        }
        if (k == KeyEvent.KEYCODE_GUIDE || k == KeyEvent.KEYCODE_PROG_RED) {
            if (event.action == KeyEvent.ACTION_DOWN) { if (event.repeatCount == 0) guideDown = true } else if (guideDown) { guideDown = false; onClose() }
            return true
        }
        if (k == KeyEvent.KEYCODE_INFO || k == KeyEvent.KEYCODE_PROG_GREEN) {
            if (event.action == KeyEvent.ACTION_UP) { if (inButtons) leaveButtons() else enterButtons() }
            return true
        }
        // ARRIBA desde la primera fila de canales sube a los atajos del detalle (antes solo se llegaba con INFO/verde)
        if (!inButtons && k == KeyEvent.KEYCODE_DPAD_UP && event.action == KeyEvent.ACTION_DOWN) {
            val first = channels.firstOrNull()?.let { rowViews[it.id] }
            if (first != null && findFocus()?.parent === first) { enterButtons(); return true }
        }
        // en los atajos, IZQ./DER. no salen de la fila de botones (antes el último botón dejaba escapar el foco a la parrilla)
        if (inButtons && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            val cur = findFocus()
            val nx = cur?.let { android.view.FocusFinder.getInstance().findNextFocus(this, it, if (k == KeyEvent.KEYCODE_DPAD_LEFT) View.FOCUS_LEFT else View.FOCUS_RIGHT) }
            if (nx == null || nx !in allButtons) return true
        }
        if (inButtons && (k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_UP)) {
            if (event.action == KeyEvent.ACTION_UP && k == KeyEvent.KEYCODE_DPAD_DOWN) leaveButtons()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    fun release() = ui.removeCallbacksAndMessages(null)
}
