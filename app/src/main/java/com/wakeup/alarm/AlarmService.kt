package com.wakeup.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import kotlin.random.Random

object AlarmState {
    const val PHASE_IDLE = 0
    const val PHASE_RING = 1
    const val PHASE_CHECK = 2

    @Volatile var phase = PHASE_IDLE
    @Volatile var alarmId = 0
    @Volatile var checkIndex = 0
    @Volatile var lastTouch = 0L
    @Volatile var checkDeadline = 0L
    @Volatile var totalChecks = 2
    @Volatile var vibrate = true
    @Volatile var label = ""
    var listener: (() -> Unit)? = null

    fun notifyChanged() {
        Handler(Looper.getMainLooper()).post { listener?.invoke() }
    }
}

class AlarmService : Service() {
    companion object {
        const val ACT_START = "com.wakeup.alarm.START"
        const val ACT_RING_DONE = "com.wakeup.alarm.RING_DONE"
        const val ACT_CHECK_DONE = "com.wakeup.alarm.CHECK_DONE"
        const val ACT_FORCE = "com.wakeup.alarm.FORCE"
        const val CHANNEL = "alarm_channel"
        const val NOTIF_ID = 42
        const val CHECK_DELAY_MS = 5 * 60 * 1000L
        const val CHECK_COUNT = 2
        const val CHECK_WINDOW_MS = 30 * 1000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    @Volatile private var ttsState = 0
    @Volatile private var errs = 0
    private var player: MediaPlayer? = null
    private var wake: PowerManager.WakeLock? = null
    private var vibrator: Vibrator? = null
    private var audio: AudioManager? = null
    private var origVol = -1
    @Volatile private var running = false
    private var startTime = 0L
    private var outStart = 0L
    private var clipIds: List<Int> = emptyList()
    private var clipPos = 0

    private val lines = arrayOf(
        arrayOf("早上好，该起床啦。", "时间到了哦，起床吧。"),
        arrayOf("喂，别睡了，快起来。", "我知道你醒着，别装睡。"),
        arrayOf("还不起床吗？我可要一直叫下去了。", "快点睁开眼睛，坐起来。"),
        arrayOf("起床起床起床！不许再睡了！", "现在、马上、立刻，下床！")
    )
    private val checkLines = arrayOf(
        "还醒着吗？点一下屏幕上的按钮。",
        "别又睡着了，点一下按钮告诉我你起来了。"
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACT_RING_DONE -> {
                if (AlarmState.totalChecks > 0) Scheduler.scheduleCheck(this, AlarmState.alarmId, 0, CHECK_DELAY_MS)
                endAll()
            }
            ACT_CHECK_DONE -> {
                val next = AlarmState.checkIndex + 1
                if (next < AlarmState.totalChecks) Scheduler.scheduleCheck(this, AlarmState.alarmId, next, CHECK_DELAY_MS)
                endAll()
            }
            ACT_FORCE -> {
                Scheduler.cancelChecks(this, AlarmState.alarmId)
                endAll()
            }
            else -> begin(
                intent?.getIntExtra("id", 0) ?: 0,
                intent?.getIntExtra("phase", AlarmState.PHASE_RING) ?: AlarmState.PHASE_RING,
                intent?.getIntExtra("index", 0) ?: 0
            )
        }
        return START_NOT_STICKY
    }

    private fun begin(id: Int, phase: Int, index: Int) {
        stopOutput()
        val now = System.currentTimeMillis()
        val cfg = AlarmStore.load(this).firstOrNull { it.id == id }
        AlarmState.totalChecks = cfg?.checks ?: 5
        AlarmState.vibrate = cfg?.vibrate ?: true
        AlarmState.label = cfg?.label ?: ""
        AlarmState.alarmId = id
        AlarmState.phase = phase
        AlarmState.checkIndex = index
        AlarmState.lastTouch = now
        AlarmState.checkDeadline = now + CHECK_WINDOW_MS
        startTime = now
        outStart = now
        try {
            startForeground(NOTIF_ID, buildNotif(phase), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (e: Exception) {
        }
        acquireWake()
        startOutput()
        AlarmState.notifyChanged()
    }

    private fun endAll() {
        stopOutput()
        AlarmState.phase = AlarmState.PHASE_IDLE
        AlarmState.notifyChanged()
        stopForeground(STOP_FOREGROUND_REMOVE)
        releaseWake()
        stopSelf()
    }

    private fun buildNotif(phase: Int): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "闹钟", NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(null, null)
            ch.enableVibration(false)
            nm.createNotificationChannel(ch)
        }
        val i = Intent(this, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            this, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (phase == AlarmState.PHASE_CHECK) "还醒着吗？" else "起床啦")
            .setContentText("点开处理闹钟")
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun acquireWake() {
        releaseWake()
        val pm = getSystemService(PowerManager::class.java)
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wakeup:alarm")
        wake?.acquire(30 * 60 * 1000L)
    }

    private fun releaseWake() {
        try {
            if (wake?.isHeld == true) wake?.release()
        } catch (e: Exception) {
        }
        wake = null
    }

    private fun alarmAttrs(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

    private fun level(): Int {
        val now = System.currentTimeMillis()
        val elapsed = (now - startTime) / 1000L
        val idle = (now - AlarmState.lastTouch) / 1000L
        return minOf(3L, maxOf(elapsed / 60L, idle / 20L)).toInt()
    }

    private fun gap(): Long =
        if (AlarmState.phase == AlarmState.PHASE_CHECK) 5000L
        else maxOf(900L, 3200L - level() * 700L)

    private fun applyVolume() {
        val a = audio ?: return
        try {
            val max = a.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val frac = if (AlarmState.phase == AlarmState.PHASE_CHECK) 0.6f
            else minOf(1f, 0.6f + 0.13f * level())
            a.setStreamVolume(AudioManager.STREAM_ALARM, maxOf(1, (max * frac).toInt()), 0)
        } catch (e: Exception) {
        }
    }

    private fun startVibration() {
        try {
            val vm = getSystemService(VibratorManager::class.java)
            vibrator = vm.defaultVibrator
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 400, 700, 1200), 0))
        } catch (e: Exception) {
        }
    }

    private fun findClips(): List<Int> {
        val out = mutableListOf<Int>()
        for (i in 1..30) {
            val id = resources.getIdentifier("voice_$i", "raw", packageName)
            if (id != 0) out.add(id)
        }
        return out
    }

    private fun initTts() {
        tts = TextToSpeech(this) { status ->
            handler.post {
                val t = tts
                if (status == TextToSpeech.SUCCESS && t != null) {
                    val r = t.setLanguage(Locale.SIMPLIFIED_CHINESE)
                    if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED || r == TextToSpeech.ERROR) {
                        ttsState = 2
                    } else {
                        t.setAudioAttributes(alarmAttrs())
                        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) {
                                next()
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                errs++
                                next()
                            }
                        })
                        ttsState = 1
                    }
                } else {
                    ttsState = 2
                }
            }
        }
    }

    private fun next() {
        handler.postDelayed(loop, gap())
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val waited = System.currentTimeMillis() - outStart > 4000L
            if (clipIds.isNotEmpty()) {
                playClip()
            } else if (ttsState == 1 && errs < 3) {
                speakLine()
            } else if (ttsState == 2 || errs >= 3 || (ttsState == 0 && waited)) {
                playFallback()
            } else {
                handler.postDelayed(this, 300L)
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            applyVolume()
            if (AlarmState.phase == AlarmState.PHASE_CHECK && System.currentTimeMillis() > AlarmState.checkDeadline) {
                escalate()
            }
            handler.postDelayed(this, 2000L)
        }
    }

    private fun escalate() {
        AlarmState.phase = AlarmState.PHASE_RING
        val now = System.currentTimeMillis()
        startTime = now - 120000L
        AlarmState.lastTouch = now
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotif(AlarmState.PHASE_RING))
        AlarmState.notifyChanged()
    }

    private fun speakLine() {
        val t = tts ?: return
        val lv = level()
        val text = if (AlarmState.phase == AlarmState.PHASE_CHECK) {
            checkLines[Random.nextInt(checkLines.size)]
        } else {
            val pool = lines[lv]
            pool[Random.nextInt(pool.size)]
        }
        t.setSpeechRate(1.0f + 0.08f * lv)
        t.setPitch(1.15f)
        val res = t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime())
        if (res != TextToSpeech.SUCCESS) {
            errs++
            handler.postDelayed(loop, 1000L)
        }
    }

    private fun playClip() {
        try {
            val id = clipIds[clipPos % clipIds.size]
            clipPos++
            player?.release()
            val afd = resources.openRawResourceFd(id)
            val mp = MediaPlayer()
            mp.setAudioAttributes(alarmAttrs())
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.setOnCompletionListener { next() }
            mp.setOnErrorListener { _, _, _ ->
                handler.postDelayed(loop, 3000L)
                true
            }
            mp.prepare()
            mp.start()
            player = mp
        } catch (e: Exception) {
            handler.postDelayed(loop, 3000L)
        }
    }

    private fun playFallback() {
        if (player != null) return
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val mp = MediaPlayer()
            mp.setAudioAttributes(alarmAttrs())
            mp.setDataSource(this, uri)
            mp.isLooping = true
            mp.prepare()
            mp.start()
            player = mp
        } catch (e: Exception) {
        }
    }

    private fun startOutput() {
        running = true
        audio = getSystemService(AudioManager::class.java)
        if (origVol < 0) origVol = audio?.getStreamVolume(AudioManager.STREAM_ALARM) ?: -1
        clipIds = findClips()
        errs = 0
        if (clipIds.isEmpty() && tts == null) initTts()
        if (AlarmState.vibrate) startVibration()
        applyVolume()
        handler.post(loop)
        handler.postDelayed(tick, 2000L)
    }

    private fun stopOutput() {
        running = false
        handler.removeCallbacksAndMessages(null)
        try {
            tts?.stop()
        } catch (e: Exception) {
        }
        val p = player
        if (p != null) {
            try {
                p.stop()
            } catch (e: Exception) {
            }
            p.release()
        }
        player = null
        try {
            vibrator?.cancel()
        } catch (e: Exception) {
        }
        if (origVol >= 0) {
            try {
                audio?.setStreamVolume(AudioManager.STREAM_ALARM, origVol, 0)
            } catch (e: Exception) {
            }
            origVol = -1
        }
    }

    override fun onDestroy() {
        stopOutput()
        try {
            tts?.shutdown()
        } catch (e: Exception) {
        }
        tts = null
        releaseWake()
        super.onDestroy()
    }
}
