package home.quiet.mobile.desktop

import org.json.JSONObject

/** A sample after connection is not proof of the first interactive desktop after boot. */
data class BootEvidence(val bootId: String?, val uptimeSeconds: Long?, val foregroundPackage: String?, val defaultHome: String?,
    val deviceKey: String, val user: Int, val setupRevision: String, val readAt: Long, val previousBootId: String? = null) {
    val changedBoot get() = bootId != null && previousBootId != null && bootId != previousBootId
    fun json() = JSONObject().put("bootId", bootId ?: JSONObject.NULL).put("uptimeSeconds", uptimeSeconds ?: JSONObject.NULL)
        .put("foregroundPackage", foregroundPackage ?: JSONObject.NULL).put("defaultHome", defaultHome ?: JSONObject.NULL)
        .put("deviceKey",deviceKey).put("user",user).put("setupRevision",setupRevision).put("readAt",readAt).put("previousBootId", previousBootId ?: JSONObject.NULL)
    companion object {
        fun parse(j: JSONObject) = BootEvidence(j.optString("bootId").takeIf { !j.isNull("bootId") },
            if(j.isNull("uptimeSeconds")) null else j.getLong("uptimeSeconds"), j.optString("foregroundPackage").takeIf { !j.isNull("foregroundPackage") },
            j.optString("defaultHome").takeIf { !j.isNull("defaultHome") },j.getString("deviceKey"),j.getInt("user"),j.getString("setupRevision"),j.getLong("readAt"),
            j.optString("previousBootId").takeIf { !j.isNull("previousBootId") })
    }
}
