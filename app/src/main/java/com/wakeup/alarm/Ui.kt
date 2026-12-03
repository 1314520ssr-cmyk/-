package com.wakeup.alarm

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import java.util.Locale

object C {
    val BG = Color.parseColor("#0D0D0F")
    val SURFACE = Color.parseColor("#1A1A1E")
    val SURFACE2 = Color.parseColor("#2C2C32")
    val TEXT = Color.parseColor("#F2EFE9")
    val MUTED = Color.parseColor("#85858C")
    val ACCENT = Color.parseColor("#FF8A3D")
    val DANGER = Color.parseColor("#E5484D")
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun roundBg(color: Int, radiusPx: Float): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(color)
    g.cornerRadius = radiusPx
    return g
}

fun tint(v: View, to: Int, from: Int = C.SURFACE) {
    val bg = v.background as? GradientDrawable ?: return
    val a = ValueAnimator.ofObject(ArgbEvaluator(), from, to)
    a.duration = 280
    a.interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    a.addUpdateListener { bg.setColor(it.animatedValue as Int) }
    a.start()
}

@SuppressLint("ClickableViewAccessibility")
fun View.pressable(onLong: ((View) -> Unit)? = null, onClick: (View) -> Unit) {
    var longFired = false
    val lp = Runnable {
        longFired = true
        onLong?.invoke(this@pressable)
    }
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longFired = false
                if (onLong != null) v.postDelayed(lp, 600L)
                v.animate().scaleX(0.94f).scaleY(0.94f).setStartDelay(0).setDuration(140)
                    .setInterpolator(DecelerateInterpolator(1.5f)).start()
            }
            MotionEvent.ACTION_UP -> {
                v.removeCallbacks(lp)
                v.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(420)
                    .setInterpolator(OvershootInterpolator(3f)).start()
                val inside = e.x >= 0f && e.x <= v.width && e.y >= 0f && e.y <= v.height
                if (inside && !longFired) onClick(v)
            }
            MotionEvent.ACTION_CANCEL -> {
                v.removeCallbacks(lp)
                v.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(420)
                    .setInterpolator(OvershootInterpolator(3f)).start()
            }
        }
        true
    }
}

class ToggleView(ctx: Context) : View(ctx) {
    var on = false
    private var progress = 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ev = ArgbEvaluator()

    init {
        knob.color = C.TEXT
    }

    fun setOn(value: Boolean, animate: Boolean) {
        on = value
        val target = if (value) 1f else 0f
        if (!animate) {
            progress = target
            invalidate()
            return
        }
        val a = ValueAnimator.ofFloat(progress, target)
        a.duration = 460
        a.interpolator = OvershootInterpolator(1.8f)
        a.addUpdateListener {
            progress = it.animatedValue as Float
            invalidate()
        }
        a.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(54), context.dp(32))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val p = progress.coerceIn(0f, 1f)
        track.color = ev.evaluate(p, C.SURFACE2, C.ACCENT) as Int
        canvas.drawRoundRect(0f, 0f, w, h, h / 2f, h / 2f, track)
        val r = h / 2f - context.dp(4)
        val cx = h / 2f + progress * (w - h)
        canvas.drawCircle(cx, h / 2f, r, knob)
    }
}

class PlusView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val cx = w / 2f
        val cy = height / 2f
        p.style = Paint.Style.FILL
        p.color = C.ACCENT
        canvas.drawCircle(cx, cy, w / 2f, p)
        p.color = C.BG
        p.style = Paint.Style.STROKE
        p.strokeWidth = w * 0.07f
        p.strokeCap = Paint.Cap.ROUND
        val a = w * 0.18f
        canvas.drawLine(cx - a, cy, cx + a, cy, p)
        canvas.drawLine(cx, cy - a, cx, cy + a, p)
    }
}

fun Activity.preferHighRefresh() {
    try {
        val hz = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: return
        val a = window.attributes
        a.preferredRefreshRate = hz
        window.attributes = a
    } catch (e: Exception) {
    }
}

object Fmt {
    private val names = arrayOf("一", "二", "三", "四", "五", "六", "日")

    fun is24(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        return if (p.contains("h24")) p.getBoolean("h24", true)
        else android.text.format.DateFormat.is24HourFormat(ctx)
    }

    fun set24(ctx: Context, v: Boolean) {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("h24", v).apply()
    }

    fun period(h: Int): String = if (h < 12) "上午" else "下午"

    fun time(h: Int, m: Int, h24: Boolean): String {
        if (h24) return String.format(Locale.US, "%02d:%02d", h, m)
        val hh = if (h % 12 == 0) 12 else h % 12
        return String.format(Locale.US, "%d:%02d", hh, m)
    }

    fun daysText(d: Int): String {
        if (d == 0) return "仅一次"
        if (d == 127) return "每天"
        if (d == 31) return "工作日"
        if (d == 96) return "周末"
        val parts = ArrayList<String>()
        for (i in 0..6) if (((d shr i) and 1) == 1) parts.add(names[i])
        return "周" + parts.joinToString("、")
    }
}
