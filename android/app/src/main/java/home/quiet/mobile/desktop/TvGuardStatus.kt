package home.quiet.mobile.desktop

import org.json.JSONObject

/** Read-only snapshot of QuietTV 2.1.1 HomeGuard & ADB keep-alive state read via ADB broadcast. */
data class TvGuardStatus(
    val packageName: String,
    val supported: Boolean,
    val selectedOriginal: String,
    val candidates: List<String>,
    val resolvedHome: String,
    val paused: Boolean,
    val accessibilityAllowed: Boolean,
    val accessibilityBound: Boolean,
    val writeSecureGranted: Boolean,
    val keepAdb: Boolean,
    val adbReady: Boolean,
    val adbPortSupported: Boolean,
    val adbPort: Int,
    val adbOnlySupported: Boolean,
    val problem: String,
    val routeSummary: String = "",
    val proxyActive: Boolean = false,
) {
    val active: Boolean get() = supported && !paused && selectedOriginal.isNotBlank() && accessibilityAllowed
    companion object {
        fun parse(pkg: String, guard: JSONObject, maintenance: JSONObject? = null): TvGuardStatus {
            val candidates = guard.optJSONArray("candidates")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
            }.orEmpty()
            val permissions = guard.optJSONObject("permissions")
            val adb = guard.optJSONObject("adb")
            val writeSecure = permissions?.optBoolean("writeSecureSettings", false)
                ?: adb?.optBoolean("permissionGranted", false) ?: false
            val routes = maintenance?.optJSONObject("routes")
            val routeSummary = routes?.optString("summary", "").orEmpty()
            val proxyActive = routes?.optString("relaySource", "") == "PROXY"
            return TvGuardStatus(
                packageName = guard.optString("package", pkg).ifBlank { pkg },
                supported = guard.optBoolean("supported", false),
                selectedOriginal = guard.optString("selected", ""),
                candidates = candidates,
                resolvedHome = guard.optString("resolvedHome", ""),
                paused = guard.optBoolean("paused", false),
                accessibilityAllowed = guard.optBoolean("accessibilityAllowed", false),
                accessibilityBound = guard.optBoolean("accessibilityBound", false),
                writeSecureGranted = writeSecure,
                keepAdb = adb?.optBoolean("selected", guard.optBoolean("keepAdb", false)) ?: guard.optBoolean("keepAdb", false),
                adbReady = adb?.optBoolean("ready", false) ?: false,
                adbPortSupported = guard.optBoolean("adbPortSupported", false),
                adbPort = guard.optInt("adbPort", 0),
                adbOnlySupported = guard.optBoolean("adbOnlySupported", false),
                problem = guard.optString("configurationProblem", guard.optString("problem", "")),
                routeSummary = routeSummary,
                proxyActive = proxyActive,
            )
        }
    }
}
