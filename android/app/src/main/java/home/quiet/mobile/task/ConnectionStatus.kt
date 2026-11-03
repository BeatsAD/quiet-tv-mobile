package home.quiet.mobile.task

enum class ConnectionTone { Neutral, Progress, Warning, Success, Failure }
enum class ConnectionMethod(val label: String) { Lan("局域网"), Remote("远程") }
enum class ConnectionStatus(val label: String, val tone: ConnectionTone, val hint: String) {
    Disconnected("未连接", ConnectionTone.Neutral, "连接后即可安装与管理 QuietTV"),
    Searching("搜索中", ConnectionTone.Progress, "正在查找局域网 ADB 服务"),
    Discovered("已发现设备", ConnectionTone.Progress, "选择设备后仍需授权并核对身份"),
    Connecting("连接中", ConnectionTone.Progress, "正在建立管理连接"),
    Pairing("配对中", ConnectionTone.Progress, "配对后仍需连接并核对身份"),
    Verifying("核对中", ConnectionTone.Progress, "正在核对设备与安卓用户"),
    AwaitingAuthorization("等待电视授权", ConnectionTone.Warning, "请在电视上允许此手机的调试授权"),
    Connected("已连接", ConnectionTone.Success, "设备身份与当前安卓用户已核对"),
    Failed("连接失败", ConnectionTone.Failure, "请核对地址和电视授权后重新连接"),
    Interrupted("连接中断", ConnectionTone.Warning, "请重新连接并核对电视"),
    Pending("结果待核对", ConnectionTone.Warning, "先重新连接并核对上次操作结果");

    val inProgress get() = this in setOf(Connecting, Pairing, Verifying, AwaitingAuthorization)
}

internal fun disconnectedStatus(intentional: Boolean, unconfirmedWrite: Boolean = false) = when {
    unconfirmedWrite -> ConnectionStatus.Pending
    intentional -> ConnectionStatus.Disconnected
    else -> ConnectionStatus.Interrupted
}
