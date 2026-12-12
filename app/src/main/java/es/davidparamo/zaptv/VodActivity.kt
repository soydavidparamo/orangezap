package es.davidparamo.zaptv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * 0.8.18: contenidos bajo demanda de las pestañas Cine / Series / Deportes (Figma 5-122), con navegación "tipo Netflix":
 * destacado arriba (imagen apaisada, título, datos y sinopsis del elemento enfocado), filas horizontales de carteles por
 * categoría, foco con escala, y ficha de detalle (sinopsis, Reproducir; en series, temporadas y episodios).
 * Atrás: ficha -> filas -> pantalla de inicio (PlayerActivity abre la barra de inicio al volver).
 * 0.8.22: estilo de la guía U7D (U7dGuideView) manteniendo las filas tipo Netflix: fondo #080A10, cabecera con la
 * marca, "OrangeZap" (13 sp Bold tenue) y la sección (24 sp Bold), título del destacado 22 sp Bold, datos 13 sp tenue,
 * sinopsis 14 sp TEXT_SOFT; tarjetas con relleno blanco 8 % y radio 12 dp, foco con borde blanco de 3 dp, escala y
 * sombra (curva FOSI 160/120 ms, como las filas del U7D). Ficha: imagen 16:9 de 400×225 dp con radio 12 arriba a la
 * derecha (como el detalle del U7D) en vez de la imagen a sangre con velos.
 */
class VodActivity : Activity() {
    companion object {
        const val TAG = "ZapTV-VOD"
        const val EXTRA_SECTION = "section"
        private val SPORT = Regex("deport|sport|fútbol|futbol|tenis|motor|boxeo|nba|golf|ciclismo|atletismo|olímp|combate", RegexOption.IGNORE_CASE)
        fun sectionName(s: Char) = when (s) { 'C' -> "Cine"; 'S' -> "Series"; else -> "Deportes" }
        /** Alto de la imagen del destacado y punto donde empiezan las filas (dp). */
        const val HERO_IMG = 338
        /** Mínimo bajo el texto del destacado; el resto lo marca el alto real de la columna (B26). */
        const val HERO_ROWS_MIN = 200
        /** 0.9.0 (B30): el velo solo cubre la imagen del destacado (338 dp), no la zona de las filas. */
        const val HERO_SCRIM = HERO_IMG
    }

    private val ui = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(3)
    private lateinit var api: OrangeApi
    private var section = 'C'
    private lateinit var root: FrameLayout
    private lateinit var browse: FrameLayout
    private lateinit var heroImg: ImageView
    private lateinit var heroTitle: TextView
    private lateinit var heroMeta: TextView
    private lateinit var heroDesc: TextView
    private lateinit var heroHead: LinearLayout
    private lateinit var rowsScroll: ScrollView
    private lateinit var rowsCol: LinearLayout
    private lateinit var status: TextView
    private var detail: FrameLayout? = null
    private var heroItem: VodItem? = null
    private var firstCard: View? = null
    private var lastFocused: View? = null
    @Volatile private var gone = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        api = OrangeApi(applicationContext)
        section = intent.getStringExtra(EXTRA_SECTION)?.firstOrNull() ?: 'C'
        root = FullRedrawFrame(this).apply { setBackgroundColor(0xFF080A10.toInt()) }
        setContentView(root)
        buildBrowse()
        buildCurso()
        load()
    }

    /** Suelta los bitmaps de la interfaz antes de volver al directo (memoria gráfica compartida con el vídeo en nexus). */
    private fun releaseImages() {
        fun walk(v: View) { if (v is ImageView) v.setImageDrawable(null); if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
        walk(root)
    }

    override fun onDestroy() { gone = true; io.shutdownNow(); ui.removeCallbacksAndMessages(null); super.onDestroy() }

    // ---------------- filas ----------------
    private fun buildBrowse() {
        val c = this
        // 0.8.25 (B11/B16/B17): las filas van DEBAJO y recortadas a su zona. Antes browse y el ScrollView tenían
        // clipChildren=false, así que al bajar a «Acción»/«Comedia» la fila anterior («En curso», Dexter…) se pintaba
        // encima del título y la sinopsis, y un cartel suelto asomaba por la cabecera. El destacado queda por encima
        // (z-order) y el velo llega hasta el borde derecho (B19).
        browse = FrameLayout(c)
        root.addView(browse, FrameLayout.LayoutParams(-1, -1))
        rowsScroll = ScrollView(c).apply {
            isVerticalScrollBarEnabled = false; isFocusable = false
            clipChildren = true; clipToPadding = true
            overScrollMode = View.OVER_SCROLL_NEVER; isSmoothScrollingEnabled = true
        }
        rowsCol = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(0, c.dp(12), 0, c.dp(260)) // holgura para la escala 1,08 del foco de la primera fila
        }
        rowsScroll.addView(rowsCol)
        heroImg = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        browse.addView(heroImg, FrameLayout.LayoutParams(c.dp(600), c.dp(HERO_IMG), Gravity.TOP or Gravity.END))
        browse.addView(HeroScrim(c), FrameLayout.LayoutParams(-1, c.dp(HERO_SCRIM), Gravity.TOP))
        // 0.9.0 (B30): las filas van ENCIMA de la imagen y de su velo. Antes el velo (400 dp, opaco abajo) se añadía
        // después de las filas y tapaba «En curso» (y≈424–713 px), que estaba en el árbol pero no se veía.
        browse.addView(rowsScroll, FrameLayout.LayoutParams(-1, -1).apply { topMargin = c.dp(HERO_ROWS_MIN) })
        heroHead = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(header())
            heroTitle = Ui.text(c, "", 22f, Ui.TEXT, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.05f) }
            addView(heroTitle, LinearLayout.LayoutParams(c.dp(460), -2).apply { topMargin = c.dp(22) })
            heroMeta = Ui.text(c, "", 13f, Ui.TEXT_DIM)
            addView(heroMeta, LinearLayout.LayoutParams(c.dp(460), -2).apply { topMargin = c.dp(6) })
            heroDesc = Ui.text(c, "", 14f, Ui.TEXT_SOFT).apply { maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }
            addView(VScrollBox(c, 4, heroDesc), LinearLayout.LayoutParams(c.dp(440), -2).apply { topMargin = c.dp(10) })
            addOnLayoutChangeListener { _, _, _, _, b, _, _, _, ob -> if (b != ob) placeRows() }
        }
        browse.addView(heroHead, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = c.dp(48); topMargin = c.dp(32) })
        status = Ui.text(c, "Cargando ${sectionName(section).lowercase()}…", 15f, Ui.TEXT_DIM)
        browse.addView(status, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = c.dp(48); topMargin = c.dp(HERO_ROWS_MIN + 18) })
    }

    /** 0.8.26 (B26): las filas empiezan justo bajo el texto del destacado, no a un 292 dp fijo
     *  que dejaba un hueco enorme cuando el héroe era corto (En curso, T1 E1). */
    private fun placeRows() {
        val c = this
        val top = (heroHead.bottom + c.dp(16)).coerceAtLeast(c.dp(HERO_ROWS_MIN))
        val rp = rowsScroll.layoutParams as FrameLayout.LayoutParams
        if (rp.topMargin != top) { rp.topMargin = top; rowsScroll.layoutParams = rp }
        val sp = status.layoutParams as FrameLayout.LayoutParams
        if (sp.topMargin != top + c.dp(8)) { sp.topMargin = top + c.dp(8); status.layoutParams = sp }
    }

    /** Cabecera como la del U7D: marca (en lugar del logo de canal), "OrangeZap" 13 sp Bold tenue y la sección 24 sp Bold. */
    private fun header(): View {
        val c = this
        return LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(c).apply { setImageResource(R.drawable.ic_orangezap_mark) }, LinearLayout.LayoutParams(c.dp(36), c.dp(36)))
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                // 0.8.23: con los parámetros por defecto (MATCH_PARENT en columna WRAP) medía el ancho de la sección: «Orange»
                addView(Ui.text(c, "OrangeZap", 13f, Ui.TEXT_DIM, true).apply { maxLines = 1 }, LinearLayout.LayoutParams(-2, -2))
                addView(Ui.text(c, sectionName(section), 24f, Ui.TEXT, true), LinearLayout.LayoutParams(-2, -2).apply { topMargin = c.dp(2) })
            }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = c.dp(14) })
        }
    }

    /** Raíces por sección (catálogo de Orange: TV Play y SkyShowtime; Deportes: subcategorías deportivas). */
    private fun roots(): List<String> = when (section) {
        'C' -> listOf("TVPLAY_14028", "SKY_10016")
        'S' -> listOf("SKY_10026", "SKY_10035", "SKY_10038")
        else -> listOf("SKY_10001")
    }

    private fun load() {
        val t0 = System.currentTimeMillis()
        io.execute {
            val heads = ArrayList<VodItem>()
            try {
                for (r in roots()) {
                    val l = api.vodList(r)
                    val h = l.filter { it.kind == 'H' }
                    if (section == 'D') heads += h.filter { SPORT.containsMatchIn(it.title) }
                    else if (h.isNotEmpty()) heads += h else if (l.isNotEmpty()) heads += VodItem('H', r, when (r) { "SKY_10035" -> "Series infantiles"; "SKY_10038" -> "Series documentales"; else -> sectionName(section) })
                }
            } catch (e: Exception) { Log.w(TAG, "raíces ${roots()}: ${e.message}"); ui.post { status.text = "No se pudo cargar el catálogo: ${e.message}" }; return@execute }
            Log.i(TAG, "sección ${sectionName(section)}: ${heads.size} filas (${heads.take(12).joinToString { it.title }}) en ${System.currentTimeMillis() - t0} ms")
            if (heads.isEmpty()) { ui.post { status.text = if (section == 'D') "Tu oferta de Orange no tiene deportes bajo demanda ahora mismo." else "No hay contenidos en esta sección." }; return@execute }
            // Filas en orden; cada una se pinta en cuanto llega (sin esperar a todas)
            val seen = HashSet<String>()
            heads.take(18).forEachIndexed { i, h ->
                if (gone) return@execute
                try {
                    var items = api.vodList(h.id).filter { it.kind == 'M' || it.kind == 'S' }
                    if (items.isEmpty()) items = api.vodList(h.id).filter { it.kind == 'H' }.take(3).flatMap { api.vodList(it.id).filter { x -> x.kind == 'M' || x.kind == 'S' } }
                    items = items.filter { seen.add(it.kind + it.id) || true }.distinctBy { it.id }.take(40)
                    if (items.isNotEmpty()) {
                        val withImg = items.count { it.poster != null }
                        Log.i(TAG, "  fila ${i + 1} «${h.title}»: ${items.size} elementos, con cartel $withImg")
                        ui.post { if (!gone) addRow(h.title, items) }
                    }
                } catch (e: Exception) { Log.w(TAG, "  fila «${h.title}»: ${e.message}") }
            }
            ui.post { if (rowsCol.childCount == 0) status.text = "No hay contenidos disponibles." }
        }
    }

    private fun addRow(title: String, items: List<VodItem>) {
        val c = this
        status.visibility = View.GONE
        val row = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        row.addView(Ui.text(c, title, 16f, Ui.TEXT, true), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = c.dp(48); bottomMargin = c.dp(8) })
        val strip = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(48), c.dp(8), c.dp(48), c.dp(10)) }
        val hs = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; isFocusable = false; clipChildren = false; clipToPadding = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(strip) }
        for (it in items) strip.addView(card(it, row), LinearLayout.LayoutParams(c.dp(104), c.dp(156)).apply { rightMargin = c.dp(14) })
        row.addView(hs, LinearLayout.LayoutParams(-1, -2))
        rowsCol.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(14) })
        if (firstCard == null) { firstCard = strip.getChildAt(0); firstCard?.requestFocus(); setHero(items[0]) }
        Ui.fadeIn(row, 0f, 180)
    }

    /** Cartel 2:3 enfocable: escala 1,1 y borde blanco al enfocar (como las tarjetas de canal). */
    private fun card(item: VodItem, row: View): View {
        val c = this
        val f = FrameLayout(c).apply {
            isFocusable = true; isFocusableInTouchMode = true
            background = Ui.rounded(0x14FFFFFF, c.dpf(12f))
            clipToOutline = true
        }
        val title = Ui.text(c, item.title, 11f, Ui.TEXT_DIM, true).apply { gravity = Gravity.CENTER; maxLines = 3; setPadding(c.dp(6), 0, c.dp(6), 0) }
        f.addView(title, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        f.addView(img, FrameLayout.LayoutParams(-1, -1))
        val ring = View(c).apply { background = Ui.rounded(0, c.dpf(12f), Color.WHITE, c.dp(3)); visibility = View.INVISIBLE }
        f.addView(ring, FrameLayout.LayoutParams(-1, -1))
        Ui.shadow(f)
        val url = item.poster ?: item.land
        if (url != null) ImageCache.get(c, url, c.dp(140)) { b -> if (b != null) { img.setImageBitmap(b); title.visibility = View.INVISIBLE } }
        f.setOnFocusChangeListener { v, has ->
            v.animate().cancel()
            v.animate().scaleX(if (has) 1.08f else 1f).scaleY(if (has) 1.08f else 1f).translationZ(if (has) c.dpf(8f) else 0f)
                .setStartDelay(0).setDuration(if (has) 160 else 120).setInterpolator(Ui.FOSI).withLayer().start()
            ring.visibility = if (has) View.VISIBLE else View.INVISIBLE
            if (has) {
                lastFocused = v
                ui.removeCallbacks(heroPending); heroNext = item; ui.postDelayed(heroPending, 220)
                // fila enfocada arriba de la zona de filas (como Netflix)
                rowsScroll.smoothScrollTo(0, row.top)
            }
        }
        f.setOnClickListener { openDetail(item) }
        return f
    }

    private var heroNext: VodItem? = null
    private val heroPending = Runnable { heroNext?.let { setHero(it) } }

    private fun meta(it: VodItem): String = listOfNotNull(
        it.year.takeIf { y -> y > 1900 }?.toString(),
        it.durMin.takeIf { d -> d > 0 }?.let { d -> if (d >= 60) "${d / 60} h ${d % 60} min" else "$d min" },
        if (it.kind == 'S') "Serie" else null,
        it.genre.ifBlank { null },
        it.rating.ifBlank { null }?.let { r -> if (r.all { ch -> ch.isDigit() }) "+$r" else r },
        provider(it.provider),
    ).joinToString("  ·  ")

    private fun provider(p: String) = when {
        p.contains("SKY", true) -> "SkyShowtime"
        p.contains("TEUVE", true) || p.contains("CHELLO", true) -> "TV Play"
        p.isBlank() -> null
        else -> p.lowercase().replaceFirstChar { it.uppercase() }
    }

    private fun setHero(item: VodItem) {
        if (heroItem?.id == item.id) return
        heroItem = item
        heroTitle.text = item.title; heroMeta.text = meta(item); heroDesc.text = item.desc
        val url = item.land ?: item.poster
        heroImg.animate().cancel(); heroImg.alpha = 0f
        ImageCache.get(this, url, dp(600)) { b -> if (heroItem?.id == item.id && b != null) { heroImg.setImageBitmap(b); heroImg.animate().alpha(1f).setDuration(220).start() } }
    }

    // ---------------- ficha ----------------
    private fun openDetail(item: VodItem) {
        val c = this
        closeDetail()
        Log.i(TAG, "ficha ${item.kind} ${item.id} «${item.title}»")
        // 0.8.23 (foto de David, «Temporada 1» cortada): sin recorte; la fila de botones va 6 dp a la izquierda de la columna
        // (margen negativo) y la escala del foco se salía de la columna, que la ficha recortaba a sus límites
        val d = FrameLayout(c).apply { setBackgroundColor(0xFF080A10.toInt()); isClickable = true; clipChildren = false; clipToPadding = false }
        // imagen 16:9 como el detalle del U7D (400×225 dp, radio 12, fondo blanco 13 % mientras carga)
        val imgBox = FrameLayout(c).apply { background = Ui.rounded(0x22FFFFFF, c.dpf(12f)) }
        val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        imgBox.addView(img, FrameLayout.LayoutParams(-1, -1))
        Ui.clipRound(imgBox, 12f)
        d.addView(imgBox, FrameLayout.LayoutParams(c.dp(400), c.dp(225), Gravity.TOP or Gravity.END).apply { topMargin = c.dp(40); rightMargin = c.dp(48) })
        ImageCache.get(c, item.land ?: item.poster, c.dp(400)) { b -> if (b != null) { img.setImageBitmap(b); img.animate().alpha(1f).setDuration(220).start() } }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        col.addView(header())
        col.addView(Ui.text(c, item.title, 24f, Ui.TEXT, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.05f) }, LinearLayout.LayoutParams(c.dp(436), -2).apply { topMargin = c.dp(22) })
        col.addView(Ui.text(c, meta(item), 13f, Ui.TEXT_DIM), LinearLayout.LayoutParams(c.dp(436), -2).apply { topMargin = c.dp(8) })
        col.addView(VScrollBox(c, 6, Ui.text(c, item.desc, 14f, Ui.TEXT_SOFT).apply { setLineSpacing(0f, 1.15f) }), LinearLayout.LayoutParams(c.dp(436), -2).apply { topMargin = c.dp(10) })
        val msg = Ui.text(c, "", 13f, Ui.ACCENT, true)
        val buttons = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(6), c.dp(6), c.dp(6), c.dp(6)) }
        col.addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = c.dp(20); leftMargin = -c.dp(6) })
        col.addView(msg, LinearLayout.LayoutParams(-2, -2).apply { topMargin = c.dp(6) })
        d.addView(col, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = c.dp(48); topMargin = c.dp(40) })
        root.addView(d, FrameLayout.LayoutParams(-1, -1))
        detail = d
        Ui.fadeIn(col, 10f, 180)
        if (item.kind == 'M') {
            val play = Ui.Pill(c, "Reproducir", R.drawable.ic_play, large = true)
            play.onPress { startActivity(playIntent(item.id, item.title, item.title, "", item.land ?: item.poster, item.services, "M:${item.id}")) }
            buttons.addView(play)
            play.requestFocus()
            // 0.8.22 (foto de David, «No ticket for movie…»): aviso antes de entrar si el título no está en ningún SVOD
            // contratado (sin ticket de alquiler/compra no se podrá ver); el botón sigue activo por si hay ticket.
            if (item.services.isNotEmpty()) io.execute {
                val ent = try { api.entitlements() } catch (_: Exception) { return@execute }
                if (item.services.none { it in ent }) ui.post { if (detail === d) msg.text = "No está en tus paquetes de Orange: solo se podrá ver si lo tienes alquilado o comprado." }
            }
        } else {
            // Serie: temporadas (pastillas) + episodios (tarjetas 16:9)
            val seasons = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
            buttons.addView(seasons)
            val eps = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(48), c.dp(10), c.dp(48), c.dp(10)) }
            val epsScroll = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; isFocusable = false; clipChildren = false; clipToPadding = false; addView(eps) }
            d.addView(epsScroll, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = c.dp(28) })
            msg.text = "Cargando temporadas…"
            io.execute {
                val ss = try { api.vodSeasons(item.id) } catch (e: Exception) { Log.w(TAG, "temporadas ${item.id}: ${e.message}"); ui.post { msg.text = "No se pudieron cargar las temporadas: ${e.message}" }; return@execute }
                Log.i(TAG, "serie ${item.id}: ${ss.size} temporadas")
                ui.post {
                    if (detail !== d) return@post
                    msg.text = if (ss.isEmpty()) "Esta serie no tiene temporadas disponibles." else "Abajo: episodios"
                    val seasonPills = ArrayList<View>()
                    ss.forEachIndexed { i, (sid, name, num) ->
                        val p = Ui.Pill(c, name.ifBlank { "Temporada $num" }, 0, large = true)
                        // crítica #14: temporada activa = relleno 12 % + barra naranja (como los chips seleccionados)
                        p.onPress { seasonPills.forEach { (it as? Ui.Pill)?.selectedTab = it === p }; loadEpisodes(sid, eps, msg, d, item, seasonPills) }
                        seasonPills += p
                        seasons.addView(p, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = c.dp(6) })
                        if (i == 0) { p.selectedTab = true; p.requestFocus(); loadEpisodes(sid, eps, msg, d, item, seasonPills) }
                    }
                }
            }
        }
    }

    private var firstEp = View.NO_ID
    private fun loadEpisodes(seasonId: String, eps: LinearLayout, msg: TextView, d: View, item: VodItem, seasons: List<View>) {
        val c = this
        eps.removeAllViews(); msg.text = "Cargando episodios…"
        io.execute {
            val list = try { api.vodEpisodes(seasonId) } catch (e: Exception) { ui.post { msg.text = "No se pudieron cargar los episodios: ${e.message}" }; return@execute }
            Log.i(TAG, "temporada $seasonId: ${list.size} episodios, con imagen ${list.count { it.land != null || it.poster != null }}")
            ui.post {
                if (detail !== d) return@post
                msg.text = if (list.isEmpty()) "No hay episodios disponibles." else "${list.size} episodios · abajo para elegir"
                for (e in list) {
                    val f = FrameLayout(c).apply { isFocusable = true; background = Ui.rounded(0x14FFFFFF, c.dpf(12f)); clipToOutline = true }
                    val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                    f.addView(img, FrameLayout.LayoutParams(-1, -1))
                    f.addView(View(c).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xE0000000.toInt())) }, FrameLayout.LayoutParams(-1, c.dp(50), Gravity.BOTTOM))
                    f.addView(Ui.text(c, "T${e.season} E${e.episode} · ${e.title}", 11f, Ui.TEXT, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(c.dp(8), 0, c.dp(8), c.dp(6)) })
                    val ring = View(c).apply { background = Ui.rounded(0, c.dpf(12f), Color.WHITE, c.dp(3)); visibility = View.INVISIBLE }
                    Ui.shadow(f)
                    f.addView(ring, FrameLayout.LayoutParams(-1, -1))
                    ImageCache.get(c, e.land ?: e.poster, c.dp(200)) { b -> if (b != null) img.setImageBitmap(b) }
                    f.setOnFocusChangeListener { v, has -> v.animate().cancel(); v.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f).translationZ(if (has) c.dpf(8f) else 0f).setStartDelay(0).setDuration(if (has) 160 else 120).setInterpolator(Ui.FOSI).withLayer().start(); ring.visibility = if (has) View.VISIBLE else View.INVISIBLE }
                    f.setOnClickListener { val ep = "T${e.season} E${e.episode} · ${e.title}"; startActivity(playIntent(e.id, "${item.title} · $ep", item.title, ep, e.land ?: e.poster ?: item.land ?: item.poster, e.services, "S:${item.id}")) }
                    f.id = View.generateViewId()
                    if (eps.childCount == 0) { firstEp = f.id; seasons.forEach { it.nextFocusDownId = f.id } }
                    eps.addView(f, LinearLayout.LayoutParams(c.dp(176), c.dp(99)).apply { rightMargin = c.dp(14) })
                }
            }
        }
    }

    /** Reproductor VOD: título completo para los controles, serie/película y episodio (pantalla de carga), imagen y
     *  clave para la fila «En curso» (una por película, una por serie). */
    private fun playIntent(id: String, title: String, series: String, episode: String, img: String?, svc: List<String>, key: String) =
        Intent(this, VodPlayerActivity::class.java).putExtra("id", id).putExtra("title", title).putExtra("series", series)
            .putExtra("episode", episode).putExtra("img", img).putExtra("sec", section.toString()).putExtra("key", key)
            .putStringArrayListExtra("svc", ArrayList(svc))

    // ---------------- fila «En curso» (0.8.22) ----------------
    private var cursoRow: View? = null
    private var cursoSig: String? = null

    /** Fila «En curso» arriba del todo (películas a medias y series empezadas de esta sección), tarjetas 16:9 con lo que
     *  queda y una barra de progreso naranja (propuesta Figma 53-1690). Se rehace al volver del reproductor. */
    private fun buildCurso() {
        val c = this
        val list = VodResume.forSection(c, section)
        // 0.8.23: sin cambios, la fila no se rehace (al volver del reproductor no parpadea)
        val sig = list.joinToString("|") { "${it.key}@${it.posMs / 60_000}" }
        if (cursoRow != null && sig == cursoSig) return
        cursoSig = sig
        val old = cursoRow
        val hadFocus = old?.findFocus() != null
        val firstWasCurso = old != null && firstCard != null && isInside(firstCard!!, old)
        if (old != null) { rowsCol.removeView(old); cursoRow = null; if (firstWasCurso) firstCard = null }
        Log.i(TAG, "fila En curso: ${list.size} tarjetas (${sectionName(section)})")
        if (list.isEmpty()) {
            val r0 = rowsCol.getChildAt(0)
            if (firstWasCurso && r0 != null) { firstCard = firstIn(r0); if (hadFocus && detail == null) firstCard?.requestFocus() }
            return
        }
        status.visibility = View.GONE
        val row = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        row.addView(Ui.text(c, "En curso", 16f, Ui.TEXT, true), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = c.dp(48); bottomMargin = c.dp(8) })
        val strip = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(48), c.dp(8), c.dp(48), c.dp(10)) }
        val hs = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; isFocusable = false; clipChildren = false; clipToPadding = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(strip) }
        for (e in list) strip.addView(cursoCard(e, row), LinearLayout.LayoutParams(c.dp(176), c.dp(99)).apply { rightMargin = c.dp(14) })
        row.addView(hs, LinearLayout.LayoutParams(-1, -2))
        rowsCol.addView(row, 0, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(14) })
        cursoRow = row
        val first = strip.getChildAt(0)
        if (firstCard == null || firstWasCurso) {
            firstCard = first
            if (detail == null && (old == null || hadFocus)) first.requestFocus()
        }
    }

    private fun isInside(v: View, parent: View): Boolean { var p: Any? = v; while (p is View) { if (p === parent) return true; p = p.parent }; return false }
    private fun firstIn(row: View): View? { val g = row as? ViewGroup ?: return null; for (i in 0 until g.childCount) { val v = g.getChildAt(i); if (v is HorizontalScrollView) return (v.getChildAt(0) as? ViewGroup)?.getChildAt(0) }; return null }

    private fun cursoCard(e: VodResume.Entry, row: View): View {
        val c = this
        val f = FrameLayout(c).apply { isFocusable = true; isFocusableInTouchMode = true; background = Ui.rounded(0x14FFFFFF, c.dpf(12f)); clipToOutline = true }
        val img = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        f.addView(img, FrameLayout.LayoutParams(-1, -1))
        f.addView(View(c).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xE0000000.toInt())) }, FrameLayout.LayoutParams(-1, c.dp(60), Gravity.BOTTOM))
        val label = if (e.episode.isNotBlank()) "${e.series} · ${e.episode.substringBefore(" · ")}" else e.title
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(c, label, 11f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(Ui.text(c, VodResume.leftLabel(e.leftMs), 11f, Ui.TEXT_DIM, true), LinearLayout.LayoutParams(-2, -2).apply { topMargin = c.dp(2) })
            val bar = Ui.Progress(c, 3); bar.set(e.fraction)
            addView(bar, LinearLayout.LayoutParams(-1, c.dp(3)).apply { topMargin = c.dp(5) })
        }
        f.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(c.dp(8), 0, c.dp(8), c.dp(7)) })
        val ring = View(c).apply { background = Ui.rounded(0, c.dpf(12f), Color.WHITE, c.dp(3)); visibility = View.INVISIBLE }
        f.addView(ring, FrameLayout.LayoutParams(-1, -1))
        Ui.shadow(f)
        if (e.image != null) ImageCache.get(c, e.image, c.dp(200)) { b -> if (b != null) img.setImageBitmap(b) }
        val hero = VodItem('M', e.videoId, if (e.series.isNotBlank()) e.series else e.title, e.episode.ifBlank { VodResume.leftLabel(e.leftMs) }, land = e.image)
        f.setOnFocusChangeListener { v, has ->
            v.animate().cancel()
            v.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f).translationZ(if (has) c.dpf(8f) else 0f)
                .setStartDelay(0).setDuration(if (has) 160 else 120).setInterpolator(Ui.FOSI).withLayer().start()
            ring.visibility = if (has) View.VISIBLE else View.INVISIBLE
            if (has) { lastFocused = v; ui.removeCallbacks(heroPending); heroNext = hero; ui.postDelayed(heroPending, 220); rowsScroll.smoothScrollTo(0, row.top) }
        }
        f.setOnClickListener { Log.i(TAG, "En curso: ${e.key} ${e.videoId} en ${Ui.clock(e.posMs)}"); startActivity(playIntent(e.videoId, e.title, e.series.ifBlank { e.title }, e.episode, e.image, e.services, e.key)) }
        return f
    }

    override fun onRestart() { super.onRestart(); buildCurso() }

    private fun closeDetail(): Boolean {
        val d = detail ?: return false
        root.removeView(d); detail = null
        (lastFocused ?: firstCard)?.requestFocus()
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) {
                if (!closeDetail()) { Log.i(TAG, "Atrás en filas: vuelta a la pantalla de inicio"); ZapState.wantHome = true; releaseImages(); finish(); overridePendingTransition(0, 0) }
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

/**
 * 0.8.25 (B19, foto de David): velo del destacado que se funde HASTA el borde derecho.
 * Antes era una vista de 420 dp con margen derecho de 180 dp: el degradado se acababa a mitad de la imagen
 * con un corte vertical duro. Ahora cubre todo el ancho (la imagen son los 600 dp derechos) y el alfa
 * llega a 0 en el borde, con paradas suaves; abajo, fundido hacia las filas.
 */
private class HeroScrim(c: android.content.Context) : View(c) {
    private val paint = android.graphics.Paint()
    private val bg = 0xFF080A10.toInt()
    private var hor: android.graphics.Shader? = null
    private var ver: android.graphics.Shader? = null
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        // imagen a la derecha (600/960 ≈ 0,625 del ancho a 1080p); a la izquierda, opaco (columna del título)
        // 0.8.26 (B26): el cartel empieza a 600/960; se cubre su borde izquierdo (opaco un tramo
        // dentro de la imagen) y el velo llega a alfa 0 en el borde derecho.
        val imgStart = 1f - 600f / 960f
        val hColors = intArrayOf(bg, bg, 0xF2080A10.toInt(), 0x99080A10.toInt(), 0x40080A10.toInt(), 0x00080A10)
        val hPos = floatArrayOf(0f, imgStart + 0.10f, imgStart + 0.22f, 0.72f, 0.90f, 1f)
        hor = android.graphics.LinearGradient(0f, 0f, w.toFloat(), 0f, hColors, hPos, android.graphics.Shader.TileMode.CLAMP)
        val vColors = intArrayOf(0x00080A10, 0x00080A10, 0xE6080A10.toInt(), bg)
        val vPos = floatArrayOf(0f, 0.55f, 0.82f, 1f)
        ver = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), vColors, vPos, android.graphics.Shader.TileMode.CLAMP)
    }
    override fun onDraw(cv: android.graphics.Canvas) {
        paint.shader = hor; cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = ver; cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }
}
