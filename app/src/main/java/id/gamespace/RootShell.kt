package id.gamespace

import java.io.BufferedReader
import java.io.BufferedWriter

/** Satu sesi `su` yang dipakai ulang supaya tidak spawn proses root tiap perintah. */
class RootSession {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private var counter = 0L

    @Synchronized
    private fun ensure(): Boolean {
        val p = process
        if (p != null) {
            try {
                p.exitValue() // sudah mati
            } catch (e: IllegalThreadStateException) {
                return true // masih hidup
            }
            process = null
        }
        return try {
            val np = ProcessBuilder("su").redirectErrorStream(true).start()
            process = np
            writer = np.outputStream.bufferedWriter()
            reader = np.inputStream.bufferedReader()
            true
        } catch (e: Exception) {
            false
        }
    }

    @Synchronized
    fun run(cmd: String): String {
        if (!ensure()) return ""
        val w = writer ?: return ""
        val r = reader ?: return ""
        val marker = "__GS_END_${++counter}__"
        return try {
            w.write(cmd)
            w.write("\necho $marker\n")
            w.flush()
            val sb = StringBuilder()
            while (true) {
                val line = r.readLine() ?: break
                val idx = line.indexOf(marker)
                if (idx >= 0) {
                    if (idx > 0) sb.append(line, 0, idx).append('\n')
                    break
                }
                sb.append(line).append('\n')
            }
            sb.toString().trim()
        } catch (e: Exception) {
            process?.destroy()
            process = null
            ""
        }
    }

}

/**
 * Dua sesi terpisah: [run] untuk aksi pengguna (cepat), [runStats] untuk polling statistik
 * yang berat (FPS, suhu), supaya klik tombol tidak antre di belakang dumpsys.
 * Jangan dipanggil dari main thread.
 */
object RootShell {
    private val actions = RootSession()
    private val stats = RootSession()

    fun run(cmd: String): String = actions.run(cmd)
    fun runStats(cmd: String): String = stats.run(cmd)
    fun isRoot(): Boolean = run("id -u") == "0"
}
