package home.quiet.mobile.results

import home.quiet.mobile.adb.*
import home.quiet.mobile.apps.AppChange
import home.quiet.mobile.data.AssistantDao
import home.quiet.mobile.data.SavedItem
import org.json.JSONArray
import org.json.JSONObject

data class AppChangeRecords(val changes: List<AppChange>, val incomplete: Int)

/** Local outcome cache only. Refresh uses existing read-only package queries, never APK metadata upload. */
class AppOutcomeStore(private val dao: AssistantDao) {
    fun records(): AppChangeRecords {
        var incomplete = 0
        val changes = dao.allAppChanges().mapNotNull { runCatching { AppChange.parse(it.json) }.getOrElse { incomplete++; null } }
        return AppChangeRecords(changes.sortedWith(compareByDescending<AppChange> { it.taskId }.thenByDescending { it.createdAt }.thenByDescending { it.id }), incomplete)
    }

    fun load(key: String, user: Int): AppOutcomeEvidence? = dao.item(cacheKey(key, user))?.takeIf { it.kind == "APP_OUTCOME_EVIDENCE" }?.let {
        runCatching { parse(it.json) }.getOrNull()?.takeIf { e -> e.deviceKey == key && e.user == user }
    }

    fun refresh(session: AdbClient, device: DeviceSnapshot, active: () -> Unit): AppOutcomeEvidence {
        val records = records()
        val changes = AppOutcomes.latest(records.changes, dao.tasks(), device.key, device.user)
            .filter { it.status == "APPLIED" && it.action in setOf("DISABLE", "UNINSTALL") }
        val previous = load(device.key, device.user)?.observations.orEmpty().associateBy { it.pkg }
        val observations = changes.map { change ->
            val prior = previous[change.pkg]?.takeIf { it.changeId == change.id }
            active(); session.assertCurrentUser(device.user)
            val state = try { session.packageState(change.pkg, device.user) }
                catch (_: CommandRejectedException) { return@map unknown(change, prior) }
                catch (_: IllegalStateException) { return@map unknown(change, prior) }
                catch (_: IllegalArgumentException) { return@map unknown(change, prior) }
            val verified = prior?.takeIf { state == null || it.version == state.versionCode }?.verifiedSource ?: "UNKNOWN"
            // A cheap package-state read cannot disprove a signer conflict, even after an absent/changed version.
            val identity = prior?.identity?.takeIf { it == AppOutcomeIdentity.MISMATCH || prior.version == state?.versionCode } ?: AppOutcomeIdentity.UNKNOWN
            AppOutcomeObservation(change.pkg, change.id, state?.installed ?: false, state?.enabled, state?.versionCode, state?.system, System.currentTimeMillis(), verified, identity)
        }
        active()
        val evidence = AppOutcomeEvidence(device.key, device.user, observations)
        save(evidence)
        return evidence
    }

    fun observe(device: DeviceSnapshot, change: AppChange, state: PackageState?, verifiedSource: String = "UNKNOWN",
        identity: AppOutcomeIdentity = AppOutcomeIdentity.UNKNOWN): AppOutcomeEvidence {
        val previous = load(device.key, device.user)?.observations.orEmpty()
        val before = previous.filter { it.pkg != change.pkg }
        val checkedIdentity = if (identity == AppOutcomeIdentity.UNKNOWN && previous.any { it.pkg == change.pkg && it.changeId == change.id && it.identity == AppOutcomeIdentity.MISMATCH })
            AppOutcomeIdentity.MISMATCH else identity
        val entry = AppOutcomeObservation(change.pkg, change.id, state?.installed ?: false, state?.enabled, state?.versionCode, state?.system,
            System.currentTimeMillis(), verifiedSource, checkedIdentity)
        return AppOutcomeEvidence(device.key, device.user, before + entry).also(::save)
    }

    private fun unknown(change: AppChange, prior: AppOutcomeObservation?) = AppOutcomeObservation(change.pkg, change.id, null, null, null, null,
        System.currentTimeMillis(), identity = prior?.identity?.takeIf { it == AppOutcomeIdentity.MISMATCH } ?: AppOutcomeIdentity.UNKNOWN)
    private fun save(evidence: AppOutcomeEvidence) = dao.saveItem(SavedItem().apply {
        key = cacheKey(evidence.deviceKey, evidence.user); kind = "APP_OUTCOME_EVIDENCE"; json = json(evidence); updatedAt = System.currentTimeMillis()
    })

    companion object {
        fun cacheKey(key: String, user: Int) = "app-outcome-evidence:$key:$user"
        fun json(e: AppOutcomeEvidence): String = JSONObject().put("schema", 2).put("deviceKey", e.deviceKey).put("user", e.user)
            .put("observations", JSONArray(e.observations.map { o -> JSONObject().put("pkg", o.pkg).put("changeId", o.changeId)
                .put("installed", o.installed ?: JSONObject.NULL).put("enabled", o.enabled ?: JSONObject.NULL).put("version", o.version ?: JSONObject.NULL)
                .put("system", o.system ?: JSONObject.NULL).put("checkedAt", o.checkedAt).put("verifiedSource", o.verifiedSource).put("identity", o.identity.name) })).toString()
        fun parse(raw: String): AppOutcomeEvidence {
            val j = JSONObject(raw); require(j.getInt("schema") in 1..2)
            val entries = j.getJSONArray("observations")
            return AppOutcomeEvidence(j.getString("deviceKey"), j.getInt("user"), (0 until entries.length()).map { index ->
                val o = entries.getJSONObject(index)
                AppOutcomeObservation(PackageState.packageName(o.getString("pkg")), o.getString("changeId"), if (o.isNull("installed")) null else o.getBoolean("installed"),
                    if (o.isNull("enabled")) null else o.getInt("enabled"), if (o.isNull("version")) null else o.getLong("version"),
                    if (o.isNull("system")) null else o.getBoolean("system"), o.getLong("checkedAt"), o.optString("verifiedSource", "UNKNOWN"),
                    AppOutcomeIdentity.valueOf(o.optString("identity", "UNKNOWN")))
            })
        }
    }
}
