package com.wakeup.alarm

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.AnticipateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var timeView: TextView
    private lateinit var dateView: TextView
    private lateinit var nextView: TextView
    private lateinit var banner: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var fab: PlusView
    private val handler = Handler(Looper.getMainLooper())
    private var alarms: MutableList<Alarm> = mutableListOf()
    private var lastTime = ""
    private var needNotif = false
    private var needExact = false
    private val dateFmt = SimpleDateFormat("M月d日 EEEE", Locale.CHINA)
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private val tickR = object : Runnable {
        override fun run() {
            updateClock()
            updateNext()
            handler.postDelayed(this, 1000L)
        }
    }

    private fun lp(w: Int, h: Int, top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h)
        p.topMargin = dp(top)
        p.bottomMargin = dp(bottom)
        return p
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.BG
        window.setBackgroundDrawable(ColorDrawable(C.BG))
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        alarms = AlarmStore.load(this)
        Scheduler.rescheduleAll(this)

        val root = FrameLayout(this)
        val scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(24), dp(36), dp(24), dp(160))

        timeView = TextView(this)
        timeView.textSize = 88f
        timeView.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        timeView.setTextColor(C.TEXT)
        timeView.includeFontPadding = false

        dateView = TextView(this)
        dateView.textSize = 16f
        dateView.setTextColor(C.MUTED)

        nextView = TextView(this)
        nextView.textSize = 14f
        nextView.setTextColor(C.ACCENT)

        banner = TextView(this)
        banner.textSize = 13f
        banner.setTextColor(C.ACCENT)
        banner.background = roundBg(C.SURFACE, dp(20).toFloat())
        banner.setPadding(dp(18), dp(14), dp(18), dp(14))
        banner.visibility = View.GONE
        banner.pressable { openSettings() }

        listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL

        col.addView(timeView, lp(WRAP, WRAP))
        col.addView(dateView, lp(WRAP, WRAP, 6))
        col.addView(nextView, lp(WRAP, WRAP, 14))
        col.addView(banner, lp(MATCH, WRAP, 24))
        col.addView(listBox, lp(MATCH, WRAP, 32))
        scroll.addView(col, ViewGroup.LayoutParams(MATCH, WRAP))
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        fab = PlusView(this)
        val fp = FrameLayout.LayoutParams(dp(68), dp(68), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        fp.bottomMargin = dp(40)
        root.addView(fab, fp)
        fab.pressable { v ->
            val r = ObjectAnimator.ofFloat(v, View.ROTATION, v.rotation, v.rotation + 90f)
            r.duration = 560
            r.interpolator = OvershootInterpolator(2.2f)
            r.start()
            pickTime(7, 0) { h, m ->
                val a = Alarm(AlarmStore.nextId(alarms), h, m, true, true)
                alarms.add(a)
                commit(a)
                renderList(true)
                updateNext()
            }
        }

        setContentView(root)
        preferHighRefresh()
        renderList(true)
        updateClock()
        updateNext()
        intro()
    }

    private fun intro() {
        val hdr = listOf<View>(timeView, dateView, nextView)
        hdr.forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = dp(28).toFloat()
            v.animate().alpha(1f).translationY(0f).setStartDelay(80L * i).setDuration(700)
                .setInterpolator(DecelerateInterpolator(2.5f)).withLayer().start()
        }
        fab.scaleX = 0f
        fab.scaleY = 0f
        fab.animate().scaleX(1f).scaleY(1f).setStartDelay(350).setDuration(700)
            .setInterpolator(OvershootInterpolator(2.4f)).withLayer().start()
    }

    override fun onResume() {
        super.onResume()
        if (AlarmState.phase != AlarmState.PHASE_IDLE) {
            startActivity(Intent(this, AlarmActivity::class.java))
        }
        updateBanner()
        handler.removeCallbacks(tickR)
        handler.post(tickR)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tickR)
    }

    private fun updateBanner() {
        val nm = getSystemService(NotificationManager::class.java)
        needNotif = !nm.areNotificationsEnabled()
        needExact = !getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        val fullOff = Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()
        if (!needNotif && !needExact && !fullOff) {
            banner.visibility = View.GONE
            return
        }
        banner.text = if (needNotif) "通知权限未开启，闹钟界面无法弹出。点此去开启 ›"
        else if (needExact) "未允许「闹钟和提醒」，闹钟无法准时响。点此去开启 ›"
        else "未开启「全屏提醒」，锁屏时闹钟界面可能不弹出。点此去开启 ›"
        banner.visibility = View.VISIBLE
    }

    private fun openSettings() {
        val i = if (needNotif) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else if (needExact) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
        } else {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))
        }
        try {
            startActivity(i)
        } catch (e: Exception) {
        }
    }

    private fun fmt(a: Alarm): String = String.format(Locale.US, "%02d:%02d", a.hour, a.minute)

    private fun updateClock() {
        val c = Calendar.getInstance()
        val t = String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        val d = dateFmt.format(c.time)
        if (dateView.text.toString() != d) dateView.text = d
        setTime(t)
    }

    private fun styled(t: String): SpannableString {
        val s = SpannableString(t)
        s.setSpan(ForegroundColorSpan(C.ACCENT), 2, 3, 0)
        return s
    }

    private fun setTime(t: String) {
        if (t == lastTime) return
        val first = lastTime.isEmpty()
        lastTime = t
        if (first) {
            timeView.text = styled(t)
            return
        }
        timeView.animate().translationY(-dp(24).toFloat()).alpha(0f).setStartDelay(0).setDuration(160)
            .setInterpolator(AccelerateInterpolator(1.5f)).withLayer()
            .withEndAction {
                timeView.text = styled(lastTime)
                timeView.translationY = dp(24).toFloat()
                timeView.animate().translationY(0f).alpha(1f).setStartDelay(0).setDuration(520)
                    .setInterpolator(OvershootInterpolator(1.2f)).withLayer().start()
            }.start()
    }

    private fun setNext(t: String) {
        if (nextView.text.toString() != t) nextView.text = t
    }

    private fun updateNext() {
        var best = Long.MAX_VALUE
        for (a in alarms) if (a.enabled) best = minOf(best, Scheduler.nextTime(a.hour, a.minute))
        if (best == Long.MAX_VALUE) {
            setNext("没有开启的闹钟")
            return
        }
        val mins = (best - System.currentTimeMillis()) / 60000L
        val h = mins / 60L
        val m = mins % 60L
        val hs = if (h > 0L) "$h 小时 " else ""
        setNext("下次响铃 · $hs$m 分钟后")
    }

    private fun commit(a: Alarm?) {
        alarms.sortWith(compareBy<Alarm>({ it.hour }, { it.minute }))
        AlarmStore.save(this, alarms)
        if (a != null) Scheduler.schedule(this, a)
    }

    private fun pickTime(h: Int, m: Int, done: (Int, Int) -> Unit) {
        val d = TimePickerDialog(
            this, android.R.style.Theme_DeviceDefault_Dialog_Alert,
            TimePickerDialog.OnTimeSetListener { _, hh, mm -> done(hh, mm) },
            h, m, true
        )
        d.show()
    }

    private fun renderList(animateIn: Boolean) {
        listBox.removeAllViews()
        if (alarms.isEmpty()) {
            val e = TextView(this)
            e.text = "点下方 + 添加第一个闹钟"
            e.textSize = 15f
            e.setTextColor(C.MUTED)
            e.gravity = Gravity.CENTER
            e.setPadding(0, dp(48), 0, 0)
            listBox.addView(e, lp(MATCH, WRAP))
            return
        }
        alarms.forEachIndexed { i, a ->
            val row = makeRow(a)
            listBox.addView(row, lp(MATCH, WRAP, 0, 12))
            if (animateIn) {
                row.alpha = 0f
                row.translationY = dp(36).toFloat()
                row.animate().alpha(1f).translationY(0f).setStartDelay(70L * i).setDuration(560)
                    .setInterpolator(DecelerateInterpolator(2.5f)).withLayer().start()
            }
        }
    }

    private fun makeRow(a: Alarm): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = roundBg(C.SURFACE, dp(28).toFloat())
        row.setPadding(dp(24), dp(18), dp(22), dp(18))

        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL

        val t = TextView(this)
        t.text = fmt(a)
        t.textSize = 44f
        t.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        t.setTextColor(if (a.enabled) C.TEXT else C.MUTED)
        t.includeFontPadding = false

        val chip = TextView(this)
        chip.text = if (a.repeat) "每天" else "仅一次"
        chip.textSize = 13f
        chip.setTextColor(C.ACCENT)
        chip.setPadding(0, dp(10), dp(20), dp(2))

        left.addView(t)
        left.addView(chip)

        val toggle = ToggleView(this)
        toggle.setOn(a.enabled, false)

        row.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(toggle)

        t.pressable(onLong = { confirmDelete(a, row) }) {
            pickTime(a.hour, a.minute) { h, m ->
                a.hour = h
                a.minute = m
                a.enabled = true
                commit(a)
                renderList(false)
                updateNext()
            }
        }
        chip.pressable {
            a.repeat = !a.repeat
            chip.text = if (a.repeat) "每天" else "仅一次"
            AlarmStore.save(this, alarms)
        }
        toggle.pressable {
            a.enabled = !a.enabled
            toggle.setOn(a.enabled, true)
            val from = if (a.enabled) C.MUTED else C.TEXT
            val to = if (a.enabled) C.TEXT else C.MUTED
            val va = ValueAnimator.ofArgb(from, to)
            va.duration = 380
            va.addUpdateListener { t.setTextColor(it.animatedValue as Int) }
            va.start()
            AlarmStore.save(this, alarms)
            Scheduler.schedule(this, a)
            updateNext()
        }
        return row
    }

    private fun confirmDelete(a: Alarm, row: View) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("删除这个闹钟？")
            .setPositiveButton("删除") { _, _ ->
                Scheduler.cancel(this, a.id)
                alarms.remove(a)
                AlarmStore.save(this, alarms)
                row.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setStartDelay(0).setDuration(320)
                    .setInterpolator(AnticipateInterpolator())
                    .withEndAction {
                        renderList(false)
                        updateNext()
                    }.start()
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
