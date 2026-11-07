package home.quiet.mobile.results

import home.quiet.mobile.adb.*

interface PerformanceSource {
    fun identity(): DeviceSnapshot
    fun query(query: PerformanceQuery, user: Int = 0, pkg: String = "", pid: Int = 0): String
}
class AdbPerformanceSource(private val client: AdbClient, private val target: DeviceSnapshot) : PerformanceSource {
    override fun identity() = client.inspect(target.endpoint)
    override fun query(query: PerformanceQuery, user: Int, pkg: String, pid: Int) = client.performanceQuery(query, user, pkg, pid)
}

/** One bounded, foreground-only read. The production timing cannot be changed by UI inputs. */
class PerformanceCollector internal constructor(private val source: PerformanceSource,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val monotonic: () -> Long = { System.nanoTime() / 1_000_000 },
    private val sleep: (Long) -> Unit = { Thread.sleep(it) }) {
    fun collect(target: DeviceSnapshot, scene: PerformanceScene, revision: String, writeTaskId: Long,
        active: () -> Unit, progress: (String) -> Unit): PerformanceSample {
        val began = now(); val clock = monotonic()
        fun check() { active(); if (monotonic() - clock >= 60_000) unavailable("测量超时，原结果保留") }
        fun waitFor(ms: Long, monitor: () -> Unit = {}) {
            val until = monotonic() + ms; var next = monotonic() + 1000
            while (monotonic() < until) {
                check(); sleep(minOf(100, until - monotonic()).coerceAtLeast(1)); check()
                if (monotonic() >= next) { monitor(); next = monotonic() + 1000 }
            }
            check()
        }
        fun q(query: PerformanceQuery, pkg: String = "", pid: Int = 0): String { check(); return source.query(query, target.user, pkg, pid).also { check() } }
        fun identity() { check(); val d = source.identity(); require(d.uniqueIdentity && d.key == target.key && d.user == target.user && d.fingerprintHash == target.fingerprintHash) { "设备、用户或固件已变化，本轮未保存" } }
        identity()
        val desktop = PerformanceParsing.home(q(PerformanceQuery.HOME))
        fun boot(): String = q(PerformanceQuery.BOOT).also { require(it.matches(Regex("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}"))) { "无法核对开机标识，暂不能采样" } }
        val boot = boot()
        fun guard() {
            check()
            require(boot() == boot && PerformanceParsing.foreground(q(PerformanceQuery.FOREGROUND), target.user) == desktop) { "开机或前台状态已变化，本轮未保存" }
        }
        guard()
        fun packageVersion(): Long {
            val state = PackageState.parseDump(desktop, target.user, q(PerformanceQuery.PACKAGE, desktop), emptyList())
            require(state.installed) { "桌面身份已变化" }; return state.versionCode
        }
        val version = packageVersion()
        progress("静置等待 15 秒，请勿操作电视")
        waitFor(15_000, ::guard); guard()
        fun metric(read: () -> Double): PerformanceMetric = try { PerformanceMetric(read(), "") }
            catch (_: CommandRejectedException) { PerformanceMetric(reason = "不支持") }
            catch (_: PerformanceQueryUnavailable) { PerformanceMetric(reason = "响应不完整") }
            catch (_: ArithmeticException) { PerformanceMetric(reason = "数值超限") }
            catch (e: PerformanceUnavailable) { PerformanceMetric(reason = e.message ?: "无法核对") }
        val ticks = mutableListOf<CpuTicks>(); var cpuReason: String? = null;var lastCpuAt:Long?=null
        var cpuIntervalsValid=true
        fun readCpu() { if (cpuReason == null) {
            try { ticks += PerformanceParsing.cpu(q(PerformanceQuery.CPU));val at=monotonic()
                if(lastCpuAt!=null && at-lastCpuAt!! !in 1000..2500)cpuIntervalsValid=false
                lastCpuAt=at }
            catch (_: CommandRejectedException) { cpuReason = "不支持" }
            catch (_: PerformanceQueryUnavailable) { cpuReason = "响应不完整" }
            catch (e: PerformanceUnavailable) { cpuReason = e.message }
        } }
        progress("采集 CPU  0 / 10 秒")
        readCpu(); val cpuStarted = monotonic()
        repeat(10) { index -> waitFor(1000); guard(); readCpu(); progress("采集 CPU  ${index + 1} / 10 秒") }
        val cpuDuration = monotonic() - cpuStarted
        val cpu = if (cpuReason != null) PerformanceMetric(reason = cpuReason!!) else if (!cpuIntervalsValid || cpuDuration !in 10_000..20_000) PerformanceMetric(reason = "采样间隔无效") else metric { PerformanceParsing.cpuPercent(ticks) }
        val memory = mutableListOf<PerformanceMetric>(); val pss = mutableListOf<PerformanceMetric>()
        var processScope = emptyList<DesktopProcess>()
        repeat(3) { index ->
            guard(); progress("采集内存  ${index + 1} / 3")
            memory += metric { PerformanceParsing.available(q(PerformanceQuery.MEMORY)).toDouble() }
            pss += metric {
                val uid = PerformanceParsing.uid(q(PerformanceQuery.PACKAGE_UIDS), desktop, target.user)
                fun processes() = PerformanceParsing.processes(q(PerformanceQuery.PROCESSES), desktop, uid).map { p ->
                    p.copy(startTicks = PerformanceParsing.startTicks(q(PerformanceQuery.PROCESS_STAT, pid = p.pid), p.pid))
                }
                val processes = processes()
                if (processScope.isNotEmpty() && processScope != processes) unavailable("进程已变化")
                processScope = processes
                var total = 0L
                processes.forEach { p -> total = Math.addExact(total, PerformanceParsing.pss(q(PerformanceQuery.PSS, pid = p.pid), p)) }
                if (processes() != processes) unavailable("进程已变化")
                total.toDouble()
            }
            if (index < 2) waitFor(2000, ::guard)
        }
        identity(); guard()
        require(PerformanceParsing.home(q(PerformanceQuery.HOME)) == desktop && packageVersion() == version) { "桌面身份已变化，本轮未保存" }
        fun median(values: List<PerformanceMetric>): PerformanceMetric = values.firstOrNull { it.value == null }
            ?: PerformanceMetric(values.map { it.value!! }.sorted()[1], "")
        check()
        return PerformanceSample(began, now(), boot, scene, desktop, version, processScope, revision,
            cpu, median(memory), median(pss), writeTaskId)
    }
}
