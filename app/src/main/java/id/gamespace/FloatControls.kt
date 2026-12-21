package id.gamespace

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Bilah judul yang menempel di atas jendela freeform, mirip caption bar sistem:
 * ikon + nama app (seret untuk memindah), lalu − (kecil), + (besar), □ (maksimal/pulihkan), × (tutup).
 * Tahan × untuk tutup paksa. Semua method publik dipanggil dari main thread.
 */
class FloatControls(
    private val ctx: Context,
    private val pkg: String,
    private val taskId: Int,
    private var bounds: Rect
) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private val barH = ctx.dp(40)
    private var bar: LinearLayout? = null
    private var lp: WindowManager.LayoutParams? = null
    private var grip: TextView? = null
    private var gripLp: WindowManager.LayoutParams? = null
    private val gripSize = ctx.dp(40)
    private var restore: Rect? = null

    @Volatile private var busy = false

    /** Satu aksi pada satu waktu; otomatis dilepas setelah 5 detik supaya tidak pernah macet. */
    private fun claim(): Boolean {
        if (busy) return false
        busy = true
        main.postDelayed({ busy = false }, 5000)
        return true
    }

    private fun bg(block: () -> Unit) {
        Thread {
            try {
                block()
            } catch (e: Exception) {
                busy = false
            }
        }.start()
    }

    private fun toast(m: String) {
        main.post { Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show() }
    }

    private fun button(label: String, size: Float = 20f, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = size
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ctx.dp(44), ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { onClick() }
        }

    fun show() {
        val pm = ctx.packageManager
        val icon = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
        val label = runCatching {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)

        val b = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val r = ctx.dp(14).toFloat()
            background = GradientDrawable().apply {
                setColor(Color.argb(245, 45, 43, 50))
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }

        // Judul (ikon + nama): area untuk menyeret jendela.
        val title = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(12), 0, ctx.dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        title.addView(ImageView(ctx).apply {
            setImageDrawable(icon)
            layoutParams = LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22))
        })
        title.addView(TextView(ctx).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(ctx.dp(8), 0, 0, 0)
        })

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        title.setOnTouchListener { _, e ->
            val p = lp ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = p.x
                    startY = p.y
                }
                MotionEvent.ACTION_MOVE -> {
                    p.x = startX + (e.rawX - downX).toInt()
                    p.y = startY + (e.rawY - downY).toInt()
                    bar?.let { v -> wm.updateViewLayout(v, p) }
                }
                MotionEvent.ACTION_UP ->
                    moveBy((e.rawX - downX).toInt(), (e.rawY - downY).toInt())
            }
            true
        }
        b.addView(title)

        b.addView(button("−") { resize(0.85f) })
        b.addView(button("+") { resize(1.18f) })
        b.addView(button("□", 18f) { toggleMax() })
        val close = button("×", 24f) { closeWindow() }
        close.setOnLongClickListener {
            forceClose()
            true
        }
        b.addView(close)

        val p = WindowManager.LayoutParams(
            barWidth(),
            barH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        place(p)
        lp = p
        bar = b
        wm.addView(b, p)
        addGrip()
    }

    /** Pegangan di sudut kanan-bawah: seret lalu lepas untuk mengubah ukuran jendela. */
    private fun addGrip() {
        val g = TextView(ctx).apply {
            text = "◢"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.BOTTOM or Gravity.END
            setPadding(0, 0, ctx.dp(6), ctx.dp(2))
            background = GradientDrawable().apply {
                setColor(Color.argb(150, 45, 43, 50))
                cornerRadius = ctx.dp(10).toFloat()
            }
        }
        val gp = WindowManager.LayoutParams(
            gripSize, gripSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        placeGrip(gp)
        var dX = 0f
        var dY = 0f
        var sX = 0
        var sY = 0
        g.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dX = e.rawX; dY = e.rawY; sX = gp.x; sY = gp.y
                }
                MotionEvent.ACTION_MOVE -> {
                    gp.x = sX + (e.rawX - dX).toInt()
                    gp.y = sY + (e.rawY - dY).toInt()
                    try { wm.updateViewLayout(g, gp) } catch (ex: Exception) {}
                }
                MotionEvent.ACTION_UP -> resizeTo(gp.x + gripSize, gp.y + gripSize)
            }
            true
        }
        grip = g
        gripLp = gp
        try { wm.addView(g, gp) } catch (e: Exception) {}
    }

    private fun placeGrip(p: WindowManager.LayoutParams) {
        p.x = bounds.right - gripSize
        p.y = bounds.bottom - gripSize
    }

    private fun resizeTo(right: Int, bottom: Int) {
        if (!claim()) {
            reposition()
            return
        }
        restore = null
        val s = GameMode.screenBounds(ctx)
        val r = right.coerceIn(bounds.left + ctx.dp(220), s.width())
        val b = bottom.coerceIn(bounds.top + ctx.dp(220), s.height())
        applyBounds(Rect(bounds.left, bounds.top, r, b))
    }

    private fun barWidth(): Int = bounds.width().coerceAtLeast(ctx.dp(200))

    private fun place(p: WindowManager.LayoutParams) {
        p.width = barWidth()
        p.x = bounds.left
        p.y = if (bounds.top >= barH) bounds.top - barH else bounds.top
    }

    private fun reposition() {
        val p = lp ?: return
        val v = bar ?: return
        place(p)
        try {
            wm.updateViewLayout(v, p)
        } catch (e: Exception) {
        }
        val g = grip
        val gp = gripLp
        if (g != null && gp != null) {
            placeGrip(gp)
            try { wm.updateViewLayout(g, gp) } catch (e: Exception) {}
        }
    }

    /** Terapkan ukuran baru ke task; bila gagal, bilah kembali ke posisi lama. */
    private fun applyBounds(nb: Rect) {
        bg {
            val ok = GameMode.resizeTask(taskId, nb)
            if (ok) {
                bounds = nb
            } else {
                restore = null
                toast("Gagal mengatur jendela")
            }
            main.post {
                reposition()
                busy = false
            }
        }
    }

    private fun moveBy(dx: Int, dy: Int) {
        if (!claim()) {
            reposition()
            return
        }
        val s = GameMode.screenBounds(ctx)
        val nb = Rect(bounds)
        nb.offset(dx, dy)
        if (nb.left < 0) nb.offset(-nb.left, 0)
        if (nb.right > s.width()) nb.offset(s.width() - nb.right, 0)
        if (nb.top < barH) nb.offset(0, barH - nb.top)
        if (nb.bottom > s.height()) nb.offset(0, s.height() - nb.bottom)
        applyBounds(nb)
    }

    private fun resize(f: Float) {
        if (!claim()) return
        restore = null
        val s = GameMode.screenBounds(ctx)
        val w = (bounds.width() * f).toInt().coerceIn(ctx.dp(220), s.width())
        val h = (bounds.height() * f).toInt().coerceIn(ctx.dp(220), s.height() - barH)
        val l = (bounds.exactCenterX() - w / 2f).toInt().coerceIn(0, s.width() - w)
        val t = (bounds.exactCenterY() - h / 2f).toInt().coerceIn(barH, s.height() - h)
        applyBounds(Rect(l, t, l + w, t + h))
    }

    private fun toggleMax() {
        if (!claim()) return
        val s = GameMode.screenBounds(ctx)
        val r = restore
        val target = if (r == null) {
            restore = Rect(bounds)
            Rect(0, barH, s.width(), s.height())
        } else {
            restore = null
            r
        }
        applyBounds(target)
    }

    private fun closeWindow() {
        if (!claim()) return
        bg {
            val gone = GameMode.closeTask(pkg, taskId)
            if (gone) {
                main.post { hide() }
            } else {
                toast("Masih terbuka. Tekan × lagi, atau tahan × untuk tutup paksa")
            }
            busy = false
        }
    }

    private fun forceClose() {
        bg { GameMode.forceClose(pkg) }
        toast("Ditutup paksa")
        hide()
    }

    fun hide() {
        try {
            bar?.let { wm.removeView(it) }
        } catch (e: Exception) {
        }
        bar = null
        try {
            grip?.let { wm.removeView(it) }
        } catch (e: Exception) {
        }
        grip = null
    }
}
