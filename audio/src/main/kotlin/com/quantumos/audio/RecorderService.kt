package com.quantumos.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/*
 * Keeps a recording alive with the screen off or another app in front.
 *
 * Android gives an app in the background silence instead of sound, without an error, unless a
 * foreground service of type "microphone" holds the right to it. Its notification has the only STOP
 * that can be reached from outside AUDIO.
 */
class RecorderService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    /** The newest request. Ending with an older one would leave the service running. */
    private var newestStart = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        newestStart = startId
        if (intent?.action == ACTION_STOP) {
            FieldRecorder.stop()
            if (FieldRecorder.phase.value == FieldRecorder.Phase.IDLE) stopSelf()
            return START_NOT_STICKY
        }
        val holdsMicrophone = runCatching {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        }.isSuccess
        if (!holdsMicrophone) {
            FieldRecorder.abandon("ANDROID REFUSED THE MICROPHONE")
            stopSelf()
            return START_NOT_STICKY
        }
        FieldRecorder.begin(this)
        scope.launch {
            FieldRecorder.phase.first { it == FieldRecorder.Phase.IDLE }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(newestStart)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        FieldRecorder.stop("ANDROID ENDED THE RECORDER")
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Field recorder", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, AudioActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RecorderService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("AUDIO // RECORDING")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .setOngoing(true)
            .setUsesChronometer(true)
            .addAction(
                Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), "STOP", stop)
                    .build()
            )
            .build()
    }

    companion object {
        private const val ACTION_STOP = "com.quantumos.audio.STOP"
        private const val CHANNEL_ID = "field_recorder"
        private const val NOTIFICATION_ID = 4101

        /** Call it with the microphone permission granted and AUDIO on screen. */
        fun start(context: Context) {
            if (!FieldRecorder.claim()) return
            runCatching { context.startForegroundService(Intent(context, RecorderService::class.java)) }
                .onFailure { FieldRecorder.abandon("ANDROID REFUSED THE RECORDER") }
        }
    }
}
