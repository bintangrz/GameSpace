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

    private val cCard = Color.argb(235, 58, 60, 68)
    private val cPanel = Color.argb(240, 26, 28, 34)
    private val cAccent = Color.rgb(222, 38, 30)
    private val cActive = Color.rgb(150, 38, 34)

    private var handleView: View? = null
    private var panel: View? = null
    private var panelShown = false
    private var floatControls: FloatControls? = null
    private var gauge: Gauge? = null
    private var pillFps: Int? = null
    private var onBack: (() -> Unit)? = null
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
    private class TileV(val root: LinearLayout, val icon: View, val label: TextView)
    private var rebuildDockFn: (() -> Unit)? = null

    /** ScrollView yang tingginya dibatasi, supaya panel tidak melebihi layar di landscape. */
    private class MaxHeightScroll(c: Context, private val limit: () -> Int) : ScrollView(c) {
        override fun onMeasure(w: Int, h: Int) {
            // batas dihitung ULANG tiap ukur (rotasi layar bisa berubah setelah overlay dibuat)
            super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(limit().coerceAtLeast(200), View.MeasureSpec.AT_MOST))
        }
    }

    private var cardScrollRef: ScrollView? = null
    private var cardWidthUpdate: (() -> Unit)? = null

    // ---------- ikon garis (tanpa emoji) ----------

    private inner class IconView(c: Context, private val kind: String) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 1.8f
            color = Color.WHITE
        }

        override fun onDraw(cv: Canvas) {
            val s = minOf(width, height) / 24f
            cv.save()
            cv.translate((width - 24 * s) / 2f, (height - 24 * s) / 2f)
            cv.scale(s, s)
            p.style = Paint.Style.STROKE
            when (kind) {
                "shot" -> {
                    cv.drawRoundRect(RectF(3f, 7f, 21f, 19f), 2.5f, 2.5f, p)
                    cv.drawCircle(12f, 13f, 3.2f, p)
                    val pa = Path()
                    pa.moveTo(8f, 7f); pa.lineTo(9.5f, 5f); pa.lineTo(14.5f, 5f); pa.lineTo(16f, 7f)
                    cv.drawPath(pa, p)
                }
                "rec" -> {
                    cv.drawCircle(12f, 12f, 8.5f, p)
                    p.style = Paint.Style.FILL
                    cv.drawCircle(12f, 12f, 4f, p)
                }
                "dnd" -> {
                    cv.drawCircle(12f, 12f, 8.5f, p)
                    cv.drawLine(7.5f, 12f, 16.5f, 12f, p)
                }
                "clean" -> {
                    cv.drawRoundRect(RectF(6f, 6f, 18f, 18f), 2f, 2f, p)
                    cv.drawRect(RectF(10f, 10f, 14f, 14f), p)
                    for (x in floatArrayOf(9f, 12f, 15f)) {
                        cv.drawLine(x, 3f, x, 6f, p); cv.drawLine(x, 18f, x, 21f, p)
                        cv.drawLine(3f, x, 6f, x, p); cv.drawLine(18f, x, 21f, x, p)
                    }
                }
                "sun" -> {
                    cv.drawCircle(12f, 12f, 4f, p)
                    for (i in 0 until 8) {
                        val a = i * Math.PI / 4
                        val c = Math.cos(a).toFloat()
                        val sn = Math.sin(a).toFloat()
                        cv.drawLine(12f + c * 7f, 12f + sn * 7f, 12f + c * 9.5f, 12f + sn * 9.5f, p)
                    }
                }
                "plus" -> {
                    cv.drawLine(12f, 5f, 12f, 19f, p)
                    cv.drawLine(5f, 12f, 19f, 12f, p)
                }
                "diag" -> {
                    val pa = Path()
                    pa.moveTo(3f, 12f); pa.lineTo(8f, 12f); pa.lineTo(10.5f, 6f)
                    pa.lineTo(13.5f, 18f); pa.lineTo(16f, 12f); pa.lineTo(21f, 12f)
                    cv.drawPath(pa, p)
                }
                "close" -> {
                    cv.drawLine(6f, 6f, 18f, 18f, p)
                    cv.drawLine(18f, 6f, 6f, 18f, p)
                }
                "touches" -> {
                    p.style = Paint.Style.FILL
                    cv.drawCircle(12f, 12f, 2.5f, p)
                    p.style = Paint.Style.STROKE
                    cv.drawCircle(12f, 12f, 6f, p)
                    cv.drawCircle(12f, 12f, 9.5f, p)
                }
                "pointer" -> {
                    cv.drawCircle(12f, 12f, 5f, p)
                    cv.drawLine(12f, 2f, 12f, 7f, p); cv.drawLine(12f, 17f, 12f, 22f, p)
                    cv.drawLine(2f, 12f, 7f, 12f, p); cv.drawLine(17f, 12f, 22f, 12f, p)
                }
                "anim" -> {
                    val pa = Path()
                    pa.moveTo(13f, 2f); pa.lineTo(5f, 13.5f); pa.lineTo(11f, 13.5f)
                    pa.lineTo(10f, 22f); pa.lineTo(19f, 10f); pa.lineTo(13f, 10f); pa.close()
                    cv.drawPath(pa, p)
                }
                "mute" -> {
                    val pa = Path()
                    pa.moveTo(4f, 9.5f); pa.lineTo(8f, 9.5f); pa.lineTo(13f, 5f)
                    pa.lineTo(13f, 19f); pa.lineTo(8f, 14.5f); pa.lineTo(4f, 14.5f); pa.close()
                    cv.drawPath(pa, p)
                    cv.drawLine(16f, 9f, 21f, 15f, p)
                    cv.drawLine(21f, 9f, 16f, 15f, p)
                }
                "hz" -> {
                    cv.drawRoundRect(RectF(3f, 5f, 21f, 16f), 2f, 2f, p)
                    cv.drawLine(9f, 20f, 15f, 20f, p)
                    cv.drawLine(12f, 16f, 12f, 20f, p)
                }
                else -> cv.drawCircle(12f, 12f, 3f, p)
            }
            cv.restore()
        }
    }

    private fun iconView(kind: String, sizeDp: Int): View =
        IconView(ctx, kind).apply { layoutParams = lp(ctx.dp(sizeDp), ctx.dp(sizeDp)) }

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
            setMeasuredDimension(ctx.dp(96), ctx.dp(96))
        }

        override fun onDraw(cv: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val s = ring.strokeWidth
            cv.drawCircle(w / 2, h / 2, w / 2 - s, fillP)
            val r = RectF(s, s, w - s, h - s)
            val fg = (fps ?: 0).coerceIn(0, 120)
            if (fg > 0) {
                // cahaya tipis di sekitar busur, ala Game Turbo
                ring.color = Color.argb(70, 255, 70, 40)
                ring.strokeWidth = ctx.dp(12).toFloat()
                cv.drawArc(r, 135f, 270f * fg / 120f, false, ring)
                ring.strokeWidth = ctx.dp(7).toFloat()
            }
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

    private fun paramsTop(w: Int, h: Int, x: Int, y: Int, focusable: Boolean = false): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            (if (focusable) WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            this.x = x
            this.y = y
            // jangan tergeser oleh poni/cutout kamera: pill harus mentok di pojok kiri atas
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (android.os.Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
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
            addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER
                background = round(Color.argb(255, 30, 32, 38), 10)
                layoutParams = lp(ctx.dp(34), ctx.dp(34))
                addView(iconView(icon, 20))
            })
            setOnClickListener { onClick() }
        }
        return Card(root, t)
    }

    private fun tile(icon: String, label: String, onClick: () -> Unit): TileV {
        val ic = iconView(icon, 24)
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

    private fun emoji(id: String) = id

    private fun setActive(v: View, on: Boolean) {
        v.background = round(if (on) cActive else cCard, 12)
    }

    // ---------- panel ----------

    fun show() {
        val hp = paramsTop(ctx.dp(40), ctx.dp(38), 0, 0)
        val handle = object : View(ctx) {
            private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(190, 22, 24, 30)
                style = Paint.Style.FILL
            }
            private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
                textSize = ctx.dp(14).toFloat()
            }
            private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(200, 255, 120, 100)
                textAlign = Paint.Align.CENTER
                textSize = ctx.dp(8).toFloat()
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val w = width.toFloat()
                val h = height.toFloat()
                val start = w * 0.55f
                val path = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(start, 0f)
                    cubicTo(w, h * 0.12f, w, h * 0.88f, start, h)
                    lineTo(0f, h)
                    close()
                }
                canvas.drawPath(path, pillPaint)
                val f = pillFps
                if (f != null && Prefs.bool(ctx, "pill_fps", true)) {
                    canvas.drawText(f.toString(), start * 0.5f + ctx.dp(2), h * 0.55f, numPaint)
                    canvas.drawText("FPS", start * 0.5f + ctx.dp(2), h * 0.86f, unitPaint)
                } else {
                    // tanpa angka: tampilkan garis tipis penanda seperti HyperOS
                    val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(210, 240, 240, 240) }
                    canvas.drawRoundRect(RectF(w * 0.12f, h * 0.2f, w * 0.12f + ctx.dp(4), h * 0.8f), ctx.dp(2).toFloat(), ctx.dp(2).toFloat(), bar)
                }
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

        val dm = ctx.realMetrics()
        val widthDp = dm.widthPixels / dm.density
        fun cardWNow(): Int {
            val m = ctx.realMetrics()
            return (minOf(360f, m.widthPixels / m.density * 0.82f) * m.density).toInt()
        }
        val cardW = cardWNow()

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
        val cRam = card("clean", "Bersihkan RAM", "Bebaskan memori sistem") {
            bg { GameMode.cleanRam(); toast("RAM dibersihkan") }
        }
        dndCard = card("dnd", "Jangan ganggu", "Blokir notifikasi & telepon") {
            bg { GameMode.toggleDnd(ctx); main.post { refreshStates() } }
        }
        recCard = card("rec", "Rekam layar", "Maks 3 menit") {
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
            addView(iconView("sun", 20))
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

        val shot = tile("shot", "Screenshot") {
            hidePanel()
            bg {
                Thread.sleep(400)
                GameMode.screenshot()
                toast("Tersimpan di Pictures/GameSpace")
            }
        }
        val diag = tile("diag", "Diagnostik FPS") {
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
        val close = tile("close", "Tutup") { hidePanel() }

        val floatCard = card("plus", "Jendela mengambang", "Tambah app freeform") {}

        val tab1 = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(gaugeRow)
            addView(seg)
            addView(rowOf(cRam.root, dndCard!!.root))
            addView(rowOf(recCard!!.root, floatCard.root))
            addView(bright)
            addView(rowOf(shot.root, diag.root, close.root))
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
        val closeX = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER
            layoutParams = lp(ctx.dp(38), ctx.dp(32))
            background = round(cCard, 16)
            addView(iconView("close", 16))
            setOnClickListener { hidePanel() }
        }
        val header = rowOf(tabA, tabB, closeX).apply {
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
        var pickerBuilt = false
        fun buildPicker() {
        if (pickerBuilt) return
        pickerBuilt = true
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
                    rebuildDockFn?.invoke()
                }
            })
            row.addView(Button(ctx).apply {
                text = "Buka"
                isAllCaps = false
                layoutParams = lp(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener {
                    hidePanel()
                    launchFloat(fp)
                }
            })
            pickerRows.addView(row)
        }
        }

        fun showHome() {
            cardScrollRef?.scrollTo(0, 0)
            header.visibility = View.VISIBLE
            pickerBody.visibility = View.GONE
            select(true)
        }

        fun showPicker() {
            buildPicker()
            cardScrollRef?.scrollTo(0, 0)
            header.visibility = View.GONE
            tab1.visibility = View.GONE
            tab2.visibility = View.GONE
            pickerBody.visibility = View.VISIBLE
        }

        pickerBack.setOnClickListener { showHome() }
        onBack = { if (pickerBody.visibility == View.VISIBLE) showHome() else hidePanel() }
        floatCard.root.setOnClickListener { showPicker() }

        val cardBody = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(24))
            addView(header)
            addView(tab1)
            addView(tab2)
            addView(pickerBody)
        }
        val maxH = { ctx.realMetrics().heightPixels - ctx.dp(40) - ctx.dp(20) }
        val cardView = MaxHeightScroll(ctx, maxH).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            background = round(cPanel, 18)
            layoutParams = lp(cardW, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(cardBody)
        }
        cardScrollRef = cardView
        cardWidthUpdate = {
            val lpp = cardView.layoutParams
            lpp.width = cardWNow()
            cardView.layoutParams = lpp
        }

        // ----- dock app mengambang (kiri) -----
        val dock = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ctx.dp(6), ctx.dp(8), ctx.dp(6), ctx.dp(8))
        }
        val dockScroll = MaxHeightScroll(ctx, maxH).apply {
            isVerticalScrollBarEnabled = false
            background = round(cPanel, 18)
            layoutParams = lp(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { rightMargin = ctx.dp(6); gravity = Gravity.TOP }
            addView(dock)
        }
        rebuildDockFn = {
            dock.removeAllViews()
            val pm = ctx.packageManager
            val apps = Prefs.floatApps(ctx).filter { it != pkg }.mapNotNull { fp ->
                val ai = runCatching { pm.getApplicationInfo(fp, 0) }.getOrNull() ?: return@mapNotNull null
                Triple(fp, pm.getApplicationLabel(ai).toString(), runCatching { pm.getApplicationIcon(fp) }.getOrNull())
            }.sortedBy { it.second.lowercase() }.take(10)
            for ((fp, _, icon) in apps) {
                dock.addView(ImageView(ctx).apply {
                    setImageDrawable(icon)
                    layoutParams = lp(ctx.dp(40), ctx.dp(40)).apply { setMargins(0, ctx.dp(4), 0, ctx.dp(4)) }
                    setOnClickListener {
                        hidePanel()
                        launchFloat(fp)
                    }
                })
            }
            // tombol tambah app freeform (selalu di paling bawah, seperti Game Turbo)
            dock.addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER
                background = round(cCard, 20)
                layoutParams = lp(ctx.dp(40), ctx.dp(40)).apply { setMargins(0, ctx.dp(6), 0, ctx.dp(2)) }
                addView(iconView("plus", 20))
                setOnClickListener { showPicker() }
            })
        }
        rebuildDockFn?.invoke()

        panel = object : LinearLayout(ctx) {
            override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
                if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                    if (event.action == android.view.KeyEvent.ACTION_UP) onBack?.invoke()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            // ketuk di luar panel (di game) = tutup
            setOnTouchListener { _, e ->
                if (e.actionMasked == android.view.MotionEvent.ACTION_OUTSIDE) hidePanel()
                false
            }
            addView(dockScroll)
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
        cardWidthUpdate?.invoke()
        try {
            val pp = paramsTop(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, ctx.dp(8), ctx.dp(40), focusable = true)
            wm.addView(p, pp)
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
        pillFps = fps
        handleView?.invalidate()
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
