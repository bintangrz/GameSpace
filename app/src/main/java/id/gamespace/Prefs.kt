package id.gamespace

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val ENABLED = "enabled"
    const val DND = "opt_dnd"
    const val BOOST = "opt_boost"
    const val OVERLAY = "opt_overlay"
    const val GAMES_INIT = "games_init"
    private const val GAMES = "games"

    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("gamespace", Context.MODE_PRIVATE)

    /** Service pemantau game: AKTIF secara default, tidak perlu disetel manual. */
    fun enabled(c: Context): Boolean = bool(c, ENABLED, true)

    fun bool(c: Context, k: String, def: Boolean = false): Boolean = sp(c).getBoolean(k, def)
    fun setBool(c: Context, k: String, v: Boolean) = sp(c).edit().putBoolean(k, v).apply()

    fun int(c: Context, k: String, def: Int): Int = sp(c).getInt(k, def)
    fun setInt(c: Context, k: String, v: Int) = sp(c).edit().putInt(k, v).apply()

    fun str(c: Context, k: String): String? = sp(c).getString(k, null)
    fun setStr(c: Context, k: String, v: String?) = sp(c).edit().putString(k, v).apply()

    fun games(c: Context): Set<String> = sp(c).getStringSet(GAMES, emptySet())!!.toSet()

    fun floatApps(c: Context): Set<String> =
        sp(c).getStringSet("float_apps", emptySet())!!.toSet()

    fun setFloatApps(c: Context, s: Set<String>) =
        sp(c).edit().putStringSet("float_apps", s.toSet()).apply()

    fun setGame(c: Context, pkg: String, on: Boolean) {
        val s = games(c).toMutableSet()
        if (on) s.add(pkg) else s.remove(pkg)
        sp(c).edit().putStringSet(GAMES, s).apply()
    }
}
