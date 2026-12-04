package com.wakeup.alarm

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar

class AlarmActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var tvTitle: TextView
    private lateinit var periodView: TextView
    private lateinit var clock: ClockText
    private lateinit var ringBox: LinearLayout
    private lateinit var checkBox: LinearLayout
    private lateinit var doneBox: LinearLayout
    private lateinit var doneTitle: TextView
    private lateinit var doneSub: TextView
    private lateinit var tipView: TextView
    private lateinit var countdown: TextView
    private lateinit var checkSub: TextView
    private lateinit var ringBtn: RingButton
    private lateinit var forceBox: LinearLayout
    private lateinit var forceBar: View
    private var closing = false
    private var lastPhase = -1
    private var breathe: ValueAnimator? = null
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private val forceRun = Runnable { forceStop() }

    private val tickR = object : Runnable {
        override fun run() {
            val c = Calendar.getInstance()
            val h24 = Fmt.is24(this@AlarmActivity)
            val h = c.get(Calendar.HOUR_OF_DAY)
            val per = if (h24) " " else Fmt.period(h)
            if (periodView.text.toString() != per) periodView.text = per
            clock.setText(Fmt.time(h, c.get(Calendar.MINUTE), h24), true)
            if (AlarmState.phase == AlarmState.PHASE_CHECK && !closing) {
                val s = maxOf(0L, (AlarmState.checkDeadline - System.currentTimeMillis()) / 1000L)
                countdown.text = "$s 秒内点击，否则闹钟会继续响"
            }
            handler.postDelayed(this, 300L)
        }
    }

    private fun lp(w: Int, h: Int, top: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h)
        p.topMargin = dp(top)
        return p
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.BG
        window.setBackgroundDrawable(ColorDrawable(C.BG))

        val root = FrameLayout(this)
        val glow = GlowView(this)
        val gp = FrameLayout.LayoutParams(dp(420), dp(420), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        gp.topMargin = dp(40)
        root.addView(glow, gp)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(28), dp(64), dp(28), dp(104))

        tvTitle = tv("", 14f, C.MUTED, "sans-serif-medium")
        tvTitle.letterSpacing = 0.12f
        periodView = tv(" ", 15f, C.MUTED)
        clock = ClockText(this, 104f)
        col.addView(tvTitle, lp(WRAP, WRAP))
        col.addView(periodView, lp(WRAP, WRAP, 40))
        col.addView(clock, lp(WRAP, WRAP, 2))

        val stage = FrameLayout(this)
        col.addView(stage, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        // ring: one outlined pill
        ringBox = LinearLayout(this)
        ringBox.orientation = LinearLayout.VERTICAL
        ringBox.gravity = Gravity.CENTER_HORIZONTAL
        ringBox.visibility = View.GONE
        val closeBtn = tv("关闭闹钟", 16f, C.TEXT, "sans-serif-medium")
        closeBtn.gravity = Gravity.CENTER
        val cg = GradientDrawable()
        cg.cornerRadius = dp(30).toFloat()
        cg.setColor(0)
        cg.setStroke(dp(1), C.TEXT)
        closeBtn.background = cg
        closeBtn.pressable(0.97f) { completeRing() }
        ringBox.addView(closeBtn, lp(dp(220), dp(60)))
        tipView = tv("", 13f, C.MUTED)
        ringBox.addView(tipView, lp(WRAP, WRAP, 24))
        stage.addView(ringBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))

        // check: ring button with countdown arc
        checkBox = LinearLayout(this)
        checkBox.orientation = LinearLayout.VERTICAL
        checkBox.gravity = Gravity.CENTER_HORIZONTAL
        checkBox.visibility = View.GONE
        ringBtn = RingButton(this)
        ringBtn.text = "我醒了"
        ringBtn.pressable(0.96f) { onCheckTap() }
        checkBox.addView(ringBtn, lp(WRAP, WRAP))
        countdown = tv("", 13f, C.MUTED)
        checkSub = tv("", 12f, C.MUTED)
        checkBox.addView(countdown, lp(WRAP, WRAP, 32))
        checkBox.addView(checkSub, lp(WRAP, WRAP, 8))
        stage.addView(checkBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))

        // done
        doneBox = LinearLayout(this)
        doneBox.orientation = LinearLayout.VERTICAL
        doneBox.gravity = Gravity.CENTER_HORIZONTAL
        doneBox.visibility = View.GONE
        doneTitle = tv("", 28f, C.TEXT, "sans-serif-light")
        doneSub = tv("", 14f, C.MUTED)
        doneBox.addView(doneTitle, lp(WRAP, WRAP))
        doneBox.addView(doneSub, lp(WRAP, WRAP, 14))
        stage.addView(doneBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))

        // force stop: long press with a thin progress line
        forceBox = LinearLayout(this)
        forceBox.orientation = LinearLayout.VERTICAL
        forceBox.gravity = Gravity.CENTER_HORIZONTAL
        forceBox.setPadding(dp(32), dp(16), dp(32), dp(16))
        val forceText = tv("长按 3 秒强制关闭", 12f, C.MUTED)
        forceBox.addView(forceText, lp(WRAP, WRAP))
        val track = FrameLayout(this)
        val trackLine = View(this)
        trackLine.setBackgroundColor(C.LINE)
        forceBar = View(this)
        forceBar.setBackgroundColor(C.TEXT)
        forceBar.pivotX = 0f
        forceBar.scaleX = 0f
        track.addView(trackLine, FrameLayout.LayoutParams(MATCH, MATCH))
        track.addView(forceBar, FrameLayout.LayoutParams(MATCH, MATCH))
        forceBox.addView(track, lp(dp(120), hair(), 10))
        forceBox.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handler.postDelayed(forceRun, 3000L)
                    forceBar.animate().scaleX(1f).setStartDelay(0).setDuration(3000)
                        .setInterpolator(LinearInterpolator()).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(forceRun)
                    forceBar.animate().scaleX(0f).setStartDelay(0).setDuration(300)
                        .setInterpolator(Ease.OUT).start()
                }
            }
            true
        }
        val fp = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        fp.bottomMargin = dp(24)
        root.addView(forceBox, fp)

        setContentView(root)
        preferHighRefresh()
    }

    override fun onStart() {
        super.onStart()
        AlarmState.listener = { render() }
        handler.removeCallbacks(tickR)
        handler.post(tickR)
        render()
    }

    override fun onStop() {
        super.onStop()
        AlarmState.listener = null
        handler.removeCallbacks(tickR)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        breathe?.cancel()
        ringBtn.stop()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        AlarmState.lastTouch = System.currentTimeMillis()
        return super.dispatchTouchEvent(ev)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // blocked on purpose
    }

    private fun render() {
        if (closing) return
        val p = AlarmState.phase
        if (p == AlarmState.PHASE_IDLE) {
            finish()
            return
        }
        if (p != lastPhase) {
            lastPhase = p
            if (p == AlarmState.PHASE_RING) showRing() else showCheck()
        }
    }

    private fun swap(show: View, hide: View) {
        hide.animate().cancel()
        hide.animate().alpha(0f).translationY(-dp(12).toFloat()).setStartDelay(0).setDuration(240)
            .setInterpolator(Ease.IN_OUT)
            .withEndAction { if (hide.alpha == 0f) hide.visibility = View.GONE }.start()
        show.animate().cancel()
        show.alpha = 1f
        show.translationY = 0f
        show.visibility = View.VISIBLE
        val g = show as ViewGroup
        for (i in 0 until g.childCount) g.getChildAt(i).reveal(120L + 90L * i, 14)
    }

    private fun startBreathing() {
        breathe?.cancel()
        val a = ValueAnimator.ofFloat(1f, 0.78f)
        a.duration = 2400
        a.repeatMode = ValueAnimator.REVERSE
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = Ease.IN_OUT
        a.addUpdateListener { clock.alpha = it.animatedValue as Float }
        a.start()
        breathe = a
    }

    private fun stopBreathing() {
        breathe?.cancel()
        clock.animate().alpha(1f).setStartDelay(0).setDuration(300).setInterpolator(Ease.OUT).start()
    }

    private fun showRing() {
        ringBtn.stop()
        tvTitle.swapText(if (AlarmState.label.isBlank()) "闹钟" else AlarmState.label)
        tipView.text = if (AlarmState.totalChecks > 0) "关闭后每隔 5 分钟会提醒你一次，共 " + AlarmState.totalChecks + " 次" else ""
        swap(ringBox, checkBox)
        startBreathing()
    }

    private fun showCheck() {
        stopBreathing()
        tvTitle.swapText("还醒着吗")
        checkSub.text = "提醒 " + (AlarmState.checkIndex + 1) + " / " + AlarmState.totalChecks
        swap(checkBox, ringBox)
        val remain = maxOf(1L, AlarmState.checkDeadline - System.currentTimeMillis())
        ringBtn.countdown(minOf(1f, remain.toFloat() / AlarmService.CHECK_WINDOW_MS.toFloat()), remain)
    }

    private fun completeRing() {
        if (closing) return
        closing = true
        startService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACT_RING_DONE))
        val mins = AlarmService.CHECK_DELAY_MS / 60000L
        if (AlarmState.totalChecks > 0) showDone("起床成功", "$mins 分钟后会再提醒你，别又睡着了")
        else showDone("起床成功", "今天也要加油")
        handler.postDelayed({ finish() }, 2400L)
    }

    private fun onCheckTap() {
        if (closing) return
        val remain = AlarmState.totalChecks - (AlarmState.checkIndex + 1)
        val more = remain > 0
        closing = true
        startService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACT_CHECK_DONE))
        if (more) showDone("收到", "还会再提醒 $remain 次") else showDone("今天也要加油", "闹钟已全部结束")
        handler.postDelayed({ finish() }, 2000L)
    }

    private fun forceStop() {
        closing = true
        startService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACT_FORCE))
        showDone("已关闭", "今天也要加油")
        handler.postDelayed({ finish() }, 1500L)
    }

    private fun showDone(t: String, s: String) {
        breathe?.cancel()
        ringBtn.stop()
        for (v in listOf<View>(ringBox, checkBox, forceBox)) {
            v.animate().alpha(0f).setStartDelay(0).setDuration(240).setInterpolator(Ease.IN_OUT)
                .withEndAction { v.visibility = View.GONE }.start()
        }
        tvTitle.swapText("")
        doneTitle.text = t
        doneSub.text = s
        doneBox.visibility = View.VISIBLE
        doneBox.alpha = 1f
        doneTitle.reveal(220L, 14)
        doneSub.reveal(360L, 12)
    }
}
