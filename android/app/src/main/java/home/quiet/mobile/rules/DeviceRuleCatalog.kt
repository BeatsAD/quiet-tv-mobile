package home.quiet.mobile.rules

import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.PackageState
import org.json.JSONObject

enum class RetainedFunction(val title: String) { VOICE("语音"), CAST("投屏"), TV_INPUT("直播与信号源"), UPDATES("系统更新"), REMOTE("远程维护") }
data class PackageRuleSpec(val packageName: String, val signers: List<String>, val minimumVersion: Long, val maximumVersion: Long,
    val actions: Set<AppAction>, val purpose: String, val impact: String, val functions: Set<RetainedFunction>, val dependencies: Set<String>) {
    fun matches(pkg: String, version: Long, actualSigners: List<String>) = packageName == pkg && version in minimumVersion..maximumVersion && signers.sorted() == actualSigners.sorted()
}
data class FirmwareProfile(val id: String, val revision: String, val model: String, val fingerprintHash: String, val api: Int,
    val evidence: String, val packages: List<PackageRuleSpec>, val originalHome: String?, val quietHome: String?, val allowOriginalDisable: Boolean, val user: Int = 0) {
    fun matches(d: DeviceSnapshot) = d.uniqueIdentity && d.model == model && d.fingerprintHash == fingerprintHash && d.api == api && d.user == user
}

/** Bundled, reviewed rules only. Web candidates have no path into this catalog. No brand wildcards. */
class DeviceRuleCatalog(val revision: String, val profiles: List<FirmwareProfile>) {
    fun profile(d: DeviceSnapshot) = profiles.singleOrNull { it.matches(d) }
    fun policy(d: DeviceSnapshot): PackagePolicy {
        val p = profile(d) ?: return PackagePolicy()
        return PackagePolicy(p.packages.map { r -> FirmwarePackageRule(d.key, r.packageName, r.signers, d.user, r.actions,
            p.revision, p.evidence, r.minimumVersion, r.maximumVersion) })
    }
    companion object {
        fun parse(raw: String): DeviceRuleCatalog {
            require(raw.length <= 262144)
            val j = JSONObject(raw); require(j.getInt("schema") == 1)
            val revision = j.getString("revision").also { require(it.matches(Regex("[A-Za-z0-9_-]{1,80}"))) }
            val rows = j.getJSONArray("profiles"); require(rows.length() <= 200)
            fun strings(a: org.json.JSONArray): List<String> { require(a.length() <= 100); return (0 until a.length()).map { a.getString(it) }.also { require(it.distinct().size == it.size) } }
            val profiles = (0 until rows.length()).map { i ->
                val p = rows.getJSONObject(i)
                require(p.getString("status") == "REVIEWED") { "候选资料不能作为执行规则" }
                val list = p.getJSONArray("packages"); require(list.length() in 1..100)
                val packages = (0 until list.length()).map { n ->
                    val r = list.getJSONObject(n)
                    val signs = strings(r.getJSONArray("signers")); require(signs.isNotEmpty() && signs.all { it.matches(Regex("[a-f0-9]{64}")) })
                    val min = r.getLong("minimumVersion"); val max = r.getLong("maximumVersion"); require(min >= 0 && max >= min)
                    PackageRuleSpec(PackageState.packageName(r.getString("packageName")), signs, min, max,
                        strings(r.getJSONArray("actions")).map(AppAction::valueOf).toSet(), r.getString("purpose"), r.getString("impact"),
                        strings(r.getJSONArray("functions")).map(RetainedFunction::valueOf).toSet(), strings(r.getJSONArray("dependencies")).map(PackageState::packageName).toSet())
                        .also { require(it.purpose.isNotBlank() && it.impact.isNotBlank() && it.purpose.length <= 500 && it.impact.length <= 1000)
                            require(AppAction.DISABLE !in it.actions || AppAction.RESTORE_ENABLED in it.actions) { "停用规则必须保留按原状态恢复的资格" } }
                }
                require(packages.map { it.packageName }.distinct().size == packages.size)
                val original = if(p.isNull("originalHome"))null else p.getString("originalHome").let(PackageState::component)
                val quiet = if(p.isNull("quietHome"))null else p.getString("quietHome").let(PackageState::component)
                val allow = p.getBoolean("allowOriginalDisable")
                require(!allow || original != null && quiet != null && original != quiet &&
                    packages.any { it.packageName == original.substringBefore('/') } && packages.any { it.packageName == quiet.substringBefore('/') })
                FirmwareProfile(p.getString("id"), p.getString("revision"), p.getString("model"), p.getString("fingerprintHash"), p.getInt("api"),
                    p.getString("evidence"), packages, original, quiet, allow,p.getInt("androidUser")).also {
                    require(it.id.matches(Regex("[A-Za-z0-9_-]{1,80}")) && it.revision.isNotBlank() && it.model.isNotBlank() &&
                        it.fingerprintHash.matches(Regex("[a-f0-9]{64}")) && it.api >= 17 && it.user>=0 && it.evidence.isNotBlank())
                }
            }
            require(profiles.map { listOf(it.model, it.fingerprintHash, it.api,it.user) }.distinct().size == profiles.size)
            return DeviceRuleCatalog(revision, profiles)
        }
    }
}
