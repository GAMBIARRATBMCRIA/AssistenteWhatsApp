package br.com.assistentezap.dialog

/** Preferências que o diálogo lê/altera por voz. */
interface DialogSettings {
    suspend fun confirmBeforeSend(): Boolean
    /** Ajusta a velocidade da fala; devolve o novo valor. */
    suspend fun adjustRate(delta: Float): Float
    suspend fun adjustVolume(delta: Float): Float
}
