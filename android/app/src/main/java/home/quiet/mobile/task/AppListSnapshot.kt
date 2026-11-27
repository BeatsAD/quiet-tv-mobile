package home.quiet.mobile.task

import home.quiet.mobile.adb.PackageState
import org.json.JSONArray
import org.json.JSONObject

data class AppListSnapshot(
    val deviceKey: String,
    val user: Int,
    val readAt: Long,
    val apps: List<ListedApp>,
) {
    fun matches(key: String?, androidUser: Int?) = deviceKey == key && user == androidUser

    fun json(includeIcons: Boolean = true): String = JSONObject().put("schema", 1)
        .put("deviceKey", deviceKey).put("user", user).put("readAt", readAt)
        .put("apps", JSONArray(apps.map { app ->
            JSONObject().put("package", app.packageName).put("system", app.system)
                .put("label", app.label).put("enabled", app.enabled).put("bytes", app.bytes)
                .put("versionName", app.versionName).put("versionCode", app.versionCode)
                .put("icon", app.icon?.takeIf { includeIcons })
        })).toString()

    companion object {
        const val KIND = "APP_LIST_SNAPSHOT"
        fun storageKey(deviceKey: String, user: Int) = "app-list:$deviceKey:$user"

        fun parse(raw: String): AppListSnapshot {
            val json = JSONObject(raw)
            require(json.getInt("schema") == 1)
            val apps = json.getJSONArray("apps")
            require(apps.length() in 0..2000)
            val rows = List(apps.length()) { index ->
                val row = apps.getJSONObject(index)
                ListedApp(
                    PackageState.packageName(row.getString("package")), row.getBoolean("system"),
                    row.optString("label").ifBlank { null },
                    row.optInt("enabled", -1).takeIf { it in 0..4 },
                    row.optLong("bytes", 0).takeIf { it > 0 },
                    row.optString("versionName").ifBlank { null },
                    row.optLong("versionCode", -1).takeIf { it >= 0 },
                    row.optString("icon").takeIf { it.isNotBlank() && it.length <= 5464 },
                )
            }
            require(rows.map(ListedApp::packageName).toSet().size == rows.size)
            return AppListSnapshot(json.getString("deviceKey"), json.getInt("user"), json.getLong("readAt"), rows)
        }
    }
}
