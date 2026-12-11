package br.com.assistentezap.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.com.assistentezap.diagnostics.Logger

/** Fase 01: só registra o boot. Listener e a11y são religados pelo próprio sistema. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Logger.i("Boot", "BOOT_COMPLETED")
    }
}
