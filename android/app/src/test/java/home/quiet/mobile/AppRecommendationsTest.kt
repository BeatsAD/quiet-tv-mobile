package home.quiet.mobile

import home.quiet.mobile.apps.*
import home.quiet.mobile.rules.*
import home.quiet.mobile.adb.PackageState
import org.junit.Assert.*
import org.junit.Test

class AppRecommendationsTest {
    private val input=RecommendationInput("test.user.app",false,5,0)
    private fun detail()=AppDetails("fixture",0,PackageState(input.packageName,true,false,5,"1",0,false,emptyList()),null,
        AppEligibility(setOf(AppAction.DISABLE),emptyList(),"user-app-v1"))
    @Test fun anUnknownSystemAppCannotBecomeADisableRecommendation() {
        assertEquals(RecommendationKind.INVESTIGATE,AppRecommendations.evaluate(input.copy(system=true),null,emptySet()).kind)
        assertEquals(RecommendationKind.INVESTIGATE,AppRecommendations.evaluate(input.copy(system=true),null,emptySet(),detail()).kind)
    }
    @Test fun aListRowRequiresFreshSingleAppEligibilityAndDoesNotGrantIt() {
        assertEquals(RecommendationKind.CHECK,AppRecommendations.evaluate(input,null,emptySet()).kind)
        assertEquals(RecommendationKind.OPTIONAL,AppRecommendations.evaluate(input,null,emptySet(),detail()).kind)
        assertEquals(RecommendationKind.CHECK,AppRecommendations.evaluate(input.copy(version=6),null,emptySet(),detail()).kind)
        assertEquals(RecommendationKind.KEEP,AppRecommendations.evaluate(input,null,emptySet(),detail().copy(eligibility=AppEligibility(emptySet(),listOf("输入法"),"v1"))).kind)
    }
    @Test fun retainingAFunctionAlsoRetainsItsKnownDependencies() {
        val spec=PackageRuleSpec("voice.app",listOf("a".repeat(64)),1,1,emptySet(),"语音","语音不可用",setOf(RetainedFunction.VOICE),setOf(input.packageName))
        val profile=FirmwareProfile("fixture","revision","fixture","f".repeat(64),28,"local fixture",listOf(spec),null,null,false)
        assertEquals(RecommendationKind.KEEP,AppRecommendations.evaluate(input,profile,setOf(RetainedFunction.VOICE),detail()).kind)
        assertEquals(RecommendationKind.OPTIONAL,AppRecommendations.evaluate(input,profile,emptySet(),detail()).kind)
    }
    @Test fun disabledApplicationsAndCriticalPackagesNeverDefaultToDisable() {
        assertEquals(RecommendationKind.DISABLED,AppRecommendations.evaluate(input.copy(enabled=3),null,emptySet()).kind)
        for(pkg in listOf("android","home.quiet.tv","com.android.systemui"))assertEquals(RecommendationKind.KEEP,AppRecommendations.evaluate(input.copy(packageName=pkg),null,emptySet()).kind)
    }
    @Test fun functionDependenciesAreTransitiveAndCyclesDoNotLoseProtection() {
        fun spec(pkg:String,deps:Set<String>,functions:Set<RetainedFunction> = emptySet())=PackageRuleSpec(pkg,listOf("a".repeat(64)),1,5,emptySet(),"fixture","fixture",functions,deps)
        val p=FirmwareProfile("fixture","revision","fixture","f".repeat(64),28,"local fixture",listOf(
            spec("voice.app",setOf("voice.helper"),setOf(RetainedFunction.VOICE)),spec("voice.helper",setOf(input.packageName)),spec(input.packageName,setOf("voice.app"))),null,null,false)
        assertEquals(RecommendationKind.KEEP,AppRecommendations.evaluate(input,p,setOf(RetainedFunction.VOICE),detail()).kind)
        assertEquals(RecommendationKind.OPTIONAL,AppRecommendations.evaluate(input,p,emptySet(),detail()).kind)
    }
}
