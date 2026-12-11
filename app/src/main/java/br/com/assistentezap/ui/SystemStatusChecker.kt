package br.com.assistentezap.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import br.com.assistentezap.R
import br.com.assistentezap.accessibility.AssistantAccessibilityService

enum class StatusKey(val labelRes: Int, val runtimePermission: String? = null) {
    MICROPHONE(R.string.item_microphone, Manifest.permission.RECORD_AUDIO),
    CONTACTS(R.string.item_contacts, Manifest.permission.READ_CONTACTS),
    POST_NOTIFICATIONS(R.string.item_post_notifications, Manifest.permission.POST_NOTIFICATIONS),
    NOTIFICATION_ACCESS(R.string.item_notification_access),
    ACCESSIBILITY(R.string.item_accessibility),
    BATTERY(R.string.item_battery),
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

    /** Intent da tela de Configurações adequada; null para permissões de runtime (usar diálogo). */
    fun settingsIntent(key: StatusKey): Intent? = when (key) {
        StatusKey.NOTIFICATION_ACCESS -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        StatusKey.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        StatusKey.BATTERY -> Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        )
        StatusKey.WHATSAPP -> null
        else -> null
    }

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
