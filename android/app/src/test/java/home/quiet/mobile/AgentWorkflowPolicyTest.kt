package home.quiet.mobile

import home.quiet.mobile.ai.*
import home.quiet.mobile.adb.diagnosticCode
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class AgentWorkflowPolicyTest {
    private fun session()=AgentSession(deviceKey="target",user=10,config="model-config",skill=BuiltInSkill.Application,
        question="评估",context="已选择应用",history="[]",appPackage="app.one",appVersion=4)
    @Test fun restartContinuationRequiresSameTargetUserModelAndSelectedPackageVersion() {
        val s=session()
        assertTrue(s.canResume("target",10,"model-config","app.one",4))
        assertFalse(s.canResume("other",10,"model-config","app.one",4))
        assertFalse(s.canResume("target",0,"model-config","app.one",4))
        assertFalse(s.canResume("target",10,"another-model","app.one",4))
        assertFalse(s.canResume("target",10,"model-config","app.two",4))
        assertFalse(s.canResume("target",10,"model-config","app.one",5))
        assertFalse(s.copy(rounds=12).canResume("target",10,"model-config","app.one",4))
    }
    @Test fun publicSearchResultsCannotBecomeLocalRequestsOrArbitraryPageFetches() {
        for(url in listOf("http://example.com","https://127.0.0.1/x","https://[::1]/","https://router.local/","https://secret@example.com/","https://example.com:5555/","https://example.com/#fragment"))
            assertTrue(url,runCatching{PublicWebPolicy.validate(url)}.isFailure)
        assertTrue(runCatching{PublicWebPolicy.validate("https://developer.android.com/tools/adb",true)}.isSuccess)
        assertTrue(runCatching{PublicWebPolicy.validate("https://unknown.example/x",true)}.isFailure)
        for(ip in listOf("127.0.0.1","10.1.1.1","192.168.1.1","169.254.1.1","100.64.0.1","::1","fd00::1"))assertFalse(ip,PublicWebPolicy.publicAddress(InetAddress.getByName(ip)))
        assertTrue(PublicWebPolicy.publicAddress(InetAddress.getByName("8.8.8.8")))
    }
    @Test fun aModelCannotTurnAnUnsupportedOemRouteIntoAnExecutablePlan() {
        val routes=DesktopRoutes("vendor/.Home",true,"com.android.settings/.HomeSettings")
        assertTrue(routes.proposal("standard_home","已核对",emptyList()).available)
        assertTrue(routes.proposal("system_settings","先选择",emptyList()).available)
        for(route in listOf("original_disable","vendor_relay","guard","unknown"))assertFalse(routes.proposal(route,"网页说可以",listOf("https://example.com")).available)
        assertFalse(DesktopRoutes(null,false,null).proposal("standard_home","模型认为支持",emptyList()).available)
    }
    @Test fun diagnosticsExposeKnownCodesWithoutUploadingArbitraryErrorContent() {
        assertEquals("INSTALL_FAILED_VERSION_DOWNGRADE",diagnosticCode("Failure [INSTALL_FAILED_VERSION_DOWNGRADE: secret /private/file]"))
        assertEquals("Permission denied",diagnosticCode("/private/data: Permission denied"))
        assertEquals("",diagnosticCode("private user text and credentials"))
    }
}
