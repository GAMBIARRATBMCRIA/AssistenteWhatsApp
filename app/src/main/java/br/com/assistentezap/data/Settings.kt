package br.com.assistentezap.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Preferências do usuário (ARCHITECTURE §5). */
class Settings(private val context: Context) {
    private object Keys {
        val ttsRate = floatPreferencesKey("tts_rate")
        val ttsVolume = floatPreferencesKey("tts_volume")
        val confirmBeforeSend = booleanPreferencesKey("confirm_before_send")
        val proactiveAnnounce = booleanPreferencesKey("proactive_announce")
        val retentionHours = intPreferencesKey("retention_hours")
        val ttsVoice = stringPreferencesKey("tts_voice")
        val demoMode = booleanPreferencesKey("demo_mode")
        val asrCommandModel = stringPreferencesKey("asr_command_model")
        val asrDictationModel = stringPreferencesKey("asr_dictation_model")
    }

    val ttsRate: Flow<Float> = context.dataStore.data.map { it[Keys.ttsRate] ?: 1.0f }
    val ttsVolume: Flow<Float> = context.dataStore.data.map { it[Keys.ttsVolume] ?: 1.0f }
    val confirmBeforeSend: Flow<Boolean> = context.dataStore.data.map { it[Keys.confirmBeforeSend] ?: true }
    val proactiveAnnounce: Flow<Boolean> = context.dataStore.data.map { it[Keys.proactiveAnnounce] ?: false }
    val retentionHours: Flow<Int> = context.dataStore.data.map { it[Keys.retentionHours] ?: 24 }

    /** Pasta da voz Piper em `filesDir/models` (TD-05: miro-high escolhida pelo usuário). */
    val ttsVoice: Flow<String> = context.dataStore.data.map { it[Keys.ttsVoice] ?: "tts-miro-high" }
    /** Modelos de ASR por modo. TD-04: nemo-pt venceu em WER e latência nos dois modos (benchmark real 2026-12-11). */
    val asrCommandModel: Flow<String> = context.dataStore.data.map { it[Keys.asrCommandModel] ?: "nemo-pt" }
    val asrDictationModel: Flow<String> = context.dataStore.data.map { it[Keys.asrDictationModel] ?: "nemo-pt" }

    /** true = mensagens fictícias (Fase 02); false = notificações reais (Fase 03). Padrão true até validar a Fase 03. */
    val demoMode: Flow<Boolean> = context.dataStore.data.map { it[Keys.demoMode] ?: true }
    suspend fun setDemoMode(v: Boolean) = context.dataStore.edit { it[Keys.demoMode] = v }

    suspend fun setTtsVoice(v: String) = context.dataStore.edit { it[Keys.ttsVoice] = v }
    suspend fun setAsrCommandModel(v: String) = context.dataStore.edit { it[Keys.asrCommandModel] = v }
    suspend fun setAsrDictationModel(v: String) = context.dataStore.edit { it[Keys.asrDictationModel] = v }
    suspend fun setTtsRate(v: Float) = context.dataStore.edit { it[Keys.ttsRate] = v }
    suspend fun setTtsVolume(v: Float) = context.dataStore.edit { it[Keys.ttsVolume] = v }
    suspend fun setConfirmBeforeSend(v: Boolean) = context.dataStore.edit { it[Keys.confirmBeforeSend] = v }
    suspend fun setProactiveAnnounce(v: Boolean) = context.dataStore.edit { it[Keys.proactiveAnnounce] = v }
    suspend fun setRetentionHours(v: Int) = context.dataStore.edit { it[Keys.retentionHours] = v }
}
