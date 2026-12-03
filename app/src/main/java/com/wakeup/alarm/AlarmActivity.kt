package com.wakeup.alarm

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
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
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random

class AlarmActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var tvTitle: TextView
    private lateinit var clock: TextView
    private lateinit var ringBox: LinearLayout
    private lateinit var checkBox: LinearLayout
    private lateinit var doneBox: LinearLayout
    private lateinit var doneTitle: TextView
    private lateinit var doneSub: TextView
    private lateinit var closeBtn: TextView
    private lateinit var tipView: TextView
    private lateinit var countdown: TextView
    private lateinit var checkSub: TextView
    private lateinit var checkBtn: TextView
    private lateinit var forceView: TextView
    private var closing = false
    private var lastPhase = -1
    private var pulse: ValueAnimator? = null
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private val forceRun = Runnable { forceStop() }

    private val tickR = object : Runnable {
        override fun run() {
            val c = Calendar.getInstance()
            clock.text = String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
            if (AlarmState.phase == AlarmState.PHASE_CHECK && !closing) {
                val s = maxOf(0L, (AlarmState.checkDeadline - System.currentTimeMillis()) / 1000L)
                countdown.text = "$s 秒内点击，否则闹钟会继续响"
            }
            handler.postDelayed(this, 300L)
        }
    }

    private fun tv(size: Float, color: Int, family: String): TextView {
        val t = TextView(this)
        t.textSize = size
        t.setTextColor(color)
        t.typeface = Typeface.create(family, Typeface.NORMAL)
        t.gravity = Gravity.CENTER
        t.includeFontPadding = false
        return t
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
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(24), dp(56), dp(24), dp(96))

        tvTitle = tv(26f, C.ACCENT, "sans-serif-medium")
        clock = tv(76f, C.TEXT, "sans-serif-thin")
        col.addView(tvTitle, lp(WRAP, WRAP))
        col.addView(clock, lp(WRAP, WRAP, 10))

        val stage = FrameLayout(this)
        col.addView(stage, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        // ring: simple close
        ringBox = LinearLayout(this)
        ringBox.orientation = LinearLayout.VERTICAL
        ringBox.gravity = Gravity.CENTER_HORIZONTAL
        ringBox.visibility = View.GONE
        closeBtn = tv(24f, C.TEXT, "sans-serif-medium")
        closeBtn.text = "关闭闹钟"
        closeBtn.background = roundBg(C.SURFACE, dp(40).toFloat())
        closeBtn.pressable { completeRing() }
        ringBox.addView(closeBtn, lp(dp(240), dp(80)))
        tipView = tv(13f, C.MUTED, "sans-serif")
        ringBox.addView(tipView, lp(WRAP, WRAP, 24))
        stage.addView(ringBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))

        // check: tap to confirm
        checkBox = LinearLayout(this)
        checkBox.orientation = LinearLayout.VERTICAL
        checkBox.gravity = Gravity.CENTER_HORIZONTAL
        checkBox.visibility = View.GONE
        checkBtn = tv(32f, C.BG, "sans-serif-medium")
        checkBtn.text = "我醒了"
        val og = GradientDrawable()
        og.shape = GradientDrawable.OVAL
        og.setColor(C.ACCENT)
        checkBtn.background = og
        checkBtn.setOnClickListener { onCheckTap() }
        checkBtn.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        checkBox.addView(checkBtn, lp(dp(200), dp(200)))
        countdown = tv(14f, C.MUTED, "sans-serif")
        checkSub = tv(13f, C.MUTED, "sans-serif")
        checkBox.addView(countdown, lp(WRAP, WRAP, 40))
        checkBox.addView(checkSub, lp(WRAP, WRAP, 8))
        stage.addView(checkBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))

        // done
        doneBox = LinearLayout(this)
        doneBox.orientation = LinearLayout.VERTICAL
        doneBox.gravity = Gravity.CENTER_HORIZONTAL
        doneBox.visibility = View.GONE
        doneTitle = tv(34f, C.TEXT, "sans-serif-light")
        doneSub = tv(15f, C.MUTED, "sans-serif")
        doneBox.addView(doneTitle, lp(WRAP, WRAP))
        doneBox.addView(doneSub, lp(WRAP, WRAP, 14))
        stage.addView(doneBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))

        // force stop (long press)
        forceView = tv(13f, C.MUTED, "sans-serif")
        forceView.text = "强制关闭 · 长按 3 秒"
        forceView.alpha = 0.45f
        forceView.setPadding(dp(24), dp(16), dp(24), dp(16))
        forceView.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handler.postDelayed(forceRun, 3000L)
                    v.animate().scaleX(1.25f).scaleY(1.25f).alpha(1f).setStartDelay(0).setDuration(3000)
                        .setInterpolator(AccelerateInterpolator(2f)).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(forceRun)
                    v.animate().scaleX(1f).scaleY(1f).alpha(0.45f).setStartDelay(0).setDuration(420)
                        .setInterpolator(OvershootInterpolator(2f)).start()
                }
            }
            true
        }
        val fp = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        fp.bottomMargin = dp(28)
        root.addView(forceView, fp)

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
        pulse?.cancel()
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
        hide.animate().alpha(0f).translationY(-dp(20).toFloat()).setStartDelay(0).setDuration(220)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction { if (hide.alpha == 0f) hide.visibility = View.GONE }.start()
        show.visibility = View.VISIBLE
        show.alpha = 0f
        show.translationY = dp(30).toFloat()
        show.animate().alpha(1f).translationY(0f).setStartDelay(120).setDuration(520)
            .setInterpolator(DecelerateInterpolator(2.2f)).start()
    }

    private fun showRing() {
        pulse?.cancel()
        tvTitle.text = if (AlarmState.label.isBlank()) "起床啦" else AlarmState.label
        tipView.text = if (AlarmState.totalChecks > 0) "关闭后过几分钟会再确认你是否起床" else ""
        swap(ringBox, checkBox)
    }

    private fun showCheck() {
        tvTitle.text = "还醒着吗？"
        checkSub.text = "确认 " + (AlarmState.checkIndex + 1) + " / " + AlarmState.totalChecks
        swap(checkBox, ringBox)
        pulse?.cancel()
        val a = ValueAnimator.ofFloat(1f, 1.07f)
        a.duration = 900
        a.repeatMode = ValueAnimator.REVERSE
        a.repeatCount = ValueAnimator.INFINITE
        a.interpolator = AccelerateDecelerateInterpolator()
        a.addUpdateListener {
            val s = it.animatedValue as Float
            checkBtn.scaleX = s
            checkBtn.scaleY = s
        }
        a.start()
        pulse = a
    }

    private fun completeRing() {
        if (closing) return
        closing = true
        startService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACT_RING_DONE))
        val mins = AlarmService.CHECK_DELAY_MS / 60000L
        if (AlarmState.totalChecks > 0) showDone("起床成功", "$mins 分钟后我会再确认一次，别又睡着了。")
        else showDone("起床成功", "今天也要加油。")
        handler.postDelayed({ finish() }, 2600L)
    }

    private fun onCheckTap() {
        if (closing) return
        val more = AlarmState.checkIndex + 1 < AlarmState.totalChecks
        closing = true
        startService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACT_CHECK_DONE))
        if (more) showDone("收到", "还会再确认一次。") else showDone("今天也要加油", "闹钟已全部结束。")
        handler.postDelayed({ finish() }, 2200L)
    }

    private fun forceStop() {
        closing = true
        startService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACT_FORCE))
        showDone("已强制关闭", "今天也要加油。")
        handler.postDelayed({ finish() }, 1600L)
    }

    private fun showDone(t: String, s: String) {
        pulse?.cancel()
        for (v in listOf<View>(ringBox, checkBox, forceView)) {
            v.animate().alpha(0f).setStartDelay(0).setDuration(200)
                .withEndAction { v.visibility = View.GONE }.start()
        }
        tvTitle.text = ""
        doneTitle.text = t
        doneSub.text = s
        doneBox.visibility = View.VISIBLE
        doneBox.alpha = 0f
        doneBox.scaleX = 0.85f
        doneBox.scaleY = 0.85f
        doneBox.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(150).setDuration(600)
            .setInterpolator(OvershootInterpolator(1.4f)).start()
    }
}
