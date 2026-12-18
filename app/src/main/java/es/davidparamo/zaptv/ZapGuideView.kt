package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Miniguía (Figma 04) sobre el directo: sin cabecera, solo la fila de canales (favoritos primero) con la ficha del
 * enfocado dentro de la fila. OK = zapear. Se reutiliza entre aperturas ([prepare] recoloca el foco en el canal actual).
 */
class ZapGuideView(
    context: Context,
    private val onZap: (Channel) -> Unit,
    private val onClose: () -> Unit,
    private val autoHideMs: Long = 12_000,
    private val actions: BannerActions? = null,
    private val onFavoritesChanged: () -> Unit = {},
) : FrameLayout(context), TopBound {

    private val handler = Handler(Looper.getMainLooper())
    private val autoHide = Runnable { onClose() }
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    /** Borde superior del contenido visible (coordenadas del padre), para que el reloj no se solape. */
    override fun contentTop(): Int = top + content.top + content.paddingTop
    private val list: List<Channel>
    private var row: CardRow? = null
    fun refreshStates() { row?.refreshStates() }
    /** Versión de favoritos con la que se construyó (PlayerActivity la recrea si cambia). */
    val favVersion = ChannelStore.favVersion

    init {
        // 0.9.3 (Figma 3.1 «ZapGuideView 0.9.2», 288-1068): bloque en x 96 · y 640 · 1728 px, sin degradado propio;
        // cabecera «Canales» Bold 30 con las pistas a la derecha (100 px), hueco 24 px y la fila de tarjetas (y 764)
        background = DitherGradient(intArrayOf(Color.TRANSPARENT, 0xCC000000.toInt(), 0xF2000000.toInt())) // 0.9.3.1: velo de la 0.9.2.1 (Figma 3.1 va sobre #0B0C12 liso)
        clipChildren = false
        content.clipChildren = false
        content.clipToPadding = false
        content.setPadding(V092.px(context, 96f), 0, V092.px(context, 96f), V092.px(context, 135f))
        content.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(V092.t(context, "Canales", 30f, V092.TEXT, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(KeyHint.row(context, 28f, "◀ ▶" to "Canal", "▼" to "Atajos", "OK" to "Ver", "Atrás" to "Cerrar"))
        }, LinearLayout.LayoutParams(-1, V092.px(context, 100f)).apply { bottomMargin = V092.px(context, 24f - 28f) })
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        val all = ChannelStore.load(context)
        // favoritos primero (por número de canal) y después el resto por número; se rehace al cambiar los favoritos
        val byLcn = all.sortedBy { it.lcn ?: Int.MAX_VALUE }
        list = byLcn.filter { it.favorite } + byLcn.filter { !it.favorite }
        if (list.isEmpty()) {
            content.addView(Ui.text(context, "Sin canales todavía: abre Ajustes de ZapTV para cargarlos.", 16f, Ui.TEXT_DIM))
        } else {
            val r = CardRow(context, list, showNumber = false, radiusDp = 10f, safeLeftPx = V092.px(context, 96f), dotName = true,
                onPick = { ch -> handler.removeCallbacks(autoHide); onZap(ch) },
                actions = actions,
                onFavChanged = { _, _ -> onFavoritesChanged() })
            content.addView(r, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(-V092.px(context, 96f), 0, -V092.px(context, 96f), 0)
            })
            row = r
        }
        prepare()
    }

    /** Antes de mostrarla: marca el canal en directo y deja el foco en él. */
    fun prepare() {
        val cur = Prefs.current(context)
        row?.liveId = cur
        row?.refreshFicha()
    }

    private val veil = android.animation.ValueAnimator.ofInt(0, 255).apply {
        duration = 150; interpolator = Ui.DECEL
        addUpdateListener { background?.alpha = it.animatedValue as Int }
    }

    /** Entrada ligera: velo en 150 ms y la fila con un desplazamiento corto; la ficha entra por microsecciones. */
    fun animateIn() {
        animate().cancel(); alpha = 1f
        veil.cancel(); veil.start()
        Ui.stagger(listOf(content), dxDp = 0f, dyDp = 12f, stepMs = 0, ms = 160)
        val cur = Prefs.current(context)
        row?.requestCard(list.indexOfFirst { it.id == cur }.coerceAtLeast(0))
        row?.animateCards(60)
        scheduleAutoHide()
    }

    fun animateOut(end: () -> Unit) {
        handler.removeCallbacksAndMessages(null)
        veil.cancel()
        content.animate().cancel()
        content.animate().alpha(0f).translationY(context.dpf(10f)).setStartDelay(0).setDuration(110).setInterpolator(Ui.FOSI).withLayer().start()
        animate().cancel()
        animate().alpha(0f).setStartDelay(40).setDuration(110).withEndAction { alpha = 1f; Ui.settle(listOf(content)); end() }.start()
    }

    private fun scheduleAutoHide() {
        handler.removeCallbacks(autoHide)
        if (autoHideMs > 0) handler.postDelayed(autoHide, autoHideMs)
    }

    fun release() = handler.removeCallbacksAndMessages(null)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        scheduleAutoHide()
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP && row?.backFromButtons() != true) onClose()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
