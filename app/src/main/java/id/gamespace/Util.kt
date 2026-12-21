package id.gamespace

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

val ID_RE = Regex("[A-Za-z0-9._]+")

/**
 * Ukuran layar asli saat ini (sesuai rotasi). resources.displayMetrics milik Service bisa
 * mengembalikan ukuran portrait walau layar sedang landscape.
 */
@Suppress("DEPRECATION")
fun Context.realMetrics(): DisplayMetrics {
    val dm = DisplayMetrics()
    try {
        val d = (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
        d.getRealMetrics(dm)
    } catch (e: Exception) {
        dm.setTo(resources.displayMetrics)
    }
    return dm
}
