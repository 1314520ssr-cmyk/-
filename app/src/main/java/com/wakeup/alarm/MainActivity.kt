package com.wakeup.alarm

import android.Manifest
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
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputFilter
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var timeView: TextView
    private lateinit var periodView: TextView
    private lateinit var dateView: TextView
    private lateinit var nextView: TextView
    private lateinit var banner: TextView
    private lateinit var formatBtn: TextView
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

    private fun label(text: String, size: Float, color: Int): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = size
        t.setTextColor(color)
        return t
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
        col.setPadding(dp(24), dp(56), dp(24), dp(160))

        periodView = label("", 22f, C.MUTED)
        periodView.setPadding(0, 0, dp(10), dp(14))
        timeView = TextView(this)
        timeView.textSize = 88f
        timeView.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        timeView.setTextColor(C.TEXT)
        timeView.includeFontPadding = false
        val timeRow = LinearLayout(this)
        timeRow.orientation = LinearLayout.HORIZONTAL
        timeRow.gravity = Gravity.BOTTOM
        timeRow.addView(periodView, LinearLayout.LayoutParams(WRAP, WRAP))
        timeRow.addView(timeView, LinearLayout.LayoutParams(WRAP, WRAP))

        dateView = label("", 16f, C.MUTED)
        nextView = label("", 14f, C.ACCENT)

        banner = label("", 13f, C.ACCENT)
        banner.background = roundBg(C.SURFACE, dp(20).toFloat())
        banner.setPadding(dp(18), dp(14), dp(18), dp(14))
        banner.visibility = View.GONE
        banner.pressable { openSettings() }

        listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL

        col.addView(timeRow, lp(WRAP, WRAP))
        col.addView(dateView, lp(WRAP, WRAP, 6))
        col.addView(nextView, lp(WRAP, WRAP, 14))
        col.addView(banner, lp(MATCH, WRAP, 24))
        col.addView(listBox, lp(MATCH, WRAP, 32))
        scroll.addView(col, ViewGroup.LayoutParams(MATCH, WRAP))
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        formatBtn = label("", 12f, C.MUTED)
        formatBtn.background = roundBg(C.SURFACE, dp(16).toFloat())
        formatBtn.setPadding(dp(14), dp(8), dp(14), dp(8))
        formatBtn.text = if (Fmt.is24(this)) "24小时制" else "12小时制"
        val bp = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END)
        bp.topMargin = dp(14)
        bp.rightMargin = dp(20)
        root.addView(formatBtn, bp)
        formatBtn.pressable {
            Fmt.set24(this, !Fmt.is24(this))
            formatBtn.text = if (Fmt.is24(this)) "24小时制" else "12小时制"
            updateClock()
            renderList(false)
        }

        fab = PlusView(this)
        val fp = FrameLayout.LayoutParams(dp(68), dp(68), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        fp.bottomMargin = dp(40)
        root.addView(fab, fp)
        fab.pressable { v ->
            val r = ObjectAnimator.ofFloat(v, View.ROTATION, v.rotation, v.rotation + 90f)
            r.duration = 560
            r.interpolator = OvershootInterpolator(2.2f)
            r.start()
            openEditor(null)
        }

        setContentView(root)
        preferHighRefresh()
        renderList(true)
        updateClock()
        updateNext()
        intro()
    }

    private fun intro() {
        val hdr = listOf<View>(periodView, timeView, dateView, nextView)
        hdr.forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = dp(28).toFloat()
            v.animate().alpha(1f).translationY(0f).setStartDelay(60L * i).setDuration(700)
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

    private fun updateClock() {
        val c = Calendar.getInstance()
        val h24 = Fmt.is24(this)
        val h = c.get(Calendar.HOUR_OF_DAY)
        val t = Fmt.time(h, c.get(Calendar.MINUTE), h24)
        val d = dateFmt.format(c.time)
        if (dateView.text.toString() != d) dateView.text = d
        periodView.visibility = if (h24) View.GONE else View.VISIBLE
        periodView.text = Fmt.period(h)
        setTime(t)
    }

    private fun styled(t: String): SpannableString {
        val s = SpannableString(t)
        val i = t.indexOf(':')
        if (i >= 0) s.setSpan(ForegroundColorSpan(C.ACCENT), i, i + 1, 0)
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

    private fun renderList(animateIn: Boolean) {
        listBox.removeAllViews()
        if (alarms.isEmpty()) {
            val e = label("点下方 + 添加第一个闹钟", 15f, C.MUTED)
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

    private fun summary(a: Alarm): String {
        val d = Fmt.daysText(a.days)
        return if (a.label.isBlank()) d else d + " · " + a.label
    }

    private fun makeRow(a: Alarm): View {
        val h24 = Fmt.is24(this)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = roundBg(C.SURFACE, dp(28).toFloat())
        row.setPadding(dp(24), dp(18), dp(22), dp(18))

        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL

        val tr = LinearLayout(this)
        tr.orientation = LinearLayout.HORIZONTAL
        tr.gravity = Gravity.BOTTOM
        val p = label(Fmt.period(a.hour), 14f, if (a.enabled) C.MUTED else C.SURFACE2)
        p.setPadding(0, 0, dp(8), dp(7))
        p.visibility = if (h24) View.GONE else View.VISIBLE
        val t = TextView(this)
        t.text = Fmt.time(a.hour, a.minute, h24)
        t.textSize = 44f
        t.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        t.setTextColor(if (a.enabled) C.TEXT else C.MUTED)
        t.includeFontPadding = false
        tr.addView(p, LinearLayout.LayoutParams(WRAP, WRAP))
        tr.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))

        val sub = label(summary(a), 13f, C.ACCENT)
        sub.setPadding(0, dp(10), dp(12), dp(2))

        left.addView(tr)
        left.addView(sub)

        val toggle = ToggleView(this)
        toggle.setOn(a.enabled, false)

        row.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(toggle)

        row.pressable { openEditor(a) }
        toggle.pressable {
            a.enabled = !a.enabled
            toggle.setOn(a.enabled, true)
            val from = if (a.enabled) C.MUTED else C.TEXT
            val to = if (a.enabled) C.TEXT else C.MUTED
            val va = ValueAnimator.ofArgb(from, to)
            va.duration = 380
            va.addUpdateListener { t.setTextColor(it.animatedValue as Int) }
            va.start()
            p.setTextColor(if (a.enabled) C.MUTED else C.SURFACE2)
            AlarmStore.save(this, alarms)
            Scheduler.schedule(this, a)
            updateNext()
        }
        return row
    }

    private fun openEditor(src: Alarm?) {
        val isNew = src == null
        var hour = src?.hour ?: 7
        var minute = src?.minute ?: 0
        var days = src?.days ?: 127
        var vib = src?.vibrate ?: true
        var checks = src?.checks ?: 2
        val h24 = Fmt.is24(this)

        val dlg = Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val w = dlg.window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(MATCH, WRAP)
            w.setGravity(Gravity.BOTTOM)
            w.setDimAmount(0.6f)
            w.setWindowAnimations(0)
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dlg.setCanceledOnTouchOutside(true)

        val sv = ScrollView(this)
        val bg = GradientDrawable()
        bg.setColor(C.SURFACE)
        val r = dp(32).toFloat()
        bg.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        sv.background = bg
        sv.isVerticalScrollBarEnabled = false
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(24), dp(28), dp(24), dp(28))
        sv.addView(box, ViewGroup.LayoutParams(MATCH, WRAP))

        fun close() {
            sv.animate().translationY(dp(700).toFloat()).setStartDelay(0).setDuration(320)
                .setInterpolator(AccelerateInterpolator(2f)).withLayer()
                .withEndAction { dlg.dismiss() }.start()
        }

        // time
        val periodTv = label("", 18f, C.MUTED)
        periodTv.setPadding(0, 0, dp(10), dp(10))
        val timeTv = TextView(this)
        timeTv.textSize = 60f
        timeTv.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        timeTv.setTextColor(C.TEXT)
        timeTv.includeFontPadding = false
        val timeRow = LinearLayout(this)
        timeRow.orientation = LinearLayout.HORIZONTAL
        timeRow.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        timeRow.addView(periodTv, LinearLayout.LayoutParams(WRAP, WRAP))
        timeRow.addView(timeTv, LinearLayout.LayoutParams(WRAP, WRAP))
        fun refreshTime() {
            periodTv.visibility = if (h24) View.GONE else View.VISIBLE
            periodTv.text = Fmt.period(hour)
            timeTv.text = Fmt.time(hour, minute, h24)
        }
        refreshTime()
        timeRow.pressable {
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
        box.addView(timeRow, lp(MATCH, WRAP))
        val hint = label("点击时间可修改", 12f, C.MUTED)
        hint.gravity = Gravity.CENTER
        box.addView(hint, lp(MATCH, WRAP, 6))

        // label
        val et = EditText(this)
        et.setText(src?.label ?: "")
        et.hint = "标签（可选，如：上班）"
        et.setHintTextColor(C.MUTED)
        et.setTextColor(C.TEXT)
        et.textSize = 16f
        et.setSingleLine(true)
        et.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(12))
        et.background = roundBg(C.SURFACE2, dp(16).toFloat())
        et.setPadding(dp(16), dp(14), dp(16), dp(14))
        box.addView(et, lp(MATCH, WRAP, 22))

        // repeat
        box.addView(label("重复", 13f, C.MUTED), lp(WRAP, WRAP, 24))
        val dayNames = arrayOf("一", "二", "三", "四", "五", "六", "日")
        val dayViews = ArrayList<TextView>()
        val dayRow = LinearLayout(this)
        dayRow.orientation = LinearLayout.HORIZONTAL
        fun styleDay(v: TextView, on: Boolean, animate: Boolean) {
            v.setTextColor(if (on) C.BG else C.TEXT)
            if (animate) tint(v, if (on) C.ACCENT else C.SURFACE2, if (on) C.SURFACE2 else C.ACCENT)
            else (v.background as GradientDrawable).setColor(if (on) C.ACCENT else C.SURFACE2)
        }
        for (i in 0 until 7) {
            val v = label(dayNames[i], 15f, C.TEXT)
            v.gravity = Gravity.CENTER
            v.background = roundBg(C.SURFACE2, dp(20).toFloat())
            styleDay(v, ((days shr i) and 1) == 1, false)
            dayViews.add(v)
            v.pressable {
                days = days xor (1 shl i)
                styleDay(v, ((days shr i) and 1) == 1, true)
            }
            val cell = FrameLayout(this)
            cell.addView(v, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
            dayRow.addView(cell, LinearLayout.LayoutParams(0, dp(44), 1f))
        }
        box.addView(dayRow, lp(MATCH, WRAP, 10))

        val presets = LinearLayout(this)
        presets.orientation = LinearLayout.HORIZONTAL
        val presetNames = arrayOf("仅一次", "每天", "工作日")
        val presetValues = intArrayOf(0, 127, 31)
        for (i in 0 until 3) {
            val pv = label(presetNames[i], 13f, C.ACCENT)
            pv.gravity = Gravity.CENTER
            pv.background = roundBg(C.SURFACE2, dp(16).toFloat())
            pv.setPadding(dp(16), dp(9), dp(16), dp(9))
            pv.pressable {
                days = presetValues[i]
                for (k in 0 until 7) styleDay(dayViews[k], ((days shr k) and 1) == 1, true)
            }
            val lpp = LinearLayout.LayoutParams(WRAP, WRAP)
            lpp.rightMargin = dp(10)
            presets.addView(pv, lpp)
        }
        box.addView(presets, lp(WRAP, WRAP, 12))

        // vibrate
        val vibRow = LinearLayout(this)
        vibRow.orientation = LinearLayout.HORIZONTAL
        vibRow.gravity = Gravity.CENTER_VERTICAL
        val vibLabel = label("震动", 16f, C.TEXT)
        val vibToggle = ToggleView(this)
        vibToggle.setOn(vib, false)
        vibToggle.pressable {
            vib = !vib
            vibToggle.setOn(vib, true)
        }
        vibRow.addView(vibLabel, LinearLayout.LayoutParams(0, WRAP, 1f))
        vibRow.addView(vibToggle)
        box.addView(vibRow, lp(MATCH, WRAP, 26))

        // checks
        box.addView(label("起床回查", 16f, C.TEXT), lp(WRAP, WRAP, 26))
        val checkHint = label("关闭闹钟后每隔 4 分钟确认一次，没点“我醒了”就继续响", 12f, C.MUTED)
        box.addView(checkHint, lp(WRAP, WRAP, 6))
        val checkViews = ArrayList<TextView>()
        val checkRow = LinearLayout(this)
        checkRow.orientation = LinearLayout.HORIZONTAL
        val checkNames = arrayOf("关闭", "1 次", "2 次")
        fun styleCheck(v: TextView, on: Boolean, animate: Boolean) {
            v.setTextColor(if (on) C.BG else C.TEXT)
            if (animate) tint(v, if (on) C.ACCENT else C.SURFACE2, if (on) C.SURFACE2 else C.ACCENT)
            else (v.background as GradientDrawable).setColor(if (on) C.ACCENT else C.SURFACE2)
        }
        for (i in 0 until 3) {
            val cv = label(checkNames[i], 15f, C.TEXT)
            cv.gravity = Gravity.CENTER
            cv.background = roundBg(C.SURFACE2, dp(20).toFloat())
            styleCheck(cv, checks == i, false)
            checkViews.add(cv)
            cv.pressable {
                val old = checks
                checks = i
                if (old != i) {
                    styleCheck(checkViews[old], false, true)
                    styleCheck(cv, true, true)
                }
            }
            val cp = LinearLayout.LayoutParams(0, dp(44), 1f)
            cp.rightMargin = if (i < 2) dp(10) else 0
            checkRow.addView(cv, cp)
        }
        box.addView(checkRow, lp(MATCH, WRAP, 12))

        // buttons
        val btnRow = LinearLayout(this)
        btnRow.orientation = LinearLayout.HORIZONTAL
        btnRow.gravity = Gravity.CENTER_VERTICAL
        val del = label("删除", 16f, C.DANGER)
        del.setPadding(dp(8), dp(12), dp(20), dp(12))
        del.visibility = if (isNew) View.INVISIBLE else View.VISIBLE
        if (!isNew) {
            del.pressable {
                if (src != null) {
                    Scheduler.cancel(this, src.id)
                    alarms.remove(src)
                    AlarmStore.save(this, alarms)
                    renderList(false)
                    updateNext()
                }
                close()
            }
        }
        val save = label("保存", 17f, C.BG)
        save.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        save.gravity = Gravity.CENTER
        save.background = roundBg(C.ACCENT, dp(28).toFloat())
        save.pressable {
            val lb = et.text.toString().trim()
            if (src == null) {
                val a = Alarm(AlarmStore.nextId(alarms), hour, minute, true, days, lb, vib, checks)
                alarms.add(a)
                commit(a)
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
            renderList(isNew)
            updateNext()
            close()
        }
        btnRow.addView(del, LinearLayout.LayoutParams(WRAP, WRAP))
        btnRow.addView(save, LinearLayout.LayoutParams(0, dp(56), 1f))
        box.addView(btnRow, lp(MATCH, WRAP, 30))

        dlg.setContentView(sv)
        sv.translationY = dp(700).toFloat()
        dlg.show()
        sv.animate().translationY(0f).setStartDelay(0).setDuration(560)
            .setInterpolator(DecelerateInterpolator(3f)).withLayer().start()
    }
}
