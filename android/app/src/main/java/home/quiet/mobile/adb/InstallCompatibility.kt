package home.quiet.mobile.adb

import java.io.IOException

class InstallRejectedException(val code: String) : IOException(installFailure(code))
class OpenRejectedException : IOException("电视未接受打开 QuietTV 的请求，安装结果保留")
class ForegroundUnconfirmedException : IOException("打开请求已发送，前台尚不能核对；安装结果保留")
class InstallUserUnavailableException : IOException("此旧系统无法限定安装用户，只有明确的单用户0设备可以安装")

fun installFailure(code: String): String = when(code) {
    "INSTALL_FAILED_INSUFFICIENT_STORAGE" -> "电视安装空间不足，保留原应用；请释放空间后重新准备计划"
    "INSTALL_FAILED_UPDATE_INCOMPATIBLE", "INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES", "INSTALL_FAILED_SHARED_USER_INCOMPATIBLE" -> "安装签名与电视现有应用冲突，未卸载原应用"
    "INSTALL_FAILED_VERSION_DOWNGRADE" -> "电视拒绝降级，保留现有版本"
    "INSTALL_FAILED_OLDER_SDK" -> "安装包最低系统高于电视，请重新选择适配包"
    "INSTALL_FAILED_NO_MATCHING_ABIS", "INSTALL_FAILED_CPU_ABI_INCOMPATIBLE" -> "安装包架构与电视系统不匹配，请重新选包"
    "INSTALL_FAILED_USER_RESTRICTED", "INSTALL_FAILED_ABORTED" -> "电视系统限制或取消了本次安装，原应用保留"
    "INSTALL_FAILED_TEST_ONLY" -> "电视拒绝仅限测试的安装包，请选择可正常安装的包"
    "INSTALL_FAILED_INVALID_APK", "INSTALL_PARSE_FAILED_NOT_APK" -> "电视无法解析此安装包，请重新获取完整文件"
    else -> "电视拒绝安装，原应用保留  $code"
}

/** Android 4.0/4.0.3 have a single foreground user. 4.1 must explicitly list only user 0. */
internal fun legacyOwner(api: Int, users: String): Int {
    require(api in 14..16)
    if(api<=15)return 0
    requireSingleOwner(users)
    return 0
}

internal fun requireSingleOwner(users:String) {
    val ids=Regex("UserInfo\\{([0-9]+):").findAll(users).map{it.groupValues[1].toInt()}.toList()
    if(ids!=listOf(0) || !users.trimStart().startsWith("Users:") || users.contains("Error:") || users.contains("Exception"))throw InstallUserUnavailableException()
}

internal fun installUserArguments(api:Int,user:Int,users:String=""):String {
    require(api>=14 && user>=0)
    if(api>=21)return "--user $user "
    if(user!=0)throw InstallUserUnavailableException()
    if(api>=16)requireSingleOwner(users)
    return ""
}

/** AOSP toolbox df has no -k option. Its decimal display is rounded; use a lower bound. */
internal fun legacyInstallSpace(output:String):Long {
    val lines=output.lineSequence().map{it.trim().split(Regex("\\s+"))}.toList()
    require(lines.any{it==listOf("Filesystem","Size","Used","Free","Blksize")}) { "旧系统可用空间格式无法核对，停止安装" }
    val row=lines.filter{it.firstOrNull()=="/data"}.singleOrNull()
    require(row!=null && row.size==5 && row[4].toIntOrNull()?.let{it in 512..1048576 && (it and (it-1))==0}==true) { "旧系统可用空间无法唯一核对，停止安装" }
    val free=Regex("([0-9]{1,12})(\\.[0-9])?([KMG])").matchEntire(row[3]) ?: error("旧系统可用空间单位无法核对，停止安装")
    val unit=when(free.groupValues[3]){"K"->1024L;"M"->1024L*1024;else->1024L*1024*1024}
    val value=(free.groupValues[1]+free.groupValues[2]).toBigDecimal()
    val lower=if(free.groupValues[2].isEmpty())value else value.subtract(java.math.BigDecimal("0.1")).max(java.math.BigDecimal.ZERO)
    val bytes=lower.multiply(java.math.BigDecimal(unit))
    require(bytes<=java.math.BigDecimal(Long.MAX_VALUE)) { "旧系统空间数值超出范围" }
    return bytes.toLong()
}

internal fun foregroundMatches(output: String, component: String, user: Int, api: Int): Boolean {
    PackageState.component(component);require(user>=0)
    val rows=Regex("(?m)^\\s*(?:mResumedActivity|mFocusedActivity|topResumedActivity)\\s*[:=]\\s*ActivityRecord\\{([^\\r\\n}]*)")
        .findAll(output).map{it.groupValues[1]}.toList()
    val pkgs=rows.mapNotNull { row ->
        val id=Regex("\\bu([0-9]+)\\s+").find(row)?.groupValues?.get(1)?.toInt()
        if(id!=null && id!=user)return false
        if(id==null && api>=17)return false
        Regex("(?:^|\\s)([A-Za-z_][A-Za-z0-9_.]*)/[A-Za-z_.$][A-Za-z0-9_.$]*").find(row)?.groupValues?.get(1)
    }.toSet()
    return pkgs==setOf(component.substringBefore('/'))
}
