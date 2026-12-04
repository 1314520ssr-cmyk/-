package com.wakeup.alarm

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlarmManager
import android.app.Dialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var clock: ClockText
    private lateinit var periodView: TextView
    private lateinit var dateView: TextView
    private lateinit var nextView: TextView
    private lateinit var banner: TextView
    private lateinit var formatBtn: TextView
    private lateinit var headRow: LinearLayout
    private lateinit var headLine: View
    private lateinit var listBox: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private val rows = HashMap<Int, View>()
    private var alarms: MutableList<Alarm> = mutableListOf()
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
        val glow = GlowView(this)
        val gp = FrameLayout.LayoutParams(dp(380), dp(380), Gravity.TOP or Gravity.START)
        gp.leftMargin = -dp(130)
        gp.topMargin = dp(10)
        root.addView(glow, gp)
        val scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(28), dp(8), dp(28), dp(64))

        // top bar: 12/24h switch
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        formatBtn = tv("", 13f, C.MUTED, "sans-serif-medium")
        formatBtn.letterSpacing = 0.08f
        formatBtn.setPadding(dp(12), dp(14), dp(0), dp(14))
        top.addView(formatBtn, LinearLayout.LayoutParams(WRAP, WRAP))
        col.addView(top, lp(MATCH, WRAP))

        // hero
        periodView = tv(" ", 15f, C.MUTED)
        col.addView(periodView, lp(WRAP, WRAP, 24))
        clock = ClockText(this, 104f)
        col.addView(clock, lp(WRAP, WRAP, 2))
        dateView = tv("", 15f, C.MUTED)
        col.addView(dateView, lp(WRAP, WRAP, 10))
        nextView = tv("", 15f, C.ACCENT)
        col.addView(nextView, lp(WRAP, WRAP, 8))

        banner = tv("", 13f, C.ACCENT)
        banner.setPadding(0, dp(10), 0, dp(10))
        banner.visibility = View.GONE
        banner.pressable { openSettings() }
        col.addView(banner, lp(WRAP, WRAP, 16))

        // section header
        headRow = LinearLayout(this)
        headRow.orientation = LinearLayout.HORIZONTAL
        headRow.gravity = Gravity.CENTER_VERTICAL
        val title = tv("闹钟", 13f, C.MUTED, "sans-serif-medium")
        title.letterSpacing = 0.12f
        val plus = PlusView(this)
        headRow.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        headRow.addView(plus, LinearLayout.LayoutParams(dp(44), dp(44)))
        plus.pressable(0.9f) { v ->
            val r = ObjectAnimator.ofFloat(v, View.ROTATION, v.rotation, v.rotation + 90f)
            r.duration = 480
            r.interpolator = Ease.OUT
            r.start()
            openEditor(null)
        }
        col.addView(headRow, lp(MATCH, WRAP, 44))
        headLine = hairline()
        col.addView(headLine, lp(MATCH, hair()))

        listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL
        col.addView(listBox, lp(MATCH, WRAP))

        scroll.addView(col, ViewGroup.LayoutParams(MATCH, WRAP))
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        preferHighRefresh()

        formatBtn.text = if (Fmt.is24(this)) "24 小时" else "12 小时"
        formatBtn.pressable {
            Fmt.set24(this, !Fmt.is24(this))
            formatBtn.text = if (Fmt.is24(this)) "24 小时" else "12 小时"
            updateClock()
            renderList(-1)
        }

        renderList(-1)
        updateClock()
        updateNext()
        intro()
    }

    private fun rowIn(row: View, delay: Long, rise: Int) {
        if (row is LinearLayout && row.childCount == 2) {
            row.getChildAt(0).reveal(delay, rise)
            row.getChildAt(1).growLine(delay + 120L)
        } else {
            row.reveal(delay, rise)
        }
    }

    private fun intro() {
        val items = listOf<View>(periodView, clock, dateView, nextView, headRow)
        items.forEachIndexed { i, v -> v.reveal(50L * i, 14) }
        headLine.growLine(300L)
        for (i in 0 until listBox.childCount) rowIn(listBox.getChildAt(i), 340L + 60L * i, 10)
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
        banner.text = if (needNotif) "通知权限未开启，闹钟界面无法弹出  ›"
        else if (needExact) "未允许“闹钟和提醒”，闹钟无法准时响  ›"
        else "未开启“全屏提醒”，锁屏时可能不弹出  ›"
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

    private fun updateClock() {
        val c = Calendar.getInstance()
        val h24 = Fmt.is24(this)
        val h = c.get(Calendar.HOUR_OF_DAY)
        val d = dateFmt.format(c.time)
        dateView.swapText(d)
        val per = if (h24) " " else Fmt.period(h)
        periodView.swapText(per)
        clock.setText(Fmt.time(h, c.get(Calendar.MINUTE), h24), true)
    }

    private fun setNext(t: String) {
        nextView.swapText(t)
    }

    private fun updateNext() {
        var best = Long.MAX_VALUE
        for (a in alarms) if (a.enabled) best = minOf(best, Scheduler.nextTime(a.hour, a.minute, a.days))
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

    private fun renderList(newId: Int) {
        listBox.removeAllViews()
        rows.clear()
        if (alarms.isEmpty()) {
            val e = tv("还没有闹钟", 14f, C.MUTED)
            e.gravity = Gravity.CENTER
            e.setPadding(0, dp(56), 0, dp(24))
            listBox.addView(e, lp(MATCH, WRAP))
            return
        }
        for (a in alarms) {
            val row = makeRow(a)
            rows[a.id] = row
            listBox.addView(row, lp(MATCH, WRAP))
            if (a.id == newId) rowIn(row, 140L, 12)
        }
    }

    private fun summary(a: Alarm): String {
        val d = Fmt.daysText(a.days)
        return if (a.label.isBlank()) d else d + " · " + a.label
    }

    private fun makeRow(a: Alarm): View {
        val h24 = Fmt.is24(this)
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL

        val content = LinearLayout(this)
        content.orientation = LinearLayout.HORIZONTAL
        content.gravity = Gravity.CENTER_VERTICAL
        content.setPadding(0, dp(22), 0, dp(22))

        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL
        val tr = LinearLayout(this)
        tr.orientation = LinearLayout.HORIZONTAL
        tr.gravity = Gravity.BOTTOM
        val p = tv(Fmt.period(a.hour), 13f, C.MUTED)
        p.setPadding(0, 0, dp(8), dp(6))
        p.visibility = if (h24) View.GONE else View.VISIBLE
        val t = tv(Fmt.time(a.hour, a.minute, h24), 40f, if (a.enabled) C.TEXT else C.MUTED, "sans-serif-light")
        tr.addView(p, LinearLayout.LayoutParams(WRAP, WRAP))
        tr.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
        val sub = tv(summary(a), 13f, C.MUTED)
        left.addView(tr, lp(WRAP, WRAP))
        left.addView(sub, lp(WRAP, WRAP, 8))

        val toggle = ToggleView(this)
        toggle.setOn(a.enabled, false)
        content.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
        content.addView(toggle, LinearLayout.LayoutParams(WRAP, WRAP))

        content.pressable(0.985f) { openEditor(a) }
        toggle.pressable(0.9f) {
            a.enabled = !a.enabled
            toggle.setOn(a.enabled, true)
            val from = if (a.enabled) C.MUTED else C.TEXT
            val to = if (a.enabled) C.TEXT else C.MUTED
            val va = ValueAnimator.ofArgb(from, to)
            va.duration = 320
            va.interpolator = Ease.IN_OUT
            va.addUpdateListener { t.setTextColor(it.animatedValue as Int) }
            va.start()
            AlarmStore.save(this, alarms)
            Scheduler.schedule(this, a)
            updateNext()
        }

        wrap.addView(content, lp(MATCH, WRAP))
        wrap.addView(hairline(), lp(MATCH, hair()))
        return wrap
    }

    private fun deleteAlarm(a: Alarm) {
        Scheduler.cancel(this, a.id)
        alarms.remove(a)
        AlarmStore.save(this, alarms)
        updateNext()
        val row = rows[a.id]
        if (row == null) {
            renderList(-1)
            return
        }
        val h = row.height
        val params = row.layoutParams
        val an = ValueAnimator.ofFloat(0f, 1f)
        an.startDelay = 200L
        an.duration = 380L
        an.interpolator = Ease.IN_OUT
        an.addUpdateListener {
            val f = it.animatedValue as Float
            params.height = (h * (1f - f)).toInt()
            row.layoutParams = params
            row.alpha = 1f - f
        }
        an.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                renderList(-1)
            }
        })
        an.start()
    }

    private fun settingRow(title: String, right: View, fill: Boolean): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.minimumHeight = dp(58)
        r.addView(tv(title, 16f, C.TEXT), LinearLayout.LayoutParams(WRAP, WRAP))
        val rp = if (fill) LinearLayout.LayoutParams(0, WRAP, 1f) else LinearLayout.LayoutParams(0, WRAP, 1f)
        val holder = LinearLayout(this)
        holder.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        if (fill) holder.addView(right, LinearLayout.LayoutParams(MATCH, WRAP))
        else holder.addView(right, LinearLayout.LayoutParams(WRAP, WRAP))
        r.addView(holder, rp)
        return r
    }

    private fun chipBg(): GradientDrawable {
        val g = GradientDrawable()
        g.cornerRadius = dp(20).toFloat()
        g.setColor(C.SURFACE)
        g.setStroke(dp(1), C.FAINT)
        return g
    }

    private fun openEditor(src: Alarm?) {
        val isNew = src == null
        var hour = src?.hour ?: 7
        var minute = src?.minute ?: 0
        var days = src?.days ?: 127
        var vib = src?.vibrate ?: true
        var checks = if ((src?.checks ?: 5) > 0) 5 else 0
        val h24 = Fmt.is24(this)

        val dlg = Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val w = dlg.window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(MATCH, WRAP)
            w.setGravity(Gravity.BOTTOM)
            w.setDimAmount(0.55f)
            w.setWindowAnimations(0)
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dlg.setCanceledOnTouchOutside(true)

        val sv = ScrollView(this)
        val bg = GradientDrawable()
        bg.setColor(C.SURFACE)
        val rad = dp(28).toFloat()
        bg.cornerRadii = floatArrayOf(rad, rad, rad, rad, 0f, 0f, 0f, 0f)
        sv.background = bg
        sv.isVerticalScrollBarEnabled = false
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(28), dp(14), dp(28), dp(32))
        sv.addView(box, ViewGroup.LayoutParams(MATCH, WRAP))

        fun close() {
            sv.animate().translationY(dp(720).toFloat()).setStartDelay(0).setDuration(340)
                .setInterpolator(Ease.IN).withLayer()
                .withEndAction { dlg.dismiss() }.start()
        }

        // handle
        val handleLp = LinearLayout.LayoutParams(dp(36), dp(4))
        handleLp.gravity = Gravity.CENTER_HORIZONTAL
        val handle = View(this)
        handle.background = roundBg(C.FAINT, dp(2).toFloat())
        box.addView(handle, handleLp)

        // time
        val periodTv = tv(" ", 13f, C.MUTED)
        val timeTv = tv("", 64f, C.TEXT, "sans-serif-thin")
        val tbox = LinearLayout(this)
        tbox.orientation = LinearLayout.VERTICAL
        tbox.gravity = Gravity.CENTER_HORIZONTAL
        tbox.addView(periodTv, lp(WRAP, WRAP))
        tbox.addView(timeTv, lp(WRAP, WRAP, 6))
        tbox.addView(tv("点按时间修改", 12f, C.MUTED), lp(WRAP, WRAP, 10))
        fun refreshTime() {
            periodTv.swapText(if (h24) " " else Fmt.period(hour))
            timeTv.swapText(Fmt.time(hour, minute, h24))
        }
        refreshTime()
        tbox.pressable(0.98f) {
            val tp = TimePickerDialog(
                this, android.R.style.Theme_DeviceDefault_Dialog_Alert,
                TimePickerDialog.OnTimeSetListener { _, hh, mm ->
                    hour = hh
                    minute = mm
                    refreshTime()
                },
                hour, minute, h24
            )
            tp.show()
        }
        box.addView(tbox, lp(MATCH, WRAP, 24, 18))
        box.addView(hairline(), lp(MATCH, hair()))

        // label
        val et = EditText(this)
        et.setText(src?.label ?: "")
        et.hint = "无"
        et.setHintTextColor(C.FAINT)
        et.setTextColor(C.TEXT)
        et.textSize = 16f
        et.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        et.setSingleLine(true)
        et.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(12))
        et.background = null
        et.setPadding(0, dp(8), 0, dp(8))
        box.addView(settingRow("标签", et, true), lp(MATCH, WRAP))
        box.addView(hairline(), lp(MATCH, hair()))

        // repeat
        val daysTv = tv(Fmt.daysText(days), 14f, C.MUTED)
        box.addView(settingRow("重复", daysTv, false), lp(MATCH, WRAP))
        val dayNames = arrayOf("一", "二", "三", "四", "五", "六", "日")
        val dayViews = ArrayList<TextView>()
        val dayRow = LinearLayout(this)
        dayRow.orientation = LinearLayout.HORIZONTAL
        fun syncDays(animate: Boolean) {
            for (k in 0 until 7) styleChip(dayViews[k], ((days shr k) and 1) == 1, animate)
            daysTv.swapText(Fmt.daysText(days))
        }
        dayRow.gravity = Gravity.CENTER_VERTICAL
        for (i in 0 until 7) {
            val v = tv(dayNames[i], 14f, C.MUTED)
            v.gravity = Gravity.CENTER
            v.background = chipBg()
            dayViews.add(v)
            styleChip(v, ((days shr i) and 1) == 1, false)
            v.pressable(0.92f) {
                days = days xor (1 shl i)
                syncDays(true)
            }
            dayRow.addView(v, LinearLayout.LayoutParams(dp(36), dp(36)))
            if (i < 6) dayRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        }
        box.addView(dayRow, lp(MATCH, WRAP, 6))

        val presets = LinearLayout(this)
        presets.orientation = LinearLayout.HORIZONTAL
        val presetNames = arrayOf("仅一次", "每天", "工作日")
        val presetValues = intArrayOf(0, 127, 31)
        for (i in 0 until 3) {
            val pv = tv(presetNames[i], 13f, C.ACCENT)
            pv.setPadding(0, dp(10), dp(24), dp(10))
            pv.pressable {
                days = presetValues[i]
                syncDays(true)
            }
            presets.addView(pv, LinearLayout.LayoutParams(WRAP, WRAP))
        }
        box.addView(presets, lp(WRAP, WRAP, 6, 8))
        box.addView(hairline(), lp(MATCH, hair()))

        // vibrate
        val vibToggle = ToggleView(this)
        vibToggle.setOn(vib, false)
        vibToggle.pressable(0.9f) {
            vib = !vib
            vibToggle.setOn(vib, true)
        }
        box.addView(settingRow("震动", vibToggle, false), lp(MATCH, WRAP))
        box.addView(hairline(), lp(MATCH, hair()))

        // wake check
        val seg = SegView(this, arrayOf("关", "5 次"))
        seg.select(if (checks > 0) 1 else 0, false)
        seg.onSelect = { checks = if (it == 1) 5 else 0 }
        box.addView(settingRow("起床提醒", seg, false), lp(MATCH, WRAP))
        box.addView(tv("关闭闹钟后每隔 5 分钟提醒一次，共 5 次；没点“我醒了”就继续响", 12f, C.MUTED), lp(WRAP, WRAP, 0, 4))

        // footer
        val footer = LinearLayout(this)
        footer.orientation = LinearLayout.HORIZONTAL
        footer.gravity = Gravity.CENTER_VERTICAL
        if (!isNew) {
            val del = tv("删除", 16f, C.DANGER)
            del.setPadding(0, dp(14), dp(28), dp(14))
            del.pressable {
                if (src != null) deleteAlarm(src)
                close()
            }
            footer.addView(del, LinearLayout.LayoutParams(WRAP, WRAP))
        }
        val save = tv("保存", 16f, C.BG, "sans-serif-medium")
        save.gravity = Gravity.CENTER
        save.background = roundBg(C.TEXT, dp(27).toFloat())
        save.pressable(0.98f) {
            val lb = et.text.toString().trim()
            var id = -1
            if (src == null) {
                val a = Alarm(AlarmStore.nextId(alarms), hour, minute, true, days, lb, vib, checks)
                alarms.add(a)
                commit(a)
                id = a.id
            } else {
                src.hour = hour
                src.minute = minute
                src.enabled = true
                src.days = days
                src.label = lb
                src.vibrate = vib
                src.checks = checks
                commit(src)
            }
            renderList(id)
            updateNext()
            close()
        }
        footer.addView(save, LinearLayout.LayoutParams(0, dp(54), 1f))
        box.addView(footer, lp(MATCH, WRAP, 28))

        dlg.setContentView(sv)
        sv.translationY = dp(720).toFloat()
        dlg.show()
        sv.animate().translationY(0f).setStartDelay(0).setDuration(520)
            .setInterpolator(Ease.OUT).withLayer().start()
        var k = 0
        for (i in 0 until box.childCount) {
            val ch = box.getChildAt(i)
            if (ch === handle) continue
            val d = 150L + 40L * k
            if (ch.layoutParams.height == hair()) ch.growLine(d) else ch.reveal(d, 10)
            k++
        }
    }
}
