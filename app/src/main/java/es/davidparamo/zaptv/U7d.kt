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
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Últimos 7 días (U7D / catch-up) de Orange, como el addon de Kodi plugin.video.orange.spain:
 *  - programas ya emitidos: EPG pública por día (AAAAMMDD_8h_1..3.json, 6 días atrás + hoy, list_epg del addon);
 *  - reproducción: GetLivePlayingInfo?time_shifting_service=catchup&channel_external_id=…&program_external_id=
 *    <referenceProgramId> (endpoint 'get-u7d-playing-info', el mismo que "desde el principio"), Widevine con casToken.
 * Estado por canal: NO si es HLS externo (canales FAST), si la lista de canales de Orange lo dice o si fallan 3
 * programas distintos seguidos sin ningún acierto; SI tras el primer programa reproducido; si no, DESCONOCIDO (se ofrece).
 */
object CatchupStore {
    enum class State { YES, NO, UNKNOWN }
    const val DAYS = 7
    const val WINDOW_MS = DAYS * 24 * 3600_000L
    private const val PREF = "u7d"
    private const val FAILS_TO_DISABLE = 3

    private fun sp(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun state(c: Context, ch: Channel): State {
        if (!ch.usable) return State.NO
        val p = sp(c)
        if (p.getBoolean("ok_${ch.id}", false)) return State.YES
        if (p.getInt("fail_${ch.id}", 0) >= FAILS_TO_DISABLE) return State.NO
        val info = OrangeApi.cachedChannel(ch.id)
        if (info != null) {
            if (info.externalHls) return State.NO
            info.catchup?.let { return if (it) State.YES else State.NO }
        }
        return State.UNKNOWN
    }

    fun offered(c: Context, ch: Channel) = OrangeSession.available(c) && state(c, ch) != State.NO

    fun programFailed(c: Context, pid: String) = sp(c).getBoolean("fp_$pid", false)

    /** Programa disponible: con id de Orange, dentro de los 7 días, ya empezado, canal no marcado y sin fallo previo. */
    fun available(c: Context, ch: Channel, d: EpgDetails.Detail, now: Long = System.currentTimeMillis()): Boolean =
        d.pid != null && d.flags != 0 && d.start <= now && d.start >= now - WINDOW_MS && state(c, ch) != State.NO && !programFailed(c, d.pid)

    fun markOk(c: Context, chId: String) {
        sp(c).edit().putBoolean("ok_$chId", true).putInt("fail_$chId", 0).apply()
    }

    fun markFail(c: Context, chId: String, pid: String) {
        val p = sp(c)
        if (p.getBoolean("fp_$pid", false)) return
        val n = p.getInt("fail_$chId", 0) + 1
        p.edit().putBoolean("fp_$pid", true).putInt("fail_$chId", if (p.getBoolean("ok_$chId", false)) 0 else n).apply()
        Log.i("ZapTV-U7D", "canal $chId: programa $pid no disponible (fallos seguidos sin acierto: $n)")
    }

    fun toProgram(d: EpgDetails.Detail) = Program(EpgStore.clean(d.title), d.start, d.end, d.image, d.desc, d.pid)

    private val dayFmt = SimpleDateFormat("EEE d", Locale("es", "ES"))
    private val longFmt = SimpleDateFormat("EEEE d 'de' MMMM", Locale("es", "ES"))
    private fun cap(s: String) = s.replace(".", "").replaceFirstChar { it.uppercase() }

    /** 00:00 del día local de hoy menos [back] días. */
    fun dayStart(back: Int): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, -back)
    }.timeInMillis

    fun dayLabel(back: Int): String = when (back) { 0 -> "Hoy"; 1 -> "Ayer"; else -> cap(dayFmt.format(Date(dayStart(back)))) }
    /** Etiqueta de pastilla para un día relativo a hoy ([off] < 0 pasado, > 0 futuro): "Ayer", "Hoy", "Mañana", "Mié 25". */
    fun dayLabelOff(off: Int): String = if (off <= 0) dayLabel(-off) else if (off == 1) "Mañana" else cap(dayFmt.format(Date(dayStart(-off))))
    fun dayShort(t: Long): String {
        val back = (0 until DAYS + 1).firstOrNull { t >= dayStart(it) } ?: DAYS
        return when (back) { 0 -> "Hoy"; 1 -> "Ayer"; else -> cap(dayFmt.format(Date(t))) }
    }
    /** Día futuro de caducidad: "hoy", "mañana" o "el mié 25". */
    fun untilLabel(t: Long): String {
        val d1 = dayStart(-1); val d2 = dayStart(-2)
        return when { t < d1 -> "hoy"; t < d2 -> "mañana"; else -> "el " + dayFmt.format(Date(t)).replace(".", "") }
    }
    fun dayLong(t: Long): String = cap(longFmt.format(Date(t)))
    /** 0.9.3 (Figma 3.3): duración de la ficha; las horas exactas sin minutos («1 h»). */
    fun span(ms: Long): String { val m = ((ms + 30_000) / 60_000).toInt(); return if (m >= 60 && m % 60 == 0) (m / 60).toString() + " h" else minutes(ms) }
    fun minutes(ms: Long): String { val m = ((ms + 30_000) / 60_000).toInt(); return if (m >= 60) "${m / 60} h ${"%02d".format(m % 60)} min" else "$m min" }
}

/**
 * Guía de un solo canal con los programas ya emitidos (Figma "U7D"): cabecera (logo, "Últimos 7 días", canal),
 * pastillas de día (más antiguo a la izquierda, Hoy a la derecha), lista de programas a la izquierda y detalle del
 * enfocado a la derecha (imagen 16:9, título, día y horario, disponibilidad y sinopsis).
 * Cruceta: IZQ./DER. cambian de día (en las pastillas o en la lista), ARRIBA/ABAJO recorren la lista, ARRIBA desde
 * el primer programa sube a los días y ABAJO baja a la lista; OK reproduce; Atrás cierra (nunca sale de la app).
 */
class U7dGuideView(
    context: Context,
    private val channel: Channel,
    private val onPlay: (Channel, Program) -> Unit,
    private val onInfo: (String) -> Unit,
    private val onClose: () -> Unit,
    /** 0.9.3 (Figma 3.5 «◀ ▶ cambiar de canal»): cabecera enfocable; ◀ ▶ pasa al canal anterior/siguiente con 7 días. */
    private val onChannel: ((Int) -> Unit)? = null,
) : FrameLayout(context) {
    private var chBoxRef: View? = null
    private val c = context
    private val ui = Handler(Looper.getMainLooper())
    private val days = (CatchupStore.DAYS - 1 downTo 0).toList() // índice de pastilla -> días atrás (6..0)
    private val dayPills = days.map { Ui.Pill(c, CatchupStore.dayLabel(it)) }
    private var dayIdx = days.size - 1
    private val cache = HashMap<Int, List<EpgDetails.Detail>>()
    private val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(c.dp(10), c.dp(22), c.dp(10), c.dp(16)) }
    // 0.8.8: la lista se recorta en su caja (antes clipChildren=false: al desplazarse, las filas se pintaban encima de la
    // cabecera y no se leía el nombre de la cadena); el relleno sin recorte deja sitio a la escala del foco
    private val scroller = ScrollView(c).apply { isVerticalScrollBarEnabled = false; isSmoothScrollingEnabled = true; clipToPadding = false; clipChildren = true; overScrollMode = OVER_SCROLL_NEVER }
    private val empty = Ui.text(c, "", 16f, Ui.TEXT_DIM).apply { gravity = Gravity.CENTER }
    private val notice = Ui.text(c, "", 13f, Ui.ACCENT, true)
    private val dImage = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0x22FFFFFF) }
    // 0.9.3 (Figma 3.5): ficha igual que la de la guía: título Bold 40, subtítulo Bold 26, horario 26, estado Bold 26, sinopsis 28/130 %
    private val dTitle = Ui.text(c, "", 20f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val dSub = Ui.text(c, "", 13f, Ui.TEXT_SOFT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val dMeta = Ui.text(c, "", 13f, Ui.TEXT_DIM).apply { maxLines = 1 }
    private val dState = Ui.text(c, "", 13f, Ui.ACCENT, true).apply { maxLines = 1 }
    private val dDesc = Ui.text(c, "", 14f, Ui.TEXT_SOFT).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.3f) }
    private val bPlay = ActionButton(c, "Reproducir", R.drawable.ic_play)
    private val bFav = ActionButton(c, "", R.drawable.ic_star_outline).apply { contentDescription = "Favorito" }
    private val buttons = listOf(bPlay, bFav)
    private var inButtons = false
    private val rows = ArrayList<Row>()
    private var token = 0
    private var imgToken = 0
    private var lastSelAt = 0L
    private var lastRow: Row? = null
    private var sel: Row? = null
    private val pendingImg = Runnable { loadImage() }
    private val pendingDay = Runnable { loadDay(dayIdx, focusList = false) }
    private var noteView: View? = null

    private inner class Row(val d: EpgDetails.Detail, val ok: Boolean, val airing: Boolean) : LinearLayout(c) {
        val time = Ui.text(c, Ui.hm(d.start), 16f, Ui.TEXT, true)
        val title = Ui.text(c, EpgStore.clean(d.title), 16f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val sub = Ui.text(c, subtitle(d), 12f, Ui.TEXT_DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val rt = Ui.text(c, when { airing -> "En emisión"; !ok -> "No disponible"; else -> CatchupStore.minutes(d.end - d.start) }, 13f, if (airing) Ui.ACCENT else Ui.TEXT_DIM, airing)
        private val idle = Ui.rounded(0x14FFFFFF, c.dpf(14f))
        private val on = Ui.rounded(Color.WHITE, c.dpf(14f))
        init {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(c.dp(16), 0, c.dp(16), 0)
            background = idle
            isFocusable = true; isClickable = true
            alpha = if (ok || airing) 1f else 0.5f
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
                rt.setTextColor(if (airing) (if (f) Ui.ACCENT_ON_FOCUS else Ui.ACCENT) else if (f) 0xFF3A3D4A.toInt() else Ui.TEXT_DIM) // 0.9.2 (#7)
                v.animate().cancel()
                v.animate().scaleX(if (f) V092.SCALE_ROW else 1f).scaleY(if (f) V092.SCALE_ROW else 1f).translationZ(0f) /* M5 */
                    .setStartDelay(0).setDuration(if (f) 160 else 120).setInterpolator(Ui.FOSI).withLayer().start()
                if (f) { lastRow = this; select(this) }
            }
        }
    }

    /** "La hora de La 1 - T2026, E228: La hora de La 1 - 18.11.2026" -> "T2026 E228 · La hora de La 1 - 18.11.2026". */
    private fun subtitle(d: EpgDetails.Detail): String {
        val m = Regex("\\s+-\\s+T(\\d+),\\s*E(\\d+):?\\s*(.*)$").find(d.title) ?: return ""
        val ep = m.groupValues[3].trim()
        val se = "T${m.groupValues[1]} E${m.groupValues[2]}"
        return if (ep.isBlank() || ep.equals(EpgStore.clean(d.title), true)) se else "$se · $ep"
    }

    init {
        setBackgroundColor(0xFF080A10.toInt()) // 0.8.9b: opaco (no asoma nada por detrás)
        isFocusable = false
        // 0.9.3: maqueta de la Figma 3.5 (mismas medidas que la guía 3.3): cabecera en x 96 · y 48, días en y 200,
        // lista e imagen en y 296, ficha de 760 px en x 1064
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(c.dp(48), V092.px(c, 48f), c.dp(48), c.dp(16)); clipChildren = false; clipToPadding = false }
        val logo = ChannelCard(c, channel, showNumber = false, radiusDp = 10f).apply { isFocusable = false; alpha = 1f; onFocusChangeListener = null }
        logo.load()
        val u7dLbl = V092.t(c, "Últimos 7 días", 26f, V092.DIM, true)
        val u7dName = V092.t(c, (channel.lcn?.let { "$it · " } ?: "") + channel.name, 48f, Ui.TEXT, true)
        val u7dHint = V092.t(c, "CH + / −  Cambiar de canal", 24f, V092.DIM, true)
        val chBox = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(0x00000000, c.dpf(14f))
            setPadding(V092.px(c, 16f), V092.px(c, 12f), V092.px(c, 28f), V092.px(c, 12f)); minimumHeight = V092.px(c, 150f)
            addView(logo, LinearLayout.LayoutParams(c.dp(88), c.dp(50)))
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(u7dLbl)
                addView(u7dName, LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 4f) })
                if (onChannel != null) addView(u7dHint, LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 4f) })
            }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = V092.px(c, 28f) })
        }
        if (onChannel != null) {
            chBox.isFocusable = true; chBox.isFocusableInTouchMode = isInTouchMode
            chBox.setOnFocusChangeListener { _, f ->
                chBox.background = Ui.rounded(if (f) android.graphics.Color.WHITE else 0x00000000, c.dpf(14f))
                u7dName.setTextColor(if (f) android.graphics.Color.BLACK else Ui.TEXT)
                u7dLbl.setTextColor(if (f) V092.ON_FOCUS_DIM else V092.DIM); u7dHint.setTextColor(if (f) V092.ON_FOCUS_DIM else V092.DIM)
            }
        }
        chBoxRef = chBox
        val head = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; clipChildren = false
            addView(chBox, LinearLayout.LayoutParams(-2, -2))
            addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
            addView(KeyHint.row(c, 28f, "OK" to "Reproducir", "◀ ▶" to "Día", "INFO" to "Acciones"), LinearLayout.LayoutParams(-2, -2).apply { topMargin = V092.px(c, 78f) })
        }
        val header = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
            setBackgroundColor(0xFF080A10.toInt()); translationZ = c.dpf(6f)
        }
        header.addView(head)
        val dayRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(0, V092.px(c, 24f), 0, V092.px(c, 24f)) }
        dayPills.forEachIndexed { i, p ->
            p.onPress { focusList() }
            p.setOnFocusChangeListener(chain(p.onFocusChangeListener) { f -> if (f && !quiet && i != dayIdx) { dayIdx = i; markDay(); ui.removeCallbacks(pendingDay); ui.postDelayed(pendingDay, 220) } })
            p.setPadding(V092.px(c, 28f), 0, V092.px(c, 28f), 0) // Figma v092/Chip: 28 px a los lados
            dayRow.addView(p, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, V092.px(c, 65f)).apply { if (i > 0) leftMargin = V092.px(c, 16f) })
        }
        // nota a la derecha de los días (Figma: «Programas de hoy en adelante: GUÍA ▶», y = 216); los avisos de sesión o de canal sin
        // Últimos 7 días ocupan ese mismo hueco, en naranja
        val note = V092.t(c, "Programas de hoy en adelante: GUÍA ▶", 24f, V092.DIM, false, 1.2f)
        notice.textSize = 12f; notice.maxWidth = V092.px(c, 600f); notice.gravity = Gravity.END
        header.addView(FrameLayout(c).apply {
            clipChildren = false
            addView(dayRow, FrameLayout.LayoutParams(-2, -2))
            addView(note, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.TOP).apply { topMargin = V092.px(c, 40f) })
            addView(notice, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL)) // aviso (sin sesión…): hasta 2 líneas, a la altura de los días
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, -2).apply { topMargin = -V092.px(c, 22f) })
        noteView = note
        col.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        // Figma 3.5: con Hoy al final de la lista, la última fila (enfocada) acaba en y 848: 168 px libres bajo ella (56 del fundido + una fila)
        list.setPadding(c.dp(10), 0, c.dp(10), V092.px(c, 168f))
        scroller.addView(list)
        val listBox = FrameLayout(c).apply { clipChildren = true; clipToPadding = true }
        listBox.addView(scroller, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        listBox.addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        listBox.addView(View(c).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF080A10.toInt(), 0xF0080A10.toInt(), 0xC8080A10.toInt(), 0x8C080A10.toInt(), 0x48080A10, 0x18080A10, 0x00080A10)).apply { setDither(true) }
        }, LayoutParams(LayoutParams.MATCH_PARENT, c.dp(28), Gravity.TOP))
        // Figma «Fundido inferior» (96,960 932×56): la lista se recorta en y 1016 y se funde los últimos 56 px
        listBox.addView(View(c).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00080A10, 0x18080A10, 0x48080A10, 0x8C080A10.toInt(), 0xC8080A10.toInt(), 0xF0080A10.toInt(), 0xFF080A10.toInt())).apply { setDither(true) }
        }, LayoutParams(LayoutParams.MATCH_PARENT, V092.px(c, 56f), Gravity.BOTTOM))
        Ui.clipRound(dImage, 12f)
        val btns = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false; setPadding(V092.px(c, 16f), V092.px(c, 12f), V092.px(c, 16f), V092.px(c, 12f)) }
        buttons.forEachIndexed { i, b ->
            b.isFocusable = false
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, V092.px(c, 64f)).apply { if (i > 0) leftMargin = V092.px(c, 20f) }
            if (b === bFav) { b.setPadding(V092.px(c, 28f), 0, V092.px(c, 32f), 0); lp.width = V092.px(c, 92f) }
            btns.addView(b, lp)
        }
        bPlay.onPress { sel?.let { pick(it) } }
        bFav.setIconRes(if (ChannelStore.isFavorite(c, channel.id)) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
        bFav.onPress { val v = ChannelStore.toggleFavorite(c, channel.id); bFav.setIconRes(if (v) R.drawable.ic_star_filled else R.drawable.ic_star_outline) }
        val detail = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = true; clipToPadding = true
            setPadding(V092.px(c, 16f), 0, 0, 0)
            addView(dImage, LinearLayout.LayoutParams(c.dp(256), c.dp(144)))
            addView(dTitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(c, 24f) })
            addView(dSub, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(c, 6f) })
            addView(dMeta, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(c, 12f) })
            addView(dState, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(c, 6f) })
            addView(VScrollBox(c, 3, dDesc), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(c, 16f) })
            addView(android.widget.HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; clipChildren = false; isFocusable = false; addView(btns) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = V092.px(c, 8f - 12f); leftMargin = -V092.px(c, 16f) })
        }
        val body = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; clipChildren = false
            addView(listBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { bottomMargin = V092.px(c, 32f) }) // Figma: lista 96,296 932×720 (hasta y 1016)
            addView(detail, LinearLayout.LayoutParams(V092.px(c, 760f + 16f), LinearLayout.LayoutParams.MATCH_PARENT).apply { leftMargin = V092.px(c, 20f) })
        }
        col.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = V092.px(c, 7f) })
        addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        refreshNotice()
        markDay()
        clearDetail()
        // lista de canales de Orange en segundo plano: marca HLS externos y el campo de catch-up si Orange lo trae
        if (OrangeSession.available(c) && OrangeApi.cachedChannel(channel.id) == null) Thread {
            try { OrangeApi(c).channels() } catch (_: Exception) {}
            ui.post { refreshNotice() }
        }.apply { priority = Thread.MIN_PRIORITY; start() }
    }

    /** Encadena un listener de foco a la animación propia de la pastilla. */
    private fun chain(prev: OnFocusChangeListener?, f: (Boolean) -> Unit) = OnFocusChangeListener { v, has -> prev?.onFocusChange(v, has); f(has) }

    /** El día cargado no tiene ningún programa con catch-up (flags 0 en todos: p. ej. los canales Runtime). */
    private var dayNoCu = false

    private fun refreshNotice() {
        val st = CatchupStore.state(c, channel)
        notice.text = when {
            !OrangeSession.available(c) -> "Para ver programas emitidos, inicia sesión de Orange TV en Ajustes de ZapTV"
            st == CatchupStore.State.NO || dayNoCu -> "Este canal no tiene Últimos 7 días"
            else -> ""
        }
        notice.visibility = if (notice.text.isEmpty()) GONE else VISIBLE
        noteView?.visibility = if (notice.text.isEmpty()) VISIBLE else INVISIBLE
    }

    /** Día elegido: punto de acento en su pastilla (estado activo, mismo lenguaje que PiP/subtítulos). */
    private fun markDay() { dayPills.forEachIndexed { i, p -> p.setActive(0, null); p.selectedTab = i == dayIdx } } // 0.9.3 (Figma 3.5): relleno + barra naranja

    /** Abre con el día de hoy y el foco en el último programa emitido (o en emisión). */
    fun start() {
        // el foco entra ya en el panel (pastilla de hoy) para que Atrás y la cruceta le lleguen mientras carga
        dayPills[dayIdx].requestFocus()
        loadDay(dayIdx, focusList = true)
    }

    private fun loadDay(i: Int, focusList: Boolean) {
        val t = ++token
        val back = days[i]
        cache[i]?.let { show(it, focusList); return }
        clearRows()
        empty.text = "Cargando programación de ${CatchupStore.dayLabel(back).lowercase().let { if (back > 1) it.replaceFirstChar { ch -> ch.uppercase() } else it }}…"
        empty.visibility = VISIBLE
        clearDetail()
        EpgDetails.day(c, channel.id, CatchupStore.dayStart(back)) { res ->
            if (t != token) return@day
            if (res == null) { empty.text = "No se pudo cargar la programación de ese día"; return@day }
            val now = System.currentTimeMillis()
            val l = res.filter { it.start <= now && it.start >= now - CatchupStore.WINDOW_MS }
            cache[i] = l
            Log.i("ZapTV-U7D", "canal ${channel.id} ${CatchupStore.dayLabel(back)}: ${l.size} programas, con id=${l.count { it.pid != null }}, flags=${l.groupingBy { it.flags }.eachCount()}")
            show(l, focusList || findFocus() is Row || findFocus() == null)
            // precarga del día anterior (descarga de sus tramos en segundo plano)
            if (i > 0 && cache[i - 1] == null) EpgDetails.day(c, channel.id, CatchupStore.dayStart(days[i - 1])) { r -> if (r != null) cache[i - 1] = r.filter { it.start >= System.currentTimeMillis() - CatchupStore.WINDOW_MS } }
        }
    }

    private fun show(l: List<EpgDetails.Detail>, focusList: Boolean) {
        clearRows()
        val now = System.currentTimeMillis()
        for (d in l) {
            val r = Row(d, CatchupStore.available(c, channel, d, now) && d.end <= now, d.start <= now && now < d.end)
            rows += r
            list.addView(r, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.dp(56)).apply { topMargin = if (list.childCount == 0) V092.px(c, 10f) else c.dp(6) }) // Figma 3.3: la primera fila arranca 10 px bajo la lista (y 306)
        }
        empty.visibility = if (rows.isEmpty()) VISIBLE else GONE
        dayNoCu = l.isNotEmpty() && l.all { it.flags == 0 }; refreshNotice()
        if (rows.isEmpty()) { empty.text = "No hay programas emitidos este día"; clearDetail() }
        // foco: hoy, el último programa empezado; otros días, el que se emitía a esta misma hora
        val back = days[dayIdx]
        val target = if (back == 0) rows.lastOrNull() else {
            val cal = Calendar.getInstance(); val tod = (cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)) * 60_000L
            val at = CatchupStore.dayStart(back) + tod
            rows.lastOrNull { it.d.start <= at } ?: rows.firstOrNull()
        }
        if (focusList && target != null) {
            target.requestFocus()
            Ui.afterLayout(scroller) { scroller.scrollTo(0, V092.listScrollY(c, target.top, target.height, scroller.height)); if (!target.isFocused && focusList) target.requestFocus() }
        } else if (target != null) { lastRow = target; select(target) }
        else if (!focusList) dayPills[dayIdx].let { if (!it.isFocused && findFocus() !is Ui.Pill) it.requestFocus() }
        // entrada escalonada de las filas visibles
        Ui.afterLayout(list) {
            val top = scroller.scrollY; val bottom = top + scroller.height
            Ui.stagger(rows.filter { it.bottom > top && it.top < bottom }.take(10), dxDp = 0f, dyDp = 10f, stepMs = 22, ms = 160)
        }
    }

    /** Quita las filas sin que el foco caiga en otra pastilla (y cambie de día): si una fila tenía el foco, pasa a la pastilla del día activo. */
    private var quiet = false
    private fun clearRows() {
        quiet = true
        try {
            if (findFocus() is Row) dayPills[dayIdx].requestFocus()
            rows.clear(); list.removeAllViews(); lastRow = null
        } finally { quiet = false }
    }

    private fun clearDetail() {
        dImage.setImageDrawable(null)
        dTitle.text = ""; dSub.text = ""; dMeta.text = ""; dState.text = ""; dDesc.text = ""
    }

    private fun select(r: Row) {
        sel = r
        val d = r.d
        dTitle.text = EpgStore.clean(d.title)
        dSub.text = subtitle(d); dSub.visibility = if (dSub.text.isEmpty()) GONE else VISIBLE
        dMeta.text = "${CatchupStore.dayLong(d.start)}  ·  ${Ui.hm(d.start)} – ${Ui.hm(d.end)}  ·  ${CatchupStore.span(d.end - d.start)}"
        val until = d.start + CatchupStore.WINDOW_MS
        dState.text = when {
            r.airing -> "En emisión · OK para verlo desde el principio"
            r.ok -> "Disponible hasta ${CatchupStore.untilLabel(until)} a las ${Ui.hm(until)}"
            d.pid == null -> "Orange no da el id de este programa: no se puede reproducir"
            d.flags == 0 -> "Orange no ofrece este programa en Últimos 7 días"
            CatchupStore.state(c, channel) == CatchupStore.State.NO -> "Este canal no tiene Últimos 7 días"
            else -> "No disponible en Últimos 7 días"
        }
        dState.setTextColor(if (r.ok || r.airing) Ui.ACCENT else Ui.TEXT_DIM)
        dDesc.text = d.desc ?: ""
        bPlay.enabledAction = r.ok || (r.airing && d.pid != null)
        val t = android.os.SystemClock.uptimeMillis()
        val parts = listOf(dTitle, dSub, dMeta, dState, dDesc)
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
        val d = r.d
        when {
            r.airing && d.pid != null -> onPlay(channel, CatchupStore.toProgram(d))
            r.ok -> onPlay(channel, CatchupStore.toProgram(d))
            else -> onInfo(dState.text.toString())
        }
    }

    private fun focusList() { (lastRow ?: rows.lastOrNull())?.requestFocus() }

    private fun stepDay(dir: Int, fromList: Boolean) {
        val n = (dayIdx + dir).coerceIn(0, days.size - 1)
        if (n == dayIdx) return
        if (fromList) { dayIdx = n; markDay(); ui.removeCallbacks(pendingDay); loadDay(n, focusList = true) }
        else dayPills[n].requestFocus() // su listener de foco cambia el día (con antirrebote al mantener pulsado)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        val f = findFocus()
        // 0.9.3 (Figma 3.5 «INFO Acciones»): INFO lleva a los botones de la ficha; Atrás o ▲ vuelven a la lista
        if (inButtons) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE || k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_INFO || k == KeyEvent.KEYCODE_PROG_GREEN) { if (down) leaveButtons(); return true }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) return true
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) { val i = buttons.indexOf(f); val n = (i + if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1).coerceIn(0, buttons.size - 1); buttons[n].requestFocus() }
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) { if (!down) onClose(); return true }
        if ((k == KeyEvent.KEYCODE_INFO || k == KeyEvent.KEYCODE_PROG_GREEN) && f is Row) { if (down) enterButtons(); return true }
        val inPills = f is Ui.Pill && f in dayPills
        val inRow = f is Row
        if (f != null && f === chBoxRef) {
            when (k) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) onChannel?.invoke(if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) dayPills.getOrNull(dayIdx)?.requestFocus(); return true }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> return true
            }
        }
        when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (down && (inPills || inRow || f == null)) stepDay(if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, fromList = inRow)
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (inPills || f == null) { if (down) { if (rows.isNotEmpty()) focusList() }; return true }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (inPills) { if (down && onChannel != null) chBoxRef?.requestFocus(); return true }
                if (inRow && rows.firstOrNull() === f) { if (down) dayPills[dayIdx].requestFocus(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun enterButtons() {
        if (sel == null) return
        inButtons = true; buttons.forEach { it.isFocusable = true }
        bPlay.requestFocus()
    }
    private fun leaveButtons() {
        inButtons = false
        (lastRow ?: rows.lastOrNull())?.requestFocus()
        buttons.forEach { it.isFocusable = false }
    }

    fun release() { ui.removeCallbacksAndMessages(null); token++ }
}

/**
 * Barra de reproducción de Últimos 7 días (boceto de David, 0.8.8): arriba "U7D · cadena" en naranja, debajo el título
 * grande en blanco y la línea de tiempo: inicio 00:00 a la izquierda, barra fina gris con progreso naranja y bolita,
 * duración a la derecha y la posición actual (cifras tabulares) justo debajo de la bolita.
 */
class U7dBar(c: Context) : LinearLayout(c) {
    // 0.8.9: medidas del Figma (pantalla 03, nodo 28-933; 1 px de Figma = 0,5 dp): canal 28 px, título 44 px, horas 26 px,
    // barra 6 px, bolita 32×16 px, posición en curso 20 px (nodo 28-1008)
    private val kicker = Ui.text(c, "", 14f, Ui.ACCENT, true)
    private val title = Ui.text(c, "", 22f, Ui.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val tStart = Ui.text(c, "00:00", 13f, 0xFF9AA0B4.toInt(), false)
    private val tEnd = Ui.text(c, "", 13f, 0xFF9AA0B4.toInt(), false)
    private val track = FrameLayout(c).apply { clipChildren = false; clipToPadding = false }
    private val rail = View(c).apply { background = Ui.rounded(0x33FFFFFF, Ui.PILL) }
    private val fill = View(c).apply { background = Ui.rounded(Ui.ACCENT, Ui.PILL); pivotX = 0f }
    private val knob = View(c).apply {
        background = Ui.rounded(Ui.ACCENT, Ui.PILL)
    }
    private val pos = Ui.text(c, "", 10f, Ui.TEXT, true)
    private var frac = 0f
    private val knobPx = c.dp(16)
    private val knobH = c.dp(8)
    private val railPx = c.dp(3)

    init {
        orientation = VERTICAL; clipChildren = false; clipToPadding = false
        addView(kicker)
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(4) })
        val row = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
        row.addView(tStart)
        track.addView(rail, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, railPx, Gravity.CENTER_VERTICAL))
        track.addView(fill, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, railPx, Gravity.CENTER_VERTICAL))
        track.addView(knob, FrameLayout.LayoutParams(knobPx, knobH, Gravity.CENTER_VERTICAL))
        row.addView(track, LayoutParams(0, knobH + c.dp(4), 1f).apply { setMargins(c.dp(10), 0, c.dp(10), 0) })
        row.addView(tEnd)
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(4) })
        // posición bajo la bolita: misma columna que la barra (el texto se centra en la bolita sin salirse)
        val posBox = FrameLayout(c).apply { clipChildren = false; clipToPadding = false }
        posBox.addView(pos, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        addView(posBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(2) })
        track.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place(false) }
        pos.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place(false) }
    }

    /** Cabecera y título (al empezar o cambiar de programa). */
    fun bind(channelName: String, programTitle: String) {
        kicker.text = "U7D · $channelName"
        title.text = programTitle
        clockStart = -1L
    }

    /**
     * 0.8.13 (directo en pausa/retroceso, petición de David): cabecera con el NÚMERO de canal en lugar de "U7D",
     * extremos con la hora de inicio y de fin del programa, y la posición como hora de reloj de lo que se ve.
     */
    private var clockStart = -1L
    fun bindLive(lcn: Int?, channelName: String, programTitle: String, startMs: Long, endMs: Long) {
        kicker.text = (lcn?.let { "$it · " } ?: "") + channelName
        title.text = programTitle
        clockStart = startMs
        tStart.text = Ui.hm(startMs)
        tEnd.text = Ui.hm(endMs)
    }

    /** Posición [posMs] dentro del programa de [durMs]. */
    fun set(posMs: Long, durMs: Long, animate: Boolean = false) {
        if (clockStart >= 0) pos.text = Ui.hm(clockStart + posMs) // solo hora de reloj, nunca transcurrido/restante
        else { tStart.text = "00:00"; tEnd.text = clock(durMs); pos.text = clock(posMs) }
        frac = if (durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
        place(animate)
    }

    private fun place(animate: Boolean) {
        val w = track.width
        if (w <= 0) return
        val x = frac * w
        fill.scaleX = frac.coerceAtLeast(0.0001f)
        val kx = x - knobPx / 2f
        // la posición, centrada bajo la bolita y sin pasar de los extremos de la fila
        val off = (track.parent as View).left + track.left
        val px = (off + x - pos.width / 2f).coerceIn(0f, width.toFloat().coerceAtLeast(pos.width.toFloat()) - pos.width)
        if (animate) {
            knob.animate().translationX(kx).setDuration(160).setInterpolator(Ui.FOSI).start()
            pos.animate().translationX(px).setDuration(160).setInterpolator(Ui.FOSI).start()
        } else { knob.animate().cancel(); pos.animate().cancel(); knob.translationX = kx; pos.translationX = px }
    }

    private fun clock(ms: Long): String {
        val s = (ms.coerceAtLeast(0) / 1000)
        val h = s / 3600; val m = (s % 3600) / 60; val ss = s % 60
        return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, ss) else String.format(java.util.Locale.US, "%02d:%02d", m, ss)
    }
}
