package home.quiet.mobile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.Endpoint
import home.quiet.mobile.personal.TvBridgeFrame
import home.quiet.mobile.personal.TvBridgeSession
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel
import home.quiet.mobile.task.TvBridgeState
import home.quiet.mobile.ui.*
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test

class Tv214ToolsPhoneTest {
    @get:Rule val ui = createComposeRule()

    @Test fun startupOptionsAndFolderControlsReflectTelevisionCapabilities() {
        val app = ApplicationProvider.getApplicationContext<QuietApplication>()
        val store = ViewModelStore()
        lateinit var model: AssistantViewModel
        ui.runOnUiThread { model = AssistantViewModel(app); store.put("quiettv-214", model) }
        val page = mutableStateOf("boot")
        val target = mutableStateOf("")
        val confirmation = ConfirmationController()
        val session = TvBridgeSession("fixture-214", 0, "home.quiet.tv", 10001, 10532,
            "127.0.0.1", 40001, "a".repeat(64), "http://127.0.0.1:40001")
        val device = DeviceSnapshot(session.deviceKey, "Fixture", "协议测试电视", 31, "12",
            "arm64-v8a", 0, Endpoint(session.host, session.port), 1, true)
        try {
            ui.setContent {
                val frame = TvBridgeFrame.parse(JSONObject(
                    """{"generation":"fixture","revision":"r1","domains":{
                    "boot":{"boot":"${target.value}","bootLabel":"开机目标","bootWaitNetwork":true,"bootDelaySeconds":5},
                    "appFolders":{"enabled":true,"pinned":["folder:sample"],"folders":[{"id":"folder:sample","name":"常用","apps":["test.media"]}]},
                    "cache":{"bytes":1024,"label":"1.0 KB"}}, "metadata":{
                    "folderApps":[{"id":"test.media","name":"播放应用"}], "fields":{
                    "boot":{"options":[{"value":"","title":"QuietTV 首页"},{"value":"test.media","title":"播放应用"}]},
                    "bootWaitNetwork":{"domain":"boot"},
                    "bootDelaySeconds":{"options":[{"value":0,"title":"立即"},{"value":5,"title":"5 秒"}]}}}}"""
                ).toString())
                val state = AssistantState(device = device, tvBridge = TvBridgeState("CONNECTED", session, frame))
                AssistantTheme(false) {
                    CompositionLocalProvider(LocalConfirmation provides confirmation) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            when (page.value) {
                                "boot" -> TvBootOptions(state, frame, model)
                                "folders" -> TvAppFolderSettings(state, model, null, {}, {})
                                else -> TvCacheScreen(state, model, {})
                            }
                        }
                        ConfirmationHost(confirmation, state)
                    }
                }
            }
            ui.onNodeWithContentDescription("等待联网后启动").assertDoesNotExist()
            ui.runOnUiThread { target.value = "test.media" }
            ui.onNodeWithContentDescription("等待联网后启动").assertIsOn()
            ui.onNodeWithText("5 秒").assertIsDisplayed()
            ui.runOnUiThread { page.value = "folders" }
            ui.onNodeWithText("常用").assertIsDisplayed().performClick()
            ui.onNodeWithContentDescription("显示在首页").assertIsOn()
            ui.onNodeWithText("播放应用").assertIsDisplayed()
            ui.runOnUiThread { page.value = "cache" }
            ui.onNodeWithText("1.0 KB").assertIsDisplayed()
            ui.onNodeWithText("清除缓存").performClick()
            ui.onNodeWithText("清除电视缓存？").assertIsDisplayed()
        } finally {
            ui.runOnUiThread { store.clear() }
        }
    }
}
