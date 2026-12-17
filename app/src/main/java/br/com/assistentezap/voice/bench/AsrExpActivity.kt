package br.com.assistentezap.voice.bench

import android.app.Activity
import android.os.Bundle
import android.os.Process
import android.view.WindowManager
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * EXPERIMENTO ASR temporário: roda [AsrExperiment] para UM modelo num processo próprio (`:asrexp`), para medir
 * carga a frio e memória sem resíduo de outros modelos; ao terminar, encerra o processo (o app principal não é tocado).
 * `adb shell am start -n br.com.assistentezap/.voice.bench.AsrExpActivity --es model parakeet-v3`
 */
class AsrExpActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val tv = TextView(this).also { setContentView(it) }
        val model = intent.getStringExtra("model") ?: "nemo-pt"
        CoroutineScope(Dispatchers.Main).launch {
            AsrExperiment(applicationContext) { s -> runOnUiThread { tv.append(s + "\n") } }
                .run(cycles = intent.getIntExtra("cycles", 5), only = listOf(model), tag = "_isolado")
            finish()
            Process.killProcess(Process.myPid())
        }
    }
}
