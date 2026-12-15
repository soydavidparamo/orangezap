package es.davidparamo.zaptv

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test

/**
 * 0.9.2.1: render JVM de las pantallas reconstruidas, 1920×1080 px a densidad 320 (como el Infinity),
 * con el mismo fondo de «vídeo (placeholder)» del Figma para comparar lado a lado con los marcos «DESPUÉS».
 */
class FigmaScreensTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig(screenWidth = 1920, screenHeight = 1080, density = Density.XHIGH, xdpi = 320, ydpi = 320,
            orientation = ScreenOrientation.LANDSCAPE),
        theme = "android:Theme.Material.NoActionBar.Fullscreen",
        maxPercentDifference = 100.0,
    )
    private val c get() = paparazzi.context
    private val now = System.currentTimeMillis()
    private fun px(v: Float) = V092.px(c, v)

    /** Fondo «Vídeo (placeholder)» del Figma: degradado #223044 → #141B27 (55 %) → #0A0D14 y su rótulo. */
    private fun stage(label: String = "Vídeo en directo (placeholder: sin captura de vídeo)"): FrameLayout = FrameLayout(c).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF223044.toInt(), 0xFF141B27.toInt(), 0xFF0A0D14.toInt()))
        layoutParams = ViewGroup.LayoutParams(1920, 1080)
        addView(V092.t(c, label, 24f, 0x66FFFFFF), FrameLayout.LayoutParams(-2, -2).apply { leftMargin = px(700f); topMargin = px(220f) })
    }
    private fun View.shown(): View { visibility = View.VISIBLE; alpha = 1f; animate().cancel(); return this }

    @Test fun h_pausa() {
        val root = stage()
        val v = LiveShiftView(c)
        root.addView(v, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        v.setState("En pausa", R.drawable.ic_pause)
        v.bind(3, "Antena 3 HD", "Sueños de libertad", now - 40 * 60_000L, now + 11 * 60_000L, now - 22 * 60_000L) // posición 16:59 de 16:41 → 17:32
        v.shown()
        paparazzi.snapshot(root, "H_render", 1000L)
    }

    private fun shift(label: String, icon: Int, trick: Int, posMin: Long, name: String) {
        val root = stage()
        val v = LiveShiftView(c)
        root.addView(v, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        v.setState(label, icon); v.setTrick(trick)
        // Figma: 16:41 → 17:32 (51 min), directo a los 40 min, posición según el marco
        v.bind(3, "Antena 3 HD", "Sueños de libertad", now - 40 * 60_000L, now + 11 * 60_000L, now - 40 * 60_000L + posMin * 60_000L)
        v.shown()
        paparazzi.snapshot(root, name, 1000L)
    }
    @Test fun m_u7d_reproduccion() {
        val root = stage()
        val v = LiveShiftView(c)
        root.addView(v, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        v.bindU7d("Antena 3", "Sueños de libertad", (12 * 60 + 34) * 1000L, 65 * 60_000L, 0, false)
        v.shown()
        paparazzi.snapshot(root, "M35b_render", 1000L)
    }

    @Test fun m_u7d_guia() {
        seed()
        val root = FrameLayout(c).apply { setBackgroundColor(0xFF080A10.toInt()); layoutParams = ViewGroup.LayoutParams(1920, 1080) }
        val a3 = ChannelStore.load(c).first { it.id == "a3" }
        val g = U7dGuideView(c, a3, { _, _ -> }, { }, { })
        root.addView(g, FrameLayout.LayoutParams(-1, -1))
        val m = 60_000L
        val l = listOf(
            EpgDetails.Detail(now - 222 * m, now - 147 * m, "La ruleta de la suerte", null, null, null),
            EpgDetails.Detail(now - 147 * m, now - 87 * m, "Antena 3 Noticias 1", null, null, null),
            EpgDetails.Detail(now - 87 * m, now - 62 * m, "Deportes", null, null, null),
            EpgDetails.Detail(now - 62 * m, now - 32 * m, "El tiempo", null, null, null),
            EpgDetails.Detail(now - 32 * m, now + 33 * m, "Sueños de libertad - T3, E412", "Begoña y Andrés se enfrentan a la decisión más difícil desde que llegaron a la colonia, mientras Marta descubre una carta que lo cambia todo en la fábrica.", "p1", null))
        @Suppress("UNCHECKED_CAST") (field(g, "cache") as HashMap<Int, List<EpgDetails.Detail>>)[CatchupStore.DAYS - 1] = l
        g.start()
        (field(g, "rows") as List<*>).lastOrNull()?.let { it as View; it.isFocusableInTouchMode = true; it.requestFocus() }
        dump(root, "M35")
        paparazzi.snapshot(root, "M35_render", 1000L)
    }

    private fun sideShot(o: OptionsView, focus: Int, name: String) {
        val root = stage()
        root.addView(o, FrameLayout.LayoutParams(px(760f), -1, Gravity.END))
        o.focusNow(focus)
        paparazzi.snapshot(root, name, 1000L)
    }

    @Test fun n_opciones() {
        val o = OptionsView(c)
        o.row(R.drawable.ic_guide, "Guía de programación") { }
        o.row(R.drawable.ic_info, "Ficha del programa", { "Favorito, PiP, audio, subtítulos, grabar" }) { }
        o.row(R.drawable.ic_pause, "Pausa") { }
        o.row(R.drawable.ic_live, "Volver al directo", { "Vas 18 min por detrás" }) { }
        o.row(R.drawable.ic_audio, "Audio", { "Español" }) { }
        o.row(R.drawable.ic_subs, "Subtítulos", { "Desactivados" }) { }
        o.row(R.drawable.ic_pip, "Imagen en imagen (PiP)", { "Elegir canal" }) { }
        o.row(R.drawable.ic_settings, "Ajustes de OrangeZap") { }
        o.row(R.drawable.ic_open, "Abrir Orange TV") { }
        sideShot(o, 4, "N36_render")
    }

    @Test fun n_audio() {
        val o = OptionsView(c, "Audio")
        o.note("Pistas de este canal. La elegida lleva ✓."); o.hints("Usar")
        o.row(R.drawable.ic_audio, { "Español" }, { "Estéreo" }, { true }) { }
        o.row(R.drawable.ic_audio, { "Inglés" }, { "Versión original" }, { false }) { }
        o.row(R.drawable.ic_audio, { "Audiodescripción" }, { "Español" }, { false }) { }
        sideShot(o, 1, "N36b_render")
    }

    @Test fun n_canal_pip() {
        val o = OptionsView(c, "Canal para PiP")
        o.note("Se verá en la esquina sobre Antena 3. Atrás corto no cierra el PiP; Atrás largo sí."); o.hints("Ver en PiP")
        listOf("5 · Telecinco" to "Supervivientes: Conexión Honduras", "6 · laSexta" to "laSexta Noticias", "7 · La Séptima" to "Cine de tarde",
            "8 · Telemadrid" to "La Tarde de Telemadrid", "9 · laOtra" to "Madrid directo", "10 · Déjate de historias TV" to "Documental", "24 · Canal 24 horas" to "Noticias")
            .forEach { (n, p) -> o.row(R.drawable.ic_tv, n, { p }) { } }
        sideShot(o, 3, "N36c_render")
    }

    @Test fun v_confirmar() {
        val root = FrameLayout(c).apply { layoutParams = ViewGroup.LayoutParams(1920, 1080); setBackgroundColor(0xFF2A2D38.toInt()) }
        val v = ConfirmView(c, "¿Grabar «Sueños de libertad»?", "3 · Antena 3 HD  ·  hoy 15:55 – 17:00. Se guarda en tus grabaciones de Orange TV.",
            "Grabar programa", R.drawable.ic_record, { }, { }, focusYes = true)
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        v.focusNow()
        dump(root, "V66")
        paparazzi.snapshot(root, "V66_render", 1000L)
    }

    @Test fun v_cortina() {
        val root = FrameLayout(c).apply { layoutParams = ViewGroup.LayoutParams(1920, 1080) }
        val v = Curtain(c)
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        v.channel(Channel("a3", "Antena 3 HD", 3, false))
        (field(v, "progLine") as android.widget.TextView).apply { text = "Sueños de libertad"; visibility = View.VISIBLE }
        (field(v, "timeLine") as android.widget.TextView).apply { text = "15:55 – 17:00"; visibility = View.VISIBLE }
        removeLoader(v)
        dump(root, "V63")
        paparazzi.snapshot(root, "V63_render", 100L)
    }
    private fun removeLoader(v: Curtain) { (field(v, "loaderBox") as View).visibility = View.INVISIBLE }

    @Test fun o_ajustes() {
        seed()
        val root = FrameLayout(c).apply { layoutParams = ViewGroup.LayoutParams(1920, 1080) }
        val v = SettingsView(c, { }, { }, { })
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        @Suppress("UNCHECKED_CAST") (field(v, "rowsByKey") as Map<String, View>)["overlay"]?.let { it.isFocusableInTouchMode = true; it.requestFocus() }
        dump(root, "O37")
        paparazzi.snapshot(root, "O37_render", 1000L)
    }

    @Test fun p_login() {
        val root = FrameLayout(c).apply { layoutParams = ViewGroup.LayoutParams(1920, 1080) }
        val v = LoginView(c, { _, _ -> }, { }, { }, { })
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        v.userField?.setText("david@…")
        v.passField?.setText("12345678")
        dump(root, "P38")
        paparazzi.snapshot(root, "P38_render", 1000L)
    }

    @Test fun j_retroceso() = shift("Retroceso ×2", R.drawable.ic_rew, -2, 11, "J22_render")
    @Test fun j_avance() = shift("Avance ×4", R.drawable.ic_ff, 4, 29, "J23_render")

    /** Canales y EPG de muestra (los del Figma) en channels.json / epg.json del contexto de prueba. */
    private fun seed(current: String = "t8") {
        val chs = listOf(Channel("a3", "Antena 3 HD", 3, false), Channel("c4", "Cuatro", 4, false), Channel("t5", "Telecinco", 5, false),
            Channel("s6", "laSexta", 6, false), Channel("l7", "La Séptima", 7, false), Channel("t8", "Telemadrid", 8, false, source = "HLS"),
            Channel("o9", "laOtra", 9, false), Channel("d10", "Déjate de historias TV", 10, false), Channel("l1", "La 1", 1, false), Channel("l2", "La 2", 2, false))
        ChannelStore.save(c, chs)
        val m = 60_000L
        val progs = mapOf(
            "t8" to listOf(Triple("La Tarde de Telemadrid", now - 74 * m, now + 121 * m)),
            "a3" to listOf(Triple("Antena 3 Noticias 1", now - 180 * m, now - 120 * m), Triple("Deportes", now - 120 * m, now - 95 * m), Triple("El tiempo", now - 95 * m, now - 64 * m),
                Triple("Sueños de libertad", now - 64 * m, now + 1 * m), Triple("Y ahora, Sonsoles", now + 1 * m, now + 181 * m), Triple("Pasapalabra", now + 181 * m, now + 241 * m)),
            "l7" to listOf(Triple("Cine de tarde", now - 30 * m, now + 90 * m)), "o9" to listOf(Triple("Madrid directo", now - 20 * m, now + 40 * m)),
            "t5" to listOf(Triple("Supervivientes: Conexión Honduras", now - 50 * m, now + 70 * m)), "s6" to listOf(Triple("laSexta Noticias", now - 10 * m, now + 50 * m)),
            "d10" to listOf(Triple("Documental", now - 15 * m, now + 45 * m)))
        val o = org.json.JSONObject(); val p = org.json.JSONObject()
        progs.forEach { (id, l) -> p.put(id, org.json.JSONArray().apply { l.forEach { (ti, s, e) -> put(org.json.JSONObject().put("title", ti).put("start", s).put("end", e).put("desc", "Sinopsis de " + ti + ".")) } }) }
        o.put("programs", p)
        java.io.File(ChannelStore.file(c).parentFile, "epg.json").writeText(o.toString())
        try { Prefs.setCurrent(c, current) } catch (_: Exception) {} // layoutlib: SharedPreferences sin editor
    }

    @Test fun k_miniguia() {
        seed()
        val root = stage()
        val g = ZapGuideView(c, { }, { }, 0, object : BannerActions {
            override fun canRestart(ch: Channel, p: Program) = true
            override fun restart(ch: Channel, p: Program) {}
            override fun record(ch: Channel, p: Program) {}
            override fun canPip(ch: Channel) = true
            override fun canCatchup(ch: Channel) = true
        })
        root.addView(g, FrameLayout.LayoutParams(-1, -1))
        g.animateIn()
        val row = field(g, "row") as CardRow
        row.liveId = "t8"
        row.cards.forEach { it.isFocusableInTouchMode = true } // layoutlib va en modo táctil: sin esto no hay foco
        dump(root, "K31pre")
        // requestCard() va por post(), que layoutlib no ejecuta: lo mismo a mano (8 · Telemadrid, con 7 · La Séptima a la izquierda)
        row.cards[7].requestFocus()
        dump(root, "K31tmp")
        row.scroll.scrollTo((row.cards[6].parent as View).left - V092.px(c, 24f), 0)
        dump(root, "K31")
        paparazzi.snapshot(root, "K31_render", 1000L)
    }

    @Test fun e_pill() {
        val root = stage()
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        val rows = listOf(AvisoView.Kind.LOADING to "Cargando…", AvisoView.Kind.LOADING to "Sigue cargando… · Atrás para cancelar",
            AvisoView.Kind.LOADING to "Recuperando Antena 3…", AvisoView.Kind.INFO to "Canal 8 · Telemadrid", AvisoView.Kind.FIXED to "No llega imagen de Antena 3")
        rows.forEachIndexed { i, (k, m) -> col.addView(AvisoView(c).apply { set(k, m, if (k == AvisoView.Kind.FIXED) "Reintentar" else null) }, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) topMargin = px(22f) }) }
        root.addView(col, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = px(54f + 122f); rightMargin = px(96f) })
        val one = StatusPill(c); one.show("Cargando…"); one.shown()
        root.addView(one, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = px(54f); rightMargin = px(96f) })
        paparazzi.snapshot(root, "E_render", 1000L)
    }

    @Test fun c1_no_incluido() {
        val v = ErrorPanel(c, "Este canal no está en tu suscripción",
            "Tu oferta de Orange no incluye Eurosport 1. Puedes seguir zapeando o verlo en la app de Orange TV si lo tienes contratado allí.",
            "CH + / − sigue funcionando", onBack = {})
        v.action("Siguiente canal", R.drawable.ic_skip_next) {}.primary = true
        v.action("Abrir en Orange TV", R.drawable.ic_open) {}
        v.action("Volver a Antena 3", R.drawable.ic_back) {}
        v.layoutParams = ViewGroup.LayoutParams(1920, 1080); v.shown()
        paparazzi.snapshot(v, "C1_render", 1000L)
    }

    @Test fun c2_vod_error() {
        val v = ErrorPanel(c, "No se puede reproducir «La sociedad de la nieve»",
            "El vídeo no ha arrancado. Puede ser la conexión o que Orange no lo tenga disponible ahora mismo.",
            "Detalles técnicos: OK largo", onBack = {}, solidBlack = true)
        v.action("Reintentar", R.drawable.ic_restart) {}.primary = true
        v.action("Volver a la ficha", R.drawable.ic_back) {}
        v.layoutParams = ViewGroup.LayoutParams(1920, 1080); v.shown()
        paparazzi.snapshot(v, "C2_render", 1000L)
    }

    @Test fun b1_banner() {
        val root = stage()
        val b = BannerView(c, object : BannerActions {
            override fun canRestart(ch: Channel, p: Program) = true
            override fun restart(ch: Channel, p: Program) {}
            override fun record(ch: Channel, p: Program) {}
            override fun canPip(ch: Channel) = true
            override fun canCatchup(ch: Channel) = true
        })
        root.addView(b, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        val ch = Channel("1011", "Antena 3 HD", 3, false)
        val nb = listOf(Channel("6", "laSexta", 6, false), Channel("5", "Telecinco", 5, false), Channel("4", "Cuatro", 4, false), Channel("2", "La 2", 2, false))
        val p = Program("Sueños de libertad", now - 26 * 60_000L, now + 39 * 60_000L, null,
            "Begoña y Andrés se enfrentan a la decisión más difícil desde que llegaron a la colonia, mientras Marta descubre una carta que lo cambia todo en la fábrica de perfumes.")
        val nx = Program("Y ahora, Sonsoles", now + 39 * 60_000L, now + 120 * 60_000L, null)
        b.setInteractive(true)
        b.show(ch, 0, epg = p to nx, nbOverride = nb)
        b.shown()
        b.focusButtonForPreview(1)
        paparazzi.snapshot(root, "B1_render", 1000L)
    }

    @Test fun i_banner_sinopsis() {
        val root = stage()
        val b = BannerView(c, object : BannerActions {
            override fun canRestart(ch: Channel, p: Program) = true
            override fun restart(ch: Channel, p: Program) {}
            override fun record(ch: Channel, p: Program) {}
            override fun canPip(ch: Channel) = true
            override fun canCatchup(ch: Channel) = true
        })
        root.addView(b, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        val ch = Channel("1011", "Antena 3 HD", 3, false)
        val nb = listOf(Channel("6", "laSexta", 6, false), Channel("5", "Telecinco", 5, false), Channel("4", "Cuatro", 4, false), Channel("2", "La 2", 2, false))
        val p = Program("Sueños de libertad", now - 26 * 60_000L, now + 39 * 60_000L, null,
            "Begoña y Andrés se enfrentan a la decisión más difícil desde que llegaron a la colonia, mientras Marta descubre una carta que lo cambia todo en la fábrica de perfumes. Don Pedro intenta convencer a Jesús de que retire la denuncia antes de que llegue a oídos del juez, y Damián recibe una visita inesperada que le obliga a replantearse el futuro de la familia.")
        val nx = Program("Y ahora, Sonsoles", now + 39 * 60_000L, now + 120 * 60_000L, null)
        b.setInteractive(true)
        b.show(ch, 0, epg = p to nx, nbOverride = nb)
        b.shown()
        b.focusButtonForPreview(4)
        b.toggleSynopsis()
        dump(root, "I14")
        paparazzi.snapshot(root, "I14_render", 1000L)
    }

    /** Árbol de vistas con posición absoluta y tamaño en px (para medir contra el Figma). */
    private fun dump(root: View, name: String) {
        root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1920, 1080)
        val sb = StringBuilder()
        fun walk(v: View, d: Int) {
            if (v.visibility == View.GONE) return
            val a = IntArray(2); var x = 0f; var y = 0f; var p: View? = v
            while (p != null && p !== root) { x += p.left + p.translationX - (if (p.parent is View && p.parent !== root) (p.parent as View).scrollX else 0); y += p.top + p.translationY; p = p.parent as? View }
            val txt = (v as? android.widget.TextView)?.text?.toString()?.take(40)?.let { " \"" + it + "\"" } ?: ""
            sb.append("  ".repeat(d)).append(v.javaClass.simpleName).append(' ').append(x.toInt()).append(',').append(y.toInt()).append(' ').append(v.width).append('x').append(v.height)
                .append(if (v.visibility == View.INVISIBLE) " (invisible)" else "").append(txt).append('\n')
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), d + 1)
        }
        walk(root, 0)
        java.io.File("/workspace/orangezap-notes/0.9.3-compare/tree").mkdirs()
        java.io.File("/workspace/orangezap-notes/0.9.3-compare/tree/" + name + ".txt").writeText(sb.toString())
    }

    private fun field(o: Any, n: String): Any { val f = o.javaClass.getDeclaredField(n); f.isAccessible = true; return f.get(o)!! }

    /** B44: ficha de un programa de Últimos 7 días con textos largos (sinopsis, fecha y estado) en la guía G. */
    @Test fun g_guia_ficha() {
        val root = FrameLayout(c).apply { setBackgroundColor(0xFF080A10.toInt()); layoutParams = ViewGroup.LayoutParams(1920, 1080) }
        val chs = listOf(Channel("a3", "Antena 3 HD", 3, false), Channel("t5", "Telecinco HD", 5, false))
        val g = GuideView(c, chs, chs[0], null, { _, _ -> }, { }, { }, { })
        root.addView(g, FrameLayout.LayoutParams(-1, -1))
        (field(g, "dTitle") as android.widget.TextView).text = "Gran Hermano VIP"
        (field(g, "dSub") as android.widget.TextView).text = "T9 E04 · Telecinco HD"
        (field(g, "dMeta") as android.widget.TextView).text = "Jueves 10 de diciembre  ·  21:50 – 02:00  ·  4 h 10 min"
        (field(g, "dState") as android.widget.TextView).text = "Disponible en Últimos 7 días hasta el jue 17 a las 21:50"
        (field(g, "dDesc") as android.widget.TextView).text = "Los concursantes afrontan una nueva gala llena de sorpresas: nominaciones, la prueba semanal y la visita de un familiar que lo cambia todo en la casa. Además, la audiencia decide quién abandona el concurso esta noche en una expulsión muy reñida entre dos de los favoritos."
        val bMain = field(g, "bMain") as ActionButton
        bMain.setLabel("Ver"); bMain.visibility = View.VISIBLE
        (field(g, "bRecord") as ActionButton).apply { visibility = View.VISIBLE; requiresAccount = true }
        bMain.primary = true; bMain.scaleX = 1.06f; bMain.scaleY = 1.06f
        (field(g, "bAudio") as ActionButton).setLabel("ES"); (field(g, "bSubs") as ActionButton).setLabel("ES")
        paparazzi.snapshot(root, "G_render", 1000L)
    }

    private fun guideDetails(): List<EpgDetails.Detail> {
        val d0 = CatchupStore.dayStart(0); val h = 3_600_000L; val m = 60_000L
        fun x(hh: Int, mm: Int) = d0 + hh * h + mm * m
        return listOf(
            EpgDetails.Detail(x(12, 45), x(14, 0), "La ruleta de la suerte", null, null, null),
            EpgDetails.Detail(x(14, 0), x(15, 0), "Antena 3 Noticias 1", "Las noticias del mediodía con Sandra Golpe: la actualidad nacional e internacional, la última hora y el análisis de los temas del día, con deportes y el tiempo.", null, null),
            EpgDetails.Detail(x(15, 0), x(15, 25), "Deportes", null, null, null),
            EpgDetails.Detail(x(15, 25), x(15, 55), "El tiempo", null, null, null),
            EpgDetails.Detail(x(15, 55), x(17, 0), "Sueños de libertad - T3, E412", null, null, null),
            EpgDetails.Detail(x(17, 0), x(20, 0), "Y ahora, Sonsoles", null, null, null),
            EpgDetails.Detail(x(20, 0), x(21, 0), "Pasapalabra", null, null, null),
            EpgDetails.Detail(x(21, 0), x(21, 45), "Antena 3 Noticias 2", null, null, null),
            EpgDetails.Detail(x(21, 45), x(23, 0), "El hormiguero", null, null, null))
    }

    /** layoutlib ejecuta los post antes del primer layout: se mide y se centra Hoy a mano, como hace markDay en el aparato. */
    private fun guideLayout(root: FrameLayout, g: GuideView) {
        root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1920, 1080)
        val row = field(g, "dayRow") as android.widget.LinearLayout
        val sv = row.parent as android.widget.HorizontalScrollView
        val p = row.getChildAt(field(g, "dayIdx") as Int)
        sv.scrollTo((p.left + p.width / 2 - sv.width / 2).coerceAtLeast(0), 0)
    }

    @Test fun l_guia_emitido() {
        seed()
        val root = FrameLayout(c).apply { setBackgroundColor(0xFF080A10.toInt()); layoutParams = ViewGroup.LayoutParams(1920, 1080) }
        val chs = ChannelStore.load(c)
        val a3 = chs.first { it.id == "a3" }
        val g = GuideView(c, chs, a3, null, { _, _ -> }, { }, { }, { })
        root.addView(g, FrameLayout.LayoutParams(-1, -1))
        @Suppress("UNCHECKED_CAST") (field(g, "cache") as HashMap<String, List<EpgDetails.Detail>>)["a3|0"] = guideDetails()
        g.start()
        (field(g, "rows") as List<*>).getOrNull(1)?.let { it as View; it.isFocusableInTouchMode = true; it.requestFocus() }
        guideLayout(root, g)
        dump(root, "L33")
        paparazzi.snapshot(root, "L33_render", 1000L)
    }

    @Test fun l_guia_cambio_canal() {
        seed()
        val root = FrameLayout(c).apply { setBackgroundColor(0xFF080A10.toInt()); layoutParams = ViewGroup.LayoutParams(1920, 1080) }
        val chs = ChannelStore.load(c)
        val g = GuideView(c, chs, chs.first { it.id == "l7" }, null, { _, _ -> }, { }, { }, { })
        root.addView(g, FrameLayout.LayoutParams(-1, -1))
        g.start()
        (field(g, "chBox") as View).let { it.isFocusableInTouchMode = true; it.requestFocus() }
        guideLayout(root, g)
        dump(root, "L34")
        paparazzi.snapshot(root, "L34_render", 1000L)
    }

    @Test fun a_inicio() {
        // layoutlib no guarda preferencias (sin Recientes): la fila de Favoritos lleva los canales de «Recientes» del Figma
        ChannelStore.save(c, listOf(Channel("104", "M+ 104", 104, true), Channel("a3", "Antena 3 HD", 3, true), Channel("105", "M+ 105", 105, true),
            Channel("t8", "Telemadrid", 8, true, source = "HLS"), Channel("s6", "laSexta", 6, true), Channel("c4", "Cuatro", 4, true)))
        val m = 60_000L
        java.io.File(ChannelStore.file(c).parentFile, "epg.json").writeText(org.json.JSONObject().put("programs", org.json.JSONObject()
            .put("a3", org.json.JSONArray().put(org.json.JSONObject().put("title", "Sueños de libertad").put("start", now - 27 * m).put("end", now + 38 * m)))).toString())
        val root = stage()
        val z = ZapBarView(c, onZap = { }, onClose = { }, onGuide = { }, onSettings = { }, onOrange = { }, onVod = { }, onBack = { })
        root.addView(z, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        z.liveId = "a3"
        (field(z, "tabPills") as List<*>).firstOrNull()?.let { (it as Pair<*, *>).second as View }?.let { it.isFocusableInTouchMode = true; it.requestFocus() }
        z.javaClass.getDeclaredMethod("selectTab", Char::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(z, 'F', false, false)
        dump(root, "A11")
        paparazzi.snapshot(root, "A_render", 1000L)
    }

    @Test fun a_tarjetas() {
        val root = stage()
        val chs = listOf(Channel("104", "M+ 104", 104, false), Channel("a3", "Antena 3 HD", 3, false), Channel("105", "M+ 105", 105, false),
            Channel("tm", "Telemadrid", 8, false, source = "HLS"), Channel("6", "laSexta", 6, false), Channel("4", "Cuatro", 4, false))
        val row = CardRow(c, chs, showNumber = true, radiusDp = 12f, safeLeftPx = px(96f), onPick = { }, onFocusIdx = { }, actions = null, onFavChanged = { _, _ -> }, rightEntersButtons = false)
        root.addView(row, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = px(54f) })
        row.liveId = "a3"
        paparazzi.snapshot(root, "A2_render", 1000L)
    }

    @Test fun d1_pip_cargando() {
        val root = stage("Directo de fondo (placeholder)")
        val w = PipWindow(c, View(c).apply { setBackgroundColor(0xFF000000.toInt()) }, "Antena 3 HD", false)
        w.mainName = "Antena 3"
        w.setProgram("Sueños de libertad")
        root.addView(w)
        w.place(3, false)
        w.setLoading(true)
        (field(w, "slowVeil") as Runnable).run()
        paparazzi.snapshot(root, "D1_render", 1000L)
    }

    /** Fondo de las pantallas del PiP en el Figma: degradado #243047 → #0B0E16 y rótulo 26 px tenue en 700,220. */
    private fun pipStage(): FrameLayout = FrameLayout(c).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF243047.toInt(), 0xFF0B0E16.toInt()))
        layoutParams = ViewGroup.LayoutParams(1920, 1080)
        addView(V092.t(c, "Directo de fondo (placeholder)", 26f, V092.DIM), FrameLayout.LayoutParams(-2, -2).apply { leftMargin = px(700f); topMargin = px(220f) })
    }
    private fun pipShot(small: Boolean, corner: Int, hide: Boolean, name: String) {
        val root = pipStage()
        val video = FrameLayout(c).apply {
            setBackgroundColor(0xFF3A4A6B.toInt())
            addView(V092.t(c, "Vídeo del PiP (placeholder)", 24f * (if (small) 0.7f else 1f), 0x99FFFFFF.toInt()), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        val w = PipWindow(c, video, "Telemadrid", small)
        w.setProgram("La Tarde de Telemadrid")
        root.addView(w)
        w.place(corner, false)
        w.setLoading(false)
        if (hide) w.hideChromeNow()
        paparazzi.snapshot(root, name, 1000L)
    }
    @Test fun u_pip_video() = pipShot(false, 3, false, "U62A_render")
    @Test fun u_pip_talla_s() = pipShot(true, 1, false, "U62B_render")
    @Test fun u_pip_solo_video() = pipShot(false, 3, true, "U62C_render")

    @Test fun b2_aviso_cuenta() {
        val root = stage()
        val n = ActionNotice(c, R.drawable.ic_lock, 36f, "Grabar requiere tu cuenta de Orange TV", "La sesión del decodificador sirve para ver, pausar y el PiP, pero no para grabar. Inicia sesión una vez en Ajustes de cuenta y podrás grabar desde el banner.", 1100f, 40f, 32f, 16f, onBack = { }) { lp ->
            lp.gravity = Gravity.TOP or Gravity.START; lp.leftMargin = px(350f); lp.topMargin = px(296f) }
        n.action("Abrir Ajustes de cuenta", R.drawable.ic_settings) { }.primary = true
        n.action("Ahora no", R.drawable.ic_close) { }
        n.shown()
        root.addView(n, FrameLayout.LayoutParams(-1, -1))
        val ring = LongPressRing(c); root.addView(ring, FrameLayout.LayoutParams(px(96f), px(96f)))
        ring.translationX = px(1700f).toFloat(); ring.translationY = px(100f).toFloat(); ring.visibility = View.VISIBLE
        val pf = ring.javaClass.getDeclaredField("p"); pf.isAccessible = true; pf.setFloat(ring, 0.5f)
        paparazzi.snapshot(root, "B2_render", 1000L)
    }
}
