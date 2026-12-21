package id.gamespace

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/**
 * Sidebar ala Game Turbo: pegangan tipis di tepi kiri, ketuk untuk membuka panel.
 * Semua method publik dipanggil dari main thread.
 */
class OverlayController(private val ctx: Context, private val pkg: String) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())

    private var handleView: View? = null
    private var panel: View? = null
    private val tileViews = mutableListOf<Pair<Extras.Tile, TextView>>()
    private var modeBtn: TextView? = null
    private var recBtn: TextView? = null
    private var panelShown = false
    private var stats: TextView? = null
    private var gestureBtn: TextView? = null
    private var dndBtn: TextView? = null
    private var floatControls: FloatControls? = null

    private fun params(w: Int, h: Int, x: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            this.x = x
        }

    private fun round(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = ctx.dp(radiusDp).toFloat()
        }

    private fun bg(block: () -> Unit) {
        Thread {
            try {
                block()
            } catch (e: Exception) {
                // abaikan, overlay tidak boleh membuat service crash
            }
        }.start()
    }

    private fun toast(msg: String) {
        main.post { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() }
    }

    private fun chip(label: String, onClick: (TextView) -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(ctx.dp(8), ctx.dp(5), ctx.dp(8), ctx.dp(5))
            background = round(Color.rgb(58, 62, 82), 8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ctx.dp(4) }
            setOnClickListener { onClick(this) }
        }

    private fun dndLabel() = if (GameMode.isDndOn(ctx)) "DND: ON" else "DND: OFF"
    private fun gestureLabel() = if (GameMode.isEdgeLocked(ctx)) "Gesture: TERKUNCI" else "Gesture: BEBAS"

    fun show() {
        val handle = View(ctx).apply {
            background = round(Color.argb(150, 255, 255, 255), 6)
            setOnClickListener { togglePanel() }
        }
        handleView = handle
        wm.addView(handle, params(ctx.dp(12), ctx.dp(96), 0))

        val p = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
            background = round(Color.argb(235, 20, 22, 30), 14)
        }
        val st = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            text = "FPS  -\nMemuat..."
        }
        stats = st
        p.addView(st)

        dndBtn = chip(dndLabel()) { v ->
            bg {
                GameMode.toggleDnd(ctx)
                main.post { v.text = dndLabel() }
            }
        }
        gestureBtn = chip(gestureLabel()) { v ->
            bg {
                val lock = !GameMode.isEdgeLocked(ctx)
                GameMode.lockEdge(ctx, lock)
                if (Prefs.bool(ctx, Prefs.NAV3, true)) {
                    val ok = GameMode.lockNav(ctx, lock)
                    if (!ok) toast("Gagal ganti navigasi. Tekan Pulihkan di Game Space bila perlu")
                }
                main.post { v.text = gestureLabel() }
            }
        }
        p.addView(dndBtn)
        p.addView(gestureBtn)
        // Preset Game Mode API (Standar / Performa / Hemat baterai)
        modeBtn = chip("Mode: " + Extras.modeLabel(Extras.gameMode(ctx, pkg))) { v ->
            bg {
                val m = Extras.cycleGameMode(ctx, pkg)
                main.post { v.text = "Mode: " + Extras.modeLabel(m) }
            }
        }
        p.addView(modeBtn)

        // Kecerahan
        p.addView(TextView(ctx).apply {
            text = "Kecerahan"
            setTextColor(Color.LTGRAY)
            textSize = 11f
            setPadding(0, ctx.dp(6), 0, 0)
        })
        p.addView(SeekBar(ctx).apply {
            max = 254
            progress = 127
            bg { val b = Extras.brightness(); main.post { progress = (b - 1).coerceIn(0, 254) } }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                    if (fromUser) bg { Extras.setBrightness(ctx, v + 1) }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })

        // Tile tambahan
        tileViews.clear()
        for (t in Extras.tiles) {
            val v = chip(Extras.label(ctx, t)) { tv ->
                bg {
                    Extras.toggle(ctx, t.id)
                    main.post { tv.text = Extras.label(ctx, t) }
                }
            }
            tileViews.add(t to v)
            p.addView(v)
        }

        // Perekam layar
        recBtn = chip("● Rekam layar") { v ->
            bg {
                if (Extras.isRecording()) {
                    Extras.stopRecord()
                    toast("Rekaman disimpan di Movies/GameSpace")
                    main.post { v.text = "● Rekam layar" }
                } else {
                    Extras.startRecord()
                    toast("Merekam (maks 3 menit). Ketuk lagi untuk berhenti")
                    main.post { v.text = "■ Berhenti rekam" }
                }
            }
        }
        p.addView(recBtn)

        // Daftar app jendela mengambang (dipilih di layar utama Game Space)
        val floatBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val pm = ctx.packageManager
        val floatApps = Prefs.floatApps(ctx).mapNotNull { fp ->
            val ai = runCatching { pm.getApplicationInfo(fp, 0) }.getOrNull() ?: return@mapNotNull null
            fp to pm.getApplicationLabel(ai).toString()
        }.sortedBy { it.second.lowercase() }
        if (floatApps.isEmpty()) {
            floatBox.addView(TextView(ctx).apply {
                text = "Belum ada app.\nAtur di Game Space."
                setTextColor(Color.LTGRAY)
                textSize = 11f
                setPadding(0, ctx.dp(6), 0, 0)
            })
        } else {
            for ((fp, label) in floatApps) {
                floatBox.addView(chip(label) {
                    hidePanel()
                    bg {
                        val res = GameMode.launchFloating(ctx, fp)
                        main.post {
                            floatControls?.hide()
                            floatControls = null
                            val id = res.taskId
                            if (id != null) {
                                floatControls = FloatControls(ctx, fp, id, res.bounds).also { it.show() }
                            }
                        }
                        if (res.message != "ok") toast(res.message)
                    }
                })
            }
        }
        p.addView(chip("Jendela mengambang") {
            floatBox.visibility = if (floatBox.visibility == View.GONE) View.VISIBLE else View.GONE
        })
        p.addView(floatBox)
        p.addView(chip("Bersihkan RAM") {
            bg {
                GameMode.cleanRam()
                toast("RAM dibersihkan")
            }
        })
        p.addView(chip("Screenshot") {
            hidePanel()
            bg {
                Thread.sleep(400)
                GameMode.screenshot()
                toast("Tersimpan di Pictures/GameSpace")
            }
        })
        p.addView(chip("Diagnostik FPS") {
            hidePanel()
            bg {
                val txt = GameStats.debug(pkg)
                main.post {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("gamespace-fps", txt))
                    Toast.makeText(ctx, "Diagnostik FPS disalin ke clipboard", Toast.LENGTH_LONG).show()
                }
            }
        })
        p.addView(chip("Tutup") { hidePanel() })
        panel = ScrollView(ctx).apply { addView(p) }
    }

    private fun togglePanel() {
        if (panelShown) hidePanel() else showPanel()
    }

    private fun showPanel() {
        val p = panel ?: return
        if (panelShown) return
        dndBtn?.text = dndLabel()
        gestureBtn?.text = gestureLabel()
        for ((t, v) in tileViews) v.text = Extras.label(ctx, t)
        bg { val r = Extras.isRecording(); main.post { recBtn?.text = if (r) "■ Berhenti rekam" else "● Rekam layar" } }
        try {
            val maxH = (ctx.resources.displayMetrics.heightPixels * 0.85).toInt()
            wm.addView(p, params(ctx.dp(190), maxH, ctx.dp(18)))
            panelShown = true
        } catch (e: Exception) {
        }
    }

    private fun hidePanel() {
        val p = panel ?: return
        if (!panelShown) return
        try {
            wm.removeView(p)
        } catch (e: Exception) {
        }
        panelShown = false
    }

    fun setText(s: String) {
        stats?.text = s
    }

    fun hide() {
        floatControls?.hide()
        floatControls = null
        hidePanel()
        try {
            handleView?.let { wm.removeView(it) }
        } catch (e: Exception) {
        }
        handleView = null
    }
}
