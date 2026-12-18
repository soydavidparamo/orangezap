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
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Pantalla principal / barra de zapping (Figma 01 y 02): velo inferior degradado sobre el directo, filas
 * Recientes/Favoritos con tarjetas 16:9 y la ficha del canal enfocado dentro de la fila, botones píldora y autocierre.
 * Se crea una vez y se reutiliza (PlayerActivity la muestra/oculta encima del vídeo; solo se reconstruye si cambian
 * recientes/favoritos).
 */
class ZapBarView(
    context: Context,
    private val onZap: (Channel) -> Unit,
    private val onClose: () -> Unit,
    private val onSettings: (() -> Unit)? = null,
    private val onOrange: (() -> Unit)? = null,
    private val onGuide: (() -> Unit)? = null,
    private val autoHideMs: Long = 10_000,
    private val statusLine: String? = null,
    private val topPadDp: Int = 80,
    private val actions: BannerActions? = null,
    /** Aviso hacia fuera (PlayerActivity) cuando cambia un favorito desde la ficha. */
    private val onFavoritesChanged: () -> Unit = {},
    /** 0.8.18: pestañas Cine/Series/Deportes = contenidos bajo demanda (VodActivity). */
    private val onVod: ((Char) -> Unit)? = null,
    /** 0.8.18: Atrás en la pantalla de inicio (si es null, Atrás cierra la barra como antes). */
    private val onBack: (() -> Unit)? = null,
) : FrameLayout(context), TopBound {

    private companion object { const val SAFE_DP = 48 }
    private val handler = Handler(Looper.getMainLooper())
    private val autoHide = Runnable { onClose() }
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    /** Borde superior del contenido visible (coordenadas del padre), para que el reloj no se solape. */
    override fun contentTop(): Int = top + content.top + content.paddingTop
    private var firstFocus: View? = null
    private val rows = ArrayList<Pair<Char, CardRow>>()
    fun refreshStates() { rows.forEach { it.second.refreshStates() } }
    /** Selección recordada (sección, índice) para que reconstruir la barra no mueva el foco. */
    private var savedSection = ' '
    // declarados antes de init: build() (llamado en init) los rellena
    private var tabs: List<Tab> = emptyList()
    private val tabPills = ArrayList<Pair<Tab, Ui.Pill>>()
    private var curTab = ' '
    private val rowHost = FrameLayout(context).apply { clipChildren = false; clipToPadding = false }
    private val rowCache = HashMap<Char, Pair<String, CardRow>>()
    private val emptyText = Ui.text(context, "", 16f, Ui.TEXT_DIM).apply { setPadding(context.dp(SAFE_DP), context.dp(24), 0, context.dp(24)) }
    private var pendingKey = ' '
    private val selectPending = Runnable { if (pendingKey != ' ') selectTab(pendingKey, focusRow = false) }
    private var savedIdx = -1
    var liveId: String? = null
        set(v) { field = v; rows.forEach { it.second.liveId = v } }

    private var pillRow: LinearLayout? = null
    private val sectionTitle = V092.t(context, "", 30f, V092.TEXT, true)
    init {
        // 0.9.3.1 (David 21:23): se recupera el velo inferior de la 0.9.2.1. El marco 1.1 del Figma no lo dibuja porque su
        // fondo es #0B0C12 liso (sin vídeo); sobre el directo real, sin velo, las pestañas y botones (blanco 20 %) no se leen.
        background = DitherGradient(intArrayOf(Color.TRANSPARENT, 0xD8000000.toInt(), 0xD8000000.toInt(), 0xF805060A.toInt()))
        content.setPadding(context.dp(SAFE_DP), context.dp(topPadDp), context.dp(SAFE_DP), V092.px(context, V092.SAFE_Y)) // 0.9.2.1: zona segura 96/54
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        isFocusable = false
        clipChildren = false
        content.clipChildren = false
        content.clipToPadding = false
        build()
    }

    // ---- 0.8.12: aterrizaje con sistema de pestañas (Figma 01 · Pantalla principal, nodo 5-122) ----
    /** Pestaña: de canales ([list]) o de acción ([action]: Guía, Ajustes, Abrir Orange TV). */
    private class Tab(val key: Char, val label: String, val icon: Int, val list: (() -> List<Channel>)?, val action: (() -> Unit)?)

    private fun build() {
        val c = context
        content.removeAllViews()
        rows.clear(); rowCache.clear(); tabPills.clear()
        firstFocus = null
        pillRow = null
        val hint = statusLine ?: if (Zapper.orangeInstalled(c)) (if (onBack != null) "◀ ▶ elegir · OK abrir · Atrás dos veces salir" else "◀ ▶ elegir · OK cambiar · Atrás cerrar")
        else "No se encuentra com.orange.es.stb en este aparato"
        // Cabecera: marca OrangeZap (Figma 42-445) + nombre + ayuda
        // 0.9.2.1 (Figma 1.1 Inicio 257-521): cabecera = lockup OrangeZap (58 px de alto) · hueco · pistas de tecla
        // (◀ ▶ Elegir · OK Cambiar · Atrás Cerrar, hueco 16 px); 24 px entre bloques
        content.addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // 0.9.3 (Figma 1.1 corregido): marca 40×40 px, 20 px, «OrangeZap» Bold 32 px
            addView(android.widget.ImageView(c).apply { setImageResource(R.drawable.ic_orangezap_mark) }, LinearLayout.LayoutParams(V092.px(c, 40f), V092.px(c, 40f)))
            addView(Ui.spacer(c, V092.px(c, 20f), 1))
            addView(V092.t(c, "OrangeZap", 32f, Ui.TEXT, true))
            addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
            if (statusLine != null || !Zapper.orangeInstalled(c)) addView(V092.t(c, hint, 24f, V092.DIM))
            else addView(KeyHint.row(c, 16f, "◀ ▶" to "Elegir", "OK" to "Cambiar", "Atrás" to (if (onBack != null) "Salir" else "Cerrar"))) // B42 (David 23:18): en el inicio, Atrás sale
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, V092.px(c, 100f)))
        content.addView(Ui.spacer(c, 1, V092.px(c, 24f) - c.dp(8)))

        val all = ChannelStore.load(c).filter { it.usable }.sortedBy { it.lcn ?: Int.MAX_VALUE }
        val list = ArrayList<Tab>()
        list += Tab('R', "Recientes", R.drawable.ic_history, { ChannelStore.recents(c) }, null)
        list += Tab('F', "Favoritos", R.drawable.ic_star_outline, { ChannelStore.favorites(c) }, null)
        // 0.8.18: Cine/Series/Deportes abren el catálogo bajo demanda (ya no filtran canales por número)
        onVod?.let { v ->
            // 0.8.23: iconos Material Symbols Rounded del Figma 49:402 (app/ic_movie, app/ic_tv_gen, app/ic_sports_soccer)
            list += Tab('C', "Cine", R.drawable.ic_movie, null) { v('C') }
            list += Tab('S', "Series", R.drawable.ic_tv_gen, null) { v('S') }
            list += Tab('D', "Deportes", R.drawable.ic_sports_soccer, null) { v('D') }
        }
        // 0.8.23: Guía siempre, entre Deportes y Ajustes (Figma 49:402, «Pestaña Guía» 50:818)
        onGuide?.let { g -> list += Tab('G', "Guía", R.drawable.ic_guide, null) { g() } }
        onSettings?.let { s -> list += Tab('A', "Ajustes", R.drawable.ic_settings, null) { s() } }
        onOrange?.let { o -> list += Tab('O', "Abrir Orange TV", R.drawable.ic_tv, null) { o() } }
        tabs = list

        // Fila de pestañas (pastillas 100 px de radio): holgura de 8 dp para la escala del foco, sin recortes
        val tabRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(8), c.dp(8), c.dp(8), c.dp(8)) }
        for (t in tabs) {
            // 0.8.23: tamaño del Figma 49:402 (px/2): alto 66 px = 33 dp, relleno 40/16 px = 20/8 dp, icono 32 px = 16 dp,
            // hueco icono-texto 4 px = 2 dp (8 px = 4 dp en Recientes), texto Inter Bold 28 px = 14 sp, 8 px = 4 dp entre pestañas
            // 0.9.2.1 (Figma v092/Chip): solo texto Bold 28 px, relleno 28 px a los lados y 12/8 px arriba/abajo, indicador
            // naranja 40×5 px bajo el texto si está seleccionada; 16 px entre pestañas
            val p = Ui.Pill(c, t.label).apply {
                minHeight = V092.px(c, 65f); minimumHeight = V092.px(c, 65f) // 0.9.3: v092/Chip 65 px
                setPadding(V092.px(c, 28f), V092.px(c, 12f), V092.px(c, 28f), V092.px(c, 8f + 11f))
                setTextColor(V092.W80)
            }
            val prev = p.onFocusChangeListener
            p.setOnFocusChangeListener { v, f ->
                prev?.onFocusChange(v, f)
                // Pestaña de canales: el contenido cambia al pasar por ella (con 160 ms de margen al recorrerlas)
                if (f && t.list != null && t.key != curTab) { pendingKey = t.key; handler.removeCallbacks(selectPending); handler.postDelayed(selectPending, 160) }
            }
            p.onPress { if (t.action != null) t.action.invoke() else { handler.removeCallbacks(selectPending); selectTab(t.key, focusRow = true) } }
            tabRow.addView(p, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = V092.px(c, 16f) })
            tabPills += t to p
        }
        pillRow = tabRow
        content.addView(android.widget.HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false; isFocusable = false; clipChildren = false; clipToPadding = false; overScrollMode = OVER_SCROLL_NEVER
            addView(tabRow)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = -c.dp(8); bottomMargin = V092.px(c, 24f) - c.dp(8) + V092.px(c, 7f) }) // Figma «Pestañas»: marco de 72 px con chips de 65 (7 px libres debajo)
        // título de sección (Figma: «Recientes», Bold 30 px)
        content.addView(sectionTitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        firstFocus = tabPills.firstOrNull()?.second

        (rowHost.parent as? android.view.ViewGroup)?.removeView(rowHost)
        rowHost.removeAllViews()
        content.addView(rowHost, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(-c.dp(SAFE_DP), V092.px(c, 12f), -c.dp(SAFE_DP), V092.px(c, 52f)) // 0.9.3: tarjetas en y 812, bloque hasta y 1026 (columna de tarjeta 150 px: 109 + nombre 41)
        })
        val start = if (curTab != ' ' && tabs.any { it.key == curTab }) curTab else if (ChannelStore.recents(c).isNotEmpty()) 'R' else 'F'
        curTab = ' '
        selectTab(start, focusRow = false, animate = false)
    }

    /** Muestra la fila de la pestaña [key] (filas reutilizadas mientras no cambie su lista de canales). */
    private fun selectTab(key: Char, focusRow: Boolean, animate: Boolean = true) {
        val t = tabs.firstOrNull { it.key == key && it.list != null } ?: return
        pendingKey = ' '
        if (key != curTab) {
            curTab = key
            sectionTitle.text = t.label
            tabPills.forEach { (tb, p) -> p.selectedTab = tb.key == key }
            val chs = t.list!!.invoke()
            rowHost.removeAllViews()
            rows.clear()
            if (chs.isEmpty()) {
                emptyText.text = when (key) {
                    'R' -> "Aún no hay canales recientes."
                    'F' -> "Aún no hay favoritos. Márcalos con la estrella de la ficha o en Ajustes."
                    else -> "No hay canales de ${t.label.lowercase()} en tu lista."
                }
                rowHost.addView(emptyText)
            } else {
                val sig = chs.joinToString(",") { it.id }
                val row = rowCache[key]?.takeIf { it.first == sig }?.second ?: newRow(key, chs).also { rowCache[key] = sig to it }
                row.liveId = liveId
                rowHost.addView(row, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                rows += key to row
                row.refreshFicha()
                if (animate) Ui.fadeIn(row, 6f, 160) // las tarjetas se animan una sola vez en show(), tras colocar el foco
            }
            if (animate && chs.isEmpty()) Ui.fadeIn(emptyText, 6f, 160)
        }
        if (focusRow) rows.firstOrNull()?.second?.let { r ->
            val k = r.cards.indexOfFirst { it.channel.id == liveId }
            r.requestCard(if (savedSection == key && savedIdx >= 0) savedIdx else if (k >= 0) k else 0)
        }
    }

    private fun newRow(key: Char, list: List<Channel>): CardRow {
        val c = context
        return CardRow(c, list, showNumber = true, radiusDp = 12f, safeLeftPx = c.dp(SAFE_DP),
            onPick = { ch -> handler.removeCallbacks(autoHide); onZap(ch) },
            onFocusIdx = { i -> savedSection = key; savedIdx = i },
            actions = actions,
            onFavChanged = { _, _ -> post { refreshFavorites(key) } },
            rightEntersButtons = false, fichaWidthFigPx = 420f, liveFicha = true)
    }

    private fun tabPill(key: Char): Ui.Pill? = tabPills.firstOrNull { it.first.key == key }?.second

    /**
     * Favoritos cambiados desde una ficha: la fila de Favoritos se rehace (al momento si está a la vista, conservando
     * la posición del foco si el cambio vino de ella).
     */
    private fun refreshFavorites(from: Char) {
        rowCache.remove('F')
        if (curTab == 'F') {
            val old = rows.firstOrNull()?.second
            val oldIdx = old?.focusedIdx ?: -1
            val hadFocus = old?.hasFocus() == true
            curTab = ' '
            selectTab('F', focusRow = false)
            val r = rows.firstOrNull()?.second
            if (hadFocus || from == 'F') { if (r != null) r.requestCard(oldIdx.coerceAtLeast(0).coerceAtMost(r.cards.size - 1)) else tabPill('F')?.requestFocus() }
        }
        onFavoritesChanged()
    }

    /** Al abrir: el foco cae en el canal que se está viendo (Favoritos, luego Recientes); si no está, en lo último elegido. */
    private fun focusInitial() {
        val c = context
        for (key in listOf('F', 'R')) {
            val l = (if (key == 'F') ChannelStore.favorites(c) else ChannelStore.recents(c))
            val k = l.indexOfFirst { it.id == liveId }
            if (k >= 0) { selectTab(key, focusRow = false); rows.firstOrNull()?.second?.requestCard(k); return }
        }
        val r = rows.firstOrNull()?.second
        when {
            r != null && savedSection == curTab && savedIdx >= 0 -> r.requestCard(savedIdx)
            r != null -> r.requestCard(0)
            else -> (tabPill(curTab) ?: firstFocus)?.requestFocus()
        }
    }

    /** Reconstruye la barra (p. ej. al volver de Ajustes) conservando la tarjeta seleccionada. */
    fun rebuild() { build(); focusInitial() }

    fun signature(): String = ChannelStore.recents(context).joinToString(",") { it.id } + "|" + ChannelStore.favorites(context).joinToString(",") { it.id } + "|" + ChannelStore.load(context).size

    private val veil = ValueAnimator.ofInt(0, 255).apply {
        duration = 150; interpolator = Ui.DECEL
        addUpdateListener { background?.alpha = it.animatedValue as Int }
    }

    private fun sections(): List<View> = (0 until content.childCount).map { content.getChildAt(it) }

    /** Entrada por microsecciones: velo en 150 ms y cada sección (cabecera, filas, botones) 30 ms después de la anterior. */
    fun animateIn() {
        animate().cancel(); alpha = 1f
        veil.cancel(); veil.start()
        Ui.stagger(sections(), dxDp = 0f, dyDp = 14f, stepMs = 30, ms = 170)
        rows.forEach { it.second.refreshFicha() }
        post { focusInitial(); rows.forEachIndexed { i, r -> r.second.animateCards(60L + i * 40L) } }
        scheduleAutoHide()
    }

    fun animateOut(end: () -> Unit) {
        handler.removeCallbacksAndMessages(null)
        veil.cancel()
        val secs = sections().reversed()
        secs.forEachIndexed { i, v ->
            v.animate().cancel()
            v.animate().alpha(0f).translationY(context.dpf(10f)).setStartDelay(i * 15L).setDuration(110).setInterpolator(Ui.FOSI).withLayer().start()
        }
        animate().cancel()
        animate().alpha(0f).setStartDelay(60).setDuration(110).withEndAction { alpha = 1f; Ui.settle(secs); end() }.start()
    }

    fun scheduleAutoHide() {
        handler.removeCallbacks(autoHide)
        if (autoHideMs > 0) handler.postDelayed(autoHide, autoHideMs)
    }

    fun release() = handler.removeCallbacksAndMessages(null)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        scheduleAutoHide()
        // Botones inferiores: IZQ. en el primero y DER. en el último no saltan a otra fila (en r2 DER. desde Ajustes
        // acababa en Recientes). Mantener pulsado tampoco se escapa.
        pillRow?.let { row ->
            val f = row.findFocus()
            if (f != null && (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT)) {
                val idx = (0 until row.childCount).indexOfFirst { row.getChildAt(it) === f || (row.getChildAt(it) as? android.view.ViewGroup)?.let { g -> f.parent === g } == true }
                val last = row.childCount - 1
                if ((event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && idx == last) || (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && idx == 0)) return true
            }
        }
        // 0.8.12 pestañas: ABAJO desde una pestaña entra en la fila; ARRIBA desde una tarjeta vuelve a la pestaña elegida
        val down = event.action == KeyEvent.ACTION_DOWN
        val inTabs = pillRow?.findFocus() != null
        val row = rows.firstOrNull()?.second
        if (inTabs && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down && event.repeatCount == 0) {
                val f = pillRow?.findFocus()
                val t = tabPills.firstOrNull { it.second === f }?.first
                if (t?.list != null && t.key != curTab) { handler.removeCallbacks(selectPending); selectTab(t.key, focusRow = false) }
                rows.firstOrNull()?.second?.let { r -> val k = r.cards.indexOfFirst { it.channel.id == liveId }; r.requestCard(if (savedSection == curTab && savedIdx >= 0) savedIdx else if (k >= 0) k else 0) }
            }
            return true
        }
        if (inTabs && event.keyCode == KeyEvent.KEYCODE_DPAD_UP) return true
        if (row != null && row.hasFocus() && !row.inButtons && event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (down && event.repeatCount == 0) tabPill(curTab)?.requestFocus()
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP && rows.none { it.second.backFromButtons() }) (onBack ?: onClose)()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
