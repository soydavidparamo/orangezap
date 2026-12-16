package es.davidparamo.zaptv

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.Calendar

/**
 * Guía de programación 0.8.9 (sustituye a la rejilla de 0.8.7; estilo de la guía de Últimos 7 días, a petición de David):
 * cabecera con el canal (logo, número y nombre; se cambia con CH+/CH- o con IZQ./DER. sobre el canal), pastillas de día
 * desde 7 días atrás hasta el último día con EPG pública, lista de programas del día a la izquierda y ficha a la derecha
 * (imagen, título, horario, estado, sinopsis y, DEBAJO de la sinopsis, los botones de acción, como en la guía anterior).
 *  - programa emitido: OK lo reproduce con Últimos 7 días (si Orange lo ofrece);
 *  - en emisión: OK va al directo; "Desde el principio" en los botones;
 *  - futuro: solo la ficha (y Grabar en los botones).
 * Mientras llega la programación, la lista muestra filas esqueleto con pulso (antes la rejilla parecía colgada:
 * construía todas las filas de todos los canales antes de pintarse).
 * Cruceta: IZQ./DER. día, ARRIBA/ABAJO lista; ARRIBA desde el primer programa sube a los días y desde los días al canal;
 * INFO/verde entra y sale de los botones; Atrás sale de los botones o cierra.
 */
class GuideView(
    context: Context,
    private val channels: List<Channel>,
    start: Channel?,
    private val actions: BannerActions?,
    private val onPlay: (Channel, Program) -> Unit,
    private val onLive: (Channel) -> Unit,
    private val onInfo: (String) -> Unit,
    private val onClose: () -> Unit,
    private val onFavoritesChanged: () -> Unit = {},
) : FrameLayout(context) {
    private val c = context
    private val ui = Handler(Looper.getMainLooper())
    private val past = 7
    private val offs = ArrayList<Int>() // índice de pastilla -> día relativo a hoy (-7..+N)
    private val dayPills = ArrayList<Ui.Pill>()
    private val dayRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(8), c.dp(12), c.dp(32), c.dp(12)) }
    private var dayIdx = 0
    private var chIdx = channels.indexOfFirst { it.id == start?.id }.coerceAtLeast(0)
    private val channel get() = channels[chIdx]
    private val cache = HashMap<String, List<EpgDetails.Detail>>()
    private val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(10), 0, c.dp(10), c.dp(16)) } // 0.9.3: primera fila en y ≈ 306 (Figma 3.3)
    private val scroller = ScrollView(c).apply { isVerticalScrollBarEnabled = false; isSmoothScrollingEnabled = true; clipToPadding = false; clipChildren = true; overScrollMode = OVER_SCROLL_NEVER }
    private val skeleton = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(c.dp(10), V092.px(c, 12f), c.dp(10), 0) } // Figma 3.4: primera fila esqueleto en y = 320
    // Figma 3.4: esqueleto de la ficha (título 520×40, horario 380×28, sinopsis 760×112) y sin botones mientras carga
    private val dSkel by lazy { LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL; visibility = GONE
        addView(View(c).apply { background = Ui.rounded(0x1AFFFFFF, V092.pxf(c, 12f)) }, LinearLayout.LayoutParams(V092.px(c, 520f), V092.px(c, 40f)).apply { topMargin = V092.px(c, 24f) })
        addView(View(c).apply { background = Ui.rounded(0x1AFFFFFF, V092.pxf(c, 10f)) }, LinearLayout.LayoutParams(V092.px(c, 380f), V092.px(c, 28f)).apply { topMargin = V092.px(c, 16f) })
        addView(View(c).apply { background = Ui.rounded(0x1AFFFFFF, V092.pxf(c, 16f)) }, LinearLayout.LayoutParams(V092.px(c, 760f), V092.px(c, 112f)).apply { topMargin = V092.px(c, 24f) })
    } }
    private var btnBox: View? = null
    private var pulse: android.animation.ValueAnimator? = null
    private val empty = Ui.text(c, "", 16f, Ui.TEXT_DIM).apply { gravity = Gravity.CENTER }
    // cabecera: canal (enfocable para cambiarlo con IZQ./DER.)
    private val chBox = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false
        isFocusable = true; isClickable = true; setPadding(c.dp(8), c.dp(6), c.dp(14), c.dp(6))
    }
    private val logoBox = FrameLayout(c)
    private val chName = Ui.text(c, "", 24f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val chHint = Ui.text(c, "", 12f, Ui.TEXT_DIM, true)
    private val guiaLbl = Ui.text(c, "Guía", 13f, Ui.TEXT_DIM, true)
    // 0.9.3 (Figma 3.2/3.3/3.4): las pistas cambian según el foco (programa, programa ya emitido, cabecera de canal)
    private val hintNormal by lazy { KeyHint.row(c, 28f, "OK" to "Ver", "◀ ▶" to "Día", "INFO" to "Acciones") }
    private val hintPast by lazy { KeyHint.row(c, 28f, "OK" to "Ver en 7 días", "◀ ▶" to "Día", "INFO" to "Acciones").apply { visibility = View.INVISIBLE } }
    private val hintHead by lazy { KeyHint.row(c, 28f, "OK" to "Ver canal", "◀ ▶" to "Canal", "▼" to "Programas").apply { visibility = View.INVISIBLE } }
    private fun showHints(which: Int) {
        hintNormal.visibility = if (which == 0) View.VISIBLE else View.INVISIBLE
        hintPast.visibility = if (which == 1) View.VISIBLE else View.INVISIBLE
        hintHead.visibility = if (which == 2) View.VISIBLE else View.INVISIBLE
    }
    // ficha
    private val dImage = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0x22FFFFFF) }
    private val dTitle = Ui.text(c, "", 20f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val dSub = Ui.text(c, "", 13f, Ui.TEXT_SOFT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    // B44: una línea con ticker (TickerText desplaza si no cabe; nunca «…»)
    private val dMeta = Ui.text(c, "", 13f, Ui.TEXT_DIM).apply { maxLines = 1 }
    private val dState = Ui.text(c, "", 13f, Ui.ACCENT, true).apply { maxLines = 1 }
    private val dDesc = Ui.text(c, "", 14f, Ui.TEXT_SOFT).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.3f) } // Figma 28 px, 1,3
    // 0.9.2.1 (B44, Figma v092/Boton accion): botones de la ficha = ActionButton (64 px, relleno blanco 20 %, foco blanco con
    // texto negro y escala 1,06 en 160/120 ms); «Ver/Directo» con texto, el resto solo icono (64×64); Grabar con «Requiere cuenta»
    private val bFav = ActionButton(c, "", R.drawable.ic_star_outline).apply { contentDescription = "Favorito" }
    private val bPip = ActionButton(c, "", R.drawable.ic_pip).apply { contentDescription = "PiP" }
    private val bAudio = ActionButton(c, "", R.drawable.ic_audio).apply { contentDescription = "Audio" }
    private val bSubs = ActionButton(c, "", R.drawable.ic_subs).apply { contentDescription = "Subtítulos" }
    private val bMain = ActionButton(c, "Ver", R.drawable.ic_play)
    private val bRestart = ActionButton(c, "", R.drawable.ic_restart).apply { contentDescription = "Desde el principio" }
    private val bRecord = ActionButton(c, "", R.drawable.ic_record).apply { contentDescription = "Grabar" }
    private val descBox by lazy { VScrollBox(c, 3, dDesc) }
    private val buttons = listOf(bMain, bFav, bPip, bAudio, bSubs, bRestart, bRecord)
    private var inButtons = false
    private val rows = ArrayList<Row>()
    private var token = 0
    private var imgToken = 0
    private var lastSelAt = 0L
    private var lastRow: Row? = null
    private var sel: Row? = null
    private var quiet = false
    private val pendingImg = Runnable { loadImage() }
    private val pendingDay = Runnable { loadDay(focusList = false) }
    private var chFocusList = false
    private val pendingCh = Runnable { loadDay(focusList = chFocusList) }

    private enum class Kind { PAST, AIRING, FUTURE }

    private inner class Row(val d: EpgDetails.Detail, val kind: Kind, val ok: Boolean) : LinearLayout(c) {
        val time = Ui.text(c, Ui.hm(d.start), 16f, Ui.TEXT, true)
        val title = Ui.text(c, EpgStore.clean(d.title), 16f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val sub = Ui.text(c, subtitle(d), 12f, Ui.TEXT_DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val rt = Ui.text(c, when { kind == Kind.AIRING -> "En emisión"; kind == Kind.PAST && !ok -> "No disponible"; else -> CatchupStore.minutes(d.end - d.start) },
            13f, if (kind == Kind.AIRING) Ui.ACCENT else Ui.TEXT_DIM, kind == Kind.AIRING)
        private val idle = Ui.rounded(0x14FFFFFF, c.dpf(14f))
        private val on = Ui.rounded(Color.WHITE, c.dpf(14f))
        init {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(c.dp(16), 0, c.dp(16), 0)
            background = idle
            isFocusable = true; isClickable = true
            alpha = if (kind == Kind.PAST && !ok) 0.5f else 1f
            Ui.shadow(this)
            addView(time, LayoutParams(c.dp(64), LayoutParams.WRAP_CONTENT))
            val col = LinearLayout(c).apply { orientation = VERTICAL; addView(title); if (sub.text.isNotEmpty()) addView(sub, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(2) }) }
            addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(rt, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = c.dp(12) })
            setOnClickListener { Ui.press(this); pick(this) }
            setOnFocusChangeListener { v, f ->
                background = if (f) on else idle
                val tc = if (f) Color.BLACK else Ui.TEXT
                time.setTextColor(tc); title.setTextColor(tc)
                sub.setTextColor(if (f) 0xFF3A3D4A.toInt() else Ui.TEXT_DIM)
                rt.setTextColor(if (kind == Kind.AIRING) (if (f) Ui.ACCENT_ON_FOCUS else Ui.ACCENT) else if (f) 0xFF3A3D4A.toInt() else Ui.TEXT_DIM) // 0.9.2 (#7)
                v.animate().cancel()
                v.animate().scaleX(if (f) V092.SCALE_ROW else 1f).scaleY(if (f) V092.SCALE_ROW else 1f).translationZ(0f) /* M5: la sombra no es señal */
                    .setStartDelay(0).setDuration(if (f) 160 else 120).setInterpolator(Ui.FOSI).start()
                if (f) { lastRow = this; select(this) }
            }
        }
    }

    /** « dic» cuando la etiqueta es un día concreto («el mié 2»); vacío para «hoy»/«mañana». */
    private fun monthOf(t: Long): String {
        val l = CatchupStore.untilLabel(t)
        return if (l.startsWith("el ")) " " + java.text.SimpleDateFormat("MMM", java.util.Locale("es", "ES")).format(java.util.Date(t)).replace(".", "") else ""
    }

    private fun subtitle(d: EpgDetails.Detail): String {
        val m = Regex("\\s+-\\s+T(\\d+),\\s*E(\\d+):?\\s*(.*)$").find(d.title) ?: return ""
        val ep = m.groupValues[3].trim()
        val se = "T${m.groupValues[1]} E${m.groupValues[2]}"
        return if (ep.isBlank() || ep.equals(EpgStore.clean(d.title), true)) se else "$se · $ep"
    }

    init {
        setBackgroundColor(0xFF080A10.toInt()) // 0.8.9b: opaco (no asoma nada por detrás)
        isFocusable = false
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(c.dp(48), c.dp(24), c.dp(48), c.dp(16)); clipChildren = false; clipToPadding = false }
        // cabecera
        chBox.background = Ui.rounded(0x00000000, c.dpf(14f))
        chBox.addView(logoBox, LinearLayout.LayoutParams(c.dp(88), c.dp(50)))
        chBox.addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(guiaLbl)
            addView(chName, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(2) })
            addView(chHint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(2) })
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = c.dp(14) })
        chBox.setOnFocusChangeListener { _, f ->
            // 0.9.3 (Figma 3.4): cabecera enfocada = blanca, texto negro y secundarios #3A3D4A
            chBox.background = Ui.rounded(if (f) Color.WHITE else 0x00000000, c.dpf(14f))
            chName.setTextColor(if (f) Color.BLACK else Ui.TEXT)
            guiaLbl.setTextColor(if (f) 0xFF3A3D4A.toInt() else Ui.TEXT_DIM); chHint.setTextColor(if (f) 0xFF3A3D4A.toInt() else Ui.TEXT_DIM)
            if (f) showHints(2) else showHints(if (sel?.kind == Kind.PAST && sel?.ok == true) 1 else 0)
        }
        chHint.text = "CH + / −  Cambiar de canal" // 0.9.3.2: Figma 261-742
        val head = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false
            // 0.9.3 (Figma 3.3/3.4): la cabecera de canal se ajusta a su contenido (612/574 px), en x = 96
            addView(chBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
            // 0.9.2.1 (Figma 3.2 «Pistas (vocabulario único)»): OK Ver · ◀ ▶ Día · INFO Acciones (hueco 28 px) y la nota de días
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.TOP; topMargin = V092.px(c, 78f) } // tecla en y = 126
                addView(FrameLayout(c).apply {
                    addView(hintNormal, FrameLayout.LayoutParams(-2, -2, Gravity.END))
                    addView(hintPast, FrameLayout.LayoutParams(-2, -2, Gravity.END))
                    addView(hintHead, FrameLayout.LayoutParams(-2, -2, Gravity.END))
                }, LinearLayout.LayoutParams(-2, -2))
            }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.TOP; topMargin = V092.px(c, 78f) })
        }
        val header = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
            setBackgroundColor(0xFF080A10.toInt()); translationZ = c.dpf(6f)
        }
        header.addView(head)
        // 0.8.11 (David): sin degradado; 12 dp de aire arriba y abajo dentro de la fila (foco 1,06 y sombra sin recorte
        // vertical), compensados con márgenes negativos
        val dayScroll = android.widget.HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; clipToPadding = true; isSmoothScrollingEnabled = true
            isHorizontalFadingEdgeEnabled = false; clipChildren = true; addView(dayRow)
        }
        // 0.9.3 (Figma 3.3 «Días»): fila recortada a 1089 px (x 96…1185) con Hoy centrado; la nota de días a la derecha, en y = 216
        header.addView(FrameLayout(c).apply {
            clipChildren = true // 0.9.3: recorta la fila de días a su caja (sin esto las píldoras se pintaban fuera, bajo la nota y a la izquierda de x 80)
            addView(dayScroll, FrameLayout.LayoutParams(V092.px(c, 1089f + 16f), -2).apply { leftMargin = -V092.px(c, 16f) })
            addView(V092.t(c, "Últimos 7 días ◀  ·  Próximos días ▶", 24f, V092.DIM, false, 1.2f), FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.TOP).apply { topMargin = V092.px(c, 40f) })
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = -V092.px(c, 22f) })
        col.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        // cuerpo: lista + ficha
        scroller.addView(list)
        // 0.8.9b: la caja de la lista recorta (antes las filas desplazadas se pintaban por encima de la cabecera, en la franja superior)
        val listBox = FrameLayout(c).apply { clipChildren = true; clipToPadding = true }
        listBox.addView(scroller, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        listBox.addView(skeleton, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        listBox.addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        listBox.addView(View(c).apply {
            // fundido de 28 dp con curva suave (varios pasos) y tramado: sin franjas ni corte a media fila
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF080A10.toInt(), 0xF0080A10.toInt(), 0xC8080A10.toInt(), 0x8C080A10.toInt(), 0x48080A10, 0x18080A10, 0x00080A10)).apply { setDither(true) }
        }, LayoutParams(LayoutParams.MATCH_PARENT, c.dp(28), Gravity.TOP))
        // Figma «Fundido inferior» (96,960 932×56): la lista se recorta en y 1016 y se funde los últimos 56 px
        listBox.addView(View(c).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00080A10, 0x18080A10, 0x48080A10, 0x8C080A10.toInt(), 0xC8080A10.toInt(), 0xF0080A10.toInt(), 0xFF080A10.toInt())).apply { setDither(true) }
        }, LayoutParams(LayoutParams.MATCH_PARENT, V092.px(c, 56f), Gravity.BOTTOM))
        for (i in 0 until 7) skeleton.addView(View(c).apply { background = Ui.rounded(0x1AFFFFFF, c.dpf(14f)) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, V092.px(c, 112f)).apply { topMargin = V092.px(c, 12f) })
        Ui.clipRound(dImage, 12f)
        // ficha: la foto es más pequeña que en Últimos 7 días (256×144 en vez de 400×225) para que los botones quepan
        // debajo de la sinopsis, como en la guía anterior
        // B44: fila de acciones con hueco 20 px y holgura de 8 px para la escala del foco; si no cabe (Grabar con
        // «Requiere cuenta»), se desplaza en horizontal siguiendo al foco en lugar de salirse por la derecha
        val btns = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false; setPadding(V092.px(c, 16f), V092.px(c, 12f), V092.px(c, 16f), V092.px(c, 12f)) } // holgura para la escala 1,06 (≤ 6 px) sin recorte
        buttons.forEachIndexed { i, b ->
            b.isFocusable = false
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, V092.px(c, 64f)).apply { if (i > 0) leftMargin = V092.px(c, 20f) }
            // audio y subtítulos: insignia «ES»/«EN»… como texto del botón (se ensanchan); resto solo icono 64×64
            if (b === bAudio || b === bSubs) { b.setPadding(V092.px(c, 16f), 0, V092.px(c, 20f), 0); b.minimumWidth = V092.px(c, 64f) }
            else if (b !== bMain && b !== bRecord) { b.setPadding(V092.px(c, 28f), 0, V092.px(c, 32f), 0); lp.width = V092.px(c, 92f) } // Figma 3.3: solo icono 92×64
            else if (b === bRecord) b.setPadding(V092.px(c, 16f), 0, V092.px(c, 16f), 0)
            btns.addView(b, lp)
        }
        val btnScroll = android.widget.HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; clipChildren = false; clipToPadding = true; isFocusable = false
            addView(btns)
        }
        // B44 (0.9.2.1): la ficha recorta a su caja (antes clipChildren=false dejaba que las líneas de una sola línea
        // (TickerText dibuja la línea completa) y la sinopsis desplazada se pintasen fuera: encima de la fecha y pasado el
        // borde derecho). Todo va en flujo vertical sin desplazamientos fijos y termina en la zona segura (x = 1824 px).
        val detail = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = true; clipToPadding = true
            setPadding(V092.px(c, 16f), 0, 0, 0)
            addView(dImage, LinearLayout.LayoutParams(c.dp(256), c.dp(144)))
            addView(dSkel, LinearLayout.LayoutParams(-2, -2))
            addView(dTitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(12) })
            addView(dSub, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(3) })
            addView(dMeta, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(6) })
            addView(dState, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(3) })
            addView(descBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(c, 16f) })
            addView(btnScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(c, 8f - 12f); leftMargin = -V092.px(c, 16f) }) // Figma: 8 px tras la sinopsis
        }
        btnBox = btnScroll
        val body = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; clipChildren = false
            addView(listBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { bottomMargin = V092.px(c, 32f) }) // Figma: lista 96,296 932×720 (hasta y 1016)
            addView(detail, LinearLayout.LayoutParams(V092.px(c, 760f + 16f), LinearLayout.LayoutParams.MATCH_PARENT).apply { leftMargin = V092.px(c, 20f) }) // lista 932 px (filas 116…1008), ficha en x 1064
        }
        col.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = V092.px(c, 7f) }) // lista e imagen en y = 296
        addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // botones
        bMain.onPress { sel?.let { pick(it) } }
        bPip.onPress { actions?.pip(channel) }
        bAudio.onPress { actions?.audio(channel) }
        bSubs.onPress { actions?.subtitles(channel) }
        bFav.onPress {
            val v = ChannelStore.toggleFavorite(c, channel.id)
            bFav.setIconRes(if (v) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
            onFavoritesChanged()
        }
        bRestart.onPress { sel?.let { actions?.restart(channel, CatchupStore.toProgram(it.d)) } }
        bRecord.onPress { sel?.let { actions?.record(channel, CatchupStore.toProgram(it.d)) } }
        if (actions == null) listOf(bPip, bAudio, bSubs, bRestart, bRecord).forEach { it.visibility = GONE }
        // días: 7 atrás + hoy + lo que haya de EPG (de entrada, lo que cubre epg.json; luego lo que publique Orange)
        val epgEnd = EpgStore.programs(c, channel.id).maxOfOrNull { it.startMs } ?: 0L
        var fwd = 1
        while (fwd < 7 && epgEnd >= CatchupStore.dayStart(-(fwd + 1))) fwd++
        setDays(fwd)
        dayIdx = past
        markDay(instant = true) // 0.9.3: Hoy marcado y centrado desde el principio
        bindChannel()
        clearDetail()
        EpgDetails.lastDay(c) { n -> if (n > offs.last()) setDays(n) }
    }

    private fun setDays(fwd: Int) {
        val from = offs.size
        for (o in (if (offs.isEmpty()) -past else offs.last() + 1)..fwd) offs += o
        for (i in from until offs.size) {
            val p = Ui.Pill(c, CatchupStore.dayLabelOff(offs[i]))
            p.onPress { focusList() }
            val prev = p.onFocusChangeListener
            p.setOnFocusChangeListener { v, f -> prev?.onFocusChange(v, f); if (f && !quiet && i != dayIdx) { dayIdx = i; markDay(); ui.removeCallbacks(pendingDay); ui.postDelayed(pendingDay, 220) } }
            dayPills += p
            p.setPadding(V092.px(c, 28f), 0, V092.px(c, 28f), 0) // Figma v092/Chip: 28 px a los lados
            dayRow.addView(p, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, V092.px(c, 65f)).apply { if (i > 0) leftMargin = V092.px(c, 16f) }) // Figma v092/Chip 65 px, hueco 16
        }
        markDay()
    }

    private fun markDay(instant: Boolean = false) {
        dayPills.forEachIndexed { i, p -> p.setActive(0, null); p.selectedTab = i == dayIdx } // 0.9.2 (#10): día seleccionado = relleno + barra naranja
        // 0.9.2.1 (Figma 3.2 «Hoy centrado», B38): el día elegido queda centrado en la fila; los extremos asoman (peek)
        dayPills.getOrNull(dayIdx)?.let { p -> (dayRow.parent as? android.widget.HorizontalScrollView)?.let { sv -> sv.post { (if (instant) sv::scrollTo else sv::smoothScrollTo)((p.left + p.width / 2 - sv.width / 2).coerceAtLeast(0), 0) } } }
    }

    private fun bindChannel() {
        val ch = channel
        logoBox.removeAllViews()
        val logo = ChannelCard(c, ch, showNumber = false, radiusDp = 10f).apply { isFocusable = false; alpha = 1f; onFocusChangeListener = null }
        logo.load()
        logoBox.addView(logo, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        chName.text = (ch.lcn?.let { "$it · " } ?: "") + ch.name
        bFav.setIconRes(if (ChannelStore.isFavorite(c, ch.id)) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
        bPip.enabledAction = actions != null && actions.canPip(ch)
        bAudio.enabledAction = ch.usable; bSubs.enabledAction = ch.usable
        ActiveStates.apply(actions, ch, bPip, bAudio, bSubs)
        if (!inButtons) buttons.forEach { it.isFocusable = false }
    }

    fun refreshStates() { ActiveStates.apply(actions, channel, bPip, bAudio, bSubs) }

    /** Abre en hoy, con el foco en el programa en emisión. */
    fun start() {
        dayPills[dayIdx].requestFocus()
        Ui.afterLayout(dayRow) { scrollPillIntoView(dayIdx) }
        loadDay(focusList = true)
    }

    private fun scrollPillIntoView(i: Int) {
        val p = dayPills.getOrNull(i) ?: return
        val hs = dayRow.parent as? android.widget.HorizontalScrollView ?: return
        val x = (p.left - (hs.width - p.width) / 2).coerceAtLeast(0)
        hs.smoothScrollTo(x, 0)
    }

    private fun key(off: Int) = "${channel.id}|$off"

    private fun loadDay(focusList: Boolean) {
        val t = ++token
        val off = offs[dayIdx]
        val ch = channel
        cache[key(off)]?.let { show(it, focusList); return }
        clearRows()
        clearDetail()
        showSkeleton(true)
        EpgDetails.day(c, ch.id, CatchupStore.dayStart(-off)) { res ->
            val l = res ?: fallback(ch, off)
            if (l != null) cache["${ch.id}|$off"] = l
            if (t != token) return@day
            showSkeleton(false)
            if (l == null) { empty.text = "No se pudo cargar la programación de ese día"; empty.visibility = VISIBLE; return@day }
            Log.i("ZapTV-Guia", "canal ${ch.id} día ${off}: ${l.size} programas${if (res == null) " (epg.json)" else ""}")
            show(l, focusList || findFocus() is Row || findFocus() == null)
            prefetch(ch, off - 1); prefetch(ch, off + 1)
        }
    }

    /** Sin EPG pública: lo que haya de ese día en epg.json (hoy y mañana). */
    private fun fallback(ch: Channel, off: Int): List<EpgDetails.Detail>? {
        val a = CatchupStore.dayStart(-off); val b = CatchupStore.dayStart(-off - 1)
        val l = EpgStore.programs(c, ch.id).filter { it.startMs in a until b }
        return if (l.isEmpty()) null else l.map { EpgDetails.Detail(it.startMs, it.endMs, it.title, it.desc, it.pid, it.image) }
    }

    private fun prefetch(ch: Channel, off: Int) {
        if (off !in offs.first()..offs.last() || cache.containsKey("${ch.id}|$off")) return
        EpgDetails.day(c, ch.id, CatchupStore.dayStart(-off)) { r -> if (r != null) cache["${ch.id}|$off"] = r }
    }

    private fun showSkeleton(on: Boolean) {
        pulse?.cancel(); pulse = null
        dSkel.visibility = if (on) VISIBLE else GONE
        btnBox?.visibility = if (on) INVISIBLE else VISIBLE
        if (on) {
            empty.visibility = GONE
            skeleton.visibility = VISIBLE
            pulse = android.animation.ValueAnimator.ofFloat(0.35f, 0.9f).apply {
                duration = 650; repeatMode = android.animation.ValueAnimator.REVERSE; repeatCount = android.animation.ValueAnimator.INFINITE
                addUpdateListener { v -> val a = v.animatedValue as Float; for (i in 0 until skeleton.childCount) skeleton.getChildAt(i).alpha = (a - i * 0.04f).coerceAtLeast(0.2f) }
                start()
            }
        } else skeleton.visibility = GONE
    }

    private fun show(l: List<EpgDetails.Detail>, focusList: Boolean) {
        showSkeleton(false)
        clearRows()
        val now = System.currentTimeMillis()
        for (d in l) {
            val kind = when { d.end <= now -> Kind.PAST; d.start <= now -> Kind.AIRING; else -> Kind.FUTURE }
            val r = Row(d, kind, kind == Kind.PAST && CatchupStore.available(c, channel, d, now))
            rows += r
            list.addView(r, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.dp(56)).apply { topMargin = if (list.childCount == 0) V092.px(c, 10f) else c.dp(6) }) // Figma 3.3: la primera fila arranca 10 px bajo la lista (y 306)
        }
        empty.visibility = if (rows.isEmpty()) VISIBLE else GONE
        if (rows.isEmpty()) { empty.text = "No hay programación este día"; clearDetail() }
        val off = offs[dayIdx]
        val target = when {
            off == 0 -> rows.firstOrNull { it.kind == Kind.AIRING } ?: rows.lastOrNull { it.d.start <= now } ?: rows.firstOrNull()
            else -> {
                val cal = Calendar.getInstance(); val tod = (cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)) * 60_000L
                val at = CatchupStore.dayStart(-off) + tod
                rows.lastOrNull { it.d.start <= at } ?: rows.firstOrNull()
            }
        }
        if (focusList && target != null) {
            target.requestFocus()
            Ui.afterLayout(scroller) { scroller.scrollTo(0, V092.listScrollY(c, target.top, target.height, scroller.height)); if (!target.isFocused && focusList && !inButtons) target.requestFocus() }
        } else if (target != null) {
            lastRow = target; select(target)
            Ui.afterLayout(scroller) { scroller.scrollTo(0, V092.listScrollY(c, target.top, target.height, scroller.height)) }
        }
        Ui.afterLayout(list) {
            val top = scroller.scrollY; val bottom = top + scroller.height
            Ui.stagger(rows.filter { it.bottom > top && it.top < bottom }.take(10), dxDp = 0f, dyDp = 10f, stepMs = 22, ms = 160)
        }
    }

    private fun clearRows() {
        quiet = true
        try {
            if (findFocus() is Row) dayPills[dayIdx].requestFocus()
            rows.clear(); list.removeAllViews(); lastRow = null; sel = null
        } finally { quiet = false }
    }

    private fun clearDetail() {
        dImage.setImageDrawable(null)
        dTitle.text = ""; dSub.text = ""; dMeta.text = ""; dState.text = ""; dDesc.text = ""
        bMain.visibility = GONE; bRestart.enabledAction = false; bRecord.enabledAction = false
        if (!inButtons) buttons.forEach { it.isFocusable = false }
    }

    private fun select(r: Row) {
        sel = r
        val d = r.d
        dTitle.text = EpgStore.clean(d.title)
        dSub.text = subtitle(d); dSub.visibility = if (dSub.text.isEmpty()) GONE else VISIBLE
        dMeta.text = "${CatchupStore.dayLong(d.start)}  ·  ${Ui.hm(d.start)} – ${Ui.hm(d.end)}  ·  ${CatchupStore.span(d.end - d.start)}"
        val until = d.start + CatchupStore.WINDOW_MS
        dState.text = when (r.kind) {
            Kind.AIRING -> "En emisión · OK para verlo en directo"
            Kind.FUTURE -> "Se emite ${CatchupStore.untilLabel(d.start)} a las ${Ui.hm(d.start)}"
            Kind.PAST -> when {
                r.ok -> "Ya emitido · en Últimos 7 días hasta ${CatchupStore.untilLabel(until)}${monthOf(until)}, ${Ui.hm(until)}" // Figma 3.3
                !OrangeSession.available(c) -> "Para verlo, inicia sesión de Orange TV en Ajustes"
                d.pid == null -> "Orange no da el id de este programa: no se puede reproducir"
                d.flags == 0 -> "Orange no ofrece este programa en Últimos 7 días"
                CatchupStore.state(c, channel) == CatchupStore.State.NO -> "Este canal no tiene Últimos 7 días"
                else -> "No disponible en Últimos 7 días"
            }
        }
        dState.setTextColor(if (r.kind == Kind.AIRING || r.ok) Ui.ACCENT else Ui.TEXT_DIM)
        dDesc.text = d.desc ?: ""
        // botones según el programa
        val p = CatchupStore.toProgram(d)
        val act = actions
        when (r.kind) {
            Kind.PAST -> { bMain.setLabel("Ver en Últimos 7 días"); bMain.setIconRes(R.drawable.ic_history); bMain.visibility = VISIBLE; bMain.enabledAction = r.ok } // Figma 3.3
            // 0.9.3 (Figma 3.2 261-741): «Directo» con el icono live_tv; en emisión la ficha lleva Directo · Desde el principio · Grabar (sin estrella)
            Kind.AIRING -> { bMain.setLabel("Directo"); bMain.setIconRes(R.drawable.ic_live); bMain.visibility = VISIBLE; bMain.enabledAction = true }
            Kind.FUTURE -> bMain.visibility = GONE
        }
        bFav.visibility = if (r.kind == Kind.AIRING) GONE else VISIBLE
        // 0.9.3 (Figma 3.2): PiP solo si este canal puede ir en PiP; audio/subtítulos solo con una pista no predeterminada
        // activa (el resto, desde Opciones 3.6 › Audio / Subtítulos)
        bPip.visibility = if (r.kind == Kind.AIRING && act?.canPip(channel) == true) VISIBLE else GONE
        bAudio.visibility = if (r.kind == Kind.AIRING && act?.audioBadge(channel) != null) VISIBLE else GONE
        bSubs.visibility = if (r.kind == Kind.AIRING && act?.subsBadge(channel) != null) VISIBLE else GONE
        bRestart.visibility = if (act != null && r.kind == Kind.AIRING) VISIBLE else GONE
        bRestart.enabledAction = act != null && r.kind == Kind.AIRING && act.canRestart(channel, p)
        bRecord.visibility = if (act != null && r.kind != Kind.PAST) VISIBLE else GONE
        bRecord.enabledAction = act != null && r.kind != Kind.PAST // 0.9.1.2: sin cuenta, el aviso sale al pulsar
        bRecord.requiresAccount = !OrangeAccount.configured(c) // B44/M14: chip «Requiere cuenta» (negro 80 % con candado) como en el Figma
        if (!inButtons) buttons.forEach { it.isFocusable = false }
        if (!chBox.isFocused) showHints(if (r.kind == Kind.PAST && r.ok) 1 else 0)
        val t = android.os.SystemClock.uptimeMillis()
        val parts = listOf(dTitle, dSub, dMeta, dState, descBox) // B44: se anima la caja; la sinopsis la mueve solo VScrollBox
        if (t - lastSelAt > 140) Ui.stagger(parts, dxDp = 8f, dyDp = 0f, stepMs = 20, ms = 140) else Ui.settle(parts)
        lastSelAt = t
        ui.removeCallbacks(pendingImg); ui.postDelayed(pendingImg, 90)
    }

    private fun loadImage() {
        val d = sel?.d ?: return
        val t = ++imgToken
        dImage.setImageDrawable(null)
        val url = d.image?.let { Ui.programImage(c, it) } ?: ChannelStore.resolveImage(c, channel.logo)
        ImageCache.get(c, url, 1280) { b -> if (t == imgToken && b != null) { dImage.setImageBitmap(b); dImage.alpha = 0f; dImage.animate().alpha(1f).setDuration(140).start() } }
    }

    private fun pick(r: Row) {
        when (r.kind) {
            Kind.PAST -> if (r.ok) onPlay(channel, CatchupStore.toProgram(r.d)) else onInfo(dState.text.toString())
            Kind.AIRING -> onLive(channel)
            Kind.FUTURE -> onInfo("Aún no se ha emitido · INFO para grabar")
        }
    }

    private fun focusList() { (lastRow ?: rows.firstOrNull { it.kind == Kind.AIRING } ?: rows.lastOrNull())?.requestFocus() }

    private fun stepDay(dir: Int, fromList: Boolean) {
        val n = (dayIdx + dir).coerceIn(0, dayPills.size - 1)
        if (n == dayIdx) return
        scrollPillIntoView(n)
        if (fromList) { dayIdx = n; markDay(); ui.removeCallbacks(pendingDay); loadDay(focusList = true) }
        else dayPills[n].requestFocus()
    }

    private fun stepChannel(dir: Int) {
        if (channels.size < 2) return
        chFocusList = findFocus() is Row
        chIdx = (chIdx + dir + channels.size) % channels.size
        bindChannel()
        token++ // descarta la carga en curso del canal anterior
        clearRows(); clearDetail(); showSkeleton(true)
        ui.removeCallbacks(pendingCh)
        ui.postDelayed(pendingCh, 250)
    }

    private fun enterButtons() {
        if (sel == null) return
        inButtons = true
        buttons.forEach { it.isFocusable = it.enabledAction && it.visibility == VISIBLE }
        (buttons.firstOrNull { it === bMain && it.isFocusable } ?: buttons.firstOrNull { it.isFocusable })?.requestFocus()
    }

    private fun leaveButtons() {
        inButtons = false
        buttons.forEach { it.isFocusable = false }
        (lastRow ?: dayPills[dayIdx]).requestFocus()
    }

    private var guideDown = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) { if (!down) { if (inButtons) leaveButtons() else onClose() }; return true }
        // 0.8.10: solo cierra el ARRIBA de una pulsación que empezó aquí (el de la pulsación que abrió la guía la cerraba)
        if (k == KeyEvent.KEYCODE_GUIDE || k == KeyEvent.KEYCODE_PROG_RED) { if (down) { if (event.repeatCount == 0) guideDown = true } else if (guideDown) { guideDown = false; onClose() }; return true }
        if (k == KeyEvent.KEYCODE_INFO || k == KeyEvent.KEYCODE_PROG_GREEN) { if (!down) { if (inButtons) leaveButtons() else enterButtons() }; return true }
        if (k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_PAGE_UP || k == KeyEvent.KEYCODE_CHANNEL_DOWN || k == KeyEvent.KEYCODE_PAGE_DOWN) {
            if (down) { if (inButtons) leaveButtons(); stepChannel(if (k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_PAGE_UP) 1 else -1) }
            return true
        }
        val f = findFocus()
        if (inButtons) {
            when (k) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val nx = f?.let { android.view.FocusFinder.getInstance().findNextFocus(this, it, if (k == KeyEvent.KEYCODE_DPAD_LEFT) View.FOCUS_LEFT else View.FOCUS_RIGHT) }
                    if (nx == null || nx !in buttons) return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { if (!down) leaveButtons(); return true }
            }
            return super.dispatchKeyEvent(event)
        }
        val inPills = f is Ui.Pill && f in dayPills
        val inRow = f is Row
        val inCh = f === chBox
        when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val dir = if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (down) { if (inCh) stepChannel(dir) else if (inPills || inRow || f == null) stepDay(dir, fromList = inRow) }
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (inCh) { if (down) dayPills[dayIdx].requestFocus(); return true }
                if (inPills || f == null) { if (down && rows.isNotEmpty()) focusList(); return true }
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (inCh) return true
                if (inPills) { if (down) chBox.requestFocus(); return true }
                if (inRow && rows.firstOrNull() === f) { if (down) dayPills[dayIdx].requestFocus(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    fun release() { ui.removeCallbacksAndMessages(null); token++; pulse?.cancel() }
}
