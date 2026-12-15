package es.davidparamo.zaptv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Ajustes (0.9.3: Figma 3.7, nodo 292-1611): dos columnas en la zona segura, sin desplazamiento. */
class SettingsActivity : Activity() {
    private lateinit var view: SettingsView
    private var capturing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = SettingsView(this,
            onLogin = { startActivity(Intent(this, LoginActivity::class.java)) },
            onCaptureKey = { capturing = true; Toast.makeText(this, "Pulsa la tecla del mando que quieras usar (Atrás cancela)", Toast.LENGTH_LONG).show() },
            onPermissions = {
                val i = if (!ZapAccessibilityService.enabledInSettings(this)) Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    else Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + packageName))
                if (i.resolveActivity(packageManager) != null) startActivity(i)
                else Toast.makeText(this, "Sin pantalla de ajustes del sistema: usa adb (install.sh)", Toast.LENGTH_LONG).show()
            })
        setContentView(view)
    }

    override fun onResume() { super.onResume(); view.render() }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (capturing) {
            if (keyCode == KeyEvent.KEYCODE_BACK) { capturing = false; Toast.makeText(this, "Cancelado", Toast.LENGTH_SHORT).show(); return true }
            if (Prefs.isMediaKey(keyCode)) { Toast.makeText(this, "Las teclas multimedia son para pausa, avance y retroceso: elige otra", Toast.LENGTH_LONG).show(); return true }
            Prefs.setTriggerKey(this, keyCode)
            capturing = false
            Toast.makeText(this, "Tecla: " + Prefs.keyName(keyCode), Toast.LENGTH_SHORT).show()
            view.render()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

/**
 * Figma 3.7: cabecera «OrangeZap / Ajustes» (Bold 26 tenue + Bold 48) con las pistas a la derecha; columnas de 840 px en
 * x 96 y 984 (separación 48), filas de 840×107 (radio 28, relleno 20/32, título Bold 28, descripción Regular 24) con
 * interruptor de 72×40 (bola 32) o acción «Abrir»; cabeceras de grupo Bold 30 tenue; 12 px entre elementos.
 * ◀ ▶ cambia de columna; la fila enfocada va en blanco (sin escala ni sombra).
 */
class SettingsView(c: Context, private val onLogin: () -> Unit, private val onCaptureKey: () -> Unit, private val onPermissions: () -> Unit) : FrameLayout(c) {
    private fun px(v: Float) = V092.px(context, v)
    private val colL = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
    private val colR = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
    private var focusKey: String? = null
    private val rowsByKey = LinkedHashMap<String, View>()

    init {
        setBackgroundColor(Color.BLACK)
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(px(96f), px(54f), px(96f), px(54f)); clipChildren = false }
        val head = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(V092.t(c, "OrangeZap", 26f, V092.DIM, true))
                addView(V092.t(c, "Ajustes", 48f, V092.TEXT, true), LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(4f) })
            })
            addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
            addView(KeyHint.row(c, 28f, "▲ ▼" to "Elegir", "◀ ▶" to "Columna", "OK" to "Cambiar", "Atrás" to "Volver"))
        }
        col.addView(head, LinearLayout.LayoutParams(-1, px(100f)))
        val cols = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; clipChildren = false
            addView(colL, LinearLayout.LayoutParams(px(840f), -2))
            addView(colR, LinearLayout.LayoutParams(px(840f), -2).apply { leftMargin = px(48f) })
        }
        col.addView(cols, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(60f) })
        addView(col, LayoutParams(-1, -1))
        render()
    }

    fun render() {
        val c = context
        focusKey = rowsByKey.entries.firstOrNull { it.value.isFocused }?.key ?: focusKey
        colL.removeAllViews(); colR.removeAllViews(); rowsByKey.clear()
        group(colL, "Pantalla", first = true)
        toggle(colL, "home", "Pantalla principal", "OrangeZap se abre al llegar a la home de Orange", Prefs.zapHome(c)) { Prefs.setZapHome(c, !Prefs.zapHome(c)) }
        // Reloj: Sí (arriba a la izquierda) → Sí (arriba en el centro) → No
        val clockOn = Prefs.showClock(c)
        toggle(colL, "clock", "Reloj", if (!clockOn) "Sin reloj · OK lo enseña arriba a la izquierda" else if (Prefs.clockCenter(c)) "Solo la hora, arriba en el centro" else "Solo la hora, arriba a la izquierda", clockOn) {
            when {
                !Prefs.showClock(c) -> { Prefs.setShowClock(c, true); Prefs.setClockCenter(c, false) }
                !Prefs.clockCenter(c) -> Prefs.setClockCenter(c, true)
                else -> { Prefs.setShowClock(c, false); Prefs.setClockCenter(c, false) }
            }
        }
        toggle(colL, "overlay", "Miniguía sobre el directo", "OK abre la fila de canales sin salir del directo", Prefs.overlayEnabled(c)) { Prefs.setOverlayEnabled(c, !Prefs.overlayEnabled(c)) }
        group(colL, "Reproducción")
        toggle(colL, "own", "Reproducir dentro de OrangeZap", "Si lo apagas, el canal se abre en Orange TV", Prefs.ownPlayer(c)) { Prefs.setOwnPlayer(c, !Prefs.ownPlayer(c)) }
        toggle(colL, "only", "Solo con Orange TV delante", "La tecla de OrangeZap solo actúa sobre Orange TV", Prefs.onlyInOrange(c)) { Prefs.setOnlyInOrange(c, !Prefs.onlyInOrange(c)) }

        group(colR, "Cuenta", first = true)
        val acc = OrangeAccount.configured(c)
        action(colR, "account", "Cuenta de Orange TV", if (acc) "Sesión guardada · grabar y canales OTT disponibles" else "Sin sesión · la necesitas para grabar y para los canales OTT", "Abrir") { onLogin() }
        group(colR, "Acerca de")
        val ver = (try { c.packageManager.getPackageInfo(c.packageName, 0).let { it.versionName + " (" + it.longVersionCode + ")" } } catch (_: Exception) { "" }).ifBlank { "0.9.3 (49)" }
        action(colR, "version", "Versión", "OrangeZap " + ver + " · " + epgLabel(Prefs.epgRefreshedAt(c)), null) { }
        val chs = ChannelStore.load(c)
        val ott = chs.count { it.source.equals("HLS", true) }
        val f = ChannelStore.file(c)
        val listDay = if (f.exists()) dayLabel(f.lastModified()) else "sin lista"
        action(colR, "channels", "Canales", chs.size.toString() + " canales · " + ott + " por OTT · " + (if (listDay == "hoy") "lista de hoy" else "lista " + listDay), null) { }
        // Fuera del Figma 3.7: la tecla de OrangeZap (hay que poder cambiarla) y, solo si hacen falta, los permisos del sistema
        // o la reactivación del PiP del KAON. Con los permisos concedidos el grupo tiene una sola fila.
        group(colR, "Avanzado")
        action(colR, "key", "Tecla de OrangeZap", friendlyKey(Prefs.triggerKey(c)).let { if (Prefs.triggerKey(c) == KeyEvent.KEYCODE_PROG_YELLOW) it else it + " (la amarilla también vale)" }, "Cambiar") { onCaptureKey() }
        val acs = ZapAccessibilityService.enabledInSettings(c); val ovl = OverlayController.canDraw(c)
        if (Deco.isKaon && Prefs.pipBlockedKaon(c))
            action(colR, "pipkaon", "PiP en este decodificador", "Bloqueado por falta de 2.º decodificador · OK lo reactiva", "Reactivar") { Prefs.setPipBlockedKaon(c, false); render() }
        else if (!(acs && ovl)) action(colR, "perms", "Permisos del sistema", if (acs && ovl) "Accesibilidad y superposición concedidas" else "Falta " + listOfNotNull(if (!acs) "accesibilidad" else null, if (!ovl) "superposición" else null).joinToString(" y "), if (acs && ovl) null else "Abrir") { onPermissions() }

        val target = rowsByKey[focusKey] ?: rowsByKey.values.first()
        target.isFocusableInTouchMode = isInTouchMode
        target.requestFocus()
    }

    private fun friendlyKey(k: Int): String = when (k) {
        KeyEvent.KEYCODE_PROG_YELLOW -> "Tecla amarilla"
        KeyEvent.KEYCODE_PROG_RED -> "Tecla roja"
        KeyEvent.KEYCODE_PROG_GREEN -> "Tecla verde"
        KeyEvent.KEYCODE_PROG_BLUE -> "Tecla azul"
        KeyEvent.KEYCODE_INFO -> "Tecla INFO"
        KeyEvent.KEYCODE_GUIDE -> "Tecla GUÍA"
        else -> "Tecla " + KeyEvent.keyCodeToString(k).removePrefix("KEYCODE_").replace('_', ' ').lowercase()
    }

    private fun epgLabel(t: Long): String {
        if (t <= 0) return "guía pendiente de actualizar"
        val d = dayLabel(t)
        return if (d == "hoy") "guía actualizada hoy a las " + Ui.hm(t) else "guía actualizada " + d + " a las " + Ui.hm(t)
    }

    private fun dayLabel(t: Long): String {
        val today = CatchupStore.dayStart(0)
        return when {
            t >= today -> "hoy"
            t >= today - 86_400_000L -> "ayer"
            else -> "del " + java.text.SimpleDateFormat("d/M", java.util.Locale("es", "ES")).format(java.util.Date(t))
        }
    }

    private fun group(col: LinearLayout, title: String, first: Boolean = false) {
        col.addView(V092.t(context, title, 30f, V092.DIM, true), LinearLayout.LayoutParams(-2, px(36f)).apply { if (!first) topMargin = px(12f) })
    }

    private fun baseRow(col: LinearLayout, key: String, title: String, desc: String, end: View?, onOk: () -> Unit): Triple<LinearLayout, TextView, TextView> {
        val c = context
        val t1 = V092.t(c, title, 28f, V092.TEXT, true).apply { maxLines = 1 }
        val t2 = V092.t(c, desc, 24f, V092.DIM, false).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(32f), px(20f), px(32f), px(20f))
            isFocusable = true; isClickable = true
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(t1); addView(t2, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4f) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (end != null) addView(end, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(24f) })
            setOnClickListener { Ui.press(this); focusKey = key; onOk() }
        }
        rowsByKey[key] = row
        col.addView(row, LinearLayout.LayoutParams(-1, px(107f)).apply { topMargin = px(12f) })
        return Triple(row, t1, t2)
    }

    private fun action(col: LinearLayout, key: String, title: String, desc: String, endLabel: String?, onOk: () -> Unit) {
        val end = endLabel?.let { V092.t(context, it, 24f, V092.W80, true) }
        val (row, t1, t2) = baseRow(col, key, title, desc, end, onOk)
        fun paint(f: Boolean) {
            row.background = Ui.rounded(if (f) Color.WHITE else V092.FILL13, px(28f).toFloat())
            t1.setTextColor(if (f) Color.BLACK else V092.TEXT); t2.setTextColor(if (f) 0xFF3A3D4A.toInt() else V092.DIM)
            end?.setTextColor(if (f) Color.BLACK else V092.W80)
        }
        row.setOnFocusChangeListener { _, f -> paint(f) }
        paint(false)
    }

    private fun toggle(col: LinearLayout, key: String, title: String, desc: String, on: Boolean, flip: () -> Unit) {
        val c = context
        val state = V092.t(c, if (on) "Sí" else "No", 24f, V092.W80, true)
        val track = FrameLayout(c)
        val knob = View(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) } }
        track.addView(knob, LayoutParams(px(32f), px(32f), Gravity.CENTER_VERTICAL or (if (on) Gravity.END else Gravity.START)).apply { setMargins(px(4f), 0, px(4f), 0) })
        val end = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(state)
            addView(track, LinearLayout.LayoutParams(px(72f), px(40f)).apply { leftMargin = px(24f) })
        }
        val (row, t1, t2) = baseRow(col, key, title, desc, end) { flip(); render() }
        fun paint(f: Boolean) {
            row.background = Ui.rounded(if (f) Color.WHITE else V092.FILL13, px(28f).toFloat())
            t1.setTextColor(if (f) Color.BLACK else V092.TEXT); t2.setTextColor(if (f) 0xFF3A3D4A.toInt() else V092.DIM)
            state.setTextColor(if (f) Color.BLACK else V092.W80)
            // Figma 3.7 (#12): encendido naranja; apagado blanco 20 % (con foco, negro 18 %)
            track.background = Ui.rounded(if (on) V092.ACCENT else if (f) 0x2E000000 else 0x33FFFFFF, px(20f).toFloat())
        }
        row.setOnFocusChangeListener { _, f -> paint(f) }
        paint(false)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            // ◀ ▶: a la otra columna, a la fila más cercana en altura
            val f = findFocus() ?: return true
            val from = f.parent as? LinearLayout ?: return true
            val to = if (k == KeyEvent.KEYCODE_DPAD_LEFT) colL else colR
            if (from === to) return true
            val y = f.top + f.height / 2
            val cand = (0 until to.childCount).map { to.getChildAt(it) }.filter { it.isFocusable }.minByOrNull { Math.abs(it.top + it.height / 2 - y) }
            cand?.requestFocus()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
