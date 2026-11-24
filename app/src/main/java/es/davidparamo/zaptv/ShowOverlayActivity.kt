package es.davidparamo.zaptv

import android.app.Activity
import android.os.Bundle

/**
 * Punto de entrada sin interfaz: muestra/oculta la barra y se cierra al instante (Theme.NoDisplay).
 * Sirve para asignar la barra a un botón (otros lanzadores/atajos) y para pruebas por adb:
 *   adb shell am start -n es.davidparamo.zaptv/.ShowOverlayActivity
 */
class ShowOverlayActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OverlayController.toggle(this)
        finish()
    }
}
