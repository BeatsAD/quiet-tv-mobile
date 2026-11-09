package home.quiet.mobile.adb

import org.json.JSONObject

data class PackageState(val packageName: String, val installed: Boolean, val system: Boolean, val versionCode: Long,
    val versionName: String, val enabled: Int, val stopped: Boolean, val paths: List<String>) {
    fun json() = JSONObject().apply { put("packageName", packageName); put("installed", installed); put("system", system)
        put("versionCode", versionCode); put("versionName", versionName); put("enabled", enabled); put("stopped", stopped) }.toString()
    companion object {
        fun parseDump(pkg: String, user: Int, dump: String, paths: List<String>, api: Int = 17): PackageState {
            packageName(pkg); require(user >= 0)
            val start = Regex("(?m)^\\s*Package \\[" + Regex.escape(pkg) + "\\]").find(dump)
                ?: throw IllegalStateException("包状态缺少明确身份，不能判断安装与启用结果")
            val remainder = dump.substring(start.range.last + 1)
            val end = Regex("(?m)^\\s*Package \\[").find(remainder)?.range?.first ?: remainder.length
            val body = remainder.substring(0, end)
            val code = Regex("\\bversionCode=([0-9]+)\\b").find(body)?.groupValues?.get(1)?.toLongOrNull()
                ?: throw IllegalStateException("应用版本号无法核对")
            val name = Regex("(?m)^\\s*versionName=([^\\r\\n]*)").find(body)?.groupValues?.get(1).orEmpty().trim().take(120)
            val line = Regex("(?m)^\\s*User $user:([^\\r\\n]*)").find(body)?.groupValues?.get(1)
                ?: if(api in 14..15 && user==0) body else throw IllegalStateException("当前用户的应用状态无法核对")
            fun field(key: String) = Regex("(?:^|\\s)" + key + "=([^\\s]+)").find(line)?.groupValues?.get(1)
            fun bool(key: String) = when (field(key)) { "true" -> true; "false" -> false; else -> error("应用 $key 状态无法核对") }
            val enabled = field("enabled")?.toIntOrNull()?.takeIf { it in 0..4 } ?: error("应用启用状态无法核对")
            val flags = Regex("(?m)^\\s*(?:pkgFlags|flags)=\\[([^\\]]*)]").find(body)?.groupValues?.get(1)
                ?: error("应用系统属性无法核对")
            return PackageState(pkg, if(api<17) { require(user==0 && paths.isNotEmpty()); true } else bool("installed"), flags.split(Regex("\\s+")).contains("SYSTEM"), code, name, enabled, bool("stopped"), paths)
        }
        fun packageName(value: String): String { require(value.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*"))) { "包名无效" }; return value }
        fun apkPath(value: String): String {
            require(value.startsWith('/') && value.endsWith(".apk") && value.length <= 4096 && value.none { it.code < 32 || it == '\\' } &&
                value.split('/').none { it == ".." || it == "." } && listOf("/data/app/", "/system/", "/system_ext/", "/product/", "/vendor/", "/oem/", "/data/preload/").any(value::startsWith)) { "安装包路径超出已核对范围" }
            return value
        }
        fun component(value: String): String { require(value.matches(Regex("[A-Za-z_][A-Za-z0-9_.]*/[A-Za-z_.$][A-Za-z0-9_.$]*"))) { "桌面组件无效" }; return value }
    }
}
