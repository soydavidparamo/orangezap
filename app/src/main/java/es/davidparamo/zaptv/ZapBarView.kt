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
    private var favAnchor = 0
    private var favTitle: View? = null
    private var savedIdx = -1
    var liveId: String? = null
        set(v) { field = v; rows.forEach { it.second.liveId = v } }

    private var pillRow: LinearLayout? = null
    init {
        background = DitherGradient(intArrayOf(Color.TRANSPARENT, 0xD8000000.toInt(), 0xD8000000.toInt(), 0xF805060A.toInt()))
        content.setPadding(context.dp(SAFE_DP), context.dp(topPadDp), context.dp(SAFE_DP), context.dp(24))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        isFocusable = false
        clipChildren = false
        content.clipChildren = false
        content.clipToPadding = false
        build()
    }

    private fun build() {
        val c = context
        content.removeAllViews()
        rows.clear()
        firstFocus = null
        pillRow = null
        val hint = statusLine ?: if (Zapper.orangeInstalled(c)) "Izq./der. elegir · OK cambiar · Atrás cerrar"
        else "No se encuentra com.orange.es.stb en este aparato"
        content.addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            addView(Ui.text(c, "ZapTV", 24f, Ui.TEXT, true))
            addView(Ui.spacer(c, c.dp(14), 1))
            addView(Ui.text(c, hint, 13f, Ui.TEXT_DIM).apply { setPadding(0, 0, 0, c.dp(3)) })
        })
        content.addView(Ui.spacer(c, 1, c.dp(14)))

        val recents = ChannelStore.recents(c)
        val favs = ChannelStore.favorites(c)
        if (recents.isNotEmpty()) section('R', "Recientes", recents)
        favAnchor = content.childCount
        if (favs.isNotEmpty()) section('F', "Favoritos", favs)
        if (rows.isEmpty()) content.addView(Ui.text(c, "Aún no hay canales. Marca favoritos en Ajustes.", 16f, Ui.TEXT_DIM))
        if (onSettings != null || onOrange != null || onGuide != null) {
            // holgura de 8 dp alrededor para la escala 1,06 y la sombra del foco; sin recorte en ningún padre
            val buttons = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(8), c.dp(8), c.dp(8), c.dp(8)) }
            fun btn(label: String, icon: Int, action: () -> Unit) = Ui.Pill(c, label, icon, large = true).apply {
                onPress(action)
                buttons.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = c.dp(12) })
            }
            onOrange?.let { btn("Abrir Orange TV", R.drawable.ic_tv) { it() } }
            onGuide?.let { btn("Guía", R.drawable.ic_guide) { it() } }
            onSettings?.let { btn("Ajustes", R.drawable.ic_settings) { it() } }
            pillRow = buttons
            content.addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = -c.dp(8) })
            if (firstFocus == null) firstFocus = buttons.getChildAt(0)
        }
    }

    private fun section(key: Char, title: String, list: List<Channel>, at: Int = -1) {
        val c = context
        val t = Ui.text(c, title, 15f, Ui.TEXT_DIM, true)
        if (at >= 0) content.addView(t, at) else content.addView(t)
        if (key == 'F') favTitle = t
        val row = CardRow(c, list, showNumber = true, radiusDp = 12f, safeLeftPx = c.dp(SAFE_DP),
            onPick = { ch -> handler.removeCallbacks(autoHide); onZap(ch) },
            onFocusIdx = { i -> savedSection = key; savedIdx = i },
            actions = actions,
            onFavChanged = { _, _ -> post { refreshFavorites(key) } },
            rightEntersButtons = false)
        row.liveId = liveId
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(-c.dp(SAFE_DP), 0, -c.dp(SAFE_DP), c.dp(6)) // a todo el ancho: 8 tarjetas + parte de la 9.ª
        }
        if (at >= 0) content.addView(row, at + 1, lp) else content.addView(row, lp)
        rows += key to row
    }

    /**
     * La fila Favoritos se rehace al momento al marcar/desmarcar desde una ficha (sin tocar Recientes ni mover el foco
     * si el cambio vino de Recientes). Si vino de la propia fila Favoritos, el foco queda en la posición más cercana.
     */
    private fun refreshFavorites(from: Char) {
        val favs = ChannelStore.favorites(context)
        val old = rows.firstOrNull { it.first == 'F' }?.second
        val oldIdx = old?.focusedIdx ?: -1
        val hadFocus = old?.hasFocus() == true
        old?.let { content.removeView(it); rows.removeAll { r -> r.first == 'F' } }
        favTitle?.let { content.removeView(it) }; favTitle = null
        if (favs.isNotEmpty()) {
            section('F', "Favoritos", favs, at = favAnchor.coerceAtMost(content.childCount))
            val r = rows.first { it.first == 'F' }.second
            Ui.fadeIn(r, 6f, 160)
            if (hadFocus || from == 'F') r.requestCard(oldIdx.coerceAtLeast(0).coerceAtMost(favs.size - 1))
        } else if (hadFocus || from == 'F') {
            rows.firstOrNull()?.second?.requestCard(0) ?: firstFocus?.requestFocus()
        }
        onFavoritesChanged()
    }
    /** Al abrir: el foco cae en el canal que se está viendo (primera fila que lo tenga); si no está, en la última posición. */
    private fun focusInitial() {
        // prioridad: Favoritos, luego Recientes
        for ((_, r) in rows.sortedBy { if (it.first == 'F') 0 else 1 }) {
            val k = r.cards.indexOfFirst { it.channel.id == liveId }
            if (k >= 0) { r.requestCard(k); return }
        }
        val saved = rows.firstOrNull { it.first == savedSection }?.second
        when {
            saved != null && savedIdx >= 0 -> saved.requestCard(savedIdx)
            rows.isNotEmpty() -> rows.first().second.requestCard(0)
            else -> firstFocus?.requestFocus()
        }
    }

    /** Reconstruye la barra (p. ej. al volver de Ajustes) conservando la tarjeta seleccionada. */
    fun rebuild() { build(); focusInitial() }

    fun signature(): String = ChannelStore.recents(context).joinToString(",") { it.id } + "|" + ChannelStore.favorites(context).joinToString(",") { it.id }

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
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP && rows.none { it.second.backFromButtons() }) onClose()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
