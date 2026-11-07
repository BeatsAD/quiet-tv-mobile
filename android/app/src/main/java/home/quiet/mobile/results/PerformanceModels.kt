package home.quiet.mobile.results

import home.quiet.mobile.data.TaskEntry
import java.util.Locale

const val PERFORMANCE_METHOD = "desktop-idle-v1"
data class PerformanceScene(val mode: String, val wallpaper: String) {
    init { require(mode in setOf("CLASSIC", "GALLERY", "OTHER") && wallpaper in setOf("STATIC", "DYNAMIC", "NONE")) }
    val label get() = "${when (mode) { "CLASSIC" -> "经典桌面"; "GALLERY" -> "艺术画廊"; else -> "其他桌面" }}  ${when (wallpaper) { "STATIC" -> "静态壁纸"; "DYNAMIC" -> "动态壁纸"; else -> "无壁纸" }}"
}
data class PerformanceMetric(val value: Double? = null, val reason: String = "未采集") {
    init { require(value == null || value.isFinite() && value >= 0) }
}
data class DesktopProcess(val pid: Int, val uid: Int, val name: String, val startTicks: Long? = null)
data class PerformanceSample(val startedAt: Long, val endedAt: Long, val boot: String, val scene: PerformanceScene,
    val desktop: String, val desktopVersion: Long, val processes: List<DesktopProcess>, val setupRevision: String,
    val cpu: PerformanceMetric, val available: PerformanceMetric, val pss: PerformanceMetric,
    val writeTaskId: Long, val method: String = PERFORMANCE_METHOD)
data class PerformanceReport(val id: String, val deviceKey: String, val fingerprintHash: String, val user: Int,
    val createdAt: Long, val baseline: PerformanceSample? = null, val after: PerformanceSample? = null,
    val phase: String = "IDLE", val message: String = "", val updatedAt: Long = createdAt) {
    val comparable get() = baseline != null && after != null && baseline.method == PERFORMANCE_METHOD && baseline.method == after.method && baseline.scene == after.scene
    fun stale(tasks: List<TaskEntry>, revision: String?): Boolean = after?.let { sample ->
        tasks.any { it.id > sample.writeTaskId && it.deviceKey == deviceKey && it.androidUser == user && it.writeOperation && it.sent } ||
            revision != null && revision != sample.setupRevision
    } ?: false
}
data class PerformanceProgress(val reportId: String, val stage: String)

object PerformanceDisplay {
    fun value(metric: PerformanceMetric?, cpu: Boolean = false, decimal: Boolean = false): String {
        val v = metric?.value ?: return metric?.reason ?: "未采集"
        return if (cpu) String.format(Locale.ROOT, "%.1f%%", v) else
            if (decimal) String.format(Locale.ROOT, "%.1f MB", v / 1_000_000) else "${kotlin.math.round(v / 1_000_000).toLong()} MB"
    }
    fun delta(before: PerformanceMetric?, after: PerformanceMetric?, cpu: Boolean): String? {
        val a = before?.value ?: return null; val b = after?.value ?: return null
        val d = b - a
        if (d == 0.0) return "无变化"
        return (if (d > 0) "增加 " else "减少 ") + if (cpu) String.format(Locale.ROOT, "%.1f 个百分点", kotlin.math.abs(d))
            else String.format(Locale.ROOT, "%.1f MB", kotlin.math.abs(d) / 1_000_000)
    }
}
