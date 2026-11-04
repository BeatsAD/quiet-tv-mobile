package home.quiet.mobile

import home.quiet.mobile.adb.*
import home.quiet.mobile.desktop.*
import home.quiet.mobile.rules.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class DesktopTakeoverTest {
    @Test fun fullComponentReadbacksMatchShortRecordedHomesWithoutReplayingWrites() {
        val fullOriginal="vendor.home/vendor.home.Home";val fullQuiet="home.quiet.tv/home.quiet.tv.HomeActivity"
        val port=Port().apply{current=fullOriginal;source=source.copy(homes=listOf(fullOriginal));target=target.copy(homes=listOf(fullQuiet))}
        val engine=DesktopTakeover(port)
        assertEquals(DesktopOutcome.RESTORED,engine.inspect(plan(),emptyList()))
        engine.restore(plan(),emptyList(),{},{});assertTrue(port.writes.isEmpty())
        port.source=port.source.copy(enabled=3);port.current=fullQuiet
        assertEquals(DesktopOutcome.APPLIED,engine.inspect(plan(),listOf("disable_original","set_quiet_home")))
        assertTrue(port.writes.isEmpty())
        assertTrue(plans(source=original.copy(homes=listOf(fullOriginal)),target=quiet.copy(homes=listOf(fullQuiet))).single{it.route==DesktopRoute.ORIGINAL_DISABLE}.available)
    }
    private val d=DeviceSnapshot("device-user10","fixture","fixture-model",28,"9","arm64-v8a",10,Endpoint("127.0.0.1",5555),1,true,"f".repeat(64))
    private val original=HomePackage("vendor.home",7,listOf("a".repeat(64)),true,0,listOf("vendor.home/.Home"),true,emptyList())
    private val quiet=HomePackage("home.quiet.tv",8,listOf("b".repeat(64)),true,0,listOf("home.quiet.tv/.HomeActivity"),true,emptyList())
    private fun profile()=FirmwareProfile("fixture-only","fixture-1",d.model,d.fingerprintHash,d.api,"controlled fixture; no television approval",
        listOf(original,quiet).map{PackageRuleSpec(it.packageName,it.signers,it.version,it.version,emptySet(),"fixture","fixture",emptySet(),emptySet())},original.homes.single(),quiet.homes.single(),true,user=d.user)
    private fun plans(device:DeviceSnapshot=d, source:HomePackage=original, target:HomePackage=quiet, p:FirmwareProfile?=profile())=
        DesktopPlanner.plans(device,original.homes.single(),original.homes.single(),quiet.homes.single(),source,target,setOf("disable-user","default-state","enable"),true,null,p)
    private fun plan()=plans().single{it.route==DesktopRoute.ORIGINAL_DISABLE}
    private inner class Port:DesktopPort {
        var source=original;var target=quiet;var current:String?=original.homes.single();val writes=mutableListOf<String>();var failHome=false;var launchDenied=false
        override fun assertTarget(key:String,user:Int){require(key==d.key && user==d.user)}
        override fun home()=current
        override fun readPackage(pkg:String)=if(pkg==source.packageName)source else target.also{require(pkg==it.packageName)}
        override fun launchQuiet(component:String){require(component==target.homes.single());writes+="launch=$component";if(launchDenied)throw IOException("fixture denied foreground")}
        override fun setEnabled(pkg:String,value:Int){require(pkg==source.packageName);writes+="enabled=$value";source=source.copy(enabled=value);current=null}
        override fun setHome(component:String){writes+="HOME=$component";if(failHome)throw IOException("fixture lost receipt");current=component}
    }
    @Test fun onlyExactReviewedFirmwareSignaturesVersionsAndRestorableRolesQualify() {
        assertTrue(plan().available)
        for(list in listOf(plans(p=null),plans(device=d.copy(user=0)),plans(device=d.copy(fingerprintHash="e".repeat(64))),plans(source=original.copy(version=9)),
            plans(source=original.copy(signers=listOf("c".repeat(64)))),plans(source=original.copy(rolesComplete=false)),plans(target=quiet.copy(protectedRoles=listOf("enabled guard"))),
            plans(p=profile().copy(allowOriginalDisable=false))))assertFalse(list.single{it.route==DesktopRoute.ORIGINAL_DISABLE}.available)
    }
    @Test fun disablingClearsCandidateThenHomeIsReappliedAndExactDefaultStateIsRestored() {
        val port=Port();val engine=DesktopTakeover(port);val sent=mutableListOf<String>();val verified=mutableListOf<String>()
        engine.apply(plan(),sent::add,verified::add)
        assertEquals(listOf("launch=${quiet.homes.single()}","enabled=3","HOME=${quiet.homes.single()}"),port.writes)
        assertEquals(sent,verified);assertEquals(DesktopOutcome.APPLIED,engine.inspect(plan(),sent))
        engine.restore(plan(),sent,sent::add,verified::add)
        assertEquals(listOf("launch=${quiet.homes.single()}","enabled=3","HOME=${quiet.homes.single()}","enabled=0","HOME=${original.homes.single()}"),port.writes)
        assertEquals(DesktopOutcome.RESTORED,engine.inspect(plan(),sent))
    }
    @Test fun partialFailureIsReadWithoutReplayAndCanRestoreOriginalBeforeChangingHome() {
        val port=Port().apply{failHome=true};val engine=DesktopTakeover(port);val sent=mutableListOf<String>()
        assertTrue(runCatching{engine.apply(plan(),sent::add,{})}.exceptionOrNull() is IOException)
        val writes=port.writes.toList()
        assertEquals(DesktopOutcome.PARTIAL,engine.inspect(plan(),sent));assertEquals(writes,port.writes)
        port.failHome=false;engine.restore(plan(),sent,sent::add,{})
        assertEquals(0,port.source.enabled);assertEquals(original.homes.single(),port.current)
    }
    @Test fun identityDriftOrAnotherDesktopPreventsRestoration() {
        val port=Port();val engine=DesktopTakeover(port);val sent=mutableListOf<String>();engine.apply(plan(),sent::add,{})
        val writes=port.writes.size;port.current="other.home/.Home"
        assertEquals(DesktopOutcome.CONFLICT,engine.inspect(plan(),sent));assertTrue(runCatching{engine.restore(plan(),sent,{}, {})}.isFailure)
        port.current=quiet.homes.single();port.source=port.source.copy(version=99)
        assertEquals(DesktopOutcome.CONFLICT,engine.inspect(plan(),sent));assertEquals(writes,port.writes.size)
    }
    @Test fun userOrExplicitEnabledStateCannotBeSilentlyChanged() {
        val port=Port();val engine=DesktopTakeover(port)
        assertTrue(runCatching{engine.apply(plan().copy(user=0),{}, {})}.isFailure);assertTrue(port.writes.isEmpty())
        port.source=port.source.copy(enabled=1)
        val explicit=plan().copy(original=original.copy(enabled=1));val sent=mutableListOf<String>()
        engine.apply(explicit,sent::add,{});engine.restore(explicit,sent,sent::add,{})
        assertEquals(1,port.source.enabled)
    }
    @Test fun aFailedQuietTvLaunchNeverDisablesTheOriginalLauncher() {
        val port=Port().apply{launchDenied=true};val sent=mutableListOf<String>();val engine=DesktopTakeover(port)
        assertTrue(runCatching{engine.apply(plan(),sent::add,{})}.isFailure)
        assertEquals(listOf("try_quiet"),sent);assertEquals(0,port.source.enabled)
        assertEquals(original.homes.single(),port.current);assertFalse(port.writes.any{it.startsWith("enabled=")})
    }
}
