package home.quiet.mobile.data

import org.json.JSONArray
import org.json.JSONObject

/** A phone draft is never evidence of TV state. Revision/TV acknowledgement live separately. */
data class PersonalSettings(
    val wallpaper: String = "coast", val staticWallpaper: String = "coast", val rotation: Int = 0,
    val staticRotation: Int = 0, val sound: Boolean = false, val saverMedia: String = "coast",
    val saverWait: Int = 5, val saverTime: Boolean = true, val saverWeather: Boolean = true,
    val layout: String = "classic", val greeting: Boolean = true, val greetingText: String = "欢迎回家",
    val avatar: Boolean = false, val avatarImage: String = "", val time: Boolean = true,
    val date: Boolean = true, val weather: Boolean = true, val homeApps: Boolean = true,
    val dock: Boolean = true, val appTitles: Boolean = true, val secondNames: Boolean = true,
    val input: Boolean = true, val network: Boolean = true, val settings: Boolean = true,
    val keySounds: Boolean = false, val homeBlur: Int = 0, val homeBrightness: Int = 100,
    val homeFade: Int = 600, val secondBlur: Int = 35, val secondBrightness: Int = 80,
    val secondFade: Int = 600,
) {
    fun normalized() = copy(layout = if (layout == "gallery") "gallery" else "classic",
        greetingText = greetingText.replace(Regex("[\\r\\n\\t]"), " ").trim().take(80),
        homeBlur = homeBlur.coerceIn(0, 100), secondBlur = secondBlur.coerceIn(0, 100),
        homeBrightness = homeBrightness.coerceIn(20, 100), secondBrightness = secondBrightness.coerceIn(20, 100),
        homeFade = homeFade.coerceIn(0, 1200), secondFade = secondFade.coerceIn(0, 1200),
        rotation = rotation.takeIf { it in listOf(0, 1, 5, 15, 30, 60) } ?: 0,
        staticRotation = staticRotation.takeIf { it in listOf(0, 1, 5, 15, 30, 60) } ?: 0,
        saverWait = saverWait.takeIf { it in listOf(0, 1, 5, 10, 15) } ?: 5,
        avatar = avatar && avatarImage.isNotBlank())
    fun json(): String = JSONObject().apply {
        // Explicit field mapping keeps the wire format independent of reflection/obfuscation.
        put("wallpaper", wallpaper); put("staticWallpaper", staticWallpaper); put("rotation", rotation); put("staticRotation", staticRotation)
        put("sound", sound); put("saverMedia", saverMedia); put("saverWait", saverWait); put("saverTime", saverTime); put("saverWeather", saverWeather)
        put("layout", layout); put("greeting", greeting); put("greetingText", greetingText); put("avatar", avatar); put("avatarImage", avatarImage)
        put("time", time); put("date", date); put("weather", weather); put("homeApps", homeApps); put("dock", dock); put("appTitles", appTitles)
        put("secondNames", secondNames); put("input", input); put("network", network); put("settings", settings); put("keySounds", keySounds)
        put("homeBlur", homeBlur); put("homeBrightness", homeBrightness); put("homeFade", homeFade)
        put("secondBlur", secondBlur); put("secondBrightness", secondBrightness); put("secondFade", secondFade)
    }.toString()
    companion object {
        fun parse(raw: String?): PersonalSettings {
            if (raw == null) return PersonalSettings()
            return runCatching { val j = JSONObject(raw); val d = PersonalSettings()
                PersonalSettings(j.optString("wallpaper", d.wallpaper), j.optString("staticWallpaper", d.staticWallpaper),
                    j.optInt("rotation", 0), j.optInt("staticRotation", 0), j.optBoolean("sound", false), j.optString("saverMedia", d.saverMedia),
                    j.optInt("saverWait", 5), j.optBoolean("saverTime", true), j.optBoolean("saverWeather", true), j.optString("layout", d.layout),
                    j.optBoolean("greeting", true), j.optString("greetingText", d.greetingText), j.optBoolean("avatar", false), j.optString("avatarImage", ""),
                    j.optBoolean("time", true), j.optBoolean("date", true), j.optBoolean("weather", true), j.optBoolean("homeApps", true), j.optBoolean("dock", true),
                    j.optBoolean("appTitles", true), j.optBoolean("secondNames", true), j.optBoolean("input", true), j.optBoolean("network", true), j.optBoolean("settings", true),
                    j.optBoolean("keySounds", false), j.optInt("homeBlur", 0), j.optInt("homeBrightness", 100), j.optInt("homeFade", 600),
                    j.optInt("secondBlur", 35), j.optInt("secondBrightness", 80), j.optInt("secondFade", 600)).normalized()
            }.getOrDefault(PersonalSettings())
        }
    }
}
data class PersonalMedia(val id: String, val name: String, val kind: String, val uri: String = "", val bytes: Long = 0, val previewKind: String = "full") {
    companion object {
        val builtIn = listOf(PersonalMedia("default", "默认颜色主题", "theme"), PersonalMedia("daily", "每日壁纸", "daily"),
            PersonalMedia("coast", "大苏尔海岸", "image"), PersonalMedia("mountains", "大苏尔群山", "image"))
        fun encode(media: List<PersonalMedia>) = JSONArray().apply { media.forEach { m -> put(JSONObject().apply {
            put("id", m.id); put("name", m.name); put("kind", m.kind); put("uri", m.uri); put("bytes", m.bytes); put("previewKind", m.previewKind)
        }) } }.toString()
        fun parse(raw: String?): List<PersonalMedia> = runCatching {
            val array = JSONArray(raw ?: "[]")
            (0 until array.length()).map { array.getJSONObject(it) }.map {
                PersonalMedia(it.getString("id"), it.getString("name"), it.getString("kind"), it.getString("uri"), it.optLong("bytes"), it.optString("previewKind", "full"))
            }.filter { it.id !in builtIn.map(PersonalMedia::id) && it.kind in listOf("image", "video") && it.uri.startsWith("content://") }.distinctBy { it.id }.take(100)
        }.getOrDefault(emptyList())
    }
}
