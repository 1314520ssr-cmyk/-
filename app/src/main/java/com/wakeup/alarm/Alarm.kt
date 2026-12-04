package com.wakeup.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

data class Alarm(
    val id: Int,
    var hour: Int,
    var minute: Int,
    var enabled: Boolean,
    var days: Int,
    var label: String,
    var vibrate: Boolean,
    var checks: Int
)

object AlarmStore {
    private const val PREF = "alarms"
    private const val KEY = "list"

    fun load(ctx: Context): MutableList<Alarm> {
        val s = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val out = mutableListOf<Alarm>()
        try {
            val arr = JSONArray(s)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val d = if (o.has("d")) o.getInt("d") else if (o.optBoolean("r", true)) 127 else 0
                out.add(
                    Alarm(
                        o.getInt("id"), o.getInt("h"), o.getInt("m"), o.getBoolean("e"),
                        d, o.optString("l", ""), o.optBoolean("v", true), if (o.optInt("c", 5) > 0) 5 else 0
                    )
                )
            }
        } catch (e: Exception) {
        }
        out.sortWith(compareBy<Alarm>({ it.hour }, { it.minute }))
        return out
    }

    fun save(ctx: Context, list: List<Alarm>) {
        val arr = JSONArray()
        for (a in list) {
            arr.put(
                JSONObject().put("id", a.id).put("h", a.hour).put("m", a.minute)
                    .put("e", a.enabled).put("d", a.days).put("l", a.label)
                    .put("v", a.vibrate).put("c", a.checks)
            )
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun nextId(list: List<Alarm>): Int = (list.maxOfOrNull { it.id } ?: 0) + 1
}

object Scheduler {
    const val ACT_FIRE = "com.wakeup.alarm.FIRE"
    const val ACT_CHECK = "com.wakeup.alarm.CHECK"
    private const val CHECK_BASE = 100000

    fun nextTime(hour: Int, minute: Int, days: Int = 0): Long {
        val now = System.currentTimeMillis()
        for (add in 0..7) {
            val c = Calendar.getInstance()
            c.add(Calendar.DAY_OF_YEAR, add)
            c.set(Calendar.HOUR_OF_DAY, hour)
            c.set(Calendar.MINUTE, minute)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            val idx = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
            val dayOk = days == 0 || ((days shr idx) and 1) == 1
            if (dayOk && c.timeInMillis > now + 2000L) return c.timeInMillis
        }
        return now + 86400000L
    }

    private fun pending(ctx: Context, action: String, id: Int, req: Int, index: Int): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java)
            .setAction(action)
            .putExtra("id", id)
            .putExtra("index", index)
        return PendingIntent.getBroadcast(
            ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showIntent(ctx: Context): PendingIntent =
        PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun setClock(ctx: Context, at: Long, pi: PendingIntent) {
        try {
            val am = ctx.getSystemService(AlarmManager::class.java)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, showIntent(ctx)), pi)
        } catch (e: SecurityException) {
        }
    }

    fun schedule(ctx: Context, a: Alarm) {
        if (!a.enabled) {
            cancel(ctx, a.id)
            return
        }
        setClock(ctx, nextTime(a.hour, a.minute, a.days), pending(ctx, ACT_FIRE, a.id, a.id, 0))
    }

    fun cancel(ctx: Context, id: Int) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, ACT_FIRE, id, id, 0))
        cancelChecks(ctx, id)
    }

    fun scheduleCheck(ctx: Context, id: Int, index: Int, delayMs: Long) {
        setClock(ctx, System.currentTimeMillis() + delayMs, pending(ctx, ACT_CHECK, id, CHECK_BASE + id, index))
    }

    fun cancelChecks(ctx: Context, id: Int) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, ACT_CHECK, id, CHECK_BASE + id, 0))
    }

    fun rescheduleAll(ctx: Context) {
        for (a in AlarmStore.load(ctx)) schedule(ctx, a)
    }
}
