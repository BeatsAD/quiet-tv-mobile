package home.quiet.mobile

import home.quiet.mobile.adb.*
import home.quiet.mobile.results.*
import home.quiet.mobile.data.TaskEntry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class PerformanceTest {
    private val scene = PerformanceScene("CLASSIC", "STATIC")
    private val target = DeviceSnapshot("fixture-tv", "qa", "fixture", 31, "12", "arm64-v8a", 0, Endpoint("127.0.0.1", 1), 1, true, "a".repeat(64))
    private class Source(val target: DeviceSnapshot) : PerformanceSource {
        var time = 0L; var ticks = 0; var changedBoot = false; var foreground = "fixture.home"; var cpuDenied = false; var memoryMissing = false; var shared = false; var exits = false;var lag=false;var pssLimit=false
        var transientVideo = false; var statDenied = false; var reuseDuringPss = false; var reuseBetweenSamples = false; var start = 123L
        val foregroundTimes = mutableListOf<Long>()
        val requests = mutableListOf<PerformanceQuery>()
        override fun identity() = target
        override fun query(query: PerformanceQuery, user: Int, pkg: String, pid: Int): String {
            requests += query
            return when (query) {
                PerformanceQuery.HOME -> "fixture.home/.Home"
                PerformanceQuery.BOOT -> if (changedBoot && time > 16000) "00000001-0000-0000-0000-000000000000" else "00000000-0000-0000-0000-000000000000"
                PerformanceQuery.FOREGROUND -> { foregroundTimes += time; val pkg = if(transientVideo && time in 5000..10000)"fixture.video" else foreground; "mResumedActivity: ActivityRecord{ab u0 $pkg/.Home t1}" }
                PerformanceQuery.CPU -> { if (cpuDenied) throw CommandRejectedException(1); ticks++;if(lag && ticks==2)time+=3000; "cpu ${ticks * 10} 0 0 ${ticks * 90} 0 0 0 0 999 0" }
                PerformanceQuery.MEMORY -> if (memoryMissing) "MemFree: 9 kB" else "MemAvailable: ${500000 + time / 1000} kB"
                PerformanceQuery.PACKAGE_UIDS -> "package:fixture.home uid:10001" + if (shared) "\npackage:fixture.other uid:10001" else ""
                PerformanceQuery.PROCESSES -> "UID PID NAME\n10001 42 fixture.home" + if (exits && requests.count { it == PerformanceQuery.PROCESSES } > 1) "\n10001 43 fixture.home:worker" else ""
                PerformanceQuery.PSS -> { if(pssLimit)throw PerformanceQueryUnavailable(); if(reuseDuringPss)start++; "** MEMINFO in pid 42 [fixture.home] **\nTOTAL PSS: 25000" }
                PerformanceQuery.PACKAGE -> "Package [fixture.home] (ab):\nversionCode=7\nversionName=1\npkgFlags=[ SYSTEM ]\nUser 0: installed=true stopped=false enabled=0"
                PerformanceQuery.PROCESS_STAT -> { if(statDenied)throw CommandRejectedException(1); stat(42, if(reuseBetweenSamples && time >= 27000)456 else start) }
            }
        }
    }
    private fun collect(s: Source, active: () -> Unit = {}): PerformanceSample = PerformanceCollector(s, { s.time }, { s.time }, { s.time += it })
        .collect(target, scene, "revision", 7, active) {}
    private fun rejects(block: () -> Unit) { try { block(); fail("must reject") } catch (_: IllegalArgumentException) {} }
    companion object {
        private fun stat(pid: Int, start: Long, comm: String = "fixture home (main)") = "$pid ($comm) S " + List(18) { "0" }.joinToString(" ") + " $start 0 0"
    }
    @Test fun aggregateCpuExcludesGuestAndDoesNotDivideByCores() {
        val rows = (0..10).map { PerformanceParsing.cpu("cpu ${100L * it} 0 0 ${900L * it} 0 0 0 0 ${50L * it} 0\ncpu0 1 2 3 4") }
        assertEquals(10.0, PerformanceParsing.cpuPercent(rows), .00001)
    }
    @Test fun shortLegacyCpuFieldsArePadded() { assertEquals(8, PerformanceParsing.cpu("cpu 10 0 0 90").counters.size) }
    @Test fun negativeMalformedOrDuplicateCpuRejected() { listOf("cpu -1 2 3 4", "cpu a 2 3 4", "cpu 1 2 3 4\ncpu 1 2 3 4").forEach { rejects { PerformanceParsing.cpu(it) } } }
    @Test fun incompleteCpuNeverBecomesAValue() { rejects { PerformanceParsing.cpuPercent(List(10) { CpuTicks(List(8) { 0 }) }) } }
    @Test fun reverseAndFrozenCountersRejected() { rejects { PerformanceParsing.cpuPercent(List(11) { CpuTicks(List(8) { 0 }) }) }; rejects { PerformanceParsing.cpuPercent((10 downTo 0).map { CpuTicks(List(8) { _ -> it.toLong() }) }) } }
    @Test fun memAvailableUsesBinaryKilobytes() { assertEquals(1024L * 123, PerformanceParsing.available("MemFree: 999 kB\nMemAvailable: 123 kB")) }
    @Test fun memFreeNeverSubstitutesForAvailable() { rejects { PerformanceParsing.available("MemFree: 999 kB") } }
    @Test fun memoryOverflowAndDuplicatesRejected() { rejects { PerformanceParsing.available("MemAvailable: 9223372036854775807 kB") }; rejects { PerformanceParsing.available("MemAvailable: 1 kB\nMemAvailable: 2 kB") } }
    @Test fun pssSupportsSummaryAndLegacyTable() { val p = DesktopProcess(42, 10001, "fixture.home"); assertEquals(25000L * 1024, PerformanceParsing.pss("** MEMINFO in pid 42 [fixture.home] **\n TOTAL 25000 1 2", p)); assertEquals(7L*1024, PerformanceParsing.pss("** MEMINFO in pid 42 [fixture.home] **\n TOTAL PSS: 7", p)) }
    @Test fun pssWrongPidOrConflictingTotalsRejected() { val p = DesktopProcess(42, 10001, "fixture.home"); rejects { PerformanceParsing.pss("** MEMINFO in pid 43 [fixture.home] **\nTOTAL PSS: 7", p) }; rejects { PerformanceParsing.pss("** MEMINFO in pid 42 [fixture.home] **\nTOTAL PSS: 7\nTOTAL 8 1", p) } }
    @Test fun sharedUidAndOtherUserRejected() { rejects { PerformanceParsing.uid("package:fixture.home uid:10001\npackage:fixture.other uid:10001", "fixture.home", 0) }; rejects { PerformanceParsing.uid("package:fixture.home uid:1010001", "fixture.home", 0) } }
    @Test fun processEnumerationMustBeCompleteAndOwned() { rejects { PerformanceParsing.processes("UID PID NAME\n10001 42 shared", "fixture.home", 10001) }; rejects { PerformanceParsing.processes("UID PID NAME\n10001 42 fixture.home extra", "fixture.home", 10001) }; rejects { PerformanceParsing.processes("UID PID NAME", "fixture.home", 10001) }; rejects { PerformanceParsing.processes("UID PID NAME\n10001 42 fixture.home\n99001 43 fixture.home:renderer", "fixture.home", 10001) } }
    @Test fun foregroundMustBeUnambiguousAndMatchUser() { rejects { PerformanceParsing.foreground("mResumedActivity: ActivityRecord{ab u10 fixture.home/.Home t1}", 0) }; rejects { PerformanceParsing.foreground("mResumedActivity: ActivityRecord{ab u0 fixture.home/.Home t1}\nmResumedActivity: ActivityRecord{ab u0 fixture.other/.Home t1}", 0) } }
    @Test fun collectorUsesWholeWindowAndThreeMedians() { val s = Source(target); val r = collect(s); assertEquals(29000, s.time); assertEquals(10.0, r.cpu.value!!, .001); assertEquals(500027.0 * 1024, r.available.value!!, .001); assertEquals(25000.0*1024, r.pss.value!!,.001); assertEquals(11, s.requests.count { it == PerformanceQuery.CPU }); assertEquals(3, s.requests.count { it == PerformanceQuery.MEMORY }) }
    @Test fun deniedCpuDoesNotHideValidMemory() { val r = collect(Source(target).apply { cpuDenied = true }); assertNull(r.cpu.value); assertNotNull(r.available.value); assertNotNull(r.pss.value) }
    @Test fun oversizedPssDoesNotHideOtherMetrics() { val r=collect(Source(target).apply {pssLimit=true});assertNull(r.pss.value);assertNotNull(r.available.value);assertNotNull(r.cpu.value) }
    @Test fun missingAvailableDoesNotFallbackOrHidePss() { val r = collect(Source(target).apply { memoryMissing = true }); assertNull(r.available.value); assertNotNull(r.pss.value) }
    @Test fun sharedUidAndProcessExitNeverReturnPartialSum() { assertNull(collect(Source(target).apply { shared = true }).pss.value); assertNull(collect(Source(target).apply { exits = true }).pss.value) }
    @Test fun bootOrForegroundChangeStopsRound() { rejects { collect(Source(target).apply { changedBoot = true }) }; rejects { collect(Source(target).apply { foreground = "fixture.video" }) } }
    @Test fun cancellationStopsWithoutAResult() { val s = Source(target); try { collect(s) { if(s.time >= 16000) throw CancellationException() }; fail() } catch (_: CancellationException) {}; assertTrue(s.time < 29000) }
    @Test fun aSingleSlowCpuIntervalInvalidatesOnlyCpu() { val r=collect(Source(target).apply {lag=true});assertNull(r.cpu.value);assertNotNull(r.available.value) }
    @Test fun wholeCollectionDeadlineRejectsLateResult() { val s=Source(target);rejects { collect(s) {if(s.time>=16000)s.time+=61000} } }
    @Test fun changingCpuFieldLayoutCannotBeCompared() { rejects { PerformanceParsing.cpuPercent((0..10).map { if(it==0)PerformanceParsing.cpu("cpu 1 0 0 9") else PerformanceParsing.cpu("cpu ${it*10} 0 0 ${it*90} 0 0 0 0") }) } }
    @Test fun sceneMismatchAndMissingBaselineAreNotComparable() { val a = collect(Source(target)); val r = PerformanceReport("r",target.key,target.fingerprintHash,0,0,after=a); assertFalse(r.comparable); assertFalse(r.copy(baseline=a,after=a.copy(scene=PerformanceScene("CLASSIC","DYNAMIC"))).comparable) }
    @Test fun displayUsesRawValueForDeltaAndShowsWorseDirection() { assertEquals("1 MB", PerformanceDisplay.value(PerformanceMetric(1499999.0))); assertEquals("增加 1.0 个百分点", PerformanceDisplay.delta(PerformanceMetric(12.0),PerformanceMetric(13.0),true)); assertEquals("减少 0.1 MB", PerformanceDisplay.delta(PerformanceMetric(1500001.0),PerformanceMetric(1449999.0),false)) }
    @Test fun laterSentWritesAndRevisionMakeAfterStale() { val a=collect(Source(target)); val r=PerformanceReport("r",target.key,target.fingerprintHash,0,0,a,a); val t=TaskEntry().apply { id=8;deviceKey=this@PerformanceTest.target.key;androidUser=0;writeOperation=true;sent=true }; assertTrue(r.stale(listOf(t),"revision")); assertTrue(r.stale(emptyList(),"new")); assertFalse(r.stale(listOf(t.apply { sent=false }),"revision")) }
    @Test fun aTransientVideoDuringQuietWaitStopsBeforeCpuSampling() {
        val s = Source(target).apply { transientVideo = true }
        rejects { collect(s) }
        assertEquals(5000L, s.time); assertEquals(0, s.ticks)
        assertEquals((0L..5000L step 1000).toList(), s.foregroundTimes)
    }
    @Test fun quietWaitChecksEverySecondAndMemoryWaitIsAlsoMonitored() {
        val s = Source(target); collect(s)
        assertTrue((0L..29000L step 1000).all { it in s.foregroundTimes })
    }
    @Test fun startIdentityParsesParenthesesAndRejectsWrongPidMissingOrOverflowFields() {
        assertEquals(123L, PerformanceParsing.startTicks(stat(42,123,"a ) b ( c)"),42))
        rejects { PerformanceParsing.startTicks(stat(43,123),42) }
        rejects { PerformanceParsing.startTicks("42 (home) S 1 2",42) }
        rejects { PerformanceParsing.startTicks(stat(42,123).replace("123", "9223372036854775808"),42) }
    }
    @Test fun reusedPidDuringPssOrBetweenSamplesNeverReturnsPartialMemory() {
        listOf(Source(target).apply { reuseDuringPss = true }, Source(target).apply { reuseBetweenSamples = true }).forEach { s ->
            val r = collect(s); assertNull(r.pss.value); assertEquals("进程已变化", r.pss.reason)
            assertNotNull(r.cpu.value); assertNotNull(r.available.value)
        }
    }
    @Test fun deniedProcessIdentityOnlyDisablesPssAndSuccessfulScopeIncludesStartTicks() {
        val r = collect(Source(target).apply { statDenied = true })
        assertNull(r.pss.value); assertEquals("不支持", r.pss.reason); assertNotNull(r.available.value)
        assertEquals(123L, collect(Source(target)).processes.single().startTicks)
    }
}
