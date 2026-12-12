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
        v.bind(3, "Antena 3 HD", "Sueños de libertad", now - 40 * 60_000L, now + 11 * 60_000L, now - 22 * 60_000L)
        v.shown()
        paparazzi.snapshot(root, "H_render")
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
        paparazzi.snapshot(root, "E_render")
    }

    @Test fun c1_no_incluido() {
        val v = ErrorPanel(c, "Este canal no está en tu suscripción",
            "Tu oferta de Orange no incluye Eurosport 1. Puedes seguir zapeando o verlo en la app de Orange TV si lo tienes contratado allí.",
            "CH + / − sigue funcionando", onBack = {})
        v.action("Siguiente canal", R.drawable.ic_skip_next) {}.primary = true
        v.action("Abrir en Orange TV", R.drawable.ic_open) {}
        v.action("Volver a Antena 3", R.drawable.ic_back) {}
        v.layoutParams = ViewGroup.LayoutParams(1920, 1080); v.shown()
        paparazzi.snapshot(v, "C1_render")
    }

    @Test fun c2_vod_error() {
        val v = ErrorPanel(c, "No se puede reproducir «La sociedad de la nieve»",
            "El vídeo no ha arrancado. Puede ser la conexión o que Orange no lo tenga disponible ahora mismo.",
            "Detalles técnicos: OK largo", onBack = {}, solidBlack = true)
        v.action("Reintentar", R.drawable.ic_restart) {}.primary = true
        v.action("Volver a la ficha", R.drawable.ic_back) {}
        v.layoutParams = ViewGroup.LayoutParams(1920, 1080); v.shown()
        paparazzi.snapshot(v, "C2_render")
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
        b.show(ch, 0, epg = p to nx, nbOverride = nb)
        b.shown()
        b.focusButtonForPreview(1)
        paparazzi.snapshot(root, "B1_render")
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
        paparazzi.snapshot(root, "G_render")
    }

    @Test fun a_inicio() {
        val root = stage()
        val z = ZapBarView(c, onZap = { }, onClose = { }, onGuide = { }, onSettings = { })
        root.addView(z, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        paparazzi.snapshot(root, "A_render")
    }

    @Test fun a_tarjetas() {
        val root = stage()
        val chs = listOf(Channel("104", "M+ 104", 104, false), Channel("a3", "Antena 3 HD", 3, false), Channel("105", "M+ 105", 105, false),
            Channel("tm", "Telemadrid", 8, false, source = "HLS"), Channel("6", "laSexta", 6, false), Channel("4", "Cuatro", 4, false))
        val row = CardRow(c, chs, showNumber = true, radiusDp = 12f, safeLeftPx = px(96f), onPick = { }, onFocusIdx = { }, actions = null, onFavChanged = { _, _ -> }, rightEntersButtons = false)
        root.addView(row, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = px(54f) })
        row.liveId = "a3"
        paparazzi.snapshot(root, "A2_render")
    }

    @Test fun d1_pip_cargando() {
        val root = stage("Directo de fondo (placeholder)")
        val w = PipWindow(c, View(c).apply { setBackgroundColor(0xFF000000.toInt()) }, "Antena 3 HD", false)
        w.mainName = "Antena 3"
        w.setProgram("Sueños de libertad")
        root.addView(w)
        w.setLoading(true)
        (field(w, "slowVeil") as Runnable).run()
        paparazzi.snapshot(root, "D1_render")
    }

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
        paparazzi.snapshot(root, "B2_render")
    }
}
