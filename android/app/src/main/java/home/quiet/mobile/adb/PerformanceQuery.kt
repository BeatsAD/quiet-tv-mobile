package home.quiet.mobile.adb

/** Fixed read-only queries. No caller supplied shell fragments. */
enum class PerformanceQuery(val limit: Int) {
    CPU(32768), MEMORY(32768), BOOT(1024), FOREGROUND(524288), HOME(8192),
    PACKAGE_UIDS(262144), PROCESSES(262144), PSS(131072), PACKAGE(262144), PROCESS_STAT(8192)
}
class PerformanceQueryUnavailable : IllegalStateException("响应不完整")
