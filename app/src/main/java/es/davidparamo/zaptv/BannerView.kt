package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/** Atajos del banner (los implementa PlayerActivity). */
interface BannerActions {
    fun canRestart(ch: Channel, p: Program): Boolean
    fun restart(ch: Channel, p: Program)
    fun record(ch: Channel, p: Program)
    /** Pastillas solo-icono junto a la estrella: PiP con este canal, selector de audio y de subtítulos (pistas reales). */
    fun canPip(ch: Channel): Boolean = false
    fun pip(ch: Channel) {}
    fun audio(ch: Channel) {}
    fun subtitles(ch: Channel) {}
    /** PiP en marcha con este canal (o, para el canal de la pantalla grande, cualquier PiP abierto). */
    fun pipActive(ch: Channel): Boolean = false
    /** Estado de pistas del canal: null = por defecto; "ES"/"EN"… = etiqueta breve; "" = activo sin idioma conocido. */
    fun audioBadge(ch: Channel): String? = null
    fun subsBadge(ch: Channel): String? = null
    /** Últimos 7 días (U7D) del canal: guía de un solo canal con los programas ya emitidos. */
    fun canCatchup(ch: Channel): Boolean = false
    fun catchup(ch: Channel) {}
}

/**
 * Estado activo común de los botones solo-icono (mismo lenguaje que la estrella rellena): PiP con icono relleno +
 * punto de acento; subtítulos activados con icono relleno + etiqueta de idioma; audio distinto del de por defecto
 * con etiqueta de idioma (graphic_eq no tiene variante rellena en Material Symbols).
 */
object ActiveStates {
    fun apply(act: BannerActions?, ch: Channel?, pip: Ui.Pill, audio: Ui.Pill, subs: Ui.Pill) {
        val on = ch != null && act != null && act.pipActive(ch)
        pip.setActive(if (on) R.drawable.ic_pip_filled else R.drawable.ic_pip, if (on) "" else null)
        val au = if (ch != null && act != null) act.audioBadge(ch) else null
        audio.setActive(R.drawable.ic_audio, au)
        val su = if (ch != null && act != null) act.subsBadge(ch) else null
        subs.setActive(if (su != null) R.drawable.ic_subs_filled else R.drawable.ic_subs, su)
    }
    /** 0.9.2.1 (B44): lo mismo para los ActionButton v092 de la ficha de la guía (estado = icono relleno; insignia en la descripción). */
    fun apply(act: BannerActions?, ch: Channel?, pip: ActionButton, audio: ActionButton, subs: ActionButton) {
        val on = ch != null && act != null && act.pipActive(ch)
        pip.setIconRes(if (on) R.drawable.ic_pip_filled else R.drawable.ic_pip)
        val au = if (ch != null && act != null) act.audioBadge(ch) else null
        audio.contentDescription = "Audio" + (au?.let { " · $it" } ?: ""); audio.setLabel(au ?: "") // insignia «ES»…
        val su = if (ch != null && act != null) act.subsBadge(ch) else null
        subs.setIconRes(if (su != null) R.drawable.ic_subs_filled else R.drawable.ic_subs)
        subs.contentDescription = "Subtítulos" + (su?.let { " · $it" } ?: ""); subs.setLabel(su ?: "")
    }
}

/** Miniatura de canal no enfocable para la columna vertical del banner (se reutiliza: [bind]). */
class LogoTile(c: Context, private val wDp: Int, private val hDp: Int, focused: Boolean) : FrameLayout(c) {
    private val logo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val name = Ui.text(c, "", 10f, Color.WHITE, true).apply { gravity = Gravity.CENTER; maxLines = 2 }
    private val num = Ui.text(c, "", if (focused) 14f else 12f, 0xE6FFFFFF.toInt(), true) // 0.9.2 (#13/#4)
    private val radius = c.dpf(if (focused) 13f else 8f)
    private val stroke = if (focused) c.dp(4) else c.dp(1)
    private val strokeColor = if (focused) Color.WHITE else Ui.STROKE
    private var token = 0
    var channel: Channel? = null; private set

    init {
        addView(logo, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { setMargins(c.dp(10), c.dp(6), c.dp(10), c.dp(14)) })
        addView(name, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply { setMargins(c.dp(4), 0, c.dp(4), c.dp(6)) })
        addView(num, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = c.dp(3) })
        if (focused) { elevation = c.dpf(10f); Ui.shadow(this) }
    }

    fun bind(ch: Channel?) {
        channel = ch
        val t = ++token
        if (ch == null) { visibility = INVISIBLE; return }
        visibility = VISIBLE
        val base = CardMetrics.cached(context, ch.id) ?: ((0x54 shl 24) or (Ui.tint(ch.name) and 0xFFFFFF))
        background = Ui.rounded(base, radius, strokeColor, stroke)
        num.text = ch.lcn?.toString() ?: ""
        name.text = ch.name; name.visibility = VISIBLE
        logo.setImageDrawable(null)
        ImageCache.get(context, ChannelStore.resolveImage(context, ch.logo), Ui.LOGO_PX) { b ->
            if (t == token && b != null) { logo.setImageBitmap(b); name.visibility = GONE }
        }
    }
}

/**
 * Banner de canal (Figma 03 / 03b): columna vertical de canales a la izquierda (vecinos con opacidad decreciente),
 * imagen del programa, canal, título, horario partido con barra ancha, "A continuación" y tres atajos píldora:
 * Ver ficha programa · Ver desde el principio · Grabar programa. Variante sinopsis: título, "Sinopsis", texto y
 * Volver · Ver desde el principio · Grabar programa. Los atajos solo son enfocables en modo interactivo (tecla INFO
 * o verde); sobre Orange (OverlayController) se muestra sin atajos.
 */
class BannerView(private val a: Context, private val actions: BannerActions? = null) : FrameLayout(a), TopBound {
    private companion object { var hintShows = 0 }
    private val ui = Handler(Looper.getMainLooper())
    private val tiles = listOf(LogoTile(a, 56, 48, false), LogoTile(a, 56, 48, false), LogoTile(a, 56, 48, false))  // encima (lejano→cercano)
    private val focusTile = LogoTile(a, 109, 61, true)
    private val below = LogoTile(a, 56, 48, false)
    private val image = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0x22FFFFFF) }
    private val head = Ui.text(a, "", 14f, Ui.ACCENT, true)
    private val title = Ui.text(a, "", 22f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    /**
     * 0.9.0.3 (David, Figma 49:465 / 250:766): vista previa de la sinopsis del programa en UNA línea, entre el título y el
     * horario. Inter Regular 12 sp (24 px), #D5D8E4. Si no cabe se desplaza en bucle (TickerText, tipo Bloomberg); al
     * ocultarse el banner vuelve al principio. Sin sinopsis la línea se oculta y el banner queda como antes.
     */
    private val descLine = Ui.text(a, "", 12f, V092.W80).apply { // 0.9.2.1: Figma blanco 80 %
        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; visibility = GONE
    }
    private var descKey: String? = null
    private val tStart = Ui.text(a, "", 14f, Ui.TEXT, true) // 0.9.2.1: Figma Bold 28 px principal
    private val tEnd = Ui.text(a, "", 14f, Ui.TEXT, true)
    private val bar = Ui.Progress(a, 3)
    private val next = Ui.text(a, "", 12f, Ui.TEXT_DIM) /* Figma Regular 24 px tenue */.apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val synLabel = Ui.text(a, "Sinopsis", 12f, Ui.TEXT_DIM)
    private val synText = Ui.text(a, "", 14f, Ui.TEXT_SOFT, true).apply { maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }
    private val synTitle = Ui.text(a, "", 22f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, 0, 0, a.dp(4)) }
    private val headRow = LinearLayout(a)
    private val timeRow = LinearLayout(a)
    private val synBox = LinearLayout(a)
    private val buttons = LinearLayout(a)
    // 0.8.11 (David): sin degradado; los botones se cortan sin más en el borde de la fila
    private val btnScroll = object : android.widget.HorizontalScrollView(a) { override fun getLeftFadingEdgeStrength() = 0f } // 0.9.3.2: fundido solo a la derecha
    private val hintRow = KeyHint.row(a, 36f, "▲ ▼" to "Canal", "◀ ▶" to "Acciones", "OK" to "Elegir", "Atrás" to "Cerrar")
    /** 0.9.3 (Figma I · 1.4, 286-910): pistas con la sinopsis completa abierta. */
    private val hintRowSyn = KeyHint.row(a, 36f, "▲ ▼" to "Canal", "◀ ▶" to "Acciones", "INFO" to "Sinopsis breve", "Atrás" to "Cerrar")
    /**
     * 0.9.3 (Figma I · 1.4): sinopsis completa en el sitio de la línea, 1198×116 px recortada (4 líneas, Regular 24 blanco
     * 80 %), con fundido inferior de 40 px (#0B0C12 0 → 85 %). Si no cabe sube despacio en vertical (VScrollBox: 2 s de
     * pausa, 12 dp/s), sin «…».
     */
    private val synFullText = android.widget.TextView(a).apply { textSize = 12f; setTextColor(V092.W80); typeface = Ui.font(a, false); includeFontPadding = false }
    private val synFull = VScrollBox(a, 4, synFullText)
    private val synFullBox = FrameLayout(a).apply {
        addView(synFull, FrameLayout.LayoutParams(-1, V092.px(a, 116f)))
        addView(View(a).apply { background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x000B0C12, 0xD90B0C12.toInt())) },
            FrameLayout.LayoutParams(-1, V092.px(a, 40f), Gravity.BOTTOM))
        visibility = GONE
    }
    /** Figma 15:899 "Boton pastilla": solo estrella 32 px (16 dp), 112×64 px (56×32 dp); rellena si el canal es favorito. */
    private val b0 = Ui.Pill(a, "", R.drawable.ic_star_outline, iconSizeDp = 16)
    private val bPip = Ui.Pill(a, "", R.drawable.ic_pip, iconSizeDp = 16)
    private val bAudio = Ui.Pill(a, "", R.drawable.ic_audio, iconSizeDp = 16)
    private val bSubs = Ui.Pill(a, "", R.drawable.ic_subs, iconSizeDp = 16)
    private val b1 = Ui.Pill(a, "Ficha", R.drawable.ic_info, iconSizeDp = 16)
    private val b2 = Ui.Pill(a, "Desde el principio", R.drawable.ic_restart, iconSizeDp = 16)
    private val b3 = Ui.Pill(a, "Grabar", R.drawable.ic_record, iconSizeDp = 16)
    private val b4 = Ui.Pill(a, "Últimos 7 días", R.drawable.ic_history, iconSizeDp = 16)
    private val box = LinearLayout(a)
    private lateinit var col: LinearLayout
    private var lastShowAt = 0L
    /** Aviso hacia fuera cuando la estrella cambia un favorito. */
    var onFavoritesChanged: (() -> Unit)? = null
    private val allButtons = listOf(b0, bPip, bAudio, bSubs, b1, b2, b4, b3)
    private var channels: List<Channel> = emptyList()
    private var cur: Channel? = null
    private var now: Program? = null
    private var token = 0
    private var autoHideMs = 4500L
    var synopsis = false; private set
    /** Programa de Últimos 7 días en reproducción (canal, programa): el banner lo muestra en vez del directo. */
    var catchup: Pair<String, Program>? = null
    /** 0.8.13: la barra es la del directo en diferido (número de canal y horas de reloj), no la de U7D. */
    var liveShift = false
    /** Fracción reproducida del programa U7D (la da la actividad con la posición real del reproductor). */
    var catchupProgress: (() -> Float?)? = null
    /** Posición y duración del programa U7D (ms) para la barra del boceto. */
    var catchupPos: (() -> Pair<Long, Long>?)? = null
    private val u7dBar = U7dBar(a).apply { visibility = GONE }
    private val u7dTick = object : Runnable {
        override fun run() {
            if (visibility != VISIBLE || u7dBar.visibility != VISIBLE) return
            catchupPos?.invoke()?.let { (p, d) -> u7dBar.set(p, d, animate = true) }
            postDelayed(this, 500)
        }
    }
    /** Borde superior del contenido visible (la pastilla de velocidad se coloca por encima). */
    override fun contentTop(): Int = top + ((box.parent as? View)?.top ?: 0) + box.top
    /** U7D: refresca la barra ya (avance/retroceso) y alarga el tiempo en pantalla. */
    /** Banner a la vista con la barra de U7D (no el de canal ni a medio ocultarse). */
    val catchupShowing get() = visibility == VISIBLE && alpha > 0.9f && u7dBar.visibility == VISIBLE

    fun pokeCatchup() {
        if (visibility != VISIBLE || u7dBar.visibility != VISIBLE) return
        catchupPos?.invoke()?.let { (p, d) -> u7dBar.set(p, d, animate = false) }
        touch()
    }
    var interactive = false; private set

    /** Fundido (200 ms) de TODO el banner, degradado incluido: tras él no queda ninguna vista sobre el vídeo. */
    private val hide = Runnable {
        animate().alpha(0f).setStartDelay(0).setDuration(180).setInterpolator(Ui.FOSI).withEndAction { visibility = GONE; setInteractive(false) }.start()
    }

    init {
        // 0.9.3.1 (David 21:23 «te has cargado el degradado»): se recupera el degradado del banner de la 0.9.2 vc45 (5225cd1),
        // quitado en la 0.9.2.1. Es el fondo de esta vista, así que cubre también el banner con sinopsis (I 1.4) y no cambia el layout.
        background = DitherGradient(intArrayOf(Color.TRANSPARENT, 0xCC000000.toInt(), 0xF0000000.toInt()))
        setPadding(V092.px(a, 96f), a.dp(56), V092.px(a, 96f), V092.px(a, 54f)) // 0.9.3: Figma B1 256-344, banner y tira acaban en y=1026
        clipChildren = false; clipToPadding = false
        // columna de canales
        // 0.8.11b (fotos de David): el canal de debajo del seleccionado se pintaba a la altura de la fila de botones y
        // recortarlo lo hacía desaparecer. La columna sube: su base queda 8 dp por encima de las pastillas (margen
        // inferior = 8 dp de aire bajo la pastilla + 32 dp de pastilla + 8 dp de separación), sin recortes.
        col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; clipChildren = false; clipToPadding = false }
        val alphas = floatArrayOf(0.50f, 0.60f, 0.70f) // 0.9.2 (#13): vecinas legibles (antes 0,10/0,25/0,40)
        // 0.9.3 (Figma «Tira de canales»): ChannelCard 108×109 px, enfocada 218×122 px, hueco 12 px
        tiles.forEachIndexed { i, t -> t.alpha = alphas[i]; col.addView(t, LinearLayout.LayoutParams(V092.px(a, 108f), V092.px(a, 109f)).apply { bottomMargin = V092.px(a, 12f) }) }
        col.addView(focusTile, LinearLayout.LayoutParams(V092.px(a, 218f), V092.px(a, 122f)).apply { bottomMargin = V092.px(a, 12f) })
        below.alpha = 0.7f
        col.addView(below, LinearLayout.LayoutParams(V092.px(a, 108f), V092.px(a, 109f)))
        // información
        Ui.clipRound(image, 8f)
        // 0.9.0.3: Figma 49:465 — la imagen va arriba, alineada con el canal, y la columna de textos (canal, título,
        // sinopsis, horario con barra y «A continuación») va a su derecha. Antes el horario y «A continuación» estaban
        // debajo de la fila, empezando bajo la imagen.
        headRow.orientation = LinearLayout.HORIZONTAL; headRow.gravity = Gravity.TOP
        headRow.addView(image, LinearLayout.LayoutParams(a.dp(120), a.dp(68)))
        headRow.addView(LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(a).apply { // 0.9.3.2 (Figma 256-344): pistas en la primera línea, a la derecha del canal
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(head, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(FrameLayout(a).apply {
                    addView(hintRow, FrameLayout.LayoutParams(-2, -1, Gravity.END))
                    hintRowSyn.visibility = GONE
                    addView(hintRowSyn, FrameLayout.LayoutParams(-2, -1, Gravity.END))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, V092.px(a, 37f)))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)); addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(a, 6f) }) // Figma: hueco 6 px
            addView(descLine, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(a, 6f) })
            addView(synFullBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, V092.px(a, 116f)).apply { topMargin = V092.px(a, 6f) })
            addView(timeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(a, 6f) })
            addView(next, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(a, 6f) })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = V092.px(a, 36f) }) // Figma: 36 px entre imagen y textos
        timeRow.orientation = LinearLayout.HORIZONTAL; timeRow.gravity = Gravity.CENTER_VERTICAL
        timeRow.addView(tStart)
        timeRow.addView(bar, LinearLayout.LayoutParams(0, a.dp(3), 1f).apply { setMargins(a.dp(10), 0, a.dp(10), 0) })
        timeRow.addView(tEnd)
        synBox.orientation = LinearLayout.VERTICAL
        synBox.addView(synLabel)
        synBox.addView(synText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = a.dp(4) })
        synBox.visibility = GONE
        buttons.orientation = LinearLayout.HORIZONTAL; buttons.clipChildren = false
        // estrella, PiP, audio, subtítulos (solo icono, 56×32 dp como la estrella) y después los atajos con texto
        // 0.8.8: iconos de 48 dp (antes 56), separación 10 dp y texto 13 sp con 16 dp de relleno; aun así con 8 botones
        // no caben en todos los anchos, así que la fila va en un desplazamiento horizontal que sigue al foco.
        listOf(b0, bPip, bAudio, bSubs).forEachIndexed { i, b ->
            b.isFocusable = false
            b.setPadding(a.dp(14), 0, a.dp(16), 0) // 0.9.2.1: Figma v092/Boton accion: 28/32 px = 14/16 dp, icono 16 dp, hueco 7 dp
            b.compoundDrawablePadding = 0
            // 0.9.2 (#3): solo icono en reposo; con foco se expande con su etiqueta
            b.focusLabel = when (b) { b0 -> "Favorito"; bPip -> "Ver en PiP"; bAudio -> "Audio"; else -> "Subtítulos" }
            b.minWidth = V092.px(a, 92f); b.minimumWidth = V092.px(a, 92f) // 0.9.3: Figma, botón de solo icono 92×64 px
            buttons.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, a.dp(32)).apply { if (i > 0) leftMargin = a.dp(10) }) // Figma: hueco 20 px = 10 dp
        }
        listOf(b1, b2, b3, b4).forEach { b -> // 0.9.3: orden del Figma (Ficha · Desde el principio · Grabar · Últimos 7 días)
            b.isFocusable = false
            b.textSize = 14f; b.setPadding(a.dp(14), 0, a.dp(16), 0); b.compoundDrawablePadding = a.dp(7) // 0.9.2.1: Figma 28 px = 14 sp, relleno 14/16 dp
            buttons.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, a.dp(32)).apply { leftMargin = a.dp(10) })
        }
        bPip.onPress { cur?.let { actions?.pip(it) } }
        bAudio.onPress { cur?.let { actions?.audio(it) } }
        bSubs.onPress { cur?.let { actions?.subtitles(it) } }
        b0.onPress {
            val c = cur ?: return@onPress
            val v = ChannelStore.toggleFavorite(a, c.id)
            setFav(v); onFavoritesChanged?.invoke()
        }
        b1.onPress { if (synopsis) showNormal() else showSynopsis() }
        b2.onPress { val c = cur; val p = now; if (c != null && p != null) actions?.restart(c, p) }
        b3.onPress { val c = cur; val p = now; if (c != null && p != null) actions?.record(c, p) }
        b4.onPress { cur?.let { actions?.catchup(it) } }
        if (actions == null) btnScroll.visibility = GONE
        box.orientation = LinearLayout.VERTICAL; box.clipChildren = false; box.clipToPadding = false
        box.addView(u7dBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        box.addView(headRow)
        box.addView(synBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = a.dp(6) })
        // fila desplazable: el relleno (sin recorte) deja sitio al rebote de escala 1,06 y a la sombra del botón enfocado
        btnScroll.isHorizontalScrollBarEnabled = false; btnScroll.isFillViewport = false
        // 0.8.9: la fila se recorta en el borde de su zona (antes, sin recorte, los botones desplazados se pintaban
        // sobre la columna de canales); el hueco para la escala y la sombra del foco va dentro del contenido
        btnScroll.overScrollMode = OVER_SCROLL_NEVER; btnScroll.clipToPadding = true; btnScroll.clipChildren = true
        btnScroll.setPadding(0, 0, 0, 0); btnScroll.isSmoothScrollingEnabled = true
        // 0.8.9b (foto de David): el último botón sigue asomando cortado con fundido en el borde derecho (indica que hay
        // más); lo que se corregía es el recorte VERTICAL: 16 dp de aire arriba y abajo (el HorizontalScrollView recorta siempre a sus límites) dentro de la fila para la escala,
        // la sombra y la marca "ES" del botón enfocado; los márgenes negativos mantienen la fila en su sitio
        btnScroll.isHorizontalFadingEdgeEnabled = true; btnScroll.setFadingEdgeLength(V092.px(a, 160f)) // 0.9.3.2: fundido de 160 px a transparente (sin franja opaca sobre el vídeo)
        buttons.setPadding(a.dp(6), V092.px(a, 32f), a.dp(24), V092.px(a, 32f)) /* 0.9.3.1: 32 px de aire (como la 0.9.2.1) para la escala, la sombra y la marca del foco; el HorizontalScrollView recorta a sus límites */; buttons.clipChildren = false; buttons.clipToPadding = false
        btnScroll.isFocusable = false; btnScroll.descendantFocusability = FOCUS_AFTER_DESCENDANTS
        btnScroll.addView(buttons, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        // 0.9.2.1 (Figma 256-344): «Acciones (scroll horizontal con peek)» con fundido de 160 px a la derecha
        val actionsFrame = FrameLayout(a).apply { clipChildren = true; clipToPadding = false } // 0.9.3.2: recorta la fila a sus límites (con relleno 0 el HorizontalScrollView no se recorta solo): nada se pinta sobre la columna de canales
// 0.9.3: marco de 72 px (botones de 64 px a 4 px del borde); antes el fundido MATCH_PARENT estiraba el marco a todo el alto
        actionsFrame.addView(btnScroll, LayoutParams(LayoutParams.MATCH_PARENT, V092.px(a, 128f), Gravity.CENTER_VERTICAL)) // 0.9.3.1: 64 + 2×32 px, centrado en la fila de 72 px (sobresale 28 px sin recorte): los botones siguen en y 836
        box.addView(actionsFrame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, V092.px(a, 72f)).apply { topMargin = V092.px(a, 22f); leftMargin = -a.dp(6) })
        // «Pistas (1.ª vez por sesión, M11)»: ▲ ▼ Canal · ◀ ▶ Acciones · OK Elegir · Atrás Cerrar (hueco 36 px)
        val rowAll = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; clipChildren = false; clipToPadding = false
            addView(col, LinearLayout.LayoutParams(V092.px(a, 218f), LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(box, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = V092.px(a, 36f) }) // Figma: banner en x=350
        }
        addView(rowAll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        visibility = GONE
    }

    fun setChannels(list: List<Channel>) { channels = list }
    /** Vista previa: foco en el botón [i] de la fila (0 = estrella, 1 = PiP…). */
    fun focusButtonForPreview(i: Int) { allButtons.forEach { it.isFocusable = true }; allButtons.getOrNull(i)?.let { it.isFocusableInTouchMode = true; it.requestFocus() } }


    /** PiP o pistas cambiadas: estados activos al día sin redibujar el banner. */
    fun refreshStates() { if (cur != null) ActiveStates.apply(actions, cur, bPip, bAudio, bSubs) }

    private fun setFav(v: Boolean) { b0.setIconRes(if (v) R.drawable.ic_star_filled else R.drawable.ic_star_outline) }

    private fun neighbours(ch: Channel): List<Channel?> {
        val l = channels.ifEmpty { ChannelStore.load(a).filter { it.usable }.sortedBy { it.lcn ?: Int.MAX_VALUE }.also { channels = it } }
        val i = l.indexOfFirst { it.id == ch.id }
        if (i < 0 || l.size < 2) return listOf(null, null, null, null)
        fun at(k: Int) = l[((k % l.size) + l.size) % l.size]
        return listOf(at(i + 3), at(i + 2), at(i + 1), at(i - 1)) // arriba: canales superiores (tecla Arriba)
    }

    /** [epg]/[nbOverride]: datos de vista previa (render JVM de comparación con el Figma); en la app, null. */
    fun show(ch: Channel, autoHideMs: Long = 4500, epg: Pair<Program?, Program?>? = null, nbOverride: List<Channel?>? = null) {
        hintRowSyn.visibility = GONE
        hintRow.visibility = if (hintShows++ < 3) VISIBLE else INVISIBLE // M11: pistas las 3 primeras veces por sesión
        this.autoHideMs = autoHideMs
        val t = ++token
        val prev = cur
        val changed = prev?.id != ch.id
        cur = ch
        val nowMs = android.os.SystemClock.uptimeMillis()
        val fast = nowMs - lastShowAt < 140 // zapping rápido: sin animaciones, nunca se espera
        lastShowAt = nowMs
        if (changed && synopsis) showNormal()
        head.text = (ch.lcn?.let { "$it · " } ?: "") + ch.name
        val (p0, nx0) = epg ?: EpgStore.nowNext(a, ch.id)
        val cu = catchup?.takeIf { it.first == ch.id }?.second
        val p = cu ?: p0
        val nx = if (cu != null) null else nx0
        val prog = if (cu != null) catchupProgress?.invoke() ?: 0f else Ui.progressOf(p)
        now = p
        focusTile.bind(ch)
        val nb = nbOverride ?: neighbours(ch)
        tiles.forEachIndexed { i, tl -> tl.bind(nb[i]) }
        below.bind(nb[3])
        if (p == null) {
            title.text = if (ch.usable) "Guía no disponible" else ch.name
            tStart.text = ""; tEnd.text = ""; bar.set(0f); next.text = ""
            timeRow.visibility = INVISIBLE
        } else {
            title.text = p.title
            tStart.text = Ui.hm(p.startMs); tEnd.text = Ui.hm(p.endMs); bar.set(prog)
            timeRow.visibility = VISIBLE
            next.text = if (cu != null) SpannableStringBuilder().apply {
                append("Últimos 7 días", android.text.style.StyleSpan(android.graphics.Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val s = length
                append(" · ${CatchupStore.dayShort(cu.startMs)} · Atrás para volver al directo")
                setSpan(ForegroundColorSpan(Ui.TEXT_DIM), s, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else nx?.let { n ->
                // 0.9.3: Figma, toda la línea Regular 24 tenue: «A continuación · 17:00 Y ahora, Sonsoles»
                SpannableStringBuilder().apply {
                    append("A continuación · ${Ui.hm(n.startMs)} ${n.title}")
                    setSpan(ForegroundColorSpan(Ui.TEXT_DIM), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } ?: ""
        }
        // U7D: la barra del boceto sustituye a cabecera, horario y "a continuación"; sin la columna de canales
        val u7 = cu != null
        u7dBar.visibility = if (u7) VISIBLE else GONE
        headRow.visibility = if (u7) GONE else VISIBLE
        next.visibility = if (u7) GONE else VISIBLE
        col.visibility = if (u7) GONE else VISIBLE
        if (u7) {
            timeRow.visibility = GONE
            if (liveShift) u7dBar.bindLive(ch.lcn, ch.name, EpgStore.clean(cu!!.title), cu.startMs, cu.endMs)
            else u7dBar.bind(ch.name, EpgStore.clean(cu!!.title))
            catchupPos?.invoke()?.let { (pp, d) -> u7dBar.set(pp, d) }
            removeCallbacks(u7dTick); postDelayed(u7dTick, 500)
        }
        if (changed || image.drawable == null || cu != null) {
            image.setImageDrawable(null)
            val url = p?.image?.let { Ui.programImage(a, it) } ?: ChannelStore.resolveImage(a, ch.logo)
            ImageCache.get(a, url, 640) { b -> if (t == token && b != null) image.setImageBitmap(b) }
        }
        bindDesc(ch, p, t, cu != null)
        updateButtons()
        val wasHidden = visibility != VISIBLE || alpha < 1f
        animate().cancel(); alpha = 1f; visibility = VISIBLE
        val texts = listOf(head, title, timeRow, next)
        when {
            fast -> { Ui.settle(texts + listOf(col, headRow, buttons, u7dBar)); bar.set(prog) }
            wasHidden -> {
                // entrada por microsecciones: velo, columna, cabecera, horario, siguiente y atajos, 30 ms entre cada uno
                veil.cancel(); veil.start()
                Ui.settle(texts)
                Ui.stagger(if (u7) listOf(u7dBar, buttons) else listOf(col, headRow, timeRow, next, buttons), dxDp = 0f, dyDp = 12f, stepMs = 30, ms = 170)
                bar.set(prog, animate = true, delayMs = 90)
            }
            changed -> {
                // cambio de canal: la columna se desliza un puesto (arriba/abajo) y logo + textos se cruzan rápido
                val i0 = channels.indexOfFirst { it.id == prev?.id }; val i1 = channels.indexOfFirst { it.id == ch.id }
                val dir = if (i0 < 0 || i1 < 0) 0 else if ((i1 - i0 + channels.size) % channels.size == 1) -1 else 1
                col.animate().cancel()
                col.translationY = dir * a.dpf(56f)
                col.animate().translationY(0f).setStartDelay(0).setDuration(180).setInterpolator(Ui.FOSI).withLayer().start()
                // 0.8.11b: si la columna entra desde abajo, la ficha de debajo bajaría hasta los botones: invisible
                // durante el deslizamiento y vuelve al terminar (sin solaparse en ningún fotograma)
                below.animate().cancel()
                if (dir > 0) { below.alpha = 0f; below.animate().alpha(0.4f).setStartDelay(180).setDuration(120).start() } else below.alpha = 0.4f
                focusTile.alpha = 0.4f
                focusTile.animate().alpha(1f).setStartDelay(0).setDuration(150).setInterpolator(Ui.DECEL).start()
                Ui.stagger(texts, dxDp = 0f, dyDp = -dir * 6f, stepMs = 20, ms = 150)
                bar.set(prog, animate = true, delayMs = 60)
            }
        }
        scheduleHide()
    }

    /**
     * 0.9.0.3: sinopsis en una línea. Sale de epg.json si la trae; si no, de la EPG pública de Orange (EpgDetails, caché
     * de 6 h en disco), pedida en segundo plano. Mientras no hay texto, o en U7D (la barra del boceto sustituye a la
     * cabecera), la línea se oculta. Al cambiar de programa el ticker empieza desde el principio (texto nuevo).
     */
    private fun bindDesc(ch: Channel, p: Program?, t: Int, u7: Boolean) {
        if (p == null || u7) { descKey = null; setDesc(null); return }
        val key = ch.id + "@" + p.startMs
        if (key != descKey) { descKey = key; setDesc(p.desc) }
        else if (p.desc != null && descLine.visibility != VISIBLE) setDesc(p.desc)
        if (p.desc == null) EpgDetails.complete(a, ch.id, p) { full ->
            if (t != token || descKey != key || synopsis || full.desc == null) return@complete
            if (now?.startMs == p.startMs) now = now?.copy(desc = full.desc, pid = now?.pid ?: full.pid)
            setDesc(full.desc)
        }
    }

    private fun setDesc(d: String?) {
        val txt = d?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (txt.isEmpty()) { descLine.text = ""; descLine.visibility = GONE; return }
        if (descLine.text.toString() != txt) descLine.text = txt
        descLine.visibility = VISIBLE
    }

    private val veil = android.animation.ValueAnimator.ofInt(0, 255).apply {
        duration = 150; interpolator = Ui.DECEL
        addUpdateListener { background?.alpha = it.animatedValue as Int }
    }

    /** Con el foco en los botones no se oculta solo (se sale con ARRIBA/Atrás). */
    private fun scheduleHide() { ui.removeCallbacks(hide); if (!interactive) ui.postDelayed(hide, autoHideMs) }

    private fun updateButtons() {
        val ch = cur; val p = now
        val act = actions
        setFav(ch != null && ChannelStore.isFavorite(a, ch.id))
        b0.enabledAction = ch != null && ch.usable
        bPip.enabledAction = ch != null && act != null && act.canPip(ch)
        bAudio.enabledAction = ch != null && ch.usable
        bSubs.enabledAction = ch != null && ch.usable
        b1.enabledAction = p != null
        b2.enabledAction = ch != null && p != null && act != null && act.canRestart(ch, p)
        b3.enabledAction = p != null && p.endMs > System.currentTimeMillis() // 0.9.1.2: sin cuenta, el aviso sale al pulsar
        b3.requiresAccount = !OrangeAccount.configured(a) // 0.9.2 (M14): candado «Requiere cuenta» antes de pulsar
        b4.enabledAction = ch != null && act != null && act.canCatchup(ch)
        ActiveStates.apply(act, ch, bPip, bAudio, bSubs)
        if (!interactive) allButtons.forEach { it.isFocusable = false }
    }

    /** Modo interactivo: los atajos reciben el foco (D-pad izq./der., OK); Atrás sale. */
    fun setInteractive(on: Boolean) {
        if (actions == null) return
        interactive = on
        updateButtons()
        if (on) {
            cur?.let { show(it, autoHideMs) }
            (allButtons.firstOrNull { it.enabledAction })?.requestFocus()
        } else {
            allButtons.forEach { it.isFocusable = false; it.clearFocus() }
            if (synopsis) showNormal()
            btnScroll.smoothScrollTo(0, 0)
        }
        scheduleHide()
    }

    fun touch() { if (visibility == VISIBLE) scheduleHide() }

    /** Mantiene el banner visible [ms] desde ahora (U7D en pausa o avance: la barra no se esconde). */
    fun keepFor(ms: Long) { autoHideMs = ms; touch() }


    /** 0.9.3 (Figma I · 1.4): INFO o «Ficha» abren la sinopsis completa en el propio banner; INFO otra vez la cierra. */
    fun toggleSynopsis() { if (synopsis) showNormal() else showSynopsis() }

    private fun showSynopsis() {
        val ch = cur ?: return; val p = now ?: return
        synopsis = true
        descLine.visibility = GONE
        synFullText.text = p.desc ?: "Cargando sinopsis…"
        synFullBox.visibility = VISIBLE
        setPadding(paddingLeft, paddingTop, paddingRight, V092.px(a, 84f)) // Figma 1.4: el banner con sinopsis acaba en y=996
        col.translationY = V092.pxf(a, 30f) // … y la tira de canales sigue acabando en y=1026
        if (hintRow.visibility == VISIBLE || hintRowSyn.visibility == VISIBLE) { hintRow.visibility = GONE; hintRowSyn.visibility = VISIBLE }
        Ui.fadeIn(synFullBox, 6f, 160)
        if (p.desc == null) EpgDetails.complete(a, ch.id, p) { full ->
            if (cur?.id == ch.id && synopsis) { now = full; synFullText.text = full.desc ?: "No hay sinopsis disponible para este programa." }
        }
        scheduleHide()
    }

    private fun showNormal() {
        synopsis = false
        synBox.visibility = GONE
        synFullBox.visibility = GONE
        setPadding(paddingLeft, paddingTop, paddingRight, V092.px(a, 54f)); col.translationY = 0f
        if (hintRowSyn.visibility == VISIBLE) { hintRowSyn.visibility = GONE; hintRow.visibility = VISIBLE }
        headRow.visibility = VISIBLE; next.visibility = VISIBLE
        timeRow.visibility = if (now != null) VISIBLE else INVISIBLE
        cur?.let { bindDesc(it, now, token, catchup?.first == it.id) }
        b1.text = "Ficha"
        b1.setIconRes(R.drawable.ic_info)
        scheduleHide()
    }

    /** Atrás en modo interactivo: primero sale de la sinopsis, después de los atajos. */
    fun back(): Boolean {
        if (synopsis) { showNormal(); b1.requestFocus(); return true }
        if (interactive) { setInteractive(false); return true }
        return false
    }

    /** Ocultar con el fundido normal (Atrás en directo). */
    fun hideSoft() { ui.removeCallbacks(hide); hide.run() }

    fun hideNow() { ui.removeCallbacks(hide); animate().cancel(); visibility = GONE; setInteractive(false) }
}

/**
 * Aviso de estado discreto (Figma: píldora pequeña en la esquina superior derecha, Inter 11 sp ≈ 22 px a 1080p).
 * "Cargando…/Sintonizando…" ([loading]) aparece con 250 ms de retardo (si la imagen llega antes no se ve nunca) y
 * desaparece con un fundido de 120 ms en cuanto hay imagen (STATE_READY, isPlaying, primer fotograma o
 * onVideoAvailable, lo que llegue antes). Los demás avisos se borran solos; los fijos (sin derechos…) quedan.
 */
class StatusPill(c: Context) : FrameLayout(c) {
    // 0.9.2.1: v092/Aviso del Figma (258-674): píldora 100 px, fondo aviso, icono 28 px (carga / info / error), Bold 24 px.
    // M10 + crítica M12: UN solo sistema de avisos con cola de prioridad (fijo > carga > info), uno visible a la vez y en el
    // mismo sitio (arriba a la derecha dentro de la zona segura 96/54). Lo de menor prioridad espera en la cola y sale
    // cuando se va el actual. Informativo: 4,5 s, ampliable hasta una pasada completa del ticker (tope 12 s).
    private class N(val msg: String, val prio: Int, val autoMs: Long)
    private val ui = Handler(Looper.getMainLooper())
    private val av = AvisoView(c)
    private var sticky = false
    private var isLoading = false
    private var current = ""
    private var curPrio = 0
    private var shownAt = 0L
    private val queue = ArrayList<N>()
    private val clear = Runnable { next() }
    /** 0.9.2 (M7): la espera larga cambia el texto y dice cómo salir. */
    private val slow = Runnable { if (isLoading && visibility == VISIBLE) show("Sigue cargando… · Atrás para cancelar", autoClearMs = 14_000, loading = true) }
    private var pendingShow: Runnable? = null

    init {
        av.text.maxWidth = V092.px(c, 1000f)
        addView(av, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        visibility = GONE
    }

    private fun prio(sticky: Boolean, loading: Boolean) = if (sticky) 3 else if (loading) 2 else 1

    /** M10/M2: 4,5 s o una pasada del ticker (1,2 s + desbordamiento a 48 px/s + 1,5 s), con tope de 12 s. */
    private fun infoMs(msg: String): Long {
        val over = av.text.paint.measureText(msg) - V092.px(context, 1000f)
        if (over <= 0f) return 4500L
        val pass = 1200L + (over / V092.pxf(context, 48f) * 1000f).toLong() + 1500L
        return pass.coerceIn(4500L, 12_000L)
    }

    private fun apply(msg: String) {
        current = msg
        av.set(if (sticky) AvisoView.Kind.FIXED else if (isLoading) AvisoView.Kind.LOADING else AvisoView.Kind.INFO, msg)
    }

    fun show(msg: String?, sticky: Boolean = false, autoClearMs: Long = 0, loading: Boolean = false) {
        if (msg == null) {
            ui.removeCallbacks(clear); ui.removeCallbacks(slow)
            pendingShow?.let { ui.removeCallbacks(it) }; pendingShow = null
            queue.clear(); this.sticky = false; isLoading = false; curPrio = 0; current = ""; fadeOut(); return
        }
        val p = prio(sticky, loading)
        val showing = visibility == VISIBLE || pendingShow != null
        if (showing && msg == current) { // mismo aviso: solo renueva el tiempo
            ui.removeCallbacks(clear); schedule(p, msg, autoClearMs); return
        }
        if (showing && curPrio > 0 && p < curPrio) {
            // menor prioridad: a la cola (un «Cargando…» bajo un aviso fijo no tiene sentido: se descarta)
            if (p == 2 && curPrio == 3) return
            queue.removeAll { it.msg == msg }; queue += N(msg, p, autoClearMs)
            while (queue.size > 4) queue.removeAt(0)
            return
        }
        if (showing && p == 1 && curPrio == 1 && android.os.SystemClock.uptimeMillis() - shownAt < 1500) {
            // dos informativos seguidos: el nuevo espera a que el actual se haya leído (≥ 1,5 s)
            queue.removeAll { it.msg == msg }; queue += N(msg, p, autoClearMs); return
        }
        display(msg, p, autoClearMs)
    }

    private fun display(msg: String, p: Int, autoClearMs: Long) {
        ui.removeCallbacks(clear)
        pendingShow?.let { ui.removeCallbacks(it) }; pendingShow = null
        sticky = p == 3; isLoading = p == 2; curPrio = p
        val loading = isLoading
        val r = Runnable {
            pendingShow = null
            shownAt = android.os.SystemClock.uptimeMillis()
            if (visibility == VISIBLE && alpha >= 1f && current != msg) {
                current = msg
                animate().cancel()
                animate().alpha(0f).setStartDelay(0).setDuration(V092.FOCUS_OUT_MS).withEndAction { apply(msg); animate().alpha(1f).setDuration(V092.FOCUS_IN_MS).setInterpolator(Ui.FOSI).start() }.start()
                return@Runnable
            }
            apply(msg)
            if (visibility != VISIBLE || alpha < 1f) {
                animate().cancel(); visibility = VISIBLE; alpha = 0f; translationY = -V092.pxf(context, 8f)
                animate().alpha(1f).translationY(0f).setDuration(V092.FOCUS_IN_MS).setInterpolator(Ui.FOSI).start()
            }
        }
        current = msg
        if (loading && visibility != VISIBLE) { pendingShow = r; ui.postDelayed(r, 600) } else r.run()
        ui.removeCallbacks(slow)
        if (loading && msg.startsWith("Cargando")) ui.postDelayed(slow, 4600) // Figma M10: «Sigue cargando…» a los 8 s
        schedule(p, msg, autoClearMs)
    }

    private fun schedule(p: Int, msg: String, autoClearMs: Long) {
        // Figma M10: informativo 4,5 s (hasta una pasada del ticker, tope 12 s); carga hasta 20 s; error fijo hasta acción
        val auto = when { p == 3 -> 0L; autoClearMs > 0 -> autoClearMs; p == 2 -> 20_000L; else -> infoMs(msg) }
        if (auto > 0) ui.postDelayed(clear, auto)
    }

    /** Se va el aviso actual: sale el siguiente de la cola (mayor prioridad primero, luego el más antiguo). */
    private fun next() {
        ui.removeCallbacks(slow)
        val n = queue.maxByOrNull { it.prio * 1000 - queue.indexOf(it) }
        if (n != null) { queue.remove(n); display(n.msg, n.prio, n.autoMs); return }
        sticky = false; isLoading = false; curPrio = 0; current = ""
        fadeOut()
    }

    /** Hay imagen: fuera el "Cargando…" (no los avisos fijos ni los mensajes con su propio tiempo). */
    fun videoReady() {
        pendingShow?.let { if (isLoading) { ui.removeCallbacks(it); pendingShow = null } }
        ui.removeCallbacks(slow)
        queue.removeAll { it.prio == 2 }
        if (isLoading && !sticky) { isLoading = false; ui.removeCallbacks(clear); next() }
    }

    private fun fadeOut() {
        if (visibility != VISIBLE) return
        animate().cancel()
        animate().alpha(0f).setDuration(V092.FOCUS_OUT_MS).withEndAction { visibility = GONE }.start()
    }

    fun release() = ui.removeCallbacksAndMessages(null)
}
