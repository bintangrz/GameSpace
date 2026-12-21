package id.gamespace

import android.content.Context

/**
 * Tile tambahan ala Game Space Axion/Lunaris. Semua perubahan disimpan nilai lamanya
 * dan dikembalikan oleh [restoreAll] saat keluar dari mode game.
 * Jangan dipanggil dari main thread (memakai root).
 */
object Extras {
    private val KEY_RE = Regex("^[a-z0-9_]+$")
    private val PKG_RE = Regex("^[A-Za-z0-9_.]+$")

    private fun sk(k: String) = "ex_saved_$k"

    /** Ubah satu setting, simpan nilai lama sekali saja. */
    private fun put(c: Context, ns: String, key: String, value: String) {
        if (!KEY_RE.matches(key) || !Regex("^[A-Za-z0-9._]+$").matches(value)) return
        val saved = sk("$ns.$key")
        if (Prefs.str(c, saved) == null) {
            Prefs.setStr(c, saved, RootShell.run("settings get $ns $key").trim().ifEmpty { "null" })
        }
        RootShell.run("settings put $ns $key $value")
    }

    private fun restoreSetting(c: Context, ns: String, key: String) {
        val old = Prefs.str(c, sk("$ns.$key")) ?: return
        if (old == "null" || !Regex("^[A-Za-z0-9._]+$").matches(old)) {
            RootShell.run("settings delete $ns $key")
        } else {
            RootShell.run("settings put $ns $key $old")
        }
        Prefs.setStr(c, sk("$ns.$key"), null)
    }

    // ---------- toggle ----------

    class Tile(val id: String, val label: String)

    val tiles = listOf(
        Tile("touches", "Tampilkan sentuhan"),
        Tile("pointer", "Lokasi pointer"),
        Tile("anim", "Animasi cepat"),
        Tile("mute", "Senyapkan media"),
        Tile("hz", "Kunci refresh rate")
    )

    fun isOn(c: Context, id: String) = Prefs.bool(c, "ex_$id")

    fun label(c: Context, t: Tile) = (if (isOn(c, t.id)) "● " else "○ ") + t.label

    fun toggle(c: Context, id: String): Boolean {
        val on = !isOn(c, id)
        set(c, id, on)
        return on
    }

    fun set(c: Context, id: String, on: Boolean) {
        Prefs.setBool(c, "ex_$id", on)
        when (id) {
            "touches" -> if (on) put(c, "system", "show_touches", "1") else restoreSetting(c, "system", "show_touches")
            "pointer" -> if (on) put(c, "system", "pointer_location", "1") else restoreSetting(c, "system", "pointer_location")
            "anim" -> for (k in listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")) {
                if (on) put(c, "global", k, "0.5") else restoreSetting(c, "global", k)
            }
            "mute" -> {
                if (on) {
                    if (Prefs.str(c, sk("mute")) == null) {
                        val v = RootShell.run("cmd media_session volume --stream 3 --get")
                        Regex("volume is (\\d+)").find(v)?.groupValues?.get(1)
                            ?.let { Prefs.setStr(c, sk("mute"), it) }
                    }
                    RootShell.run("cmd media_session volume --stream 3 --set 0")
                } else {
                    val old = Prefs.str(c, sk("mute"))
                    if (old != null && old.all { it.isDigit() }) {
                        RootShell.run("cmd media_session volume --stream 3 --set $old")
                    }
                    Prefs.setStr(c, sk("mute"), null)
                }
            }
            "hz" -> if (on) {
                put(c, "system", "min_refresh_rate", "120.0")
                put(c, "system", "peak_refresh_rate", "120.0")
            } else {
                restoreSetting(c, "system", "min_refresh_rate")
                restoreSetting(c, "system", "peak_refresh_rate")
            }
        }
    }

    // ---------- kecerahan ----------

    fun brightness(): Int = RootShell.run("settings get system screen_brightness").trim().toIntOrNull() ?: 128

    fun setBrightness(c: Context, v: Int) {
        val n = v.coerceIn(1, 255)
        if (Prefs.str(c, sk("brightness")) == null) {
            Prefs.setStr(c, sk("brightness"), brightness().toString())
            Prefs.setStr(
                c, sk("brightness_mode"),
                RootShell.run("settings get system screen_brightness_mode").trim().ifEmpty { "1" }
            )
        }
        RootShell.run("settings put system screen_brightness_mode 0; settings put system screen_brightness $n")
    }

    private fun restoreBrightness(c: Context) {
        val b = Prefs.str(c, sk("brightness")) ?: return
        val m = Prefs.str(c, sk("brightness_mode")) ?: "1"
        if (b.all { it.isDigit() } && m.all { it.isDigit() }) {
            RootShell.run("settings put system screen_brightness $b; settings put system screen_brightness_mode $m")
        }
        Prefs.setStr(c, sk("brightness"), null)
        Prefs.setStr(c, sk("brightness_mode"), null)
    }

    // ---------- Game Mode API (preset per game) ----------

    val modes = listOf("standard" to "Standar", "performance" to "Performa", "battery" to "Hemat baterai")

    fun gameMode(c: Context, pkg: String): String = Prefs.str(c, "gm_$pkg") ?: "standard"

    fun setGameMode(c: Context, pkg: String, mode: String) {
        if (!PKG_RE.matches(pkg) || modes.none { it.first == mode }) return
        Prefs.setStr(c, "gm_$pkg", mode)
        Prefs.setStr(c, "gm_active", pkg)
        RootShell.run("cmd game mode $mode $pkg")
    }

    fun cycleGameMode(c: Context, pkg: String): String {
        val cur = gameMode(c, pkg)
        val next = modes[(modes.indexOfFirst { it.first == cur } + 1) % modes.size].first
        setGameMode(c, pkg, next)
        return next
    }

    fun modeLabel(id: String) = modes.firstOrNull { it.first == id }?.second ?: id

    // ---------- perekam layar (root screenrecord) ----------

    fun isRecording(): Boolean = RootShell.run("pidof screenrecord").trim().isNotEmpty()

    fun startRecord(): String {
        val ts = System.currentTimeMillis()
        val f = "/sdcard/Movies/GameSpace/rec_$ts.mp4"
        RootShell.run(
            "mkdir -p /sdcard/Movies/GameSpace; " +
                "nohup screenrecord --bit-rate 12000000 --time-limit 180 $f >/dev/null 2>&1 &"
        )
        return f
    }

    fun stopRecord() {
        RootShell.run("pkill -2 screenrecord")
    }

    // ---------- pulihkan ----------

    fun restoreAll(c: Context) {
        for (t in tiles) if (isOn(c, t.id)) set(c, t.id, false)
        restoreBrightness(c)
        // kembalikan mode game sistem ke Standar setelah keluar game
        Prefs.str(c, "gm_active")?.let {
            if (PKG_RE.matches(it)) RootShell.run("cmd game mode standard $it")
            Prefs.setStr(c, "gm_active", null)
        }
        if (isRecording()) stopRecord()
    }
}
