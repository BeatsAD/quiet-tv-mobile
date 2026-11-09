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
