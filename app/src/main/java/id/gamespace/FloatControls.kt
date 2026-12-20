package id.gamespace

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Bilah kontrol kecil yang menempel di atas jendela freeform:
 * geser (≡), perkecil (−), perbesar (+), tutup (×, tahan = tutup paksa).
 * Semua method publik dipanggil dari main thread.
 */
class FloatControls(
    private val ctx: Context,
    private val pkg: String,
    private val taskId: Int,
    private var bounds: Rect
) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private val barH = ctx.dp(36)
    private var bar: LinearLayout? = null
    private var lp: WindowManager.LayoutParams? = null

    @Volatile private var busy = false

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

    private fun button(label: String, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ctx.dp(44), LinearLayout.LayoutParams.MATCH_PARENT)
            setOnClickListener { onClick() }
        }

    fun show() {
        val b = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                setColor(Color.argb(230, 20, 22, 30))
                cornerRadius = ctx.dp(10).toFloat()
            }
        }

        val drag = button("≡") {}
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        drag.setOnTouchListener { _, e ->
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
        b.addView(drag)
        b.addView(button("−") { resize(0.85f) })
        b.addView(button("+") { resize(1.18f) })
        val close = button("×") { closeWindow() }
        close.setOnLongClickListener {
            forceClose()
            true
        }
        b.addView(close)

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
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
    }

    private fun place(p: WindowManager.LayoutParams) {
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
    }

    /** Terapkan ukuran baru ke task; bila gagal, bilah kembali ke posisi lama. */
    private fun applyBounds(nb: Rect) {
        bg {
            val ok = GameMode.resizeTask(taskId, nb)
            if (ok) bounds = nb else toast("Gagal mengatur jendela")
            main.post {
                reposition()
                busy = false
            }
        }
    }

    private fun moveBy(dx: Int, dy: Int) {
        if (busy) return
        busy = true
        val s = GameMode.screenBounds(ctx)
        val nb = Rect(bounds)
        nb.offset(dx, dy)
        if (nb.left < 0) nb.offset(-nb.left, 0)
        if (nb.right > s.width()) nb.offset(s.width() - nb.right, 0)
        if (nb.top < 0) nb.offset(0, -nb.top)
        if (nb.bottom > s.height()) nb.offset(0, s.height() - nb.bottom)
        applyBounds(nb)
    }

    private fun resize(f: Float) {
        if (busy) return
        busy = true
        val s = GameMode.screenBounds(ctx)
        val w = (bounds.width() * f).toInt().coerceIn(ctx.dp(220), s.width())
        val h = (bounds.height() * f).toInt().coerceIn(ctx.dp(220), s.height())
        val l = (bounds.exactCenterX() - w / 2f).toInt().coerceIn(0, s.width() - w)
        val t = (bounds.exactCenterY() - h / 2f).toInt().coerceIn(0, s.height() - h)
        applyBounds(Rect(l, t, l + w, t + h))
    }

    private fun closeWindow() {
        bg {
            val gone = GameMode.closeTask(pkg, taskId)
            if (gone) {
                main.post { hide() }
            } else {
                toast("Masih terbuka. Tekan × lagi, atau tahan × untuk tutup paksa")
            }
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
    }
}
