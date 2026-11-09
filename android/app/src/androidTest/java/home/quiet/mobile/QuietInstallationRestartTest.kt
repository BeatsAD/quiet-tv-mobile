package home.quiet.mobile

import androidx.test.ext.junit.rules.ActivityScenarioRule
import org.junit.Rule
import org.junit.Test

/** Run persist and verify separately with a process stop between them. Isolated QA database. */
class QuietInstallationRestartTest {
    @get:Rule val activity=ActivityScenarioRule(MainActivity::class.java)
    @Test fun installationReceiptAndUnknownWriteSurviveRealProcessRestartWithoutReplay() {
        val args=androidx.test.platform.app.InstrumentationRegistry.getArguments()
        org.junit.Assume.assumeTrue("Requires explicit isolated restart phases",args.getString("quietInstallPhase") in setOf("persist","verify") && args.getString("quietInstallRecoveryId")!=null)
        QuietInstallationProtocolTest().restartStage()
    }
}
