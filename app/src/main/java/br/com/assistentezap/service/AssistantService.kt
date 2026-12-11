package br.com.assistentezap.service

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import br.com.assistentezap.AssistenteApp
import br.com.assistentezap.R
import br.com.assistentezap.di.graph
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.ui.MainActivity
import android.app.PendingIntent

/** Foreground service. Fase 01: apenas ciclo de vida + log. */
class AssistantService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, AssistenteApp.CHANNEL_SERVICE)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.service_notification_title))
            .setContentText(getString(R.string.service_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        graph.serviceStatus.setForeground(true)
        Logger.i("Service", "foreground iniciado")
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        graph.serviceStatus.setForeground(false)
        Logger.i("Service", "foreground encerrado")
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 1
        fun start(context: Context) =
            context.startForegroundService(Intent(context, AssistantService::class.java))
        fun stop(context: Context) =
            context.stopService(Intent(context, AssistantService::class.java))
    }
}
