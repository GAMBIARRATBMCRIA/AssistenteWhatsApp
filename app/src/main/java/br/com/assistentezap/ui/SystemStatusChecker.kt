package br.com.assistentezap.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import br.com.assistentezap.R
import br.com.assistentezap.accessibility.AssistantAccessibilityService

/** Ordem = ordem da configuração inicial (PHASE_07 item 2). */
enum class StatusKey(val labelRes: Int, val runtimePermission: String? = null) {
    NOTIFICATION_ACCESS(R.string.item_notification_access),
    ACCESSIBILITY(R.string.item_accessibility),
    MICROPHONE(R.string.item_microphone, Manifest.permission.RECORD_AUDIO),
    CONTACTS(R.string.item_contacts, Manifest.permission.READ_CONTACTS),
    BATTERY(R.string.item_battery),
    ASSISTANT(R.string.item_assistant),
    POST_NOTIFICATIONS(R.string.item_post_notifications, Manifest.permission.POST_NOTIFICATIONS),
    WHATSAPP(R.string.item_whatsapp),
}

/** Estado real de cada permissão/pré-requisito (não presume nada). */
class SystemStatusChecker(private val context: Context) {

    fun isGranted(key: StatusKey): Boolean = when (key) {
        StatusKey.MICROPHONE, StatusKey.CONTACTS, StatusKey.POST_NOTIFICATIONS ->
            ContextCompat.checkSelfPermission(context, key.runtimePermission!!) ==
                PackageManager.PERMISSION_GRANTED
        StatusKey.NOTIFICATION_ACCESS ->
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        StatusKey.ACCESSIBILITY -> isAccessibilityEnabled()
        StatusKey.ASSISTANT ->
            context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
        StatusKey.BATTERY ->
            context.getSystemService(PowerManager::class.java)
                .isIgnoringBatteryOptimizations(context.packageName)
        StatusKey.WHATSAPP -> try {
            context.packageManager.getPackageInfo("com.whatsapp", 0); true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun snapshot(): Map<StatusKey, Boolean> = StatusKey.entries.associateWith { isGranted(it) }

    /**
     * Telas de Configurações a tentar, em ordem (a primeira que abrir vale); vazia para permissões de runtime
     * (usar diálogo). O papel de assistente não pode ser pedido por diálogo: só pela tela do sistema.
     */
    fun settingsIntents(key: StatusKey): List<Intent> = when (key) {
        StatusKey.NOTIFICATION_ACCESS -> listOf(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        StatusKey.ACCESSIBILITY -> listOf(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        StatusKey.BATTERY -> listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
        )
        StatusKey.ASSISTANT -> listOf(
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        )
        else -> emptyList()
    }

    /** Samsung: a tecla lateral é configurada à parte (sem intent pública conhecida) → instrução falada e escrita. */
    val isSamsung: Boolean get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    fun appDetailsIntent(): Intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}"),
    )

    private fun isAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val me = ComponentName(context, AssistantAccessibilityService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }
}
