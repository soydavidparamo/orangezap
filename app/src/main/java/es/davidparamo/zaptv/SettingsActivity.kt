package es.davidparamo.zaptv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Ajustes mínimos: activar/desactivar overlay, tecla de activación, permisos y favoritos. */
class SettingsActivity : Activity() {
    private lateinit var list: LinearLayout
    private var capturing = false
    private var focusIndex = 0
    private var firstRender = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // margen sin recorte para que la fila enfocada (escala 1,03 + sombra) no se corte en los bordes al desplazar
        val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG_DARK); isVerticalScrollBarEnabled = true; isScrollbarFadingEnabled = false; scrollBarStyle = android.view.View.SCROLLBARS_INSIDE_INSET /* #12: indicador de scroll */; setPadding(0, dp(24), 0, dp(24)); clipToPadding = false; clipChildren = false }
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(dp(120), dp(48), dp(120), dp(48))
        }
        scroll.addView(list)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        list.removeAllViews()
        capturing = false
        list.addView(Ui.text(this, "Ajustes de ZapTV", 34f, Ui.TEXT, true))
        list.addView(Ui.spacer(this, 1, dp(24)))

        toggle("OrangeZap como pantalla principal (se abre al llegar a la home de Orange)", Prefs.zapHome(this)) { Prefs.setZapHome(this, it) }
        toggle("Mostrar reloj (solo la hora)", Prefs.showClock(this)) { Prefs.setShowClock(this, it) }
        action("Posición del reloj", if (Prefs.clockCenter(this)) "Arriba centro" else "Arriba izquierda") {
            val idx = list.indexOfChild(currentFocus)
            Prefs.setClockCenter(this, !Prefs.clockCenter(this)); focusIndex = idx; render()
        }
        toggle("Reproducir dentro de ZapTV (si no, la pantalla principal envía el canal a Orange)", Prefs.ownPlayer(this)) { Prefs.setOwnPlayer(this, it) }
        action("Cuenta Orange TV (canales OTT y PiP dentro de ZapTV)", (if (OrangeAccount.configured(this)) "sesión guardada" else "sin sesión: los canales OTT y el PiP no están disponibles") + "  ·  OK para abrir") {
            startActivity(Intent(this, LoginActivity::class.java))
        }
        if (Deco.isKaon && Prefs.pipBlockedKaon(this)) action("PiP en este deco (bloqueado por falta de 2.º decodificador)", "reactivarlo · OK") {
            Prefs.setPipBlockedKaon(this, false); Toast.makeText(this, "PiP reactivado; si vuelve a fallar se bloqueará otra vez", Toast.LENGTH_LONG).show(); render()
        }
        toggle("Miniguía superpuesta sobre el directo", Prefs.overlayEnabled(this)) { Prefs.setOverlayEnabled(this, it) }
        val extras = intArrayOf(0, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)
        action("Tecla extra en directo (además de la activación)", (if (Prefs.extraKey(this) == 0) "ninguna" else Prefs.keyName(Prefs.extraKey(this))) + "  ·  OK para cambiar") {
            val next = extras[(extras.indexOf(Prefs.extraKey(this)) + 1) % extras.size]
            Prefs.setExtraKey(this, next); render()
        }
        toggle("Solo cuando Orange TV está en primer plano", Prefs.onlyInOrange(this)) { Prefs.setOnlyInOrange(this, it) }

        action("Tecla de la miniguía sobre Orange (la amarilla también vale)", Prefs.keyName(Prefs.triggerKey(this)) + "  ·  OK para cambiar") {
            capturing = true
            Toast.makeText(this, "Pulsa la tecla del mando que quieras usar (Atrás cancela)", Toast.LENGTH_LONG).show()
        }
        action("Permiso de superposición", if (OverlayController.canDraw(this)) "concedido" else "NO concedido  ·  OK para abrir ajustes") {
            val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))
            if (i.resolveActivity(packageManager) != null) startActivity(i)
            else Toast.makeText(this, "Sin pantalla de ajustes: usa adb (install.sh)", Toast.LENGTH_LONG).show()
        }
        action("Servicio de accesibilidad", if (ZapAccessibilityService.enabledInSettings(this)) "activo" else "inactivo  ·  OK para abrir ajustes") {
            val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            if (i.resolveActivity(packageManager) != null) startActivity(i)
            else Toast.makeText(this, "Sin pantalla de accesibilidad: usa adb (install.sh)", Toast.LENGTH_LONG).show()
        }

        list.addView(Ui.spacer(this, 1, dp(28)))
        list.addView(Ui.text(this, "Información", 22f, Ui.TEXT, true))
        list.addView(Ui.spacer(this, 1, dp(10)))
        val ver = try { packageManager.getPackageInfo(packageName, 0).let { "${it.versionName} (${it.longVersionCode})" } } catch (_: Exception) { "?" }
        list.addView(Ui.text(this, "OrangeZap $ver", 15f, Ui.TEXT_DIM))
        list.addView(Ui.spacer(this, 1, dp(4)))
        val wv = Ui.text(this, "Widevine: leyendo…", 15f, Ui.TEXT_DIM)
        list.addView(wv)
        DrmInfo.async { m -> wv.text = "Widevine: " + DrmInfo.short(m) }
        list.addView(Ui.spacer(this, 1, dp(4)))
        val epgAt = Prefs.epgRefreshedAt(this)
        list.addView(Ui.text(this, "Guía (EPG pública): " + if (epgAt > 0) "actualizada " + java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("es", "ES")).format(java.util.Date(epgAt)) + " · se renueva sola cada 6 h" else "se actualiza sola cada 6 h (pendiente)", 15f, Ui.TEXT_DIM))

        list.addView(Ui.spacer(this, 1, dp(28)))
        list.addView(Ui.text(this, "Favoritos (OK = marcar/desmarcar)", 22f, Ui.TEXT, true))
        list.addView(Ui.spacer(this, 1, dp(6)))
        list.addView(Ui.text(this, "Fichero: ${ChannelStore.file(this).absolutePath}", 13f, Ui.TEXT_DIM))
        list.addView(Ui.spacer(this, 1, dp(14)))

        val channels = ChannelStore.load(this)
        if (channels.isEmpty()) list.addView(Ui.text(this, "channels.json vacío o no válido", 16f, Ui.TEXT_DIM))
        channels.forEachIndexed { idx, ch ->
            val state = if (ch.favorite) "★" else "☆"
            val sub = (ch.lcn?.let { "LCN $it · " } ?: "") + if (ch.usable) "id ${ch.id}" else "sin id"
            action("$state  ${ch.name}", sub) {
                ChannelStore.setFavorite(this, idx, !ch.favorite)
                focusIndex = list.indexOfChild(currentFocus)
                render()
            }
        }
        if (firstRender) { firstRender = false; Ui.stagger((0 until list.childCount).map { list.getChildAt(it) }.take(16), dxDp = 0f, dyDp = 10f, stepMs = 22, ms = 160) }
        list.post {
            val target = list.getChildAt(focusIndex.coerceIn(0, list.childCount - 1))
            (if (target?.isFocusable == true) target else list.getChildAt(2))?.requestFocus()
        }
    }

    private fun row(title: String, value: String, onClick: () -> Unit): TextView {
        val c = this
        return Ui.text(c, "$title\n$value", 18f, Ui.TEXT).apply {
            setLineSpacing(0f, 1.15f)
            setPadding(dp(26), dp(14), dp(26), dp(14))
            background = Ui.rounded(0x22FFFFFF, Ui.PILL)
            isFocusable = true
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setOnClickListener { onClick() }
            Ui.applyFocusAnim(this, V092.SCALE_ROW, dimmed = 1f, liftDp = 0f) // 0.9.2 (M6) · 0.9.2.1 (M4/M5): fila 1,02 sin sombra
            val base = this
            tag = object : FocusAware {
                override fun onFocus(focused: Boolean) {
                    base.background = Ui.rounded(if (focused) 0xFFFFFFFF.toInt() else 0x22FFFFFF, Ui.PILL)
                    base.setTextColor(if (focused) Color.BLACK else Ui.TEXT)
                }
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(10)) }
        }
    }

    private fun action(title: String, value: String, onClick: () -> Unit) = list.addView(row(title, value, onClick))

    /**
     * 0.9.2.1 (crítica #12): interruptor visible a la derecha (pista naranja + «Sí» / gris + «No»), título corto y la
     * explicación entre paréntesis como descripción secundaria en gris.
     */
    private fun toggle(title: String, on: Boolean, set: (Boolean) -> Unit) {
        val c = this
        val k = title.indexOf(" (")
        val head = if (k > 0) title.substring(0, k) else title
        val desc = if (k > 0) title.substring(k + 2).trimEnd(')') else null
        val t1 = Ui.text(c, head, 18f, Ui.TEXT, true)
        val t2 = desc?.let { Ui.text(c, it, 14f, Ui.TEXT_DIM).apply { maxLines = 2; setSingleLine(false) } }
        val state = Ui.text(c, if (on) "Sí" else "No", 16f, Ui.TEXT, true)
        val track = android.widget.FrameLayout(c)
        val knob = View(c).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.WHITE) } }
        track.addView(knob, android.widget.FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER_VERTICAL or (if (on) Gravity.END else Gravity.START)).apply { setMargins(dp(4), 0, dp(4), 0) })
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(26), dp(14), dp(26), dp(14))
            background = Ui.rounded(0x22FFFFFF, Ui.PILL); isFocusable = true; isClickable = true
            addView(LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; addView(t1); t2?.let { addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }) } }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(state, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(10); leftMargin = dp(16) })
            addView(track, LinearLayout.LayoutParams(dp(52), dp(28)))
            setOnClickListener { val idx = list.indexOfChild(currentFocus); set(!on); focusIndex = idx; render() }
            Ui.applyFocusAnim(this, V092.SCALE_ROW, dimmed = 1f, liftDp = 0f)
            val base = this
            fun paint(f: Boolean) {
                base.background = Ui.rounded(if (f) Color.WHITE else 0x22FFFFFF, Ui.PILL)
                t1.setTextColor(if (f) Color.BLACK else Ui.TEXT); state.setTextColor(if (f) Color.BLACK else Ui.TEXT)
                t2?.setTextColor(if (f) 0xFF3A3D4A.toInt() else Ui.TEXT_DIM)
                track.background = Ui.rounded(if (on) (if (f) V092.ACCENT_ON_FOCUS else V092.ACCENT) else (if (f) 0x33000000 else 0x33FFFFFF), Ui.PILL)
            }
            tag = object : FocusAware { override fun onFocus(focused: Boolean) = paint(focused) }
            paint(false)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(10)) }
        }
        list.addView(row)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (capturing) {
            if (keyCode == KeyEvent.KEYCODE_BACK) { capturing = false; Toast.makeText(this, "Cancelado", Toast.LENGTH_SHORT).show(); return true }
            if (Prefs.isMediaKey(keyCode)) { Toast.makeText(this, "Las teclas multimedia son para pausa, avance y retroceso: elige otra", Toast.LENGTH_LONG).show(); return true }
            Prefs.setTriggerKey(this, keyCode)
            Toast.makeText(this, "Tecla: ${Prefs.keyName(keyCode)}", Toast.LENGTH_SHORT).show()
            focusIndex = 9
            render()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
