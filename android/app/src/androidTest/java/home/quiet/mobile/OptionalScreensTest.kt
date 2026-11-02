package home.quiet.mobile

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import home.quiet.mobile.remote.RemoteNodeService
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class OptionalScreensTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    private fun save(name:String){val image=ui.onRoot().captureToImage().asAndroidBitmap();val dir=requireNotNull(ui.activity.getExternalFilesDir("parity"));File(dir,name+".png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}}
    private fun back(){ui.onNodeWithText("返回").performClick()}
    @Test fun optionalRoutesKeepNativePrototypeControlsAndNeverStartNetworksOnNavigation(){
        ui.onNode(hasText("工具") and hasClickAction()).performClick()
        ui.onNodeWithText("Tailscale 组网").performScrollTo().performClick()
        ui.onNodeWithText("两端内置，无需另装").assertExists();save("remote-intro")
        ui.onNodeWithText("扫码绑定电视").performScrollTo().performClick();ui.onNodeWithText("将电视二维码放入框内").assertExists();save("remote-bind");back()
        ui.onAllNodesWithText("开启远程访问").onFirst().performScrollTo().performClick()
        ui.onNodeWithText("登录对象").assertExists();ui.onNodeWithText("开启内置远程连接").performScrollTo().assertExists();save("remote-login")
        assertEquals("OFF",RemoteNodeService.states.value.state)
        back();back()
        ui.onNodeWithText("AI 助手").performScrollTo().performClick();ui.onNodeWithText("一起把电视设置好").assertExists();save("ai-intro")
        ui.onNodeWithText("模型设置").performScrollTo().performClick()
        ui.onNodeWithContentDescription("服务地址").assertExists();ui.onNodeWithContentDescription("模型访问凭据").performScrollTo().assertExists();save("ai-settings")
        back();ui.onNodeWithText("收为应用内小浮窗").performScrollTo().performClick();ui.onNodeWithContentDescription("展开 AI 小浮窗").assertExists();save("ai-floating")
        ui.onNodeWithContentDescription("展开 AI 小浮窗").performClick();ui.onNodeWithText("一起把电视设置好").assertExists();assertEquals("OFF",RemoteNodeService.states.value.state)
    }
}
