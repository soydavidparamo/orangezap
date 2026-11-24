package es.davidparamo.zaptv

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * Cuenta Orange TV para los canales OTT. El usuario escribe aquí su usuario y contraseña con el mando (teclado en
 * pantalla). Se guardan cifrados con el Keystore; nunca se muestran ni salen del aparato salvo hacia la API de Orange.
 */
class LoginActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private var busy = false
    private var firstRender = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG_DARK); isVerticalScrollBarEnabled = false }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(120), dp(48), dp(120), dp(48)) }
        scroll.addView(list)
        setContentView(scroll)
        render()
        firstRender = false
    }

    private fun render() {
        list.removeAllViews()
        list.addView(Ui.text(this, "Cuenta Orange TV (canales OTT)", 34f, Ui.TEXT, true))
        list.addView(Ui.spacer(this, 1, dp(10)))
        list.addView(Ui.text(this, "Los canales OTT se reproducen dentro de ZapTV con tu cuenta de Orange TV (la de orangetv.orange.es), " +
            "como el addon de Kodi. ZapTV usa su propio dispositivo en tu cuenta (ocupa 1 de las 5 plazas); no usa la identidad del decodificador. " +
            "Las credenciales se guardan cifradas en este aparato.", 15f, Ui.TEXT_DIM).apply { setLineSpacing(0f, 1.2f) })
        list.addView(Ui.spacer(this, 1, dp(22)))

        if (OrangeAccount.configured(this)) {
            list.addView(Ui.text(this, "Sesión guardada: ${mask(OrangeAccount.user(this) ?: "")}", 20f, Ui.TEXT, true))
            list.addView(Ui.spacer(this, 1, dp(14)))
            button("Probar sesión y actualizar canales") { connect(null, null) }
            button("Cerrar sesión (borra usuario y contraseña de este aparato)") {
                OrangeAccount.logout(this); render(); setStatus("Sesión cerrada")
            }
        } else {
            val user = field("Usuario de Orange TV (email o usuario)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            val pass = field("Contraseña", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            pass.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { connect(user.text.toString(), pass.text.toString()); true } else false }
            button("Iniciar sesión") { connect(user.text.toString(), pass.text.toString()) }
            list.post { user.requestFocus() }
        }

        list.addView(Ui.spacer(this, 1, dp(10)))
        status = Ui.text(this, OrangeAccount.lastError(this)?.let { "Último error OTT: $it" } ?: "", 16f, Ui.ACCENT).apply { setLineSpacing(0f, 1.2f) }
        list.addView(status)
        list.addView(Ui.spacer(this, 1, dp(24)))
        val dev = if (OrangeAccount.hasSerial(this)) "ZapTV SmartTV_Android · serie ${OrangeAccount.serial(this).take(12)}…" + if (OrangeAccount.deviceRegistered(this)) " (registrado)" else " (sin registrar)" else "aún no creado"
        list.addView(Ui.text(this, "Dispositivo ZapTV: $dev", 14f, Ui.TEXT_DIM))
        list.addView(Ui.spacer(this, 1, dp(6)))
        val wv = Ui.text(this, "Widevine: leyendo…", 14f, Ui.TEXT_DIM)
        list.addView(wv)
        DrmInfo.async { m -> Log.i("ZapTV-DRM", "Widevine: $m"); wv.text = "Widevine: " + DrmInfo.short(m) }
        if (firstRender) Ui.stagger((0 until list.childCount).map { list.getChildAt(it) }.take(14), dxDp = 0f, dyDp = 10f, stepMs = 25, ms = 160)
    }

    private fun mask(u: String) = if (u.length <= 4) "****" else u.take(3) + "…" + u.takeLast(2)

    private fun field(hint: String, type: Int): EditText {
        val e = EditText(this).apply {
            this.hint = hint; inputType = type; setSingleLine(true); textSize = 20f
            typeface = Ui.font(this@LoginActivity, false) // tras inputType (las contraseñas fuerzan monoespaciada)
            setTextColor(Ui.TEXT); setHintTextColor(Ui.TEXT_DIM)
            setPadding(dp(22), dp(14), dp(22), dp(14))
            background = Ui.rounded(0x22FFFFFF, Ui.PILL)
            imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnFocusChangeListener { v, f -> v.background = Ui.rounded(0x22FFFFFF, Ui.PILL, if (f) Ui.ACCENT else 0, if (f) dp(3) else 0) }
        }
        if (type and InputType.TYPE_TEXT_VARIATION_PASSWORD != 0) e.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        list.addView(e, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })
        return e
    }

    private fun button(title: String, onClick: () -> Unit) {
        val t = Ui.text(this, title, 18f, Ui.TEXT).apply {
            setPadding(dp(26), dp(14), dp(26), dp(14)); isFocusable = true; gravity = Gravity.START or Gravity.CENTER_VERTICAL
            background = Ui.rounded(0x22FFFFFF, Ui.PILL)
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, f ->
                v.background = Ui.rounded(if (f) 0xFFFFFFFF.toInt() else 0x22FFFFFF, Ui.PILL); (v as TextView).setTextColor(if (f) Color.BLACK else Ui.TEXT)
            }
        }
        list.addView(t, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
    }

    private fun setStatus(s: String) { if (::status.isInitialized) status.text = s }

    /** user/pass null = usar las guardadas. Solo se guardan si el login funciona. */
    private fun connect(user: String?, pass: String?) {
        if (busy) return
        if (user != null && (user.isBlank() || pass.isNullOrBlank())) { setStatus("Escribe usuario y contraseña"); return }
        busy = true; setStatus("Conectando con Orange TV…")
        io.execute {
            var ok = false
            val msg = try {
                val api = OrangeApi(this)
                if (user != null && pass != null) { api.login(user, pass); OrangeAccount.save(this, user.trim(), pass) } else api.cookie(forceNew = true)
                api.ensureDevice()
                val ch = api.channels(force = true)
                OrangeAccount.setLastError(this, null); ok = true
                "Sesión iniciada. Dispositivo ZapTV listo. ${ch.values.count { it.ott }} canales OTT en tu cuenta. Ya puedes ver los canales OTT (p. ej. 8 y 9) dentro de ZapTV."
            } catch (e: Exception) {
                Log.w(OrangeApi.TAG, "login: ${e.message}")
                "No se pudo iniciar sesión: ${e.message ?: e.javaClass.simpleName}"
            }
            ui.post { busy = false; if (ok || user == null) render(); setStatus(msg) } // si falla, se conservan los campos escritos
        }
    }
}
