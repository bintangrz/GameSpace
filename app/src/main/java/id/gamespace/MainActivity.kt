package id.gamespace

import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private class AppItem(val label: String, val pkg: String)

    private val apps = ArrayList<AppItem>()
    private lateinit var adapter: AppAdapter
    private lateinit var status: TextView
    @Volatile private var rootState: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val lv = ListView(this)
        lv.addHeaderView(buildHeader(), null, false)
        adapter = AppAdapter()
        lv.adapter = adapter
        setContentView(lv)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (Prefs.bool(this, Prefs.ENABLED)) GameMonitorService.start(this)
        Thread { loadApps() }.start()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        Thread {
            rootState = RootShell.isRoot()
            runOnUiThread { refreshStatus() }
        }.start()
    }

    // ---------- Header ----------

    private fun buildHeader(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(8))
        }
        root.addView(TextView(this).apply {
            text = "Game Space"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
        })
        status = TextView(this).apply {
            textSize = 13f
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(status)

        root.addView(button("Beri izin otomatis (root)") {
            Thread {
                val p = packageName
                RootShell.run(
                    "appops set $p GET_USAGE_STATS allow; " +
                        "appops set $p SYSTEM_ALERT_WINDOW allow; " +
                        "cmd notification allow_dnd $p; " +
                        "pm grant $p android.permission.POST_NOTIFICATIONS; " +
                        "dumpsys deviceidle whitelist +$p"
                )
                runOnUiThread {
                    toast("Selesai. Cek status di atas.")
                    refreshStatus()
                }
            }.start()
        })
        root.addView(button("Izin manual: overlay") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        })
        root.addView(button("Izin manual: akses penggunaan") {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        })
        root.addView(button("Izin manual: Jangan Ganggu") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        })

        root.addView(section("Pengaturan"))
        root.addView(switchRow("Game Space aktif (service)", Prefs.ENABLED, false) { on ->
            if (on) GameMonitorService.start(this) else GameMonitorService.stop(this)
        })
        root.addView(switchRow("Jangan Ganggu: blokir notifikasi & panggilan", Prefs.DND, true) { on ->
            if (!on) Thread { GameMode.setDnd(this, false) }.start()
        })
        root.addView(switchRow("Boost performa (bersihkan RAM, governor)", Prefs.BOOST, true) { on ->
            if (!on) Thread { GameMode.boost(this, "", false) }.start()
        })
        root.addView(switchRow("Sidebar overlay saat main", Prefs.OVERLAY, true))
        root.addView(switchRow("Tampilkan FPS di pill saat panel tertutup", "pill_fps", true))

        root.addView(section("Jendela mengambang"))
        root.addView(button("Pilih app jendela mengambang") { pickFloatApps() })
        root.addView(switchRow("Bar kontrol Game Space + pegangan sudut (matikan bila jendela sudah punya tombol bawaan)", "ctrl_bar", true))
        root.addView(button("Aktifkan dukungan freeform (perlu reboot)") {
            Thread {
                GameMode.enableFreeform()
                runOnUiThread { toast("Selesai. Reboot HP agar berlaku.") }
            }.start()
        })

        root.addView(button("Cek & tes freeform") {
            Thread {
                val rep = GameMode.freeformReport(this)
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("Status freeform")
                        .setMessage(rep + "\n\nTekan Tes untuk membuka Pengaturan sebagai jendela mengambang.")
                        .setPositiveButton("Tes") { _, _ ->
                            Thread { GameMode.launchFloating(this, "com.android.settings") }.start()
                        }
                        .setNegativeButton("Tutup", null)
                        .show()
                }
            }.start()
        })

        root.addView(button("Pulihkan pengaturan (reset mode game)") {
            Thread {
                GameMode.exit(this)
                runOnUiThread { toast("Dipulihkan") }
            }.start()
        })
        root.addView(button("Diagnostik freeform (salin ke clipboard)") {
            Thread {
                val txt = GameMode.freeformDebug()
                runOnUiThread {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("gamespace-ff", txt))
                    toast("Disalin. Tempel ke chat")
                }
            }.start()
        })
        root.addView(button("Sembunyikan notifikasi Game Space") {
            startActivity(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, GameMonitorService.CHANNEL)
            )
            toast("Matikan saluran 'Game Space (latar)'. Service tetap jalan")
        })

        root.addView(section("Library game (centang = masuk mode game otomatis)"))
        return root
    }

    private fun section(t: String) = TextView(this).apply {
        text = t
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(18), 0, dp(6))
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun switchRow(
        label: String,
        key: String,
        def: Boolean,
        onChange: ((Boolean) -> Unit)? = null
    ) = Switch(this).apply {
        text = label
        setPadding(0, dp(8), 0, dp(8))
        isChecked = Prefs.bool(this@MainActivity, key, def)
        setOnCheckedChangeListener { _, on ->
            Prefs.setBool(this@MainActivity, key, on)
            onChange?.invoke(on)
        }
    }

    private fun pickFloatApps() {
        if (apps.isEmpty()) {
            toast("Daftar app belum siap, coba lagi sebentar")
            return
        }
        val sorted = apps.sortedBy { it.label.lowercase() }
        val cur = Prefs.floatApps(this).toMutableSet()
        val labels = Array(sorted.size) { sorted[it].label }
        val checked = BooleanArray(sorted.size) { sorted[it].pkg in cur }
        AlertDialog.Builder(this)
            .setTitle("App jendela mengambang")
            .setMultiChoiceItems(labels, checked) { _, i, on ->
                if (on) cur.add(sorted[i].pkg) else cur.remove(sorted[i].pkg)
            }
            .setPositiveButton("Simpan") { _, _ -> Prefs.setFloatApps(this, cur) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun toast(m: String) =Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    // ---------- Status izin ----------

    private fun refreshStatus() {
        fun mark(ok: Boolean?) = when (ok) {
            true -> "OK"
            false -> "BELUM"
            null -> "..."
        }
        val ops = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val usage = ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName
        ) == AppOpsManager.MODE_ALLOWED
        val dnd = getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        status.text = "Root: ${mark(rootState)}\n" +
            "Overlay: ${mark(Settings.canDrawOverlays(this))}\n" +
            "Akses penggunaan: ${mark(usage)}\n" +
            "Akses Jangan Ganggu: ${mark(dnd)}\n" +
            "Mode pasang: ${installMode()}\n" +
            "WRITE_SECURE_SETTINGS: ${mark(checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED)}"
    }

    /** Tunjukkan apakah app terpasang sebagai app biasa atau system/priv-app (modul KSU). */
    private fun installMode(): String {
        val ai = applicationInfo
        val dir = ai.sourceDir ?: "?"
        val sys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val upd = (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        val kind = when {
            sys && dir.contains("/priv-app/") -> "SYSTEM priv-app (modul aktif)"
            sys -> "system app (bukan priv-app)"
            else -> "app biasa (modul belum terpakai)"
        }
        return kind + (if (upd) " [update di /data menimpa versi system]" else "") + "\n  $dir"
    }

    // ---------- Library game ----------

    private fun loadApps() {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pkgs = pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != packageName }

        if (!Prefs.bool(this, Prefs.GAMES_INIT)) {
            for (p in pkgs) {
                val ai = runCatching { pm.getApplicationInfo(p, 0) }.getOrNull() ?: continue
                @Suppress("DEPRECATION")
                val isGame = ai.category == ApplicationInfo.CATEGORY_GAME ||
                    (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                if (isGame) Prefs.setGame(this, p, true)
            }
            Prefs.setBool(this, Prefs.GAMES_INIT, true)
        }

        val sel = Prefs.games(this)
        val items = pkgs.mapNotNull { p ->
            val ai = runCatching { pm.getApplicationInfo(p, 0) }.getOrNull() ?: return@mapNotNull null
            AppItem(pm.getApplicationLabel(ai).toString(), p)
        }.sortedWith(compareBy({ it.pkg !in sel }, { it.label.lowercase() }))

        runOnUiThread {
            apps.clear()
            apps.addAll(items)
            adapter.notifyDataSetChanged()
        }
    }

    private inner class AppAdapter : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(position: Int): Any = apps[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val a = apps[position]
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(6), dp(12), dp(6))
            }
            row.addView(ImageView(this@MainActivity).apply {
                setImageDrawable(runCatching { packageManager.getApplicationIcon(a.pkg) }.getOrNull())
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            })
            row.addView(CheckBox(this@MainActivity).apply {
                text = a.label
                isChecked = a.pkg in Prefs.games(this@MainActivity)
                setOnCheckedChangeListener { _, on -> Prefs.setGame(this@MainActivity, a.pkg, on) }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(8) }
            })
            row.addView(Button(this@MainActivity).apply {
                text = "Main"
                isAllCaps = false
                setOnClickListener {
                    if (Prefs.bool(this@MainActivity, Prefs.ENABLED)) {
                        GameMonitorService.start(this@MainActivity)
                    }
                    packageManager.getLaunchIntentForPackage(a.pkg)?.let { startActivity(it) }
                }
            })
            return row
        }
    }
}
