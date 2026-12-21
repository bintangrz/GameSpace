package id.gamespace

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.provider.Settings

/**
 * Memantau app yang sedang di depan. Begitu game dari library terbuka -> masuk mode game
 * (DND, boost, kunci gesture, overlay). Keluar otomatis ~3 detik setelah game ditinggalkan.
 */
class GameMonitorService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var overlay: OverlayController? = null
    private var currentGame: String? = null
    private var fg: String? = null
    private var lastQuery = 0L
    private var outCount = 0

    private val tick = object : Runnable {
        override fun run() {
            val inGame = currentGame != null
            val pm = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            // Layar mati & tidak sedang main: tidak perlu cek apa-apa (hemat baterai/panas).
            if (inGame || pm.isInteractive) {
                try {
                    poll()
                } catch (e: Exception) {
                    // jangan sampai loop berhenti
                }
            }
            // Di dalam game: 1 dtk (FPS/statistik). Di luar game: 2,5 dtk, hanya cek app depan.
            handler.postDelayed(this, if (currentGame != null) 1000L else 2500L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("gamespace")
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Game Space (latar)", NotificationManager.IMPORTANCE_MIN)
        )
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("Game Space aktif")
            .setContentText("Menunggu game dibuka")
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
        thread = HandlerThread("gs-monitor").also { it.start() }
        handler = Handler(thread.looper)
        // Izin + sembunyikan notifikasi lewat root, sekali tiap service mulai (tanpa setelan manual).
        handler.post { autoSetup() }
        // Pulihkan sisa pengaturan bila service sebelumnya mati saat mode game aktif.
        handler.post { GameMode.exit(applicationContext) }
        handler.post(tick)
    }

    private fun autoSetup() {
        val p = packageName
        RootShell.run(
            "appops set $p GET_USAGE_STATS allow; " +
                "appops set $p SYSTEM_ALERT_WINDOW allow; " +
                "cmd notification allow_dnd $p; " +
                "dumpsys deviceidle whitelist +$p; " +
                // Notifikasi ditolak -> status bar bersih. Service foreground tetap jalan.
                "appops set $p POST_NOTIFICATION deny"
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    @Suppress("DEPRECATION")
    private fun poll() {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val from = if (lastQuery == 0L) now - 10 * 60_000L else lastQuery - 2_000L
        val ev = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> fg = e.packageName
                UsageEvents.Event.MOVE_TO_BACKGROUND -> if (e.packageName == fg) fg = null
            }
        }
        lastQuery = now

        val games = Prefs.games(this)
        val f = fg
        val cur = currentGame
        if (cur == null) {
            if (f != null && f in games) enterGame(f)
        } else {
            if (f == cur) {
                outCount = 0
            } else if (f == null || f in IGNORE ||
                f in Prefs.floatApps(this)
            ) {
                // shade notifikasi / layar mati: tetap di mode game
            } else if (++outCount >= 3) {
                leaveGame()
            }
        }

        val g = currentGame
        if (g != null) {
            val ov = overlay
            if (ov != null) {
                val s = GameStats.read(this, g)
                main.post { ov.setText(s) }
            }
        }
    }

    private fun enterGame(pkg: String) {
        GameMode.enter(this, pkg)
        currentGame = pkg
        outCount = 0
        if (Prefs.bool(this, Prefs.OVERLAY, true) && Settings.canDrawOverlays(this)) {
            main.post {
                try {
                    overlay = OverlayController(this, pkg).also { it.show() }
                } catch (e: Exception) {
                    overlay = null
                }
            }
        }
    }

    private fun leaveGame() {
        currentGame = null
        outCount = 0
        main.post {
            overlay?.hide()
            overlay = null
        }
        GameMode.exit(this)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        main.post {
            overlay?.hide()
            overlay = null
        }
        val ctx = applicationContext
        // Pulihkan pengaturan walau service dimatikan saat game masih jalan.
        thread.quitSafely()
        Thread { GameMode.exit(ctx) }.start()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "gamespace_min"
        private val IGNORE = setOf("com.android.systemui")

        fun start(c: Context) {
            c.startForegroundService(Intent(c, GameMonitorService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, GameMonitorService::class.java))
        }
    }
}
