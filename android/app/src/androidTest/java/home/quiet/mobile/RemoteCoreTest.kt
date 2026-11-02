package home.quiet.mobile

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.remote.RemoteCore
import org.junit.Assert.*
import org.junit.Test

class RemoteCoreTest {
    @Test fun nativeCoreLoadsAndStaysOfflineUntilExplicitUserStart() {
        val core = RemoteCore(ApplicationProvider.getApplicationContext<Context>())
        core.prepare()
        try { val state = core.status(); assertEquals("OFF",state.state); assertFalse(state.running); assertEquals("",state.authUrl); assertEquals("",state.nodeId) }
        finally { core.pause() }
    }
    @Test fun loginUrlCannotRedirectToAnotherServiceOrCarryUserInfo() {
        assertTrue(RemoteCore.validLogin("https://login.tailscale.com/a/fixture"))
        for(value in listOf("http://login.tailscale.com/a/fixture","https://login.tailscale.com.evil.test/a","https://user@login.tailscale.com/a","https://example.com/login","https://login.tailscale.com:8443/a")) assertFalse(RemoteCore.validLogin(value))
    }
}
