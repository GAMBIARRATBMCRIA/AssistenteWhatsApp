package br.com.assistentezap

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import br.com.assistentezap.di.AppGraph
import br.com.assistentezap.diagnostics.Logger

class AssistenteApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_SERVICE,
                getString(R.string.channel_service_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        Logger.i("App", "onCreate")
    }

    companion object {
        const val CHANNEL_SERVICE = "assistant_service"
    }
}
