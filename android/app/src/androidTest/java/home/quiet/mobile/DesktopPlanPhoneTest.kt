package home.quiet.mobile

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.data.*
import home.quiet.mobile.desktop.*
import home.quiet.mobile.rules.*
import home.quiet.mobile.task.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Serialization and private-ledger tests only. No ADB session or television connection. */
class DesktopPlanPhoneTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private fun setup()=DesktopSetup("fixture", "home.quiet.tv",8,"revision","vendor.home/.Home","home.quiet.tv/.HomeActivity","home.quiet.tv/.HomeActivity",true,
        checks=List(4){UsageCheck("PASS",1)})
    @Test fun olderFourPassRecordsNeedASeparateColdBootObservation() {
        val json=JSONObject(setup().json());json.remove("route");json.remove("coldBoot");json.remove("bootEvidence")
        val migrated=DesktopSetup.parse(json.toString());assertEquals("PENDING",migrated.coldBoot.value);assertFalse(migrated.complete)
        assertTrue(migrated.copy(coldBoot=UsageCheck("PASS",2)).complete)
        assertFalse(migrated.copy(coldBoot=UsageCheck("PASS",2),route="vendor_relay").complete)
    }
    @Test fun readingCurrentBootAndForegroundCannotMarkPhysicalAcceptance() {
        val sample=BootEvidence("a".repeat(36),20,"home.quiet.tv","home.quiet.tv/.HomeActivity","fixture",0,"revision",3,"b".repeat(36))
        assertTrue(sample.changedBoot)
        val actual=DesktopSetup.parse(setup().copy(bootEvidence=sample).json())
        assertEquals(sample,actual.bootEvidence);assertFalse(actual.complete);assertEquals("PENDING",actual.coldBoot.value)
    }
    @Test fun journalAndUnknownTasksSurviveRestartWithoutLosingStepReceipts() {
        val db=Room.inMemoryDatabaseBuilder(context,AssistantDatabase::class.java).build()
        try {
            val dao=db.assistantDao();val id=dao.insertTask(TaskEntry().apply{deviceKey="fixture";androidUser=10;kind="TAKEOVER_HOME";writeOperation=true;sent=true;state="RUNNING";target="fixture-plan"})
            val plan=DesktopPlan("fixture-plan","fixture",10,"f".repeat(64),DesktopRoute.ORIGINAL_DISABLE,"vendor/.Home","vendor/.Home","home.quiet.tv/.Home",null,null,"fixture-rule",true,"controlled fixture")
            val journal=DesktopJournal(plan,id,status="APPLYING",sentSteps=listOf("disable_original"),verifiedSteps=listOf("disable_original"))
            dao.saveItem(SavedItem().apply{key="desktop-journal:fixture";kind="DESKTOP_JOURNAL";json=journal.json()})
            dao.recoverInterrupted(2)
            assertEquals("UNKNOWN",dao.task(id)!!.state);assertEquals(id,dao.pendingDesktopWrites("fixture",10).single().id)
            assertEquals(journal,DesktopJournal.parse(dao.item("desktop-journal:fixture")!!.json))
            assertTrue(dao.pendingDesktopWrites("fixture",0).isEmpty())
        } finally {db.close()}
    }
    @Test fun bundledCatalogHasNoInventedTelevisionApprovalsAndRejectsCandidates() {
        val raw=context.assets.open("device-rules.json").bufferedReader().use{it.readText()}
        assertTrue(DeviceRuleCatalog.parse(raw).profiles.isEmpty())
        val candidate=JSONObject(raw).put("profiles",JSONArray().put(JSONObject().put("status","CANDIDATE")))
        assertTrue(runCatching{DeviceRuleCatalog.parse(candidate.toString())}.isFailure)
    }
    @Test fun reviewedCatalogLoadsVersionBoundsAndRejectsUnrestorableDisableRules() {
        val r=JSONObject().put("packageName","vendor.optional").put("signers",JSONArray(listOf("a".repeat(64)))).put("minimumVersion",7).put("maximumVersion",8)
            .put("actions",JSONArray(listOf("DISABLE","RESTORE_ENABLED"))).put("purpose","fixture purpose").put("impact","fixture impact")
            .put("functions",JSONArray(listOf("VOICE"))).put("dependencies",JSONArray(listOf("vendor.dependency")))
        val p=JSONObject().put("status","REVIEWED").put("id","fixture-only").put("revision","fixture-1").put("model","fixture").put("fingerprintHash","f".repeat(64)).put("api",28).put("androidUser",10)
            .put("evidence","controlled local fixture; no real firmware approval").put("allowOriginalDisable",false).put("originalHome",JSONObject.NULL).put("quietHome",JSONObject.NULL).put("packages",JSONArray().put(r))
        val j=JSONObject().put("schema",1).put("revision","fixture-1").put("profiles",JSONArray().put(p))
        val rule=DeviceRuleCatalog.parse(j.toString()).profiles.single().packages.single()
        assertTrue(rule.matches("vendor.optional",7,listOf("a".repeat(64))))
        assertFalse(rule.matches("vendor.optional",9,listOf("a".repeat(64))))
        r.put("actions",JSONArray(listOf("DISABLE")));assertTrue(runCatching{DeviceRuleCatalog.parse(j.toString())}.isFailure)
    }
    @Test fun maintenanceProtocolRejectsCrossUserAndContradictoryGuardStates() {
        val j=JSONObject().put("desktopSchema",1).put("deviceKey","fixture").put("androidUser",10).put("configurationRevision","revision-1")
            .put("route","guard").put("enabled",true).put("supportedRoutes",JSONArray(listOf("guard")))
            .put("observedHome","vendor/.Home").put("effectiveHome","home.quiet.tv/.Home").put("originalEnabled",0).put("bootId",JSONObject.NULL)
        assertEquals(DesktopRoute.GUARD,DesktopServiceStatus.parse(j,"fixture",10).route)
        assertTrue(runCatching{DesktopServiceStatus.parse(j,"fixture",0)}.isFailure)
        assertTrue(runCatching{DesktopServiceStatus.parse(j,"other",10)}.isFailure)
        j.put("originalEnabled",3);assertTrue(runCatching{DesktopServiceStatus.parse(j,"fixture",10)}.isFailure)
    }
}
