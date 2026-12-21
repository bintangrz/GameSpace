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
        if (Prefs.bool(c, Prefs.NAV3, true)) lockNav(c, true)
        Extras.setGameMode(c, pkg, Extras.gameMode(c, pkg))
    }

    @Synchronized
    fun exit(c: Context) {
        setDnd(c, false)
        boost(c, "", false)
        lockEdge(c, false)
        lockNav(c, false)
        Extras.restoreAll(c)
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
            Prefs.setStr(c, "saved_pkg", pkg)
            cleanRam()
            // gunakan game mode sistem (lebih aman/tidak memaksa CPU max seperti governor performance)
            if (ID_RE.matches(pkg)) RootShell.run("cmd game mode performance $pkg")
            Prefs.setBool(c, "boost_on", true)
        } else if (!on && flag) {
            // pulihkan sisa state lama (kalau versi sebelumnya sempat menyimpan governor/fixed-perf)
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

    private fun mergeImmersiveNav(current: String): String {
        val cur = if (current.isEmpty() || current == "null") "" else current.trim()
        if (cur.contains("immersive.navigation")) return cur
        return if (cur.isEmpty()) "immersive.navigation=*" else "$cur,immersive.navigation=*"
    }

    /** Kunci gesture total: matikan swipe-back tepi + sembunyikan nav bar (blok back/home/recents). */
    @Synchronized
    fun lockEdge(c: Context, on: Boolean) {
        val flag = Prefs.bool(c, "edge_on")
        if (on && !flag) {
            for (k in EDGE_KEYS) {
                Prefs.setStr(c, "saved_$k", RootShell.run("settings get secure $k"))
                RootShell.run("settings put secure $k 0")
            }
            // sembunyikan navigation bar agar home/back/recents tidak bisa dipicu
            val pc = RootShell.run("settings get global policy_control").trim()
            Prefs.setStr(c, "saved_policy_control", pc)
            val merged = mergeImmersiveNav(pc)
            RootShell.run("settings put global policy_control '$merged'")
            // setting khusus ROM Lunaris/Axion (dipakai GameSpace Lunaris) - aman di ROM lain
            RootShell.run("settings put secure ax_gaming_gesture_lock 1")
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
            val pc = Prefs.str(c, "saved_policy_control")
            if (pc.isNullOrEmpty() || pc == "null") {
                RootShell.run("settings delete global policy_control")
            } else {
                val safe = pc.replace(Regex("[^a-zA-Z0-9_.,:=*\\-]"), "")
                if (safe.isEmpty()) RootShell.run("settings delete global policy_control")
                else RootShell.run("settings put global policy_control '$safe'")
            }
            // kembalikan setting Lunaris/Axion
            RootShell.run("settings put secure ax_gaming_gesture_lock 0")
            Prefs.setBool(c, "edge_on", false)
        }
    }

    private const val NAV_GESTURAL = "com.android.internal.systemui.navbar.gestural"
    private const val NAV_2BTN = "com.android.internal.systemui.navbar.twobutton"

    /** Mode navigasi: "0" = 3 tombol, "1" = 2 tombol, "2" = gesture. */
    fun navMode(): String = RootShell.run("settings get secure navigation_mode").trim()

    /** Navigasi yang sedang aktif (nama overlay), atau "?" bila tidak terbaca. */
    fun currentNav(): String =
        RootShell.run("cmd overlay list | grep navbar").lines()
            .map { it.trim() }
            .firstOrNull { it.startsWith("[x]") }
            ?.removePrefix("[x]")?.trim() ?: "?"


    private fun navIdForMode(mode: String): String = when (mode.trim()) {
        "0" -> NAV3
        "1" -> NAV_2BTN
        else -> NAV_GESTURAL
    }

    private fun navIdsForMode(mode: String): List<String> = when (mode.trim()) {
        "0" -> listOf(NAV3, "com.android.internal.systemui.navbar.three_button")
        "1" -> listOf(NAV_2BTN)
        else -> listOf(NAV_GESTURAL)
    }

    /** Aktifkan overlay navigasi [id]; coba beberapa format perintah dan cek hasilnya. */
    private fun setNav(id: String): Boolean {
        val want = when (id) {
            NAV3, "com.android.internal.systemui.navbar.three_button" -> "0"
            NAV_2BTN -> "1"
            else -> "2"
        }
        val ids = when (want) {
            "0" -> listOf(id, NAV3, "com.android.internal.systemui.navbar.three_button").distinct()
            "1" -> listOf(id, NAV_2BTN).distinct()
            else -> listOf(id, NAV_GESTURAL).distinct()
        }
        // paksa juga navigation_mode langsung (lebih keras daripada overlay saja)
        RootShell.run("settings put secure navigation_mode $want")
        for (target in ids) {
            val cmds = listOf(
                "cmd overlay enable-exclusive --category $target",
                "cmd overlay enable-exclusive --user 0 --category $target",
                "cmd overlay enable --user 0 $target",
                "cmd overlay set-priority $target highest"
            )
            for (cmd in cmds) {
                RootShell.run(cmd)
                for (i in 0 until 3) {
                    Thread.sleep(250)
                    val curMode = navMode()
                    val curNav = currentNav()
                    if (curMode == want || ids.any { curNav == it }) return true
                }
            }
        }
        // fallback: set mode lagi lalu cek
        RootShell.run("settings put secure navigation_mode $want")
        Thread.sleep(300)
        return navMode() == want
    }

    /**
     * Pindah ke navigasi 3 tombol selama main: tombol home/recents tersembunyi di game layar penuh,
     * jadi swipe tidak sengaja tidak bisa keluar dari game. Mengembalikan false bila gagal berpindah.
     */
    @Synchronized
    fun lockNav(c: Context, on: Boolean): Boolean {
        val flag = Prefs.bool(c, "nav_on")
        if (on && !flag) {
            val before = navMode().trim()
            Prefs.setStr(c, "saved_nav_mode", before)
            // Hormati mode gesture user: jangan paksa pindah ke 3 tombol.
            // Kunci gesture ditangani lockEdge() (inset 0 + immersive nav + ax_gaming_gesture_lock + blocker bawah).
            if (before == "2" || before == "1") {
                Prefs.setBool(c, "nav_on", true)
                return true
            }
            if (before != "0") Prefs.setStr(c, "saved_nav", navIdForMode(before))
            val ok = setNav(NAV3)
            // anggap terkunci jika mode benar-benar 3 tombol, meski overlay name beda
            val locked = ok || navMode().trim() == "0"
            if (locked) Prefs.setBool(c, "nav_on", true)
            return locked
        } else if (!on && flag) {
            val savedMode = Prefs.str(c, "saved_nav_mode")?.trim()
            val saved = Prefs.str(c, "saved_nav")
            val target = when {
                savedMode == "0" -> NAV3
                saved != null && ID_RE.matches(saved) -> saved
                savedMode == "1" -> NAV_2BTN
                else -> NAV_GESTURAL
            }
            val ok = setNav(target)
            val restored = ok || navMode().trim() != "0" || savedMode == "0"
            if (restored) Prefs.setBool(c, "nav_on", false)
            return restored
        }
        return true
    }

    /** Tombol darurat: kembalikan navigasi gesture apa pun kondisinya. */
    @Synchronized
    fun forceGestureNav(c: Context): String {
        setNav(NAV_GESTURAL)
        Prefs.setBool(c, "nav_on", false)
        return currentNav()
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
    fun freeformReport(c: Context): String {
        fun g(k: String) = RootShell.run("settings get global $k")
        val feat = RootShell.run("pm list features | grep -i freeform")
            .ifEmpty { "(tidak terdaftar)" }
        val lmo = if (hasLMOFreeform(c)) "terpasang (com.libremobileos.freeform)" else "tidak terpasang"
        return "Android ${RootShell.run("getprop ro.build.version.release")}\n" +
            "LMOFreeform: $lmo\n" +
            "Fitur sistem: $feat\n" +
            "enable_freeform_support = ${g("enable_freeform_support")}\n" +
            "force_resizable_activities = ${g("force_resizable_activities")}\n" +
            "freeform_window_management = ${g("freeform_window_management")}"
    }

    class FloatResult(val taskId: Int?, val bounds: Rect, val message: String)

    private class TaskInfo(val id: Int, val bounds: Rect?, val visible: Boolean?)

    fun screenBounds(c: Context): Rect {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) {
            Rect(wm.maximumWindowMetrics.bounds)
        } else {
            val dm = c.resources.displayMetrics
            Rect(0, 0, dm.widthPixels, dm.heightPixels)
        }
    }

    /** Cari task milik [pkg] di dumpsys: id, ukuran jendela, dan apakah terlihat. */
    private fun findTask(pkg: String): TaskInfo? {
        val lines = RootShell.run("dumpsys activity activities").lines()
        val re = Regex("Task\\{[0-9a-f]+ #(\\d+)[^}]*:" + Regex.escape(pkg))
        val boundsA = Regex("bounds=\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]")
        val boundsB = Regex("mBounds=Rect\\((\\d+), (\\d+) - (\\d+), (\\d+)\\)")
        var pick = -1
        var pickId = 0
        for ((i, l) in lines.withIndex()) {
            val m = re.find(l) ?: continue
            if (pick < 0 || (l.contains("freeform") && !lines[pick].contains("freeform"))) {
                pick = i
                pickId = m.groupValues[1].toInt()
            }
        }
        if (pick < 0) return null
        var rect: Rect? = null
        for (j in pick until minOf(lines.size, pick + 30)) {
            val m = boundsA.find(lines[j]) ?: boundsB.find(lines[j]) ?: continue
            val r = Rect(
                m.groupValues[1].toInt(), m.groupValues[2].toInt(),
                m.groupValues[3].toInt(), m.groupValues[4].toInt()
            )
            if (r.width() > 0 && r.height() > 0) {
                rect = r
                break
            }
        }
        val line = lines[pick]
        val vis = when {
            line.contains("visible=true") -> true
            line.contains("visible=false") -> false
            else -> null
        }
        return TaskInfo(pickId, rect, vis)
    }

    /** Atur ukuran/posisi task. Mencoba dua format argumen `am task resize`. */
    fun resizeTask(id: Int, r: Rect): Boolean {
        fun bad(o: String) = o.contains("Exception", true) || o.contains("Error", true) ||
            o.contains("usage", true) || o.contains("Unknown", true)
        var out = RootShell.run("am task resize $id ${r.left} ${r.top} ${r.right} ${r.bottom} 2>&1")
        if (bad(out)) {
            out = RootShell.run("am task resize $id ${r.left},${r.top},${r.right},${r.bottom} 2>&1")
        }
        return !bad(out)
    }

    /** Kirim BACK ke jendela itu. True bila jendela sudah tidak terlihat. */
    fun closeTask(pkg: String, id: Int): Boolean {
        RootShell.run("am task focus $id 2>&1; input keyevent 4")
        Thread.sleep(700)
        val t = findTask(pkg)
        return t == null || t.visible == false
    }

    fun forceClose(pkg: String) {
        if (ID_RE.matches(pkg)) RootShell.run("am force-stop $pkg")
    }

    private fun hasLMOFreeform(c: Context): Boolean = try {
        c.packageManager.getPackageInfo("com.libremobileos.freeform", 0)
        true
    } catch (_: Exception) {
        false
    }

    private fun launchViaLMOFreeform(pkg: String, comp: String): Boolean {
        val slash = comp.indexOf('/')
        val p = if (slash >= 0) comp.substring(0, slash) else pkg
        var a = if (slash >= 0) comp.substring(slash + 1) else comp
        if (a.startsWith(".")) a = p + a
        val out = RootShell.run(
            "am broadcast -a com.libremobileos.freeform.START_FREEFORM " +
                "-n com.libremobileos.freeform/.receiver.StartFreeformReceiver " +
                "--es packageName $p --es activityName $a --ei userId 0 2>&1"
        )
        return out.contains("Broadcast completed", true) &&
            !out.contains("Error", true) && !out.contains("Exception", true)
    }

    /** Buka app sebagai jendela freeform, atur ukurannya, dan kembalikan task id + ukuran aktual. */
    fun launchFloating(c: Context, pkg: String): FloatResult {
        val s = screenBounds(c)
        val w = s.width()
        val h = s.height()
        // sisakan ruang untuk status bar + bar kontrol kita di atas jendela, dan pill navigasi di bawah
        val sbId = c.resources.getIdentifier("status_bar_height", "dimen", "android")
        val sb = if (sbId > 0) c.resources.getDimensionPixelSize(sbId) else c.dp(28)
        val topSafe = sb + c.dp(46) // 40dp bar kontrol di atas jendela
        // dekor bawaan (caption) digambar DI ATAS batas task, bar bawah di bawahnya
        val want = if (w >= h) {
            Rect((w * 0.58).toInt(), topSafe, (w * 0.98).toInt(), h - c.dp(56))
        } else {
            Rect((w * 0.08).toInt(), topSafe, (w * 0.92).toInt(), (h * 0.70).toInt())
        }
        if (!ID_RE.matches(pkg)) return FloatResult(null, want, "Nama paket tidak valid")
        val comp = c.packageManager.getLaunchIntentForPackage(pkg)
            ?.component?.flattenToShortString()
            ?: return FloatResult(null, want, "App tidak bisa dibuka")

        // Utamakan LMOFreeform bila terpasang (freeform bawaan LMO, lebih stabil di ROM yang mendukungnya).
        if (hasLMOFreeform(c)) {
            if (launchViaLMOFreeform(pkg, comp)) return FloatResult(null, want, "ok")
            // bila gagal, lanjut ke metode freeform bawaan Android
        }

        if (RootShell.run("settings get global enable_freeform_support") != "1") enableFreeform()
        val out = RootShell.run("am start -n $comp --windowingMode 5 2>&1")
        if (out.contains("Error", true) || out.contains("Exception", true)) {
            return FloatResult(null, want, "Gagal membuka: " + out.lines().last().take(80))
        }
        var info: TaskInfo? = null
        for (i in 0 until 8) {
            Thread.sleep(500)
            info = findTask(pkg)
            if (info != null) break
        }
        val t = info ?: return FloatResult(
            null, want, "Jendela terbuka, tapi task tidak ditemukan (tanpa tombol kontrol)"
        )
        val ok = resizeTask(t.id, want)
        Thread.sleep(300)
        val real = findTask(pkg)?.bounds
        return FloatResult(
            t.id,
            real ?: want,
            if (ok) "ok" else "Jendela terbuka, ukuran tidak bisa diatur"
        )
    }

    // ---------- Screenshot (root) ----------

    fun screenshot() {
        val ts = System.currentTimeMillis()
        RootShell.run(
            "mkdir -p /sdcard/Pictures/GameSpace; screencap -p /sdcard/Pictures/GameSpace/shot_$ts.png"
        )
    }

    /** Laporan untuk debugging freeform: mode task, batas, dan setting terkait. */
    fun freeformDebug(): String {
        val sb = StringBuilder()
        sb.append("android=").append(RootShell.run("getprop ro.build.version.release")).append('\n')
        sb.append("--- settings ---\n")
        sb.append(RootShell.run("settings list global | grep -iE 'freeform|desktop|caption'")).append('\n')
        sb.append("--- tasks freeform ---\n")
        sb.append(RootShell.run("dumpsys activity activities | grep -A16 'mode=freeform' | head -70")).append('\n')
        sb.append("--- window decor ---\n")
        sb.append(RootShell.run("dumpsys window | grep -iE 'caption|desktop|freeform' | head -30")).append('\n')
        sb.append("--- props ---\n")
        sb.append(RootShell.run("getprop | grep -iE 'desktop|freeform'"))
        return sb.toString()
    }
}
