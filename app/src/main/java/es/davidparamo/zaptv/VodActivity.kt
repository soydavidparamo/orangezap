package es.davidparamo.zaptv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import java.util.concurrent.Executors

/**
 * Bajo demanda: Cine / Series / Deportes. 0.9.3: la interfaz es la de la Figma «Propuesta 0.9.2» (VodViews.kt):
 * 4.1–4.3 filas con destacado que sigue al foco, 4.4a esqueleto (pastilla «Cargando…» a los 4 s), 4.4b vacío con salidas,
 * 4.5/4.6 fichas. Atrás: ficha -> filas -> pantalla de inicio (PlayerActivity abre el inicio al volver).
 */
class VodActivity : Activity() {
    companion object {
        const val TAG = "ZapTV-VOD"
        const val EXTRA_SECTION = "section"
        private val SPORT = Regex("deport|sport|fútbol|futbol|tenis|motor|boxeo|nba|golf|ciclismo|atletismo|olímp|combate", RegexOption.IGNORE_CASE)
        fun sectionName(s: Char) = VodUi.sectionName(s)
        private const val FAV = "vod_fav"
    }

    private val ui = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(3)
    private lateinit var api: OrangeApi
    private var section = 'C'
    private lateinit var root: FrameLayout
    private lateinit var browse: VodBrowseView
    private var detail: VodDetailView? = null
    @Volatile private var gone = false
    private val loadingNotice = Runnable { browse.showLoadingNotice() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        api = OrangeApi(applicationContext)
        section = intent.getStringExtra(EXTRA_SECTION)?.firstOrNull() ?: 'C'
        root = FullRedrawFrame(this).apply { setBackgroundColor(VodUi.BG) }
        setContentView(root)
        browse = VodBrowseView(this, section)
        browse.onOpen = { openDetail(it) }
        browse.onCurso = { e -> Log.i(TAG, "En curso: " + e.key + " " + e.videoId + " en " + Ui.clock(e.posMs)); startActivity(playIntent(e.videoId, e.title, e.series.ifBlank { e.title }, e.episode, e.image, e.services, e.key, false)) }
        root.addView(browse, FrameLayout.LayoutParams(-1, -1))
        browse.showSkeleton()
        ui.postDelayed(loadingNotice, 4000)
        browse.setCurso(VodResume.forSection(this, section))
        load()
    }

    private fun releaseImages() {
        fun walk(v: View) { if (v is ImageView) v.setImageDrawable(null); if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
        walk(root)
    }

    override fun onDestroy() { gone = true; io.shutdownNow(); ui.removeCallbacksAndMessages(null); super.onDestroy() }
    override fun onRestart() { super.onRestart(); browse.setCurso(VodResume.forSection(this, section)) }

    /** Raíces por sección (catálogo de Orange; los nombres de catálogo no se enseñan, #11). */
    private fun roots(): List<String> = when (section) {
        'C' -> listOf("TVPLAY_14028", "SKY_10016")
        'S' -> listOf("SKY_10026", "SKY_10035", "SKY_10038")
        else -> listOf("SKY_10001")
    }

    private fun goSection(s: Char) { startActivity(Intent(this, VodActivity::class.java).putExtra(EXTRA_SECTION, s.toString())); finish(); overridePendingTransition(0, 0) }
    private fun backHome() { ZapState.wantHome = true; releaseImages(); finish(); overridePendingTransition(0, 0) }
    private fun backLive() { releaseImages(); finish(); overridePendingTransition(0, 0) }

    /** 4.4b: sin contenido (o sin catálogo): salidas a las otras secciones y al directo; foco en la primera. */
    private fun showEmpty(title: String, detail: String) {
        ui.removeCallbacks(loadingNotice)
        if (browse.hasRows) return
        val others = listOf('C', 'S', 'D').filter { it != section }
        val acts = others.map { s -> Triple("Ir a " + VodUi.sectionName(s), R.drawable.ic_grid) { goSection(s) } } +
            Triple("Volver al directo", R.drawable.ic_live) { backLive() }
        browse.showEmpty(title, detail, acts)
    }

    private fun emptyTexts(): Pair<String, String> {
        val n = VodUi.sectionName(section).lowercase()
        val others = listOf('C', 'S', 'D').filter { it != section }.joinToString(" o ") { VodUi.sectionName(it) }
        val what = if (section == 'C') "cine" else n
        return ("Ahora no hay " + what + " bajo demanda") to ("Tu oferta de Orange no tiene " + what + " bajo demanda en este momento. Puedes mirar " + others + ", o volver al directo.")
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
                    else if (h.isNotEmpty()) heads += h else if (l.isNotEmpty()) heads += VodItem('H', r, when (r) { "SKY_10035" -> "Series infantiles"; "SKY_10038" -> "Series documentales"; else -> VodUi.sectionName(section) })
                }
            } catch (e: Exception) {
                Log.w(TAG, "raíces " + roots() + ": " + e.message)
                ui.post { showEmpty("No se pudo cargar " + VodUi.sectionName(section), "Orange no ha respondido. Puede ser la conexión. Prueba otra sección o vuelve al directo.") }
                return@execute
            }
            Log.i(TAG, "sección " + VodUi.sectionName(section) + ": " + heads.size + " filas en " + (System.currentTimeMillis() - t0) + " ms")
            if (heads.isEmpty()) { ui.post { val (t, d) = emptyTexts(); showEmpty(t, d) }; return@execute }
            heads.take(18).forEachIndexed { i, h ->
                if (gone) return@execute
                try {
                    var items = api.vodList(h.id).filter { it.kind == 'M' || it.kind == 'S' }
                    if (items.isEmpty()) items = api.vodList(h.id).filter { it.kind == 'H' }.take(3).flatMap { api.vodList(it.id).filter { x -> x.kind == 'M' || x.kind == 'S' } }
                    items = items.distinctBy { it.id }.take(40)
                    if (items.isNotEmpty()) {
                        Log.i(TAG, "  fila " + (i + 1) + " «" + h.title + "»: " + items.size + " elementos")
                        ui.post { if (!gone) { ui.removeCallbacks(loadingNotice); browse.addRow(h.title, items) } }
                    }
                } catch (e: Exception) { Log.w(TAG, "  fila «" + h.title + "»: " + e.message) }
            }
            ui.post { if (!browse.hasRows) { val (t, d) = emptyTexts(); showEmpty(t, d) } }
        }
    }

    private fun favs() = getSharedPreferences(FAV, MODE_PRIVATE)

    private fun openDetail(item: VodItem) {
        closeDetail()
        Log.i(TAG, "ficha " + item.kind + " " + item.id + " «" + item.title + "»")
        val resume = if (item.kind == 'S') 0L else VodResume.positionOf(this, item.id)
        val d = VodDetailView(this, section, item, resume, favs().getBoolean(item.id, false))
        d.resumeOf = { id -> VodResume.all(this).firstOrNull { it.videoId == id } }
        d.onFav = { on -> favs().edit().putBoolean(item.id, on).apply(); Log.i(TAG, "favorito " + item.id + " = " + on) }
        d.onPlay = { fromStart -> startActivity(playIntent(item.id, item.title, item.title, "", item.land ?: item.poster, item.services, "M:" + item.id, fromStart)) }
        d.onSeason = { sid -> loadEpisodes(sid, d, item) }
        d.onEpisode = { e, list ->
            val ep = epName(e)
            val rest = list.dropWhile { it.id != e.id }.drop(1)
            startActivity(playIntent(e.id, item.title + " · " + ep, item.title, ep, e.land ?: e.poster ?: item.land ?: item.poster, e.services, "S:" + item.id, false)
                .putExtra("queueIds", rest.map { it.id }.toTypedArray())
                .putExtra("queueEps", rest.map { epName(it) }.toTypedArray())
                .putExtra("queueImgs", rest.map { it.land ?: it.poster ?: item.land ?: item.poster ?: "" }.toTypedArray())
                .putExtra("queueSvc", rest.map { it.services.joinToString(",") }.toTypedArray()))
        }
        root.addView(d, FrameLayout.LayoutParams(-1, -1))
        detail = d
        Ui.fadeIn(d, 0f, 160)
        if (item.kind != 'S') {
            d.focusFirst()
            if (item.services.isNotEmpty()) io.execute {
                val ent = try { api.entitlements() } catch (_: Exception) { return@execute }
                if (item.services.none { it in ent }) ui.post { if (detail === d) d.msg.text = "No está en tus paquetes de Orange: solo se podrá ver si lo tienes alquilado o comprado." }
            }
        } else {
            d.msg.text = "Cargando temporadas…"
            io.execute {
                val ss = try { api.vodSeasons(item.id) } catch (e: Exception) { Log.w(TAG, "temporadas " + item.id + ": " + e.message); ui.post { if (detail === d) d.msg.text = "No se pudieron cargar las temporadas." }; return@execute }
                ui.post { if (detail === d) { d.msg.text = ""; d.setSeasons(ss) } }
            }
        }
    }

    private fun epName(e: VodItem) = "T" + e.season + " E" + e.episode + " · " + e.title

    private fun loadEpisodes(seasonId: String, d: VodDetailView, item: VodItem) {
        d.msg.text = "Cargando episodios…"
        io.execute {
            val list = try { api.vodEpisodes(seasonId) } catch (e: Exception) { ui.post { if (detail === d) d.msg.text = "No se pudieron cargar los episodios." }; return@execute }
            Log.i(TAG, "temporada " + seasonId + ": " + list.size + " episodios (" + item.title + ")")
            ui.post { if (detail === d) d.setEpisodes(list) }
        }
    }

    /** Reproductor VOD: título completo, serie/película y episodio (carga), imagen, clave de «En curso» y [fromStart]. */
    private fun playIntent(id: String, title: String, series: String, episode: String, img: String?, svc: List<String>, key: String, fromStart: Boolean) =
        Intent(this, VodPlayerActivity::class.java).putExtra("id", id).putExtra("title", title).putExtra("series", series)
            .putExtra("episode", episode).putExtra("img", img).putExtra("sec", section.toString()).putExtra("key", key)
            .putExtra("fromStart", fromStart).putStringArrayListExtra("svc", ArrayList(svc))

    private fun closeDetail(): Boolean {
        val d = detail ?: return false
        root.removeView(d); detail = null
        browse.restoreFocus()
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP && !closeDetail()) { Log.i(TAG, "Atrás en filas: vuelta a la pantalla de inicio"); backHome() }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
