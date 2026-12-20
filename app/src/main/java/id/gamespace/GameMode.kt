package id.gamespace

import android.app.NotificationManager
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.WindowManager

/**
 * Semua efek "mode game". Tiap fitur punya flag sendiri di Prefs, jadi
 * enter/exit aman dipanggil berulang dan nilai asli selalu bisa dipulihkan.
 */
object GameMode {
    private const val GOV_GLOBS =
        "/sys/devices/system/cpu/cpufreq/policy*/scaling_governor " +
            "/sys/devices/system/cpu/cpu[0-9]*/cpufreq/scaling_governor"
    private const val NAV3 = "com.android.internal.systemui.navbar.threebutton"
    private val EDGE_KEYS = listOf("back_gesture_inset_scale_left", "back_gesture_inset_scale_right")
    private val GOV_PATH_RE = Regex("^/sys/devices/system/cpu/[A-Za-z0-9_/]+$")
    private val GOV_NAME_RE = Regex("^[a-z0-9_]+$")

    @Synchronized
    fun enter(c: Context, pkg: String) {
        if (Prefs.bool(c, Prefs.DND, true)) setDnd(c, true)
        if (Prefs.bool(c, Prefs.BOOST, true)) boost(c, pkg, true)
        if (Prefs.bool(c, Prefs.EDGE, true)) lockEdge(c, true)
        if (Prefs.bool(c, Prefs.NAV3, false)) lockNav(c, true)
    }

    @Synchronized
    fun exit(c: Context) {
        setDnd(c, false)
        boost(c, "", false)
        lockEdge(c, false)
        lockNav(c, false)
    }

    // ---------- Do Not Disturb (blokir notifikasi + panggilan, alarm tetap bunyi) ----------

    fun isDndOn(c: Context): Boolean = Prefs.bool(c, "dnd_on")

    fun toggleDnd(c: Context) = setDnd(c, !isDndOn(c))

    @Synchronized
    fun setDnd(c: Context, on: Boolean) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.isNotificationPolicyAccessGranted) return
        val flag = Prefs.bool(c, "dnd_on")
        if (on && !flag) {
            Prefs.setInt(c, "saved_filter", nm.currentInterruptionFilter)
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
            Prefs.setBool(c, "dnd_on", true)
        } else if (!on && flag) {
            var f = Prefs.int(c, "saved_filter", NotificationManager.INTERRUPTION_FILTER_ALL)
            if (f <= 0) f = NotificationManager.INTERRUPTION_FILTER_ALL
            nm.setInterruptionFilter(f)
            Prefs.setBool(c, "dnd_on", false)
        }
    }

    // ---------- Boost performa (root) ----------

    fun cleanRam() {
        RootShell.run("am kill-all; sync; echo 3 > /proc/sys/vm/drop_caches")
    }

    @Synchronized
    fun boost(c: Context, pkg: String, on: Boolean) {
        val flag = Prefs.bool(c, "boost_on")
        if (on && !flag) {
            val saved = RootShell.run(
                "for f in $GOV_GLOBS; do [ -f \$f ] && echo \"\$f \$(cat \$f)\"; done"
            )
            Prefs.setStr(c, "saved_gov", saved)
            Prefs.setStr(c, "saved_pkg", pkg)
            cleanRam()
            RootShell.run("for f in $GOV_GLOBS; do [ -f \$f ] && echo performance > \$f; done")
            if (ID_RE.matches(pkg)) RootShell.run("cmd game mode performance $pkg")
            RootShell.run("cmd power set-fixed-performance-mode-enabled true")
            Prefs.setBool(c, "boost_on", true)
        } else if (!on && flag) {
            Prefs.str(c, "saved_gov")?.lines()?.forEach { line ->
                val p = line.trim().split(" ")
                if (p.size == 2 && GOV_PATH_RE.matches(p[0]) && GOV_NAME_RE.matches(p[1])) {
                    RootShell.run("echo ${p[1]} > ${p[0]}")
                }
            }
            val pkg0 = Prefs.str(c, "saved_pkg")
            if (pkg0 != null && ID_RE.matches(pkg0)) RootShell.run("cmd game mode standard $pkg0")
            RootShell.run("cmd power set-fixed-performance-mode-enabled false")
            Prefs.setBool(c, "boost_on", false)
        }
    }

    // ---------- Kunci gesture ----------

    fun isEdgeLocked(c: Context): Boolean = Prefs.bool(c, "edge_on")

    /** Mengecilkan area swipe-back di tepi layar jadi 0 (gesture navigation). */
    @Synchronized
    fun lockEdge(c: Context, on: Boolean) {
        val flag = Prefs.bool(c, "edge_on")
        if (on && !flag) {
            for (k in EDGE_KEYS) {
                Prefs.setStr(c, "saved_$k", RootShell.run("settings get secure $k"))
                RootShell.run("settings put secure $k 0")
            }
            Prefs.setBool(c, "edge_on", true)
        } else if (!on && flag) {
            for (k in EDGE_KEYS) {
                val v = Prefs.str(c, "saved_$k")
                if (v.isNullOrEmpty() || v == "null") {
                    RootShell.run("settings delete secure $k")
                } else if (Regex("^[0-9.]+$").matches(v)) {
                    RootShell.run("settings put secure $k $v")
                }
            }
            Prefs.setBool(c, "edge_on", false)
        }
    }

    /** Ganti ke navigasi 3 tombol selama main supaya swipe dari bawah/tepi tidak aktif sama sekali. */
    @Synchronized
    fun lockNav(c: Context, on: Boolean) {
        val flag = Prefs.bool(c, "nav_on")
        if (on && !flag) {
            val cur = RootShell.run("cmd overlay list | grep navbar")
                .lines()
                .map { it.trim() }
                .firstOrNull { it.startsWith("[x]") }
                ?.removePrefix("[x]")
                ?.trim()
            if (cur == null || cur == NAV3 || !ID_RE.matches(cur)) return
            Prefs.setStr(c, "saved_nav", cur)
            RootShell.run("cmd overlay enable-exclusive --category $NAV3")
            Prefs.setBool(c, "nav_on", true)
        } else if (!on && flag) {
            val id = Prefs.str(c, "saved_nav")
            if (id != null && ID_RE.matches(id)) {
                RootShell.run("cmd overlay enable-exclusive --category $id")
            }
            Prefs.setBool(c, "nav_on", false)
        }
    }

    // ---------- Jendela mengambang (freeform, root) ----------

    /** Menyalakan dukungan freeform window. Biasanya perlu reboot sekali. */
    fun enableFreeform() {
        RootShell.run(
            "settings put global enable_freeform_support 1; " +
                "settings put global force_resizable_activities 1; " +
                "settings put global freeform_window_management 1"
        )
    }

    /** Laporan singkat dukungan freeform di ROM ini. */
    fun freeformReport(): String {
        fun g(k: String) = RootShell.run("settings get global $k")
        val feat = RootShell.run("pm list features | grep -i freeform")
            .ifEmpty { "(tidak terdaftar)" }
        return "Android ${RootShell.run("getprop ro.build.version.release")}\n" +
            "Fitur sistem: $feat\n" +
            "enable_freeform_support = ${g("enable_freeform_support")}\n" +
            "force_resizable_activities = ${g("force_resizable_activities")}\n" +
            "freeform_window_management = ${g("freeform_window_management")}"
    }

    /** Buka app sebagai jendela freeform, lalu coba atur ukuran/posisinya (best-effort). */
    fun launchFloating(c: Context, pkg: String) {
        if (!ID_RE.matches(pkg)) return
        if (RootShell.run("settings get global enable_freeform_support") != "1") enableFreeform()
        val comp = c.packageManager.getLaunchIntentForPackage(pkg)
            ?.component?.flattenToShortString() ?: return
        RootShell.run("am start -n $comp --windowingMode 5")

        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val bounds = if (Build.VERSION.SDK_INT >= 30) {
            wm.maximumWindowMetrics.bounds
        } else {
            val dm = c.resources.displayMetrics
            Rect(0, 0, dm.widthPixels, dm.heightPixels)
        }
        val w = bounds.width()
        val h = bounds.height()
        val l = (w * 0.50).toInt()
        val t = (h * 0.12).toInt()
        val r = (w * 0.97).toInt()
        val b = (h * 0.88).toInt()

        Thread.sleep(900)
        val dump = RootShell.run("dumpsys activity activities | grep -E 'Task\\{.*$pkg'")
        val id = dump.lines()
            .mapNotNull { Regex("Task\\{[0-9a-f]+ #(\\d+)").find(it)?.groupValues?.get(1) }
            .firstOrNull() ?: return
        RootShell.run("am task resize $id $l,$t,$r,$b")
    }

    // ---------- Screenshot (root) ----------

    fun screenshot() {
        val ts = System.currentTimeMillis()
        RootShell.run(
            "mkdir -p /sdcard/Pictures/GameSpace; screencap -p /sdcard/Pictures/GameSpace/shot_$ts.png"
        )
    }
}
