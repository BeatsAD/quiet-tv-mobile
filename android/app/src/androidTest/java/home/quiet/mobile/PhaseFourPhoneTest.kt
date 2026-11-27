package home.quiet.mobile

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import home.quiet.mobile.adb.*
import home.quiet.mobile.mirror.*
import home.quiet.mobile.release.ApkInspector
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class PhaseFourPhoneTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()

    @Test fun launcherDiscoversPowerAndRemoteWidget() {
        val context = inst.targetContext
        val widget = AppWidgetManager.getInstance(context).installedProviders.single {
            it.provider == ComponentName(context, ControlWidget::class.java)
        }
        val views = android.widget.RemoteViews(context.packageName, widget.initialLayout)
        val inflated = views.apply(context, null)
        assertNotNull(inflated.findViewById<android.view.View>(R.id.widget_power))
        assertNotNull(inflated.findViewById<android.view.View>(R.id.widget_remote))
        for (action in listOf(QuickControls.POWER, QuickControls.REMOTE)) {
            val intent = QuickControls.intent(context, action)
            assertEquals(MainActivity::class.java.name, intent.component?.className)
            assertEquals(action, intent.action)
        }
    }

    /** Opt-in only. The source is this running phone AVD, through its own host-loopback emulator port. */
    @Test fun phoneEmulatorMirrorsItsTestSurfaceAndSavesPlayableVideo() {
        val port = InstrumentationRegistry.getArguments().getString("selfPhoneAvdPort")?.toInt()
        assumeTrue(port != null && Build.HARDWARE in setOf("ranchu","goldfish") && !inst.targetContext.packageManager.hasSystemFeature("android.software.leanback"))
        val context = inst.targetContext
        val endpoint = Endpoint("10.0.2.2", requireNotNull(port))
        val decoded = CountDownLatch(1)
        val tapped = CountDownLatch(1)
        val textureReady = CountDownLatch(1)
        var surface: Surface? = null
        val directory = File(context.cacheDir, "mirror-qa-" + System.nanoTime())
        try {
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                activity.onActivity { owner ->
                    owner.setContentView(FrameLayout(owner).apply {
                        addView(Button(owner).apply {
                            text = "画面触控检查"
                            setOnClickListener { text = "已点击"; tapped.countDown() }
                        }, FrameLayout.LayoutParams(-1,-1))
                        addView(TextureView(owner).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    surface = Surface(st)
                                    textureReady.countDown()
                                }
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) { decoded.countDown() }
                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                            }
                        }, FrameLayout.LayoutParams(120,180))
                    })
                }
                assertTrue(textureReady.await(5, TimeUnit.SECONDS))
                AdbClient(AdbTls::upgrade).use { primary ->
                    primary.connect(endpoint, IdentityStore(context).load()) { error("本机测试端口不应请求授权") }
                    val target = primary.inspect(endpoint)
                    check(target.fingerprintHash == ApkInspector.sha256(Build.FINGERPRINT.toByteArray()) && target.model == Build.MODEL && target.user == 0)
                    val foreground = java.util.concurrent.atomic.AtomicBoolean(true)
                    val transports = java.util.concurrent.atomic.AtomicInteger()
                    MirrorSession(context, target, false, {
                        check(transports.incrementAndGet() == 1) { "远程绑定仅余一条 ADB 通道" }
                        AdbClient(AdbTls::upgrade)
                    }, foreground::get,
                        { primary.assertCurrentUser(target.user) }, directory, {},
                        softwareEncoder = InstrumentationRegistry.getArguments().getString("softwareEncoder") == "true").use { session ->
                        session.start(requireNotNull(surface))
                        val ready = runBlocking { withTimeout(55000) { session.state.first { !it.active || (it.size != null && it.message.isEmpty()) } } }
                        assertTrue(ready.message, ready.active)
                        assertTrue("phone decoder did not render a frame", decoded.await(5, TimeUnit.SECONDS))
                        session.startRecording()
                        assertNotNull(session.state.value.recordingSince)
                        val size = requireNotNull(ready.size)
                        session.touch(0, .5f, .5f, size)
                        session.touch(1, .5f, .5f, size)
                        assertTrue("touch did not reach this AVD's test button", tapped.await(6, TimeUnit.SECONDS))
                        runBlocking { withTimeout(6000) { while (directory.listFiles()?.none { it.extension == "part" } != false) delay(50) } }
                        if (InstrumentationRegistry.getArguments().getString("checkRecordingLimit") == "true") {
                            val since = requireNotNull(session.state.value.recordingSince)
                            runBlocking { withTimeout(185000) { session.state.first { it.recordingSince == null } } }
                            val elapsed = android.os.SystemClock.elapsedRealtime() - since
                            assertTrue("录屏时限异常 $elapsed", elapsed in 179000L..185000L)
                            assertTrue(session.state.value.active)
                        } else Thread.sleep(400)
                        foreground.set(false)
                        runBlocking { withTimeout(5000) { session.state.first { !it.active } } }
                        assertNull(session.state.value.recordingSince)
                    }
                }
            }
            val clip = directory.listFiles()!!.single()
            assertEquals("mp4", clip.extension)
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(clip.absolutePath)
                assertEquals(1, extractor.trackCount)
                val format = extractor.getTrackFormat(0)
                assertEquals("video/avc", format.getString(MediaFormat.KEY_MIME))
                val duration = format.getLong(MediaFormat.KEY_DURATION)
                assertTrue(duration > 300000)
                if (InstrumentationRegistry.getArguments().getString("checkRecordingLimit") == "true") {
                    assertTrue("MP4 时长异常 $duration", duration in 177000000L..183000000L)
                }
                extractor.selectTrack(0)
                assertTrue(extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                assertEquals(0L, extractor.sampleTime)
                // Reproduce stopping immediately after the first IDR, even if the live source animated.
                fun bytes(buffer: java.nio.ByteBuffer): ByteArray = ByteArray(buffer.remaining()).also { buffer.get(it) }
                val encoded = java.nio.ByteBuffer.allocate(4 * 1024 * 1024)
                encoded.limit(extractor.readSampleData(encoded, 0))
                val firstFrame = MirrorRecording(directory)
                val csd = bytes(format.getByteBuffer("csd-0")!!) to bytes(format.getByteBuffer("csd-1")!!)
                firstFrame.append(VideoPacket(0, false, true, bytes(encoded)), csd,
                    FrameSize(format.getInteger(MediaFormat.KEY_WIDTH), format.getInteger(MediaFormat.KEY_HEIGHT)))
                val single = requireNotNull(firstFrame.finish())
                val probe = MediaExtractor()
                try {
                    probe.setDataSource(single.absolutePath)
                    assertTrue(probe.getTrackFormat(0).getLong(MediaFormat.KEY_DURATION) > 0)
                    probe.selectTrack(0)
                    assertTrue(probe.advance())
                    assertTrue(probe.sampleTime > 0)
                } finally { probe.release() }
            } finally { extractor.release() }
            clip.delete()
        } finally {
            surface?.release()
        }
    }
}
