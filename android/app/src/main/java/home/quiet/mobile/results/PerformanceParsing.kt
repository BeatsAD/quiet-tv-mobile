package home.quiet.mobile.results

import home.quiet.mobile.adb.PackageState

class PerformanceUnavailable(message: String) : IllegalArgumentException(message)
internal fun unavailable(message: String): Nothing = throw PerformanceUnavailable(message)
data class CpuTicks(val counters: List<Long>, val fields: Int = 8)
object PerformanceParsing {
    fun cpu(raw: String): CpuTicks {
        val line = raw.lineSequence().filter { it.startsWith("cpu ") || it.startsWith("cpu\t") }.singleOrNull() ?: unavailable("不支持")
        val fields = line.trim().split(Regex("\\s+")).drop(1)
        if (fields.size !in 4..10) unavailable("不支持")
        val ticks = fields.map { it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: unavailable("计数无效") }
        return CpuTicks((ticks.take(8) + List(8) { 0L }).take(8), minOf(8,ticks.size)) // guest already included in user/nice
    }
    fun cpuPercent(samples: List<CpuTicks>): Double {
        if (samples.size != 11) unavailable("采样不完整")
        var total = 0.0; var busy = 0.0
        samples.zipWithNext().forEach { (a,b) ->
            if(a.fields!=b.fields || a.counters.size!=8 || b.counters.size!=8)unavailable("计数口径变化")
            val d = a.counters.zip(b.counters).map { (x,y) -> if (y < x) unavailable("计数倒退") else (y-x).toDouble() }
            val t = d.sum(); if (t <= 0) unavailable("计数未前进")
            total += t; busy += t-d[3]-d[4]
        }
        return (busy / total * 100).also { if (!it.isFinite() || it !in 0.0..100.0) unavailable("计数无效") }
    }
    fun available(raw: String): Long {
        val value = Regex("(?m)^MemAvailable:[ \\t]+([0-9]+)[ \\t]+kB[ \\t]*$").findAll(raw).toList().singleOrNull()
            ?.groupValues?.get(1)?.toLongOrNull() ?: unavailable("不支持")
        if (value > Long.MAX_VALUE / 1024) unavailable("数值超限")
        return value * 1024
    }
    fun foreground(raw: String, user: Int): String {
        val resumed = Regex("(?:mResumedActivity|mFocusedActivity|topResumedActivity)[=:][^\\r\\n]*?\\bu([0-9]+)\\s+([A-Za-z_][A-Za-z0-9_.]*)/")
            .findAll(raw).map { it.groupValues[1].toInt() to it.groupValues[2] }.distinct().toList()
        if (resumed.size != 1 || resumed.single().first != user) unavailable("无法确认当前桌面，请回到电视桌面")
        return PackageState.packageName(resumed.single().second)
    }
    fun home(raw: String): String = raw.lineSequence().map { it.trim() }.filter { '/' in it && it.none(Char::isWhitespace) }
        .singleOrNull()?.let { runCatching { PackageState.component(it) }.getOrNull() }?.takeUnless { "ResolverActivity" in it }
        ?.substringBefore('/') ?: unavailable("无法确认默认桌面")
    fun uid(raw: String, pkg: String, user: Int): Int {
        val rows = raw.lineSequence().filter { it.isNotBlank() }.map { line ->
            Regex("package:([A-Za-z_][A-Za-z0-9_.]*)[ \\t]+uid:([0-9]+)").matchEntire(line.trim())
                ?.let { it.groupValues[1] to (it.groupValues[2].toIntOrNull() ?: unavailable("UID 无法核对")) }
                ?: unavailable("UID 名单不完整")
        }.toList()
        val uid = rows.filter { it.first == pkg }.singleOrNull()?.second ?: unavailable("UID 无法核对")
        if (uid / 100000 != user || rows.filter { it.second == uid }.map { it.first }.distinct() != listOf(pkg)) unavailable("共享 UID，无法归属")
        return uid
    }
    fun processes(raw: String, pkg: String, uid: Int): List<DesktopProcess> {
        val lines = raw.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty() || lines[0].trim().split(Regex("\\s+")) != listOf("UID", "PID", "NAME") || lines.size > 2049) unavailable("进程枚举不完整")
        val all = lines.drop(1).map { line ->
            val f = line.trim().split(Regex("\\s+")); if (f.size != 3) unavailable("进程枚举不完整")
            DesktopProcess(f[1].toIntOrNull()?.takeIf { it > 0 } ?: unavailable("进程枚举不完整"),
                f[0].toIntOrNull()?.takeIf { it >= 0 } ?: unavailable("不支持此进程格式"), f[2])
        }
        if (all.map { it.pid }.distinct().size != all.size) unavailable("进程枚举不完整")
        if (all.any { it.uid != uid && it.uid / 100000 == uid / 100000 && (it.name == pkg || it.name.startsWith("$pkg:")) }) unavailable("存在无法归属的隔离进程")
        val own = all.filter { it.uid == uid }
        if (own.isEmpty()) unavailable("未运行")
        if (own.size > 32 || own.any { it.name != pkg && !it.name.startsWith("$pkg:") }) unavailable("进程无法明确归属")
        return own.sortedBy { it.pid }
    }
    fun startTicks(raw: String, pid: Int): Long {
        val line = raw.trim()
        val end = line.lastIndexOf(')')
        if (!line.startsWith("$pid (") || end < 0 || '\n' in line || '\r' in line) unavailable("进程启动标识无法核对")
        // comm (field 2) can contain spaces and parentheses; fields after its final ')' start with state (3).
        val fields = line.substring(end + 1).trim().split(Regex("\\s+"))
        if (fields.size < 20 || !fields[0].matches(Regex("[A-Za-z]"))) unavailable("进程启动标识无法核对")
        return fields[19].toLongOrNull()?.takeIf { it > 0 } ?: unavailable("进程启动标识无法核对")
    }
    fun pss(raw: String, process: DesktopProcess): Long {
        if (!raw.contains("** MEMINFO in pid ${process.pid} [${process.name}] **")) unavailable("进程已变化")
        val summary = Regex("(?m)^\\s*TOTAL PSS:\\s*([0-9]+)").findAll(raw).toList().singleOrNull()?.groupValues?.get(1)?.toLongOrNull()
        val table = Regex("(?m)^\\s*TOTAL\\s+([0-9]+)\\s+[0-9]+").findAll(raw).toList().singleOrNull()?.groupValues?.get(1)?.toLongOrNull()
        val kb = summary ?: table ?: unavailable("不支持此 PSS 格式")
        if (summary != null && table != null && summary != table || kb > Long.MAX_VALUE / 1024) unavailable("PSS 无法核对")
        return kb * 1024
    }
}
