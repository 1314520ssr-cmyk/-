package com.wakeup.alarm

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.TextView
import java.util.Locale

object C {
    val BG = android.graphics.Color.parseColor("#0B0B0C")
    val SURFACE = android.graphics.Color.parseColor("#151517")
    val LINE = android.graphics.Color.parseColor("#232326")
    val FAINT = android.graphics.Color.parseColor("#3C3C42")
    val TEXT = android.graphics.Color.parseColor("#EDEBE6")
    val MUTED = android.graphics.Color.parseColor("#808087")
    val ACCENT = android.graphics.Color.parseColor("#E6C79C")
    val DANGER = android.graphics.Color.parseColor("#D4635F")
}

object Ease {
    val OUT = PathInterpolator(0.16f, 1f, 0.3f, 1f)
    val IN_OUT = PathInterpolator(0.65f, 0f, 0.35f, 1f)
    val IN = PathInterpolator(0.55f, 0f, 1f, 0.45f)
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density
fun Context.hair(): Int = maxOf(1, (resources.displayMetrics.density * 0.6f).toInt())

fun Context.tv(text: String, size: Float, color: Int, family: String = "sans-serif"): TextView {
    val t = TextView(this)
    t.text = text
    t.textSize = size
    t.setTextColor(color)
    t.typeface = Typeface.create(family, Typeface.NORMAL)
    t.includeFontPadding = false
    return t
}

fun Context.hairline(): View {
    val v = View(this)
    v.setBackgroundColor(C.LINE)
    return v
}

fun roundBg(color: Int, radiusPx: Float): GradientDrawable {
    val g = GradientDrawable()
    g.setColor(color)
    g.cornerRadius = radiusPx
    return g
}

fun View.reveal(delayMs: Long, rise: Int = 14) {
    alpha = 0f
    translationY = context.dpf(rise.toFloat())
    animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(640)
        .setInterpolator(Ease.OUT).withLayer().start()
}

fun View.growLine(delayMs: Long) {
    pivotX = 0f
    scaleX = 0f
    animate().scaleX(1f).setStartDelay(delayMs).setDuration(800).setInterpolator(Ease.OUT).start()
}

fun TextView.swapText(t: String) {
    if (text.toString() == t) return
    if (!isAttachedToWindow || alpha == 0f) {
        text = t
        return
    }
    val d = context.dpf(5f)
    animate().alpha(0f).translationY(-d).setStartDelay(0).setDuration(150)
        .setInterpolator(Ease.IN_OUT)
        .withEndAction {
            text = t
            translationY = d
            animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(400)
                .setInterpolator(Ease.OUT).start()
        }.start()
}

private fun mix(c: Int, alpha: Int): Int = (c and 0x00FFFFFF) or (alpha shl 24)

private fun View.restorePress() {
    animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(0).setDuration(320)
        .setInterpolator(Ease.OUT).start()
}

@SuppressLint("ClickableViewAccessibility")
fun View.pressable(scale: Float = 0.97f, onClick: (View) -> Unit) {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.animate().scaleX(scale).scaleY(scale).alpha(0.65f).setStartDelay(0).setDuration(120)
                    .setInterpolator(Ease.OUT).start()
            }
            MotionEvent.ACTION_UP -> {
                v.restorePress()
                val inside = e.x >= 0f && e.x <= v.width && e.y >= 0f && e.y <= v.height
                if (inside) onClick(v)
            }
            MotionEvent.ACTION_CANCEL -> v.restorePress()
        }
        true
    }
}

fun styleChip(v: TextView, on: Boolean, animate: Boolean) {
    val was = v.tag as? Boolean
    if (animate && was == on) return
    v.tag = on
    val g = v.background as GradientDrawable
    val sw = v.context.dp(1)
    val fillTo = if (on) mix(C.TEXT, 0x2A) else mix(C.TEXT, 0x00)
    val strokeTo = if (on) mix(C.TEXT, 0xB0) else C.FAINT
    val textTo = if (on) C.TEXT else C.MUTED
    if (!animate) {
        g.setColor(fillTo)
        g.setStroke(sw, strokeTo)
        v.setTextColor(textTo)
        return
    }
    val fillFrom = if (on) mix(C.TEXT, 0x00) else mix(C.TEXT, 0x2A)
    val strokeFrom = if (on) C.FAINT else mix(C.TEXT, 0xB0)
    val textFrom = if (on) C.MUTED else C.TEXT
    val ev = ArgbEvaluator()
    val a = ValueAnimator.ofFloat(0f, 1f)
    a.duration = 300
    a.interpolator = Ease.OUT
    a.addUpdateListener {
        val f = it.animatedValue as Float
        g.setColor(ev.evaluate(f, fillFrom, fillTo) as Int)
        g.setStroke(sw, ev.evaluate(f, strokeFrom, strokeTo) as Int)
        v.setTextColor(ev.evaluate(f, textFrom, textTo) as Int)
    }
    a.start()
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

/** Large time with per-digit vertical roll. */
class ClockText(ctx: Context, sizeDp: Float) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cur = ""
    private var prev = ""
    private var changed = BooleanArray(0)
    private var p = 1f
    private var anim: ValueAnimator? = null
    private var shift = 0f
    private var digitW = 0f
    private var colonW = 0f
    private var colonA = 1f
    private var breath: ValueAnimator? = null

    init {
        paint.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        paint.textSize = ctx.dpf(sizeDp)
        var m = 0f
        for (d in '0'..'9') m = maxOf(m, paint.measureText(d.toString()))
        digitW = m
        colonW = paint.measureText(":")
        shift = paint.textSize * 0.22f
    }

    private fun adv(ch: Char): Float = if (ch == ':') colonW else digitW

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        breath?.cancel()
        val a = ValueAnimator.ofFloat(1f, 0.3f)
        a.duration = 2200
        a.repeatMode = ValueAnimator.REVERSE
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = Ease.IN_OUT
        a.addUpdateListener {
            colonA = it.animatedValue as Float
            invalidate()
        }
        a.start()
        breath = a
    }

    override fun onDetachedFromWindow() {
        breath?.cancel()
        super.onDetachedFromWindow()
    }

    fun setText(t: String, animate: Boolean) {
        if (t == cur) return
        anim?.cancel()
        if (!animate || cur.isEmpty() || t.length != cur.length) {
            cur = t
            prev = t
            changed = BooleanArray(0)
            p = 1f
            invalidate()
            return
        }
        val old = cur
        prev = old
        cur = t
        changed = BooleanArray(t.length) { t[it] != old[it] }
        p = 0f
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 620
        a.addUpdateListener {
            p = it.animatedValue as Float
            invalidate()
        }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                p = 1f
                prev = cur
                changed = BooleanArray(0)
                invalidate()
            }
        })
        anim = a
        a.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fm = paint.fontMetrics
        setMeasuredDimension((digitW * 4f + colonW).toInt() + 2, (fm.descent - fm.ascent + shift * 2f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val fm = paint.fontMetrics
        val base = shift - fm.ascent
        var x = 0f
        for (i in 0 until cur.length) {
            val ch = cur[i]
            val cell = adv(ch)
            paint.color = if (ch == ':') C.MUTED else C.TEXT
            if (i < changed.size && changed[i] && p < 1f) {
                val e = Ease.OUT.getInterpolation(p)
                val oc = prev[i].toString()
                paint.alpha = ((1f - e) * 255f).toInt()
                canvas.drawText(oc, x + (cell - paint.measureText(oc)) / 2f, base - shift * e, paint)
                val nc = ch.toString()
                paint.alpha = (e * 255f).toInt()
                canvas.drawText(nc, x + (cell - paint.measureText(nc)) / 2f, base + shift * (1f - e), paint)
                paint.alpha = 255
            } else {
                val s = ch.toString()
                if (ch == ':') paint.alpha = (colonA * 255f).toInt()
                canvas.drawText(s, x + (cell - paint.measureText(s)) / 2f, base, paint)
            }
            x += cell
        }
    }
}

class ToggleView(ctx: Context) : View(ctx) {
    var on = false
    private var progress = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ev = ArgbEvaluator()
    private val rect = RectF()

    init {
        stroke.style = Paint.Style.STROKE
        stroke.strokeWidth = ctx.dpf(1.2f)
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
        a.duration = 360
        a.interpolator = Ease.OUT
        a.addUpdateListener {
            progress = it.animatedValue as Float
            invalidate()
        }
        a.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(46), context.dp(28))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val p = progress.coerceIn(0f, 1f)
        fill.color = ev.evaluate(p, C.TEXT and 0x00FFFFFF, C.TEXT) as Int
        stroke.color = ev.evaluate(p, C.FAINT, C.TEXT) as Int
        val half = stroke.strokeWidth / 2f
        rect.set(half, half, w - half, h - half)
        canvas.drawRoundRect(rect, h / 2f, h / 2f, fill)
        canvas.drawRoundRect(rect, h / 2f, h / 2f, stroke)
        knob.color = ev.evaluate(p, C.MUTED, C.BG) as Int
        val r = context.dpf(8f)
        val cx = h / 2f + p * (w - h)
        canvas.drawCircle(cx, h / 2f, r, knob)
    }
}

class PlusView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        p.style = Paint.Style.STROKE
        p.strokeWidth = ctx.dpf(1.5f)
        p.strokeCap = Paint.Cap.ROUND
        p.color = C.TEXT
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val a = context.dpf(8f)
        canvas.drawLine(cx - a, cy, cx + a, cy, p)
        canvas.drawLine(cx, cy - a, cx, cy + a, p)
    }
}

/** Minimal segmented control with a sliding indicator. */
class SegView(ctx: Context, private val items: Array<String>) : View(ctx) {
    var index = 0
    var onSelect: ((Int) -> Unit)? = null
    private var pos = 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ind = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val ev = ArgbEvaluator()

    init {
        track.style = Paint.Style.STROKE
        track.strokeWidth = ctx.dpf(1f)
        track.color = C.FAINT
        ind.color = C.TEXT
        txt.textAlign = Paint.Align.CENTER
        txt.textSize = ctx.dpf(14f)
        txt.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    fun select(i: Int, animate: Boolean) {
        index = i
        if (!animate) {
            pos = i.toFloat()
            invalidate()
            return
        }
        val a = ValueAnimator.ofFloat(pos, i.toFloat())
        a.duration = 380
        a.interpolator = Ease.OUT
        a.addUpdateListener {
            pos = it.animatedValue as Float
            invalidate()
        }
        a.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(64) * items.size, context.dp(36))
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                val cell = width.toFloat() / items.size
                val i = (e.x / cell).toInt().coerceIn(0, items.size - 1)
                if (i != index) {
                    select(i, true)
                    onSelect?.invoke(i)
                }
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cell = w / items.size
        val half = track.strokeWidth / 2f
        rect.set(half, half, w - half, h - half)
        canvas.drawRoundRect(rect, h / 2f, h / 2f, track)
        val pad = context.dpf(3f)
        rect.set(pos * cell + pad, pad, pos * cell + cell - pad, h - pad)
        canvas.drawRoundRect(rect, (h - pad * 2f) / 2f, (h - pad * 2f) / 2f, ind)
        val y = h / 2f - (txt.ascent() + txt.descent()) / 2f
        for (i in items.indices) {
            val t = 1f - minOf(1f, Math.abs(pos - i))
            txt.color = ev.evaluate(t, C.MUTED, C.BG) as Int
            canvas.drawText(items[i], i * cell + cell / 2f, y, txt)
        }
    }
}

/** Outlined circle button with a thin countdown arc. */
class RingButton(ctx: Context) : View(ctx) {
    var text = ""
    private var progress = 1f
    private var anim: ValueAnimator? = null
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        ring.style = Paint.Style.STROKE
        ring.strokeWidth = ctx.dpf(1f)
        ring.color = C.FAINT
        arc.style = Paint.Style.STROKE
        arc.strokeWidth = ctx.dpf(1.5f)
        arc.strokeCap = Paint.Cap.ROUND
        arc.color = C.TEXT
        txt.color = C.TEXT
        txt.textAlign = Paint.Align.CENTER
        txt.textSize = ctx.dpf(22f)
        txt.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }

    fun countdown(fromFraction: Float, durationMs: Long) {
        anim?.cancel()
        progress = fromFraction
        val a = ValueAnimator.ofFloat(fromFraction, 0f)
        a.duration = durationMs
        a.interpolator = LinearInterpolator()
        a.addUpdateListener {
            progress = it.animatedValue as Float
            invalidate()
        }
        anim = a
        a.start()
    }

    fun stop() {
        anim?.cancel()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(184), context.dp(184))
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - context.dpf(4f)
        canvas.drawCircle(cx, cy, r, ring)
        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, -90f, 360f * progress, false, arc)
        canvas.drawText(text, cx, cy - (txt.ascent() + txt.descent()) / 2f, txt)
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

/** Very faint drifting light behind the hero. */
class GlowView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var ax: ObjectAnimator? = null
    private var ay: ObjectAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val r = minOf(w, h) / 2f
        val c0 = (C.ACCENT and 0x00FFFFFF) or (0x26 shl 24)
        val c1 = C.ACCENT and 0x00FFFFFF
        paint.shader = RadialGradient(w / 2f, h / 2f, r, intArrayOf(c0, c1), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, paint)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val x = ObjectAnimator.ofFloat(this, View.TRANSLATION_X, -context.dpf(40f), context.dpf(40f))
        x.duration = 9000
        x.repeatMode = ValueAnimator.REVERSE
        x.repeatCount = ValueAnimator.INFINITE
        x.interpolator = Ease.IN_OUT
        val y = ObjectAnimator.ofFloat(this, View.TRANSLATION_Y, -context.dpf(26f), context.dpf(26f))
        y.duration = 13000
        y.repeatMode = ValueAnimator.REVERSE
        y.repeatCount = ValueAnimator.INFINITE
        y.interpolator = Ease.IN_OUT
        x.start()
        y.start()
        ax = x
        ay = y
    }

    override fun onDetachedFromWindow() {
        ax?.cancel()
        ay?.cancel()
        super.onDetachedFromWindow()
    }
}
