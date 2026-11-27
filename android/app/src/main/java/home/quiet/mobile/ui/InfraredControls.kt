package home.quiet.mobile.ui

import android.content.Context
import android.hardware.ConsumerIrManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import home.quiet.mobile.IrPowerCode
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun AssistantState.controlTarget(): Pair<String, Int>? {
    device?.let { return if (it.uniqueIdentity) it.key to it.user else null }
    val saved = selectedDevice ?: return null
    return saved.identityKey to (saved.androidUser.toIntOrNull() ?: return null)
}

@Composable internal fun InfraredControls(state: AssistantState, model: AssistantViewModel) {
    val context = LocalContext.current
    val target = state.controlTarget()
    val prefs = remember { context.getSharedPreferences("infrared_profiles", Context.MODE_PRIVATE) }
    val key = target?.let { "${it.first}/${it.second}" }
    var profile by remember(key) { mutableStateOf(IrPowerCode.entries.find { key != null && it.name == prefs.getString(key, null) }) }
    var message by remember(key) { mutableStateOf("") }
    var sending by remember(key) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ir = remember { context.getSystemService(ConsumerIrManager::class.java) }
    val emitter = remember { runCatching { ir?.hasIrEmitter() == true }.getOrDefault(false) }
    val available = remember(ir, profile, emitter) {
        emitter && runCatching { ir?.carrierFrequencies?.any { (profile?.hz ?: 0) in it.minFrequency..it.maxFrequency } ?: true }.getOrDefault(false)
    }
    QtNotice(when {
        !emitter -> "这台手机没有可用的红外发射器。"
        target == null -> "请先选择已核对身份的电视。"
        else -> "将手机红外发射端对准电视。不同型号支持的开机码可能不同。"
    })
    QtGroup { IrPowerCode.entries.forEach { code ->
        QtRow(code.label, value = if (profile == code) "已选择" else null, last = code == IrPowerCode.LG,
            enabled = target != null && !sending && !state.deviceListBusy && !state.busy, onClick = {
                profile = code
                prefs.edit().putString(key, code.name).apply()
                message = ""
            })
    } }
    if (emitter && profile != null && !available) QtNotice("手机不支持此开机码的载波频率。")
    QtButton("发射开机信号", enabled = available && profile != null && target != null && !sending && !state.busy && !state.deviceListBusy) {
        val selected = profile ?: return@QtButton
        sending = true
        scope.launch {
            message = withContext(Dispatchers.IO) {
                val now = model.state.value
                if (now.controlTarget() != target || now.busy || now.deviceListBusy) "电视选择已变化，请重新核对。"
                else runCatching { requireNotNull(ir).transmit(selected.hz, selected.pattern()); "已发射，请观察电视是否开机。" }
                    .getOrElse { "手机未能发射红外信号。" }
            }
            sending = false
        }
    }
    if (message.isNotBlank()) QtNotice(message)
}
