package id.gamespace

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** Statistik untuk overlay. Memakai root, jadi panggil dari background thread. */
object GameStats {
    private var layer: String? = null
    private var layerPkg: String? = null
    private var fpsFails = 0

    fun read(c: Context, pkg: String): String {
        val bi = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = bi?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bi?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (lvl >= 0 && scale > 0) lvl * 100 / scale else -1
        val batTemp = (bi?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0

        val mi = ActivityManager.MemoryInfo()
        (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        val freeMb = mi.availMem / 1048576
        val totalMb = mi.totalMem / 1048576

        val cpu = cpuTemp()
        val cpuS = if (cpu > 0) "${cpu.toInt()}°C" else "-"
        val batPct = if (pct >= 0) "$pct%" else "-"
        val batT = String.format("%.1f", batTemp)
        return "FPS  ${fps(pkg)}\n" +
            "CPU  $cpuS\n" +
            "BAT  $batPct  $batT°C\n" +
            "RAM  $freeMb / $totalMb MB"
    }

    private fun cpuTemp(): Double {
        val out = RootShell.run("cat /sys/class/thermal/thermal_zone*/temp 2>/dev/null")
        var max = 0.0
        for (l in out.lines()) {
            val v = l.trim().toDoubleOrNull() ?: continue
            val t = if (v > 1000) v / 1000.0 else v
            if (t in 20.0..120.0 && t > max) max = t
        }
        return max
    }

    /** FPS dari SurfaceFlinger. Best-effort: di sebagian ROM/Android versi baru bisa kosong. */
    private fun fps(pkg: String): String {
        if (!ID_RE.matches(pkg)) return "-"
        if (layer == null || layerPkg != pkg) {
            val lines = RootShell.run("dumpsys SurfaceFlinger --list | grep $pkg")
                .lines().map { it.trim() }.filter { it.isNotEmpty() }
            layer = lines.firstOrNull { it.contains("SurfaceView") } ?: lines.firstOrNull()
            layerPkg = pkg
            fpsFails = 0
        }
        val l = layer ?: return "-"
        val out = RootShell.run("dumpsys SurfaceFlinger --latency '${l.replace("'", "")}'")
        val times = out.lines().drop(1).mapNotNull { row ->
            val p = row.trim().split(Regex("\\s+"))
            if (p.size < 3) null else p[1].toLongOrNull()
        }.filter { it > 0L && it != Long.MAX_VALUE }.sorted()

        if (times.size < 2) {
            if (++fpsFails >= 3) layer = null // cari layer lagi
            return "-"
        }
        val last = times.last()
        val recent = times.filter { it >= last - 1_000_000_000L }
        if (recent.size < 2) return "0"
        val span = (recent.last() - recent.first()).coerceAtLeast(1L)
        val f = (recent.size - 1) * 1_000_000_000.0 / span
        return "%.0f".format(f)
    }
}
