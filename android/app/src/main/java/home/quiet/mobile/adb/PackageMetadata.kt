package home.quiet.mobile.adb

import org.json.JSONObject

data class StorageSpace(val total: Long, val free: Long)
data class PackageMetadata(val packageName: String, val label: String, val system: Boolean, val versionName: String,
    val versionCode: Long, val enabled: Int, val bytes: Long?, val icon: String?)
class MetadataUnavailableException : IllegalStateException("此固件暂不能读取完整应用信息，仍可按包名查看详情")

internal fun parsePackageMetadata(raw: String, user: Int): List<PackageMetadata> {
    val lines = raw.lineSequence().filter { it.startsWith("QT_APPS_V1:") }.toList()
    require(lines.size == 1) { "应用信息响应无法核对" }
    val root = JSONObject(lines.single().removePrefix("QT_APPS_V1:"))
    require(root.get("schema") == 1 && root.get("user") == user) { "应用信息协议或目标用户不匹配" }
    val rows = root.getJSONArray("apps")
    require(rows.length() <= 2000) { "应用信息数量超限" }
    val result = (0 until rows.length()).map { i ->
        val j = rows.getJSONObject(i)
        val pkg = PackageState.packageName(j.getString("packageName"))
        val label = j.getString("label"); val name = j.getString("versionName")
        val version = j.getLong("versionCode"); val enabled = j.getInt("enabled")
        require((j.get("versionCode") is Int || j.get("versionCode") is Long) && j.get("enabled") is Int && j.get("system") is Boolean)
        require(label.length in 1..160 && name.length <= 120 && (label + name).none { it.code < 32 } && version >= 0 && enabled in 0..4)
        val bytes = if (j.has("bytes")) j.getLong("bytes").also { require(it > 0) } else null
        val icon = j.optString("icon").takeIf { it.isNotEmpty() }?.also { require(it.length <= 5464 && it.matches(Regex("[A-Za-z0-9+/]*={0,2}"))) }
        PackageMetadata(pkg, label, j.getBoolean("system"), name, version, enabled, bytes, icon)
    }
    require(result.map { it.packageName }.distinct().size == result.size) { "应用信息存在重复包名" }
    return result
}
