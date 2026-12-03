package com.wakeup.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getIntExtra("id", 0)
        when (intent.action) {
            Scheduler.ACT_FIRE -> {
                val list = AlarmStore.load(ctx)
                val a = list.firstOrNull { it.id == id }
                if (a != null) {
                    if (a.days != 0) {
                        Scheduler.schedule(ctx, a)
                    } else {
                        a.enabled = false
                        AlarmStore.save(ctx, list)
                    }
                }
                start(ctx, id, AlarmState.PHASE_RING, 0)
            }
            Scheduler.ACT_CHECK -> start(ctx, id, AlarmState.PHASE_CHECK, intent.getIntExtra("index", 0))
        }
    }

    private fun start(ctx: Context, id: Int, phase: Int, index: Int) {
        val i = Intent(ctx, AlarmService::class.java)
            .setAction(AlarmService.ACT_START)
            .putExtra("id", id)
            .putExtra("phase", phase)
            .putExtra("index", index)
        ctx.startForegroundService(i)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Scheduler.rescheduleAll(ctx)
    }
}
