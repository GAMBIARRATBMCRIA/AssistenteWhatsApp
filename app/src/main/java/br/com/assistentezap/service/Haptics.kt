package br.com.assistentezap.service

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator

/** Sinal tátil curto (ex.: "pode falar" ao iniciar a gravação). Não usa som para não entrar no áudio gravado. */
class Haptics(context: Context) {
    private val vibrator = context.getSystemService(Vibrator::class.java)
    fun pulse(ms: Long = 250) { runCatching { vibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)) } }
}
