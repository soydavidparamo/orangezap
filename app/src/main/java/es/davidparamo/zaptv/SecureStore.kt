package es.davidparamo.zaptv

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifrado local con una clave AES-256-GCM del Android Keystore (no exportable). Se usa para el usuario, la contraseña
 * y la cookie de sesión de Orange TV. Nada de esto sale del aparato salvo hacia la API de Orange al iniciar sesión.
 */
object SecureStore {
    private const val ALIAS = "zaptv_orange_account"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return g.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    fun decrypt(s: String?): String? {
        if (s.isNullOrBlank()) return null
        return try {
            val (iv, ct) = s.split(':', limit = 2)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(c.doFinal(Base64.decode(ct, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (_: Exception) { null }
    }
}

/** Cuenta de Orange TV de ZapTV: credenciales cifradas, cookie de sesión cifrada y el dispositivo PROPIO de ZapTV. */
object OrangeAccount {
    private fun sp(c: Context) = c.getSharedPreferences("orange_account", Context.MODE_PRIVATE)

    /** Solo para las capturas JVM (en layoutlib las preferencias no se pueden escribir). */
    internal var testConfigured: Boolean? = null
    fun configured(c: Context) = testConfigured ?: (sp(c).contains("user") && sp(c).contains("pass"))
    fun user(c: Context) = SecureStore.decrypt(sp(c).getString("user", null))
    fun pass(c: Context) = SecureStore.decrypt(sp(c).getString("pass", null))
    fun save(c: Context, user: String, pass: String) =
        sp(c).edit().putString("user", SecureStore.encrypt(user)).putString("pass", SecureStore.encrypt(pass)).apply()

    /** Borra credenciales y sesión. El número de serie del dispositivo ZapTV se conserva para no registrar otro. */
    fun logout(c: Context) = sp(c).edit().remove("user").remove("pass").remove("cookie").remove("cookieAt").remove("profile").apply()

    fun cookie(c: Context, maxAgeMs: Long): String? {
        val at = sp(c).getLong("cookieAt", 0)
        if (System.currentTimeMillis() - at > maxAgeMs) return null
        return SecureStore.decrypt(sp(c).getString("cookie", null))
    }
    fun setCookie(c: Context, v: String?) {
        if (v == null) sp(c).edit().remove("cookie").remove("cookieAt").apply()
        else sp(c).edit().putString("cookie", SecureStore.encrypt(v)).putLong("cookieAt", System.currentTimeMillis()).apply()
    }

    fun profile(c: Context) = sp(c).getString("profile", null)
    fun setProfile(c: Context, v: String) = sp(c).edit().putString("profile", v).apply()

    /**
     * Serie del dispositivo PROPIO de ZapTV (tipo SmartTV_Android, formato "OTVATV" + 64 hex como el addon).
     * Se genera una sola vez y se guarda. Nunca se usa el DID/MAC/HouseholdID del decodificador.
     */
    fun serial(c: Context): String {
        sp(c).getString("serial", null)?.let { return it }
        val r = java.security.SecureRandom()
        val hex = "0123456789ABCDEF"
        val s = "OTVATV" + (1..64).map { hex[r.nextInt(16)] }.joinToString("")
        sp(c).edit().putString("serial", s).apply()
        return s
    }
    fun hasSerial(c: Context) = sp(c).contains("serial")
    fun deviceRegistered(c: Context) = sp(c).getBoolean("registered", false)
    fun setDeviceRegistered(c: Context, v: Boolean) = sp(c).edit().putBoolean("registered", v).apply()

    fun lastError(c: Context) = sp(c).getString("lastError", null)
    fun setLastError(c: Context, v: String?) = sp(c).edit().putString("lastError", v).apply()
}
