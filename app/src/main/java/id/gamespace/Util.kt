package id.gamespace

import android.content.Context

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

val ID_RE = Regex("[A-Za-z0-9._]+")
