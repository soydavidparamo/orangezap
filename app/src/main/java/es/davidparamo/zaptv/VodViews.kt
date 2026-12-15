package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * 0.9.3: Bajo demanda con la Figma «Propuesta 0.9.2» (4.1–4.3 filas 293-1886/1913/1940, 4.4a/b cargando y vacío
 * 295-1867/1894, 4.5/4.6 fichas 295-2058/2085, 5.1 carga del reproductor 296-1989). Medidas en px de Figma
 * (1920×1080; 1 px = 0,5 dp). Sin nombres de catálogo (#11).
 */
object VodUi {
    const val BG = 0xFF05060A.toInt()          // fondo/vod
    const val CARD = 0xFF1A1C24.toInt()        // superficie/cartel-vod
    const val PH = 0xFF2A2F3D.toInt()          // imagen aún sin cargar
    const val SYN = 0xFFD5D8E2.toInt()         // texto/sinopsis-vod
    const val SKEL = 0x1AFFFFFF                // relleno/blanco-10 (esqueleto)
    const val WRAP = -2f
    const val MATCH = -1f
    fun sectionName(s: Char) = when (s) { 'C' -> "Cine"; 'S' -> "Series"; else -> "Deportes" }
    fun dur(min: Int) = if (min >= 60) (min / 60).toString() + " h " + (min % 60) + " min" else "$min min"
    fun rating(r: String) = r.ifBlank { null }?.let { if (it.all { ch -> ch.isDigit() }) "+$it" else it }
    /** «2024  ·  2 h 8 min  ·  Acción  ·  +12» / «2020  ·  Serie  ·  3 temporadas  ·  +7». */
    fun meta(it: VodItem, seasons: Int = 0): String = listOfNotNull(
        it.year.takeIf { y -> y > 1900 }?.toString(),
        it.durMin.takeIf { d -> d > 0 && it.kind != 'S' }?.let { d -> dur(d) },
        if (it.kind == 'S') "Serie" else null,
        if (it.kind == 'S' && seasons > 0) (if (seasons == 1) "1 temporada" else "$seasons temporadas") else null,
        it.genre.ifBlank { null },
        rating(it.rating),
    ).joinToString("  ·  ")
    /** «Te quedaste en 1 h 02 min» / «Te quedaste en el minuto 6». */
    fun leftAt(posMs: Long): String {
        val m = (posMs / 60_000).toInt()
        return if (m >= 60) "Te quedaste en " + (m / 60) + " h " + (m % 60).toString().padStart(2, '0') + " min" else "Te quedaste en el minuto $m"
    }
    /** Coloca [v] en (x, y) px de Figma dentro de [parent]; [w]/[h] en px o WRAP/MATCH. */
    fun at(parent: FrameLayout, v: View, x: Float, y: Float, w: Float = WRAP, h: Float = WRAP, index: Int = -1) {
        val c = parent.context
        val lp = FrameLayout.LayoutParams(if (w < 0) w.toInt() else V092.px(c, w), if (h < 0) h.toInt() else V092.px(c, h), Gravity.TOP or Gravity.START)
        lp.leftMargin = V092.px(c, x); lp.topMargin = V092.px(c, y)
        if (index >= 0) parent.addView(v, index, lp) else parent.addView(v, lp)
    }
    /** Texto de varias líneas sin ticker (TickerText trata 1–2 líneas como título desplazable). */
    fun plain(c: Context, s: String, figPx: Float, color: Int, bold: Boolean, lines: Int): TextView = TextView(c).apply {
        text = s; textSize = figPx / 2f; setTextColor(color); typeface = Ui.font(c, bold); includeFontPadding = false
        maxLines = lines; ellipsize = android.text.TextUtils.TruncateAt.END
    }
    fun skel(c: Context, r: Float) = View(c).apply { background = Ui.rounded(SKEL, V092.pxf(c, r)) }
}

/** Imagen destacada a la derecha (1060 × 700 en x 860) con velo izquierdo (620 px) e inferior (280 px) hacia #05060A. */
class VodFeatured(c: Context) : FrameLayout(c) {
    val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    /** Rótulo del marcador de posición (solo lo usan las capturas comparadas con el Figma). */
    val label = V092.t(c, "", 26f, 0xB3FFFFFF.toInt()).apply { visibility = GONE }
    private var url: String? = null
    init {
        setBackgroundColor(VodUi.CARD)
        addView(img, LayoutParams(-1, -1))
        VodUi.at(this, label, 560f, 300f)
        addView(View(c).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(VodUi.BG, VodUi.BG and 0x00FFFFFF)) },
            LayoutParams(V092.px(c, 620f), -1))
        addView(View(c).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(VodUi.BG and 0x00FFFFFF, VodUi.BG)) },
            LayoutParams(-1, V092.px(c, 280f), Gravity.BOTTOM))
    }
    fun load(u: String?) {
        if (u == url && img.drawable != null) return
        url = u; img.animate().cancel(); img.alpha = 0f; img.setImageDrawable(null)
        if (u != null) ImageCache.get(context, u, V092.px(context, 1060f)) { b -> if (url == u && b != null) { img.setImageBitmap(b); img.animate().alpha(1f).setDuration(220).start() } }
    }
}

/** Cabecera «OrangeZap · Sección» (Bold 26, tenue / naranja) con las pistas a la derecha (hueco 28) si [hints]. */
class VodHeader(c: Context, section: Char, hints: Boolean) : LinearLayout(c) {
    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(V092.t(c, "OrangeZap", 26f, V092.DIM, true))
        addView(V092.t(c, "·", 26f, V092.DIM, true), LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 12f) })
        addView(V092.t(c, VodUi.sectionName(section), 26f, V092.ACCENT, true), LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 12f) })
        if (hints) {
            addView(View(c), LayoutParams(0, 1, 1f))
            addView(KeyHint.row(c, 28f, "▲ ▼" to "Fila", "◀ ▶" to "Elegir", "OK" to "Ficha", "Atrás" to "Volver"))
        }
    }
}

/** Barra de progreso del cartel: 6 px, pista blanca 20 %, visto naranja, radio 3. */
class VodProgress(c: Context) : View(c) {
    var frac = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    override fun onDraw(cv: Canvas) {
        val rad = height / 2f
        p.color = V092.FILL20; r.set(0f, 0f, width.toFloat(), height.toFloat()); cv.drawRoundRect(r, rad, rad, p)
        p.color = V092.ACCENT; r.set(0f, 0f, width * frac, height.toFloat()); cv.drawRoundRect(r, rad, rad, p)
    }
}

/** Velo inferior del cartel: 55 % de abajo, negro 0 → 85 %. */
private class PosterVeil(c: Context) : View(c) {
    private val p = Paint()
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        p.shader = LinearGradient(0f, h * 0.45f, 0f, h.toFloat(), 0x00000000, 0xD9000000.toInt(), Shader.TileMode.CLAMP)
    }
    override fun onDraw(cv: Canvas) { cv.drawRect(0f, height * 0.45f, width.toFloat(), height.toFloat(), p) }
}

/**
 * v092/Cartel VOD: vertical 240 × 360 (radio 16) o episodio 384 × 216; con foco crece a 269 × 403 / 430 × 242 (≈ 1,12),
 * radio 18 y aro blanco de 8 px. Título Bold 24 dentro (20 px de lado, 34 px del borde inferior, 2 líneas) y progreso
 * opcional de 6 px a 20 px del borde. El tamaño de foco es de maquetación (como en el Figma: los siguientes se desplazan),
 * con una escala de transición 160/120 ms.
 */
class PosterCard(c: Context, title: String, progress: Float?, val episode: Boolean) : FrameLayout(c) {
    private val restW = V092.px(c, if (episode) 384f else 240f)
    private val restH = V092.px(c, if (episode) 216f else 360f)
    val focW = V092.px(c, if (episode) 430f else 269f)
    val focH = V092.px(c, if (episode) 242f else 403f)
    val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(VodUi.PH) }
    val titleView: TextView = VodUi.plain(c, title, 24f, V092.TEXT, true, 2)
    private val ring = View(c)
    private var radius = V092.pxf(c, 16f)
    var onFocus: ((PosterCard) -> Unit)? = null
    init {
        isFocusable = true; isFocusableInTouchMode = true; isClickable = true
        background = Ui.rounded(VodUi.CARD, radius)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, radius) } }
        addView(img, LayoutParams(-1, -1))
        addView(PosterVeil(c), LayoutParams(-1, -1))
        val m = V092.px(c, 20f)
        addView(titleView, LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(m, 0, m, V092.px(c, 34f)) })
        if (progress != null) addView(VodProgress(c).apply { frac = progress }, LayoutParams(-1, V092.px(c, 6f), Gravity.BOTTOM).apply { setMargins(m, 0, m, m) })
        ring.background = Ui.rounded(0, V092.pxf(c, 18f), Color.WHITE, V092.px(c, 8f)); ring.visibility = INVISIBLE
        addView(ring, LayoutParams(-1, -1))
        layoutParams = LinearLayout.LayoutParams(restW, restH).apply { gravity = Gravity.CENTER_VERTICAL }
        setOnFocusChangeListener { _, f -> applyFocus(f); if (f) onFocus?.invoke(this) }
    }
    fun load(url: String?) { if (url != null) ImageCache.get(context, url, focW) { b -> if (b != null) img.setImageBitmap(b) } }
    private fun applyFocus(f: Boolean) {
        val lp = layoutParams ?: return
        lp.width = if (f) focW else restW; lp.height = if (f) focH else restH
        layoutParams = lp
        radius = V092.pxf(context, if (f) 18f else 16f)
        background = Ui.rounded(VodUi.CARD, radius); invalidateOutline()
        ring.visibility = if (f) VISIBLE else INVISIBLE
        val from = if (f) restW.toFloat() / focW else focW.toFloat() / restW
        animate().cancel(); scaleX = from; scaleY = from
        animate().scaleX(1f).scaleY(1f).setDuration(if (f) V092.FOCUS_IN_MS else V092.FOCUS_OUT_MS).setInterpolator(Ui.FOSI).start()
    }
}

/** Fila de carteles: título Bold 30, 16 px, tira horizontal (hueco 28) que deja el cartel enfocado en x 96 (peek a la derecha). */
class PosterRow(c: Context, title: String?, val episode: Boolean) : LinearLayout(c) {
    val strip = LinearLayout(c).apply {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false
        setPadding(V092.px(c, 96f), 0, V092.px(c, 96f), 0)
    }
    val hs = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; isFocusable = false; overScrollMode = OVER_SCROLL_NEVER; addView(strip) }
    init {
        orientation = VERTICAL; clipChildren = false; clipToPadding = false
        if (title != null) addView(V092.t(c, title, 30f, V092.TEXT, true), LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 96f); bottomMargin = V092.px(c, 16f) })
        addView(hs, LayoutParams(-1, V092.px(c, if (episode) 242f else 403f)))
    }
    fun add(card: PosterCard) {
        val lp = card.layoutParams as LinearLayout.LayoutParams
        if (strip.childCount > 0) lp.leftMargin = V092.px(context, 28f)
        strip.addView(card, lp)
    }
    fun cards(): List<PosterCard> = (0 until strip.childCount).mapNotNull { strip.getChildAt(it) as? PosterCard }
    fun scrollTo(card: View) { hs.post { hs.smoothScrollTo((card.left - V092.px(context, 96f)).coerceAtLeast(0), 0) } }
}

/** 4.1–4.4: filas de Cine / Series / Deportes, con esqueleto de carga y estado vacío. */
class VodBrowseView(c: Context, val section: Char) : FrameLayout(c) {
    val featured = VodFeatured(c)
    val header = VodHeader(c, section, true)
    private val heroCol = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; visibility = INVISIBLE }
    val heroTitle: TextView = VodUi.plain(c, "", 60f, V092.TEXT, true, 2)
    val heroMeta: TextView = V092.t(c, "", 26f, V092.DIM)
    val heroDesc: TextView = V092.t(c, "", 28f, VodUi.SYN, false, 1.3f)
    val rowsScroll = ScrollView(c).apply { isVerticalScrollBarEnabled = false; isFocusable = false; overScrollMode = OVER_SCROLL_NEVER; clipChildren = true }
    val rowsCol = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(0, 0, 0, V092.px(c, 560f)) }
    private val skeleton = FrameLayout(c)
    val aviso = AvisoView(c).apply { visibility = GONE; spinnerColor(V092.ACCENT) }
    var empty: ErrorPattern? = null; private set
    var onOpen: ((VodItem) -> Unit)? = null
    var onCurso: ((VodResume.Entry) -> Unit)? = null
    var firstCard: View? = null; private set
    var lastFocused: View? = null; private set
    private var cursoRow: PosterRow? = null
    private var heroNext: (() -> Unit)? = null
    private val heroPending = Runnable { heroNext?.invoke() }
    val hasRows get() = rowsCol.childCount > 0

    init {
        setBackgroundColor(VodUi.BG)
        VodUi.at(this, featured, 860f, 0f, 1060f, 700f)
        rowsScroll.addView(rowsCol)
        VodUi.at(this, rowsScroll, 0f, 520f, VodUi.MATCH, VodUi.MATCH)
        heroCol.addView(heroTitle, LinearLayout.LayoutParams(-1, -2))
        heroCol.addView(heroMeta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = V092.px(c, 12f) })
        heroCol.addView(VScrollBox(c, 3, heroDesc), LinearLayout.LayoutParams(-1, -2).apply { topMargin = V092.px(c, 12f) })
        VodUi.at(this, heroCol, 96f, 150f, 900f)
        VodUi.at(this, header, 96f, 54f, 1728f, 100f)
        // 4.4a: esqueleto del destacado y de una fila al 10 % de blanco
        VodUi.at(skeleton, VodUi.skel(c, 16f), 96f, 150f, 640f, 64f)
        VodUi.at(skeleton, VodUi.skel(c, 12f), 96f, 230f, 420f, 30f)
        VodUi.at(skeleton, VodUi.skel(c, 12f), 96f, 276f, 860f, 30f)
        VodUi.at(skeleton, VodUi.skel(c, 12f), 96f, 322f, 780f, 30f)
        VodUi.at(skeleton, VodUi.skel(c, 10f), 96f, 524f, 220f, 34f)
        for (i in 0 until 7) VodUi.at(skeleton, VodUi.skel(c, 16f), 96f + 268f * i, 584f, 240f, 360f)
        addView(skeleton, LayoutParams(-1, -1))
        addView(aviso, LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = V092.px(c, 150f); rightMargin = V092.px(c, 76f) })
    }

    fun showSkeleton() { skeleton.visibility = VISIBLE; heroCol.visibility = INVISIBLE; aviso.visibility = GONE }
    /** 4.4a: a los 4 s sin contenido, la pastilla «Cargando Sección…». */
    fun showLoadingNotice() { if (skeleton.visibility == VISIBLE) { aviso.set(AvisoView.Kind.LOADING, "Cargando " + VodUi.sectionName(section) + "…"); aviso.visibility = VISIBLE } }
    private fun contentOn() { skeleton.visibility = GONE; aviso.visibility = GONE; heroCol.visibility = VISIBLE }

    /** 4.4b: patrón de error con icono info neutro, salidas y «Atrás vuelve al inicio»; foco en la primera acción. */
    fun showEmpty(title: String, detail: String, actions: List<Triple<String, Int, () -> Unit>>) {
        skeleton.visibility = GONE; aviso.visibility = GONE; heroCol.visibility = GONE; featured.visibility = GONE; rowsScroll.visibility = GONE
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF0E1016.toInt(), 0xFF07080C.toInt(), Color.BLACK))
        empty?.let { removeView(it) }
        val p = ErrorPattern(context, title, detail, "Atrás vuelve al inicio", R.drawable.ic_info)
        actions.forEach { (l, i, f) -> p.addAction(ActionButton(context, l, i).apply { isFocusableInTouchMode = true; onPress(f) }) }
        addView(p, LayoutParams(V092.px(context, 1100f), -2, Gravity.CENTER))
        empty = p
        (p.actions.getChildAt(0))?.let { post { it.requestFocus() } }
    }

    fun setHero(title: String, meta: String, desc: String, img: String?) {
        heroTitle.text = title; heroMeta.text = meta; heroDesc.text = desc
        heroMeta.visibility = if (meta.isBlank()) GONE else VISIBLE
        featured.load(img)
    }
    fun setHero(item: VodItem) = setHero(item.title, VodUi.meta(item), item.desc, item.land ?: item.poster)

    private fun focusCard(row: PosterRow, card: PosterCard, hero: () -> Unit) {
        lastFocused = card
        removeCallbacks(heroPending); heroNext = hero; postDelayed(heroPending, 220) // el destacado sigue al foco (220 ms)
        row.scrollTo(card)
        rowsScroll.post { rowsScroll.smoothScrollTo(0, row.top) }
    }

    fun addRow(title: String, items: List<VodItem>): PosterRow {
        contentOn()
        val row = PosterRow(context, title, false)
        for (it in items) {
            val card = PosterCard(context, it.title, null, false)
            card.load(it.poster ?: it.land)
            card.onFocus = { cd -> focusCard(row, cd) { setHero(it) } }
            card.setOnClickListener { _ -> onOpen?.invoke(it) }
            row.add(card)
        }
        rowsCol.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = V092.px(context, 35f) })
        if (firstCard == null) { firstCard = row.cards().firstOrNull(); setHero(items[0]); firstCard?.requestFocus() }
        return row
    }

    /** Fila «En curso» (4.1) arriba del todo, con progreso; se rehace al volver del reproductor. */
    fun setCurso(list: List<VodResume.Entry>) {
        val old = cursoRow
        val hadFocus = old?.findFocus() != null
        val firstWasCurso = old != null && firstCard?.parent?.parent?.parent === old
        if (old != null) { rowsCol.removeView(old); cursoRow = null; if (firstWasCurso) firstCard = null }
        if (list.isEmpty()) {
            if (firstWasCurso) { firstCard = (rowsCol.getChildAt(0) as? PosterRow)?.cards()?.firstOrNull(); if (hadFocus) firstCard?.requestFocus() }
            return
        }
        contentOn()
        val row = PosterRow(context, "En curso", false)
        for (e in list) {
            val title = e.series.ifBlank { e.title }
            val card = PosterCard(context, title, e.fraction, false)
            card.load(e.image)
            card.onFocus = { cd -> focusCard(row, cd) { setHero(title, listOf(e.episode, VodResume.leftLabel(e.leftMs)).filter { it.isNotBlank() }.joinToString("  ·  "), "", e.image) } }
            card.setOnClickListener { _ -> onCurso?.invoke(e) }
            row.add(card)
        }
        rowsCol.addView(row, 0, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = V092.px(context, 35f) })
        cursoRow = row
        if (firstCard == null || firstWasCurso) {
            firstCard = row.cards().first()
            if (old == null || hadFocus) firstCard?.requestFocus()
        }
    }

    fun restoreFocus() { (lastFocused ?: firstCard)?.requestFocus() }
    override fun onDetachedFromWindow() { removeCallbacks(heroPending); super.onDetachedFromWindow() }
}

/**
 * 4.5 / 4.6: ficha de película o serie. Película: columna en (96, 300) de 900 px (título Bold 68, meta 26, sinopsis 28 en
 * 4 líneas con fundido y desplazamiento lento, «Te quedaste en…» Bold 26 naranja, Reanudar/Reproducir · Desde el
 * principio · favorito). Serie: columna en (96, 130), chips de temporada en y 470, episodios 16:9 en y 580, línea del
 * episodio en y 850; foco en el episodio. Migas «OrangeZap · Sección» en (96, 54) y pistas abajo.
 */
class VodDetailView(c: Context, section: Char, val item: VodItem, resumeMs: Long, fav: Boolean) : FrameLayout(c) {
    val featured = VodFeatured(c)
    var onPlay: ((Boolean) -> Unit)? = null
    var onFav: ((Boolean) -> Unit)? = null
    var onSeason: ((String) -> Unit)? = null
    var onEpisode: ((VodItem, List<VodItem>) -> Unit)? = null
    var resumeOf: (String) -> VodResume.Entry? = { null }
    val msg: TextView = V092.t(c, "", 24f, V092.ACCENT, true)
    val bMain = ActionButton(c, if (resumeMs > 0) "Reanudar" else "Reproducir", R.drawable.ic_play).apply { isFocusableInTouchMode = true }
    val bStart = ActionButton(c, "Desde el principio", R.drawable.ic_restart).apply { isFocusableInTouchMode = true }
    val bFav = ActionButton(c, "", if (fav) R.drawable.ic_star_filled else R.drawable.ic_star_outline).apply { isFocusableInTouchMode = true }
    private var isFav = fav
    val seasons = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
    val epCount: TextView = V092.t(c, "", 24f, V092.DIM)
    val epRow = PosterRow(c, null, true)
    val epLine: TextView = V092.t(c, "", 28f, V092.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val chips = ArrayList<ChipV>()
    private val metaView: TextView = V092.t(c, VodUi.meta(item), 26f, V092.DIM)

    init {
        setBackgroundColor(VodUi.BG); isClickable = true; clipChildren = false
        VodUi.at(this, featured, 860f, 0f, 1060f, 700f)
        featured.load(item.land ?: item.poster)
        VodUi.at(this, VodHeader(c, section, false), 96f, 54f)
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val movie = item.kind != 'S'
        val gap = V092.px(c, if (movie) 16f else 14f)
        col.addView(VodUi.plain(c, item.title, 68f, V092.TEXT, true, 2), LinearLayout.LayoutParams(-1, -2))
        col.addView(metaView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = gap })
        val desc = V092.t(c, item.desc, 28f, VodUi.SYN, false, 1.3f)
        val descBox = FrameLayout(c)
        descBox.addView(VScrollBox(c, if (movie) 4 else 3, desc), LayoutParams(-1, -2))
        if (movie) descBox.clipChildren = true
        if (movie) descBox.addView(View(c).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(VodUi.BG and 0x00FFFFFF, (VodUi.BG and 0x00FFFFFF) or 0xE6000000.toInt())) },
            LayoutParams(-1, V092.px(c, 40f), Gravity.BOTTOM))
        // Figma 4.5: la caja de la sinopsis mide 136 px (4 líneas visibles) con fundido inferior de 40 px
        col.addView(descBox, LinearLayout.LayoutParams(-1, if (movie) V092.px(c, 136f) else -2).apply { topMargin = gap })
        if (movie) {
            if (resumeMs > 0) col.addView(V092.t(c, VodUi.leftAt(resumeMs), 26f, V092.ACCENT, true), LinearLayout.LayoutParams(-2, -2).apply { topMargin = gap })
            val actions = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
            actions.addView(bMain, LinearLayout.LayoutParams(-2, V092.px(c, 64f)))
            if (resumeMs > 0) actions.addView(bStart, LinearLayout.LayoutParams(-2, V092.px(c, 64f)).apply { leftMargin = V092.px(c, 20f) })
            actions.addView(bFav, LinearLayout.LayoutParams(-2, V092.px(c, 64f)).apply { leftMargin = V092.px(c, 20f) })
            col.addView(actions, LinearLayout.LayoutParams(-2, -2).apply { topMargin = gap })
            col.addView(msg, LinearLayout.LayoutParams(-1, -2).apply { topMargin = gap })
            VodUi.at(this, col, 96f, 300f, 900f)
            VodUi.at(this, KeyHint.row(c, 28f, "OK" to (if (resumeMs > 0) "Reanudar" else "Reproducir"), "◀ ▶" to "Acciones", "Atrás" to "Volver"), 96f, 960f, VodUi.WRAP, 100f)
            bMain.onPress { onPlay?.invoke(false) }
            bStart.onPress { onPlay?.invoke(true) }
            bFav.onPress { isFav = !isFav; bFav.setIconRes(if (isFav) R.drawable.ic_star_filled else R.drawable.ic_star_outline); onFav?.invoke(isFav) }
        } else {
            VodUi.at(this, col, 96f, 130f, 900f)
            val sRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
            sRow.addView(seasons)
            sRow.addView(epCount, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 24f) })
            VodUi.at(this, sRow, 96f, 470f, VodUi.WRAP, 65f)
            VodUi.at(this, epRow, 0f, 580f, VodUi.MATCH, 242f)
            VodUi.at(this, epLine, 96f, 850f, 1728f)
            VodUi.at(this, msg, 96f, 850f, 1728f)
            VodUi.at(this, KeyHint.row(c, 28f, "◀ ▶" to "Episodio", "▲" to "Temporada", "OK" to "Ver", "Atrás" to "Volver"), 96f, 940f, VodUi.WRAP, 100f)
        }
    }

    fun focusFirst() { if (item.kind != 'S') bMain.requestFocus() else (epRow.cards().firstOrNull() ?: chips.firstOrNull())?.requestFocus() }

    /** Temporadas (id, nombre, número): chip «seleccionado» = blanco 12 % + barra naranja; OK carga sus episodios. */
    fun setSeasons(list: List<Triple<String, String, Int>>) {
        seasons.removeAllViews(); chips.clear()
        metaView.text = VodUi.meta(item, list.size)
        list.forEachIndexed { i, (sid, name, num) ->
            val chip = ChipV(context, name.ifBlank { "Temporada $num" }).apply { isFocusableInTouchMode = true }
            chip.setOnClickListener { chips.forEach { it.selectedChip = it === chip }; onSeason?.invoke(sid) }
            chips += chip
            seasons.addView(chip, LinearLayout.LayoutParams(-2, V092.px(context, 65f)).apply { if (i > 0) leftMargin = V092.px(context, 16f) })
            if (i == 0) chip.selectedChip = true
        }
        if (list.isNotEmpty()) onSeason?.invoke(list[0].first) else msg.text = "Esta serie no tiene temporadas disponibles."
    }

    private fun epLabel(e: VodItem) = (if (e.episode > 0) "E" + e.episode + " · " else "") + e.title

    fun setEpisodes(list: List<VodItem>) {
        epRow.strip.removeAllViews()
        epCount.text = if (list.size == 1) "1 episodio" else list.size.toString() + " episodios"
        msg.text = if (list.isEmpty()) "No hay episodios disponibles." else ""
        epLine.visibility = if (list.isEmpty()) GONE else VISIBLE
        for (e in list) {
            val r = resumeOf(e.id)
            val card = PosterCard(context, epLabel(e), r?.fraction?.takeIf { it > 0f }, true)
            card.load(e.land ?: e.poster)
            card.onFocus = { cd ->
                epRow.scrollTo(cd)
                epLine.text = listOfNotNull(epLabel(e), e.durMin.takeIf { it > 0 }?.let { VodUi.dur(it) }, r?.posMs?.takeIf { it > 0 }?.let { VodUi.leftAt(it) }).joinToString("  ·  ")
            }
            card.setOnClickListener { onEpisode?.invoke(e, list) }
            card.id = View.generateViewId()
            epRow.add(card)
        }
        val first = epRow.cards().firstOrNull()
        if (first != null) { chips.forEach { it.nextFocusDownId = first.id }; first.requestFocus() }
    }
}

/** 5.1: carga del reproductor VOD: negro, indicador naranja 40 px, título Bold 44 y episodio Bold 28 blanco 80 % (hueco 16),
 *  bloque en y 420; sin «Cargando…» antes de 4 s (M1). */
class VodLoadingView(c: Context, title: String, episode: String) : FrameLayout(c) {
    val late: TextView = V092.t(c, "Cargando…", 24f, V092.DIM).apply { visibility = INVISIBLE; gravity = Gravity.CENTER }
    private val showLate = Runnable { late.visibility = VISIBLE }
    init {
        setBackgroundColor(Color.BLACK)
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(V092.spinner(c, 40f).also { (it as android.widget.ProgressBar).indeterminateTintList = android.content.res.ColorStateList.valueOf(V092.ACCENT) })
        col.addView(V092.t(c, title, 44f, V092.TEXT, true).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; visibility = if (title.isBlank()) GONE else VISIBLE },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 16f) })
        col.addView(V092.t(c, episode, 28f, V092.W80, true).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; visibility = if (episode.isBlank()) GONE else VISIBLE },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 16f) })
        col.addView(late, LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 16f + 12f + 16f) })
        addView(col, LayoutParams(V092.px(c, 1000f), -2, Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = V092.px(c, 420f) })
    }
    fun start() { removeCallbacks(showLate); late.visibility = INVISIBLE; postDelayed(showLate, 4000) }
    fun stop() { removeCallbacks(showLate) }
    override fun onDetachedFromWindow() { removeCallbacks(showLate); super.onDetachedFromWindow() }
}
