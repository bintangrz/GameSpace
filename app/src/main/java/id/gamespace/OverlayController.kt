package id.gamespace

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Button
import android.widget.CheckBox
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/**
 * Sidebar ala Game Turbo / Gaming tools: pegangan tipis di tepi kiri, ketuk untuk membuka panel
 * (dock app mengambang + kartu alat game). Semua method publik dipanggil dari main thread.
 */
class OverlayController(private val ctx: Context, private val pkg: String) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())

    private val cCard = Color.rgb(52, 54, 62)
    private val cPanel = Color.argb(240, 30, 32, 38)
    private val cAccent = Color.rgb(222, 38, 30)
    private val cActive = Color.rgb(150, 38, 34)

    private var handleView: View? = null
    private var panel: View? = null
    private var panelShown = false
    private var floatControls: FloatControls? = null
    private var gauge: Gauge? = null
    private var cpuTxt: TextView? = null
    private var cpuFill: View? = null
    private var cpuRest: View? = null
    private var ramTxt: TextView? = null
    private var ramFill: View? = null
    private var ramRest: View? = null
    private val modeViews = mutableListOf<Pair<String, TextView>>()
    private var dndCard: Card? = null
    private var recCard: Card? = null
    private val extraViews = mutableListOf<Pair<Extras.Tile, TileV>>()

    private class Card(val root: LinearLayout, val title: TextView)
    private class TileV(val root: LinearLayout, val icon: TextView, val label: TextView)

    // ---------- gauge FPS bulat ----------

    private inner class Gauge(c: Context) : View(c) {
        var fps: Int? = null
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = ctx.dp(7).toFloat()
        }
        private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = ctx.dp(28).toFloat()
        }
        private val lbl = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            textAlign = Paint.Align.CENTER
            textSize = ctx.dp(11).toFloat()
        }
        private val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(28, 10, 10) }

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(ctx.dp(104), ctx.dp(104))
        }

        override fun onDraw(cv: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val s = ring.strokeWidth
            cv.drawCircle(w / 2, h / 2, w / 2 - s, fillP)
            val r = RectF(s, s, w - s, h - s)
            ring.color = Color.rgb(78, 28, 26)
            cv.drawArc(r, 135f, 270f, false, ring)
            val f = (fps ?: 0).coerceIn(0, 120)
            if (f > 0) {
                ring.color = cAccent
                cv.drawArc(r, 135f, 270f * f / 120f, false, ring)
            }
            cv.drawText(fps?.toString() ?: "-", w / 2, h / 2 + ctx.dp(6), num)
            cv.drawText("FPS", w / 2, h / 2 + ctx.dp(24), lbl)
        }
    }

    // ---------- helper tampilan ----------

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

    private fun paramsTop(w: Int, h: Int, x: Int, y: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            this.x = x
            this.y = y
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

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun text(s: String, sp: Float, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(ctx).apply {
            text = s
            textSize = sp
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun makeBar(color: Int): Triple<LinearLayout, View, View> {
        val fill = View(ctx).apply {
            background = round(color, 3)
            layoutParams = lp(0, LinearLayout.LayoutParams.MATCH_PARENT, 0f)
        }
        val rest = View(ctx).apply { layoutParams = lp(0, LinearLayout.LayoutParams.MATCH_PARENT, 100f) }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = round(Color.rgb(78, 36, 34), 3)
            layoutParams = lp(LinearLayout.LayoutParams.MATCH_PARENT, ctx.dp(5)).apply { topMargin = ctx.dp(3) }
            addView(fill)
            addView(rest)
        }
        return Triple(box, fill, rest)
    }

    private fun setBar(fill: View?, rest: View?, pct: Int) {
        if (fill == null || rest == null) return
        val p = pct.coerceIn(0, 100)
        (fill.layoutParams as LinearLayout.LayoutParams).weight = p.toFloat()
        (rest.layoutParams as LinearLayout.LayoutParams).weight = (100 - p).toFloat()
        fill.requestLayout()
    }

    /** Kartu fitur 2 kolom: judul + keterangan di kiri, ikon di kanan. */
    private fun card(icon: String, title: String, sub: String, onClick: () -> Unit): Card {
        val t = text(title, 12f, Color.WHITE, true)
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(t)
            addView(text(sub, 9f, Color.LTGRAY))
        }
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(10), ctx.dp(8), ctx.dp(10), ctx.dp(8))
            background = round(cCard, 12)
            layoutParams = lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(ctx.dp(3), ctx.dp(3), ctx.dp(3), ctx.dp(3))
            }
            addView(col)
            addView(text(icon, 22f))
            setOnClickListener { onClick() }
        }
        return Card(root, t)
    }

    private fun tile(icon: String, label: String, onClick: () -> Unit): TileV {
        val ic = text(icon, 20f).apply { gravity = Gravity.CENTER }
        val lb = text(label, 9f, Color.LTGRAY).apply {
            gravity = Gravity.CENTER
            maxLines = 2
        }
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(ctx.dp(2), ctx.dp(8), ctx.dp(2), ctx.dp(6))
            layoutParams = lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(ctx.dp(2), ctx.dp(2), ctx.dp(2), ctx.dp(2))
            }
            addView(ic)
            addView(lb)
            setOnClickListener { onClick() }
        }
        return TileV(root, ic, lb)
    }

    private fun rowOf(vararg views: View): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            for (v in views) addView(v)
        }

    private fun spacer() = View(ctx).apply { layoutParams = lp(0, 1, 1f) }

    private fun emoji(id: String) = when (id) {
        "touches" -> "👆"
        "pointer" -> "📍"
        "anim" -> "⚡"
        "mute" -> "🔇"
        "hz" -> "🖥"
        else -> "•"
    }

    private fun setActive(v: View, on: Boolean) {
        v.background = round(if (on) cActive else cCard, 12)
    }

    // ---------- panel ----------

    fun show() {
        val hp = paramsTop(ctx.dp(14), ctx.dp(48), 0, 0)
        val handle = object : View(ctx) {
            private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(195, 240, 240, 240)
                style = Paint.Style.FILL
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val w = width.toFloat()
                val h = height.toFloat()
                val start = w * 0.34f
                val path = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(start, 0f)
                    cubicTo(w, h * 0.16f, w, h * 0.84f, start, h)
                    lineTo(0f, h)
                    close()
                }
                canvas.drawPath(path, pillPaint)
            }
        }
        handle.apply {
            var startRawX = 0f
            var startRawY = 0f
            var startX = 0
            var startY = 0
            var swiped = false
            var dragged = false
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        startRawX = e.rawX
                        startRawY = e.rawY
                        startX = hp.x
                        startY = hp.y
                        swiped = false
                        dragged = false
                        true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - startRawX).toInt()
                        val dy = (e.rawY - startRawY).toInt()
                        // geser dari kiri ke dalam (kanan) = buka panel ala HyperOS
                        if (!dragged && dx > ctx.dp(28) && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                            swiped = true
                            showPanel()
                        } else if (!swiped && kotlin.math.abs(dy) > ctx.dp(4)) {
                            dragged = true
                            hp.y = startY + dy
                            try { wm.updateViewLayout(v, hp) } catch (_: Exception) {}
                        }
                        true
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        if (!swiped && !dragged && e.actionMasked == android.view.MotionEvent.ACTION_UP) v.performClick()
                        true
                    }
                    else -> false
                }
            }
            setOnClickListener { togglePanel() }
        }
        handleView = handle
        wm.addView(handle, hp)

        val dm = ctx.resources.displayMetrics
        val widthDp = dm.widthPixels / dm.density
        val cardW = (minOf(360f, widthDp * 0.82f) * dm.density).toInt()

        // ----- tab 1: Alat game -----
        val g = Gauge(ctx)
        gauge = g
        val (cpuBox, cf, cr) = makeBar(cAccent)
        val (ramBox, rf, rr) = makeBar(cAccent)
        cpuFill = cf; cpuRest = cr; ramFill = rf; ramRest = rr
        cpuTxt = text("CPU  -", 11f, Color.WHITE, true)
        ramTxt = text("Memori  -", 11f, Color.WHITE, true)
        val cpuCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(cpuTxt); addView(cpuBox)
        }
        val ramCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(ramTxt); addView(ramBox)
        }
        val gaugeRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(6), ctx.dp(6))
            background = round(Color.rgb(24, 12, 12), 14)
            addView(cpuCol)
            addView(g.apply { layoutParams = lp(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(ctx.dp(10), 0, ctx.dp(10), 0) } })
            addView(ramCol)
        }

        // Mode Game Mode API (segmented)
        val seg = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = round(cCard, 12)
            layoutParams = lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = ctx.dp(8) }
        }
        modeViews.clear()
        for ((id, label) in listOf("standard" to "Seimbang", "performance" to "Performa", "battery" to "Hemat")) {
            val tv = text(label, 12f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, ctx.dp(8), 0, ctx.dp(8))
                layoutParams = lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    bg {
                        Extras.setGameMode(ctx, pkg, id)
                        main.post { refreshStates() }
                    }
                }
            }
            modeViews.add(id to tv)
            seg.addView(tv)
        }

        // kartu fitur
        val cRam = card("🧹", "Bersihkan RAM", "Bebaskan memori sistem") {
            bg { GameMode.cleanRam(); toast("RAM dibersihkan") }
        }
        dndCard = card("🌙", "Jangan ganggu", "Blokir notifikasi & telepon") {
            bg { GameMode.toggleDnd(ctx); main.post { refreshStates() } }
        }
        recCard = card("🎥", "Rekam layar", "Maks 3 menit") {
            bg {
                if (Extras.isRecording()) {
                    Extras.stopRecord()
                    toast("Rekaman disimpan di Movies/GameSpace")
                } else {
                    Extras.startRecord()
                    toast("Merekam... ketuk lagi untuk berhenti")
                }
                main.post { refreshStates() }
            }
        }

        // kecerahan
        val bright = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(10), ctx.dp(4), ctx.dp(10), ctx.dp(4))
            background = round(cCard, 12)
            layoutParams = lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(ctx.dp(3), ctx.dp(3), ctx.dp(3), ctx.dp(3)) }
            addView(text("☀", 16f))
            addView(SeekBar(ctx).apply {
                max = 254
                progress = 127
                layoutParams = lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                bg { val b = Extras.brightness(); main.post { progress = (b - 1).coerceIn(0, 254) } }
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                        if (fromUser) bg { Extras.setBrightness(ctx, v + 1) }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            })
        }

        val shot = tile("📷", "Screenshot") {
            hidePanel()
            bg {
                Thread.sleep(400)
                GameMode.screenshot()
                toast("Tersimpan di Pictures/GameSpace")
            }
        }
        val diag = tile("🩺", "Diagnostik FPS") {
            hidePanel()
            bg {
                val txt = GameStats.debug(pkg)
                main.post {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("gamespace-fps", txt))
                    Toast.makeText(ctx, "Diagnostik FPS disalin ke clipboard", Toast.LENGTH_LONG).show()
                }
            }
        }
        val close = tile("✖", "Tutup") { hidePanel() }

        val addFloat = tile("＋", "Tambah app", "Pilih freeform saat main") {}

        val tab1 = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(gaugeRow)
            addView(seg)
            addView(cRam.root)
            addView(rowOf(dndCard!!.root, recCard!!.root))
            addView(bright)
            addView(rowOf(shot.root, diag.root, addFloat.root, close.root))
        }

        // ----- tab 2: Lainnya (tile tambahan) -----
        extraViews.clear()
        val extraTiles = Extras.tiles.map { t ->
            val tv = tile(emoji(t.id), t.label) {
                bg {
                    Extras.toggle(ctx, t.id)
                    main.post { refreshStates() }
                }
            }
            extraViews.add(t to tv)
            tv.root
        }
        val tab2 = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            var i = 0
            while (i < extraTiles.size) {
                val chunk = extraTiles.subList(i, minOf(i + 3, extraTiles.size)).toList()
                addView(rowOf(*chunk.toTypedArray()))
                i += 3
            }
        }

        // ----- header tab -----
        val tabA = text("Alat game", 13f, Color.WHITE, true)
        val tabB = text("Lainnya", 13f, Color.GRAY, true)
        fun select(first: Boolean) {
            tab1.visibility = if (first) View.VISIBLE else View.GONE
            tab2.visibility = if (first) View.GONE else View.VISIBLE
            tabA.setTextColor(if (first) Color.WHITE else Color.GRAY)
            tabB.setTextColor(if (first) Color.GRAY else Color.WHITE)
            tabA.background = if (first) round(cCard, 10) else null
            tabB.background = if (first) null else round(cCard, 10)
        }
        for (t in listOf(tabA, tabB)) {
            t.gravity = Gravity.CENTER
            t.setPadding(0, ctx.dp(6), 0, ctx.dp(6))
            t.layoutParams = lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tabA.setOnClickListener { select(true) }
        tabB.setOnClickListener { select(false) }
        select(true)
        val header = rowOf(tabA, tabB).apply {
            layoutParams = lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = ctx.dp(6) }
        }

        // ----- halaman picker: tambah app freeform langsung dari dalam game -----
        val pickerBack = text("← Kembali", 14f, Color.WHITE, true).apply {
            setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(10), ctx.dp(10))
        }
        val pickerRows = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val pickerBody = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(pickerBack)
            addView(pickerRows)
        }
        val pmPicker = ctx.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pickerApps = pmPicker.queryIntentActivities(launcherIntent, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != pkg }
            .mapNotNull { p ->
                val ai = runCatching { pmPicker.getApplicationInfo(p, 0) }.getOrNull() ?: return@mapNotNull null
                Triple(
                    p,
                    pmPicker.getApplicationLabel(ai).toString(),
                    runCatching { pmPicker.getApplicationIcon(p) }.getOrNull()
                )
            }
            .sortedBy { it.second.lowercase() }
        val selected = Prefs.floatApps(ctx).toMutableSet()
        for ((fp, label, icon) in pickerApps) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(6), ctx.dp(4), ctx.dp(6), ctx.dp(4))
                background = round(cCard, 10)
                layoutParams = lp(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = ctx.dp(4) }
            }
            row.addView(ImageView(ctx).apply {
                setImageDrawable(icon)
                layoutParams = lp(ctx.dp(30), ctx.dp(30))
            })
            row.addView(CheckBox(ctx).apply {
                text = label
                isChecked = fp in selected
                setTextColor(Color.WHITE)
                layoutParams = lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = ctx.dp(8) }
                setOnCheckedChangeListener { _, on ->
                    if (on) selected.add(fp) else selected.remove(fp)
                    Prefs.setFloatApps(ctx, selected)
                }
            })
            row.addView(Button(ctx).apply {
                text = "Buka"
                isAllCaps = false
                layoutParams = lp(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener { launchFloat(fp) }
            })
            pickerRows.addView(row)
        }

        fun showHome() {
            header.visibility = View.VISIBLE
            pickerBody.visibility = View.GONE
            select(true)
        }

        fun showPicker() {
            header.visibility = View.GONE
            tab1.visibility = View.GONE
            tab2.visibility = View.GONE
            pickerBody.visibility = View.VISIBLE
        }

        pickerBack.setOnClickListener { showHome() }
        addFloat.root.setOnClickListener { showPicker() }

        val cardBody = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
            addView(header)
            addView(tab1)
            addView(tab2)
            addView(pickerBody)
        }
        val cardView = ScrollView(ctx).apply {
            background = round(cPanel, 16)
            layoutParams = lp(cardW, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(cardBody)
        }

        // ----- dock app mengambang (kiri) -----
        val dock = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ctx.dp(6), ctx.dp(8), ctx.dp(6), ctx.dp(8))
            background = round(cPanel, 16)
            layoutParams = lp(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { rightMargin = ctx.dp(6); gravity = Gravity.CENTER_VERTICAL }
        }
        val pm = ctx.packageManager
        val floatApps = Prefs.floatApps(ctx).filter { it != pkg }.mapNotNull { fp ->
            val ai = runCatching { pm.getApplicationInfo(fp, 0) }.getOrNull() ?: return@mapNotNull null
            Triple(fp, pm.getApplicationLabel(ai).toString(), runCatching { pm.getApplicationIcon(fp) }.getOrNull())
        }.sortedBy { it.second.lowercase() }.take(7)
        if (floatApps.isEmpty()) {
            dock.addView(text("＋", 22f).apply {
                gravity = Gravity.CENTER
                setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
                setOnClickListener { showPicker() }
            })
        } else {
            for ((fp, _, icon) in floatApps) {
                dock.addView(ImageView(ctx).apply {
                    setImageDrawable(icon)
                    layoutParams = lp(ctx.dp(40), ctx.dp(40)).apply { setMargins(0, ctx.dp(4), 0, ctx.dp(4)) }
                    setOnClickListener {
                        hidePanel()
                        launchFloat(fp)
                    }
                })
            }
        }

        panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(dock)
            addView(cardView)
        }
    }

    private fun launchFloat(fp: String) {
        bg {
            val res = GameMode.launchFloating(ctx, fp)
            main.post {
                floatControls?.hide()
                floatControls = null
                val id = res.taskId
                if (id != null && Prefs.bool(ctx, "ctrl_bar", true)) {
                    floatControls = FloatControls(ctx, fp, id, res.bounds).also { it.show() }
                }
            }
            if (res.message != "ok") toast(res.message)
        }
    }

    /** Segarkan tampilan status tombol dari preferensi (cepat) dan status rekam (root). */
    private fun refreshStates() {
        val mode = Extras.gameMode(ctx, pkg)
        for ((id, tv) in modeViews) {
            tv.background = if (id == mode) round(cAccent, 12) else null
        }
        dndCard?.let { setActive(it.root, GameMode.isDndOn(ctx)) }
        for ((t, v) in extraViews) {
            setActive(v.root, Extras.isOn(ctx, t.id))
        }
        bg {
            val r = Extras.isRecording()
            main.post {
                recCard?.let {
                    setActive(it.root, r)
                    it.title.text = if (r) "Berhenti rekam" else "Rekam layar"
                }
            }
        }
    }

    private fun togglePanel() {
        if (panelShown) hidePanel() else showPanel()
    }

    private fun showPanel() {
        val p = panel ?: return
        if (panelShown) return
        refreshStates()
        try {
            wm.addView(p, paramsTop(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, 0, ctx.dp(56)))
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

    /** Menerima teks dari GameStats.read ("FPS x\nCPU ..\nBAT ..\nRAM free / total MB"). */
    fun setText(s: String) {
        val fps = Regex("FPS\\s+(\\d+)").find(s)?.groupValues?.get(1)?.toIntOrNull()
        gauge?.fps = fps
        gauge?.invalidate()
        val cpu = Regex("CPU\\s+(\\d+)").find(s)?.groupValues?.get(1)?.toIntOrNull()
        cpuTxt?.text = if (cpu != null) "CPU  $cpu°C" else "CPU  -"
        setBar(cpuFill, cpuRest, if (cpu != null) (cpu - 30) * 100 / 60 else 0)
        val m = Regex("RAM\\s+(\\d+)\\s*/\\s*(\\d+)").find(s)
        if (m != null) {
            val free = m.groupValues[1].toLong()
            val total = m.groupValues[2].toLong().coerceAtLeast(1L)
            val usedPct = ((total - free) * 100 / total).toInt()
            ramTxt?.text = "Memori  $usedPct%"
            setBar(ramFill, ramRest, usedPct)
        }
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
