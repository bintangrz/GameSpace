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
    private var lastScanAt = 0L
    private var lastScanFailed = false
    private var lastFpsAt = 0L
    private var lastFpsStr = "-"
    private var lastFpsPkg: String? = null
    private var lastTempAt = 0L
    private var lastTemp = 0.0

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

        val nowMs = System.currentTimeMillis()
        if (nowMs - lastTempAt >= 5000) { // suhu cukup dicek tiap 5 detik
            lastTemp = cpuTemp()
            lastTempAt = nowMs
        }
        val cpu = lastTemp
        val cpuS = if (cpu > 0) "${cpu.toInt()}°C" else "-"
        val batPct = if (pct >= 0) "$pct%" else "-"
        val batT = String.format("%.1f", batTemp)
        return "FPS  ${fps(pkg)}\n" +
            "CPU  $cpuS\n" +
            "BAT  $batPct  $batT°C\n" +
            "RAM  $freeMb / $totalMb MB"
    }

    private fun cpuTemp(): Double {
        val out = RootShell.runStats("cat /sys/class/thermal/thermal_zone*/temp 2>/dev/null")
        var max = 0.0
        for (l in out.lines()) {
            val v = l.trim().toDoubleOrNull() ?: continue
            val t = if (v > 1000) v / 1000.0 else v
            if (t in 20.0..120.0 && t > max) max = t
        }
        return max
    }

    /** Layer milik game, yang paling mungkin berisi frame game (SurfaceView/BLAST lebih dulu). */
    private val RLS_RE = Regex("^RequestedLayerState\\{(.+?)(?: parentId=| relativeParentId=| z=|\\}$)")

    /** Android 17 mencetak "RequestedLayerState{NAMA parentId=..}"; NAMA (termasuk awalan hash) dipakai apa adanya. */
    private fun layerName(line: String): String {
        val m = RLS_RE.find(line) ?: return line
        return m.groupValues[1].trim()
    }

    private fun candidates(pkg: String): List<String> {
        val names = RootShell.runStats("dumpsys SurfaceFlinger --list | grep -F $pkg")
            .lines().map { it.trim() }
            .filter { it.isNotEmpty() && !it.contains("Background for") }
            .map { layerName(it) }
            .filter {
                !it.startsWith("ActivityRecord") && !it.startsWith("Bounds for") &&
                    !it.startsWith("VRI-") && !it.contains("InputSink")
            }
            .distinct()
        // nama asli memuat hash + "#id"; coba beberapa variasi, mulai dari yang utuh
        val all = names.flatMap { n ->
            val noId = n.replace(Regex("#\\d+$"), "")
            val noHash = n.replace(Regex("^[0-9a-f]{5,8} "), "")
            val bare = noId.replace(Regex("^[0-9a-f]{5,8} "), "")
            listOf(n, noId, noHash, bare)
        }.distinct()
        return all.sortedBy { l ->
            when {
                l.contains("SurfaceView[") && l.contains("BLAST") -> 0
                l.contains("SurfaceView[") -> 1
                l.contains("BLAST") -> 2
                else -> 3
            }
        }
    }

    private fun frameTimes(layer: String): List<Long> {
        val out = RootShell.runStats("dumpsys SurfaceFlinger --latency '${layer.replace("'", "")}'")
        return out.lines().drop(1).mapNotNull { row ->
            val p = row.trim().split(Regex("\\s+"))
            if (p.size < 3) return@mapNotNull null
            for (i in intArrayOf(1, 2, 0)) {
                val v = p[i].toLongOrNull()
                if (v != null && v > 0L && v != Long.MAX_VALUE) return@mapNotNull v
            }
            null
        }.sorted()
    }

    private fun calc(times: List<Long>): Double? {
        if (times.size < 2) return null
        val last = times.last()
        val recent = times.filter { it >= last - 1_000_000_000L }
        if (recent.size < 2) return 0.0
        val span = (recent.last() - recent.first()).coerceAtLeast(1L)
        return (recent.size - 1) * 1_000_000_000.0 / span
    }

    /** FPS dari SurfaceFlinger. Bila gagal, tampilkan alasan singkat supaya mudah dilaporkan. */
    private fun fps(pkg: String): String {
        val nowMs = System.currentTimeMillis()
        if (lastFpsPkg == pkg && nowMs - lastFpsAt < 2000) return lastFpsStr // sampel tiap 2 detik
        lastFpsPkg = pkg
        lastFpsAt = nowMs
        lastFpsStr = fpsCompute(pkg)
        return lastFpsStr
    }

    private fun fpsCompute(pkg: String): String {
        if (!ID_RE.matches(pkg)) return "-"
        if (layerPkg != pkg) {
            layer = null
            layerPkg = pkg
            fpsFails = 0
            lastScanFailed = false
            tsLast.clear()
        }
        if (layer == null) {
            // pindai ulang paling cepat tiap 6 detik bila belum ada layer yang memberi frame
            val nowMs = System.currentTimeMillis()
            if (lastScanFailed && nowMs - lastScanAt < 6000) return fallbackFps("wait")
            lastScanAt = nowMs
            val cands = candidates(pkg)
            if (cands.isEmpty()) {
                lastScanFailed = true
                return fallbackFps("no layer")
            }
            // berhenti di kandidat pertama yang punya data frame (biasanya SurfaceView BLAST)
            var found: String? = null
            for (c in cands.take(10)) {
                if (frameTimes(c).size >= 2) {
                    found = c
                    break
                }
            }
            if (found == null) {
                lastScanFailed = true
                return fallbackFps("no data")
            }
            lastScanFailed = false
            layer = found
        }
        val l = layer ?: return fallbackFps("no layer")
        val f = calc(frameTimes(l))
        if (f == null) {
            if (++fpsFails >= 3) layer = null // cari layer lagi
            return fallbackFps("no data")
        }
        fpsFails = 0
        return String.format("%.0f", f)
    }

    private val tsLast = HashMap<String, Pair<Long, Long>>() // nama layer -> (totalFrames, waktu ns)
    private var tsEnabled = false

    /** Ambil totalFrames per layer milik [pkg] dari TimeStats SurfaceFlinger. */
    private fun timeStats(pkg: String): Map<String, Long> {
        if (!tsEnabled) {
            RootShell.runStats("dumpsys SurfaceFlinger --timestats -enable")
            tsEnabled = true
        }
        val out = RootShell.runStats("dumpsys SurfaceFlinger --timestats -dump -maxlayers 60 | grep -F -A3 '$pkg'")
        val res = LinkedHashMap<String, Long>()
        var cur: String? = null
        for (raw in out.lines()) {
            val l = raw.trim()
            if (l.startsWith("layerName")) {
                cur = l.substringAfter("=").trim()
            } else if (l.startsWith("totalFrames") && cur != null) {
                val n = l.substringAfter("=").trim().toLongOrNull()
                if (n != null && cur.contains(pkg)) res[cur] = n
                cur = null
            }
        }
        return res
    }

    /** Cadangan: selisih totalFrames TimeStats per layer game. */
    private fun fallbackFps(reason: String): String {
        val pkg = layerPkg ?: return "- ($reason)"
        val now = System.nanoTime()
        var best = -1.0
        for ((name, n) in timeStats(pkg)) {
            val prev = tsLast[name]
            tsLast[name] = n to now
            if (prev != null && now > prev.second && n >= prev.first) {
                val f = (n - prev.first) * 1_000_000_000.0 / (now - prev.second)
                if (f <= 240.0 && f > best) best = f
            }
        }
        return if (best >= 0) String.format("%.0f", best) else "- ($reason)"
    }

    /** Teks diagnostik FPS untuk dilaporkan (disalin ke clipboard lewat overlay). */
    fun debug(pkg: String): String {
        if (!ID_RE.matches(pkg)) return "pkg tidak valid"
        val sb = StringBuilder()
        sb.append("pkg=$pkg\n")
        sb.append("android=${RootShell.runStats("getprop ro.build.version.release")} ")
        sb.append("sdk=${RootShell.runStats("getprop ro.build.version.sdk")}\n")
        sb.append("id=${RootShell.runStats("id")}\n")
        sb.append("--- layers (grep pkg) ---\n")
        sb.append(RootShell.runStats("dumpsys SurfaceFlinger --list | grep -F $pkg")).append('\n')
        for (cand in candidates(pkg).take(6)) {
            val name = cand.replace("'", "")
            sb.append("--- latency $name ---\n")
            sb.append(RootShell.runStats("dumpsys SurfaceFlinger --latency '$name' | head -6")).append('\n')
        }
        sb.append("--- timestats ---\n")
        RootShell.runStats("dumpsys SurfaceFlinger --timestats -enable")
        sb.append(RootShell.runStats("dumpsys SurfaceFlinger --timestats -dump -maxlayers 60 | grep -E -A3 'layerName.*$pkg' | tail -40")).append('\n')
        sb.append("--- timestats global ---\n")
        sb.append(RootShell.runStats("dumpsys SurfaceFlinger --timestats -dump -maxlayers 1 | head -12")).append('\n')
        sb.append("--- first layers ---\n")
        sb.append(RootShell.runStats("dumpsys SurfaceFlinger --list | head -12"))
        return sb.toString()
    }
}
