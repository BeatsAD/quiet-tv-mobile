package home.quiet.mobile

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.release.ApkArtifact
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.task.InstallPlan
import home.quiet.mobile.ui.AssistantApp
import home.quiet.mobile.ui.AssistantTheme
import home.quiet.mobile.ui.PhoneAppInstallSheet
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PhoneAppInstallTest {
    @get:Rule val ui = createComposeRule()

    private val device = DeviceSnapshot("app-install-ui", "qa", "受控电视", 31, "12", "arm64-v8a", 0,
        Endpoint("127.0.0.1", 5555), 1, true, "f".repeat(64))

    @Test fun appListOpensLocalDocumentsWithoutOpeningAConfirmationOnCancel() {
        val store = ViewModelStore()
        lateinit var model: AssistantViewModel
        ui.runOnUiThread {
            model = AssistantViewModel(ApplicationProvider.getApplicationContext<QuietApplication>())
            store.put("app-install-ui", model)
        }
        try {
            ui.waitUntil(10000) { model.state.value.ready }
            @Suppress("UNCHECKED_CAST")
            val flow = AssistantViewModel::class.java.getDeclaredField("mutable").let {
                it.isAccessible = true
                it.get(model) as MutableStateFlow<AssistantState>
            }
            ui.runOnUiThread { flow.value = flow.value.copy(device = device, installRead = false, appsRead = true) }
            val owner = object : ActivityResultRegistryOwner {
                var request = 0
                var intent: Intent? = null
                override val activityResultRegistry = object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>,
                        input: I, options: ActivityOptionsCompat?) {
                        request = requestCode
                        intent = contract.createIntent(ApplicationProvider.getApplicationContext(), input)
                    }
                }
            }
            ui.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) { AssistantApp(model) }
            }
            ui.onNodeWithText("应用").performClick()
            ui.onNodeWithText("安装到电视").assertIsDisplayed().performClick()
            ui.runOnIdle {
                val intent = requireNotNull(owner.intent)
                assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
                assertTrue(intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
                assertTrue(intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)!!.contains("application/vnd.android.package-archive"))
                owner.activityResultRegistry.dispatchResult(owner.request, Activity.RESULT_CANCELED, null)
            }
            ui.onNodeWithText("确认安装").assertDoesNotExist()
            ui.onNodeWithText("安装包确认").assertDoesNotExist()
            assertNull(model.state.value.phoneAppInstallPlan)
        } finally {
            ui.runOnUiThread { store.clear() }
        }
    }

    @Test fun confirmationShowsDetailsAndOnlySubmitsTheCheckedPlanOnClick() {
        val apk = ApkArtifact("app-ui", "/unused-ui.apk", "myDV.apk", "test.mydv", "myDV", "2.3.43",
            343, 21, 31, emptyList(), listOf("a".repeat(64)), 12_345, "b".repeat(64), 31, emptyList(), false)
        val plan = InstallPlan(apk, device.key, device.user, null, emptyList(), null, false,
            123456789, listOf("arm64-v8a"), System.currentTimeMillis())
        val state = mutableStateOf(AssistantState(ready = true, device = device, busy = true, phase = "正在核对安装条件"))
        var submitted: InstallPlan? = null
        ui.setContent {
            AssistantTheme(false) {
                PhoneAppInstallSheet(state.value, {}, {}, { submitted = it }, {})
            }
        }
        ui.onNodeWithText("安装到电视").assertIsNotEnabled()
        ui.runOnUiThread { state.value = state.value.copy(busy = false, phoneAppInstallPlan = plan) }
        ui.onNodeWithText("安装详情").assertIsDisplayed()
        ui.onNodeWithText("myDV.apk", substring = true).assertIsDisplayed()
        ui.onNodeWithText("手机本地文件").assertIsDisplayed()
        ui.onNodeWithText("通过").assertIsDisplayed()
        ui.onNodeWithText("Android 12").assertIsDisplayed()
        ui.onNodeWithText("受控电视").assertDoesNotExist()
        ui.onNodeWithText("安装方式").assertDoesNotExist()
        ui.onNodeWithText("保留现有应用数据", substring = true).assertDoesNotExist()
        ui.runOnIdle { assertNull(submitted) }
        ui.onNodeWithText("安装到电视").assertIsEnabled().performClick()
        ui.runOnIdle { assertSame(plan, submitted) }
        ui.runOnUiThread { state.value = state.value.copy(busy = true, activeTask = "INSTALL_APK") }
        ui.onNodeWithText("收起").assertIsDisplayed()
        ui.onNodeWithText("安装到电视").assertIsNotEnabled()
    }
}
