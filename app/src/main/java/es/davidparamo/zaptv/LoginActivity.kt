package es.davidparamo.zaptv

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * Cuenta de Orange TV (grabar y canales OTT). El usuario escribe aquí su usuario y contraseña con el mando (teclado en
 * pantalla). Se guardan cifrados con el Keystore; nunca se muestran ni salen del aparato salvo hacia la API de Orange.
 * 0.9.3: maqueta de la Figma 3.8 (nodo 292-1754) en [LoginView].
 */
class LoginActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var view: LoginView
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = LoginView(this, onLogin = { u, p -> connect(u, p) }, onTest = { connect(null, null) },
            onLogout = { OrangeAccount.logout(this); view.render(); view.status("Sesión cerrada", false) }, onLater = { finish() })
        setContentView(view)
    }

    /** user/pass null = usar las guardadas. Solo se guardan si el login funciona. */
    private fun connect(user: String?, pass: String?) {
        if (busy) return
        if (user != null && (user.isBlank() || pass.isNullOrBlank())) { view.status("Escribe el correo o usuario y la contraseña", true); return }
        busy = true; view.status("Conectando con Orange TV…", false)
        Log.i(OrangeApi.TAG, "login: usuario " + (user?.length ?: -1) + " car., contraseña " + (pass?.length ?: -1) + " car.") // nunca las credenciales
        io.execute {
            var ok = false
            val msg = try {
                val api = OrangeApi(this)
                if (user != null && pass != null) { api.login(user, pass); OrangeAccount.save(this, user.trim(), pass) } else api.cookie(forceNew = true)
                api.ensureDevice()
                val ch = api.channels(force = true)
                OrangeAccount.setLastError(this, null); ok = true
                "Sesión iniciada · " + ch.values.count { it.ott } + " canales OTT en tu cuenta"
            } catch (e: Exception) {
                Log.w(OrangeApi.TAG, "login: " + e.message)
                "No se pudo iniciar sesión: " + (e.message ?: e.javaClass.simpleName)
            }
            ui.post {
                busy = false
                if (ok || user == null) view.render() // si falla, se conservan los campos escritos
                view.status(msg, !ok)
                if (ok && user != null) ui.postDelayed({ if (!isFinishing) finish() }, 2500) // Figma 3.8: al terminar vuelve a Ajustes
            }
        }
    }
}

/**
 * Figma 3.8: formulario en x 96 · y 150 (ancho 1000, hueco 28): título Bold 48, texto Regular 28/130 % blanco 80 %,
 * campos con etiqueta fija encima (Bold 24 blanco 80 %) de 1000×80 (radio 16, relleno blanco 13 %, aro blanco de 4 px
 * con foco; sin foco, borde blanco 20 % de 2 px), botones «Iniciar sesión» / «Ahora no» y nota de OK largo; tarjeta de
 * estado de 600 px a la derecha (aviso: #101218 al 90 %, borde blanco 20 %, radio 24, relleno 28/36) y pistas abajo.
 */
class LoginView(c: Context, private val onLogin: (String, String) -> Unit, private val onTest: () -> Unit,
                private val onLogout: () -> Unit, private val onLater: () -> Unit) : FrameLayout(c) {
    private fun px(v: Float) = V092.px(context, v)
    private val form = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    private val cardTitle = V092.t(c, "", 40f, V092.TEXT, true)
    private val cardIcon = V092.iconView(c, R.drawable.ic_lock, 32f, V092.TEXT)
    private val cardBody = V092.t(c, "", 24f, V092.W80, false)
    private var details = false
    private var okDownAt = 0L
    private var swallowOkUp = false
    private var statusText: String? = null
    private var statusErr = false
    var userField: EditText? = null; private set
    var passField: EditText? = null; private set

    init {
        setBackgroundColor(Color.BLACK)
        addView(form, LayoutParams(px(1000f + 24f), -2).apply { leftMargin = px(96f); topMargin = px(150f) })
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(36f), px(28f), px(36f), px(28f))
            background = Ui.rounded(0xE6101218.toInt(), V092.pxf(c, 24f), 0x33FFFFFF, px(2f))
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(cardIcon, LinearLayout.LayoutParams(px(32f), px(32f)))
                addView(cardTitle, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(14f) })
            })
            addView(cardBody, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14f) })
        }
        addView(card, LayoutParams(px(600f), -2, Gravity.END or Gravity.TOP).apply { rightMargin = px(96f); topMargin = px(150f) })
        addView(KeyHint.row(c, 28f, "▲ ▼" to "Campo", "OK" to "Escribir", "Atrás" to "Volver"), LayoutParams(-2, px(100f), Gravity.END or Gravity.BOTTOM).apply { rightMargin = px(96f); bottomMargin = px(54f) })
        render()
    }

    fun status(s: String?, error: Boolean) { statusText = s; statusErr = error; renderCard() }

    fun render() {
        val c = context
        form.removeAllViews(); userField = null; passField = null
        form.addView(V092.t(c, "Cuenta de Orange TV", 48f, V092.TEXT, true))
        form.addView(V092.t(c, "Con tu cuenta de orangetv.orange.es, OrangeZap puede grabar y ver los canales OTT (por ejemplo 8 y 9). Usa 1 de las 5 plazas de dispositivos de tu cuenta. La contraseña se guarda cifrada en este aparato.",
            28f, V092.W80, false, 1.3f), LinearLayout.LayoutParams(px(1000f), -2).apply { topMargin = px(28f) })
        val buttons = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
        if (OrangeAccount.configured(c)) {
            val b1 = ActionButton(c, "Probar sesión", R.drawable.ic_check).apply { onPress { onTest() } }
            val b2 = ActionButton(c, "Cerrar sesión", R.drawable.ic_close).apply { onPress { onLogout() } }
            buttons.addView(b1, LinearLayout.LayoutParams(-2, px(64f)))
            buttons.addView(b2, LinearLayout.LayoutParams(-2, px(64f)).apply { leftMargin = px(20f) })
            form.addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(28f) })
            b1.isFocusableInTouchMode = isInTouchMode; b1.requestFocus()
        } else {
            val user = field("Correo o usuario de Orange TV", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            val pass = field("Contraseña", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            userField = user; passField = pass
            pass.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { onLogin(user.text.toString(), pass.text.toString()); true } else false }
            val b1 = ActionButton(c, "Iniciar sesión", R.drawable.ic_check).apply { onPress { onLogin(user.text.toString(), pass.text.toString()) } }
            val b2 = ActionButton(c, "Ahora no", R.drawable.ic_back).apply { onPress { onLater() } }
            buttons.addView(b1, LinearLayout.LayoutParams(-2, px(64f)))
            buttons.addView(b2, LinearLayout.LayoutParams(-2, px(64f)).apply { leftMargin = px(20f) })
            form.addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(28f) })
            user.isFocusableInTouchMode = true; user.requestFocus()
        }
        form.addView(V092.t(c, "OK largo en esta pantalla: detalles técnicos (dispositivo, protección del vídeo, último error)", 24f, V092.DIM, false, 1.2f).apply { maxLines = 1 },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(28f) })
        renderCard()
    }

    private fun renderCard() {
        val c = context
        val acc = OrangeAccount.configured(c)
        cardIcon.setImageResource(if (acc) R.drawable.ic_check else R.drawable.ic_lock)
        cardIcon.setColorFilter(V092.TEXT)
        cardTitle.text = if (details) "Detalles técnicos" else if (acc) "Sesión guardada" else "Sin sesión"
        cardBody.setTextColor(if (statusErr && !details) V092.ACCENT else V092.W80)
        cardBody.text = when {
            details -> {
                val dev = if (OrangeAccount.hasSerial(c)) "Dispositivo OrangeZap " + (if (OrangeAccount.deviceRegistered(c)) "registrado" else "sin registrar") else "Dispositivo OrangeZap aún no creado"
                val err = OrangeAccount.lastError(c)?.let { "Último error: " + it } ?: "Sin errores recientes"
                dev + "\nProtección del vídeo: " + (wv ?: "leyendo…") + "\n" + err
            }
            statusText != null -> statusText!!
            acc -> "Usuario " + mask(OrangeAccount.user(c) ?: "") + ". Puedes grabar y ver los canales OTT."
            else -> "Ver, pausar y el PiP ya funcionan con la sesión del decodificador. La cuenta solo hace falta para grabar y para los canales OTT."
        }
    }

    private var wv: String? = null
    private fun toggleDetails() {
        details = !details
        if (details && wv == null) DrmInfo.async { m -> Log.i("ZapTV-DRM", "Widevine: " + m); wv = DrmInfo.short(m); renderCard() }
        renderCard()
    }

    private fun mask(u: String) = if (u.length <= 4) "****" else u.take(3) + "…" + u.takeLast(2)

    private fun field(label: String, type: Int): EditText {
        val c = context
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        box.addView(V092.t(c, label, 24f, V092.W80, true))
        val pw = type and InputType.TYPE_TEXT_VARIATION_PASSWORD != 0
        val e = EditText(c).apply {
            inputType = type; setSingleLine(true); textSize = V092.pxf(c, 28f) / resources.displayMetrics.scaledDensity
            typeface = Ui.font(c, false) // tras inputType (las contraseñas fuerzan monoespaciada)
            setTextColor(V092.TEXT); setHintTextColor(V092.DIM)
            if (pw) hint = "••••••••"
            setPadding(px(24f), 0, px(24f), 0)
            gravity = Gravity.CENTER_VERTICAL
            imeOptions = (if (pw) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT) or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            fun paint(f: Boolean) { background = Ui.rounded(V092.FILL13, V092.pxf(c, 16f), if (f) Color.WHITE else 0x33FFFFFF, px(if (f) 4f else 2f)) }
            paint(false)
            setOnFocusChangeListener { _, f -> paint(f) }
        }
        box.addView(e, LinearLayout.LayoutParams(px(1000f), px(80f)).apply { topMargin = px(8f) })
        form.addView(box, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(28f) })
        return e
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER
        if (ok && event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0 && event.eventTime - event.downTime >= V092.LONG_PRESS_MS && !swallowOkUp) {
            swallowOkUp = true; toggleDetails(); return true // OK largo: detalles técnicos
        }
        if (ok && swallowOkUp) { if (event.action == KeyEvent.ACTION_UP) swallowOkUp = false; return true }
        if (event.keyCode == KeyEvent.KEYCODE_INFO && event.action == KeyEvent.ACTION_UP) { toggleDetails(); return true }
        return super.dispatchKeyEvent(event)
    }
}
