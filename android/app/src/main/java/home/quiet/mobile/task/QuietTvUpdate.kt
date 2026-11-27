package home.quiet.mobile.task

import home.quiet.mobile.adb.DeviceSnapshot

enum class QuietTvUpdatePhase {
    Checking, ReadingApk, Ready, Current, AheadOfRelease, CheckFailed, InvalidApk,
    Updating, Pending, Reconciling, Complete, InstallFailed;

    val inProgress get() = this in setOf(Checking, ReadingApk, Updating, Reconciling)
}

data class QuietTvUpdate(
    val target: DeviceSnapshot,
    val phase: QuietTvUpdatePhase,
    val version: String? = null,
    val installTaskId: Long? = null,
    val message: String? = null,
) {
    fun matches(device: DeviceSnapshot) = device.uniqueIdentity && target.key == device.key &&
        target.user == device.user && target.fingerprintHash == device.fingerprintHash
}
