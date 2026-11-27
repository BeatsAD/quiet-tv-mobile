package home.quiet.mobile

import home.quiet.mobile.adb.*
import home.quiet.mobile.ai.*
import home.quiet.mobile.data.TaskEntry
import home.quiet.mobile.task.*
import org.junit.Assert.*
import org.junit.Test

class HomeWorkflowTest {
    @Test fun fullAndShortComponentsKeepTheSameSelectionAndReceipts() {
        val short="home.quiet.tv/.HomeActivity";val full="home.quiet.tv/home.quiet.tv.HomeActivity"
        assertTrue(sameHome(short,full));assertFalse(sameHome(short,"other.tv/.HomeActivity"))
        assertFalse(sameHome(short,"home.quiet.tv/.BootHomeActivity"));assertFalse(sameHome("invalid",full))
        assertTrue(canConfigureDefaultHome(short,full,false))
        assertTrue(matchesHomeReceipt("HOME=$short",full))
        assertFalse(matchesHomeReceipt("HOME=$short extra",full));assertFalse(matchesHomeReceipt(full,full))
        val complete=setup.copy(configured=true,desiredHome=full,observedHome=short,checks=List(4){UsageCheck("PASS",1)},coldBoot=UsageCheck("PASS",1))
        assertTrue(complete.complete);assertSame(complete,complete.withObservedHome(full))
        assertEquals(complete.revision,complete.refreshed(complete.versionCode,short,full).revision)
    }
    @Test fun missingTargetAndUnknownHomeAreNotReportedAsMissingCommands() {
        assertEquals("未能确定 QuietTV 的可用桌面入口，请重新检查。",defaultHomeIssue("vendor/.Home",null,true))
        assertEquals("尚未读到当前默认桌面，请重新检查。",defaultHomeIssue(null,"quiet/.Home",true))
        assertEquals("未检测到直接设置默认桌面的接口，请检查其他设置方式。",defaultHomeIssue("vendor/.Home","quiet/.Home",false))
    }
    @Test fun rereadingRepairsTheOldNullTargetWithoutInventingConfigurationOrRecovery() {
        val old=setup.copy(versionCode=294,desiredHome=null,originalHome="home.quiet.tv/.HomeActivity",observedHome="home.quiet.tv/.HomeActivity")
        val fixed=old.refreshed(294,"home.quiet.tv/home.quiet.tv.HomeActivity",old.observedHome)
        assertNull(fixed.originalHome);assertEquals(-1L,fixed.recoveryTaskId);assertFalse(fixed.configured)
        assertTrue(fixed.routeMatched);assertEquals(HomeStep.Configure,connected.copy(installRead=true,setup=fixed,homeSupported=false).homeStep())
        assertTrue(canConfigureDefaultHome(fixed.observedHome,fixed.desiredHome,false));assertNotEquals(old.revision,fixed.revision)
        val recorded=setup.copy(recoveryTaskId=42,originalHomeState="original receipt",originalHomeSigners=listOf("signer"))
        val refreshed=recorded.refreshed(294,"home.quiet.tv/home.quiet.tv.HomeActivity","home.quiet.tv/.HomeActivity")
        assertEquals(recorded.originalHome,refreshed.originalHome);assertEquals(recorded.originalHomeState,refreshed.originalHomeState)
        assertEquals(recorded.originalHomeSigners,refreshed.originalHomeSigners);assertEquals(42L,refreshed.recoveryTaskId)
    }
    @Test fun multipleEnabledCandidatesNeedAnObservedMatchAndNeverPickTheFirstOne() {
        val homes=listOf("home.quiet.tv/home.quiet.tv.HomeActivity","home.quiet.tv/home.quiet.tv.SecondHome")
        val apk=home.quiet.mobile.release.ApkArtifact("id","path","name","home.quiet.tv","QuietTV","1",1,21,36,emptyList(),emptyList(),1,"hash",31,homes,false)
        assertNull(apk.defaultHome("vendor/.Home"));assertEquals(homes[0],apk.defaultHome("home.quiet.tv/.HomeActivity"))
        assertEquals(homes[0],apk.copy(defaultHomeComponents=homes.take(1)).defaultHome("vendor/.Home"))
        assertNull(apk.copy(defaultHomeComponents=emptyList()).defaultHome(homes[0]))
    }
    @Test fun manualSelectionCanBeKeptButChangingHomeStillRequiresCapability() {
        assertTrue(canConfigureDefaultHome("quiet/.Home","quiet/.Home",false))
        assertTrue(canConfigureDefaultHome("vendor/.Home","quiet/.Home",true))
        assertFalse(canConfigureDefaultHome("vendor/.Home","quiet/.Home",false))
        assertFalse(canConfigureDefaultHome(null,"quiet/.Home",true))
        assertFalse(canConfigureDefaultHome("vendor/.Home",null,true))
        assertFalse(canConfigureDefaultHome(null,null,true))
    }
    private val device=DeviceSnapshot("a".repeat(64),"qa","受控设备",28,"9","arm64-v8a",0,Endpoint("127.0.0.1",5555),1,true)
    private val connected=AssistantState(ready=true,device=device,operationRevision=7)
    private val setup=DesktopSetup(device.key,"home.quiet.tv",257,"revision","vendor.home/.Main","home.quiet.tv/.HomeActivity","vendor.home/.Main",false)
    private fun unknown()=TaskEntry().apply{deviceKey=device.key;androidUser=0;kind="INSTALL_APK";writeOperation=true;sent=true;state="UNKNOWN"}

    @Test fun installedTelevisionsContinueWithoutAnotherInstallation() {
        assertEquals(HomeStep.Connect,AssistantState().homeStep())
        assertEquals(HomeStep.Inspect,connected.homeStep())
        assertEquals(HomeStep.Install,connected.copy(installRead=true).homeStep())
        assertEquals(HomeStep.Configure,connected.copy(installRead=true,setup=setup).homeStep())
        val configured=setup.copy(configured=true,observedHome=setup.desiredHome)
        assertEquals(HomeStep.Verify,connected.copy(installRead=true,setup=configured).homeStep())
        assertEquals(HomeStep.Verify,connected.copy(installRead=true,setup=configured.copy(checks=List(4){UsageCheck("PASS",1)})).homeStep())
        assertEquals(3,configured.copy(checks=List(4){UsageCheck("PASS",1)}).passedChecks)
        assertEquals(HomeStep.Complete,connected.copy(installRead=true,setup=configured.copy(checks=List(4){UsageCheck("PASS",1)},coldBoot=UsageCheck("PASS",1))).homeStep())
        assertEquals(HomeStep.Configure,connected.copy(installRead=true,setup=configured.copy(desiredHome=null,observedHome=null)).homeStep())
    }

    @Test fun installationResultDoesNotRequireHomeOrPhysicalChecks() {
        val receipt=InstallationReceipt(device.key,0,device.fingerprintHash,"home.quiet.tv",257,"1.3.3",listOf("a".repeat(64)),"b".repeat(64),0,"home.quiet.tv/.HomeActivity",42,1)
        val installed=connected.copy(installRead=true,installation=receipt)
        assertEquals(HomeStep.Result,installed.homeStep())
        assertEquals(HomeStep.Result,installed.copy(setup=setup.copy(desiredHome=null,observedHome=null)).homeStep())
        assertEquals(HomeStep.Configure,installed.copy(setup=setup).homeStep())
        assertEquals(HomeStep.Verify,installed.copy(setup=setup.copy(configured=true,observedHome=setup.desiredHome)).homeStep())
        assertEquals(HomeStep.Result,installed.copy(setup=setup,installation=receipt.copy(enabled=3)).homeStep())
        assertEquals(HomeStep.Reconcile,installed.copy(pendingDesktopTasks=listOf(unknown())).homeStep())
        assertEquals(HomeStep.Install,installed.copy(device=device.copy(user=10)).homeStep())
        assertEquals(HomeStep.Install,installed.copy(device=device.copy(key="another")).homeStep())
        assertEquals(HomeStep.Complete,installed.copy(setup=setup.copy(configured=true,observedHome=setup.desiredHome,
            checks=List(4){UsageCheck("PASS",1)},coldBoot=UsageCheck("PASS",1))).homeStep())
        assertFalse(setup.complete)
    }
    @Test fun pickerResultExpiresOnReconnectAnotherOperationOrBusyState() {
        val picker=ApkSelection(device.key,0,connected.operationRevision,InstallPurpose.QUIET_TV)
        assertTrue(picker.matches(connected))
        assertFalse(picker.matches(connected.copy(operationRevision=8)))
        assertFalse(picker.matches(connected.copy(device=device.copy(user=10))))
        assertFalse(picker.matches(connected.copy(busy=true)))
        assertFalse(picker.matches(connected.copy(device=null)))
    }

    @Test fun unknownSentWritesTakePriorityOverInstallationAndCompletion() {
        val pending=unknown()
        assertEquals(HomeStep.Reconcile,connected.copy(installRead=true,records=listOf(pending)).homeStep())
        val complete=setup.copy(configured=true,observedHome=setup.desiredHome,checks=List(4){UsageCheck("PASS",1)},coldBoot=UsageCheck("PASS",1))
        assertEquals(HomeStep.Reconcile,connected.copy(installRead=true,setup=complete,records=listOf(pending)).homeStep())
        assertEquals(HomeStep.Reconcile,connected.copy(installRead=true,setup=complete,pendingDesktopTasks=listOf(pending)).homeStep())
        pending.state="COMPLETED"
        assertEquals(HomeStep.Complete,connected.copy(installRead=true,setup=complete,records=listOf(pending)).homeStep())
    }

    @Test fun unknownTasksBelongToOneIdentityAndAndroidUser() {
        val task=unknown()
        assertTrue(pendingDesktopWrite(task,device.key,0))
        assertFalse(pendingDesktopWrite(task,"b".repeat(64),0))
        assertFalse(pendingDesktopWrite(task,device.key,10))
        task.sent=false
        assertFalse(pendingDesktopWrite(task,device.key,0))
        task.sent=true;task.kind="PULL_FILE"
        assertFalse(pendingDesktopWrite(task,device.key,0))
    }
    @Test fun aNewHomeObservationWithdrawsPriorPhysicalChecksAndCompletion() {
        val complete=setup.copy(configured=true,observedHome=setup.desiredHome,checks=List(4){UsageCheck("PASS",1)},coldBoot=UsageCheck("PASS",1))
        assertTrue(complete.complete)
        assertSame(complete,complete.withObservedHome(complete.desiredHome))
        val changed=complete.withObservedHome("another.home/.Home")
        assertFalse(changed.complete);assertEquals(0,changed.passedChecks);assertEquals("PENDING",changed.coldBoot.value)
        assertNotEquals(complete.revision,changed.revision)
    }

    @Test fun agentBudgetAllowsFreshReadsButRejectsDuplicateIdsAndUnchangedAttempts() {
        var session=AgentSession(deviceKey=device.key,user=0,config="config",skill=BuiltInSkill.Installation,question="安装",context="现场",history="[]")
        session=session.admit(InstallToolCall("one",InstallTool.ReadInstallation),7)
        assertTrue(runCatching{session.admit(InstallToolCall("two",InstallTool.ReadInstallation),7)}.isFailure)
        assertTrue(runCatching{session.admit(InstallToolCall("one",InstallTool.PrepareOfficial),8)}.isFailure)
        session=session.admit(InstallToolCall("two",InstallTool.ReadInstallation),8)
        assertEquals(2,session.attempts.size)
        for(i in 3..12)session=session.admit(InstallToolCall("call$i",InstallTool.ReadInstallation),8L+i)
        assertTrue(runCatching{session.admit(InstallToolCall("extra",InstallTool.ReadInstallation),100)}.isFailure)
    }

    @Test fun oldModelActionsCannotSurviveReconnectOrAnotherOperation() {
        val request=AiHomeHandoff(InstallTool.Configure,connected.copy(installRead=true,setup=setup))
        assertTrue(request.matches(request.expected))
        assertFalse(request.matches(request.expected.copy(device=device.copy())))
        assertFalse(request.matches(request.expected.copy(operationRevision=8)))
        assertFalse(request.matches(request.expected.copy(busy=true)))
        assertFalse(request.matches(request.expected.copy(setup=setup.copy(revision="new"))))
        assertFalse(request.matches(request.expected.copy(records=listOf(unknown()))))
    }
}
