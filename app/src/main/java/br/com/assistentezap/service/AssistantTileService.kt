package br.com.assistentezap.service

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.TileService
import br.com.assistentezap.ui.MainActivity

/** Alternativa de ativação (apoio): ladrilho nas Configurações rápidas abre a conversa já escutando. */
class AssistantTileService : TileService() {
    override fun onClick() {
        val intent = Intent(this, MainActivity::class.java).putExtra("chat", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivityAndCollapse(PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }
}
