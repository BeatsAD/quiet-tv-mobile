package home.quiet.mobile

import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import android.content.Context
import home.quiet.mobile.release.*
import org.junit.Assert.*
import org.junit.Test

class SignedReleaseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun bytes() = InstrumentationRegistry.getInstrumentation().context.assets.open("quiettv-catalog-revision12.json").use { it.readBytes() }
    private fun key() = context.resources.openRawResource(R.raw.quiettv_update_public).use { SignedRelease.publicKey(it.readBytes()) }
    @Suppress("DEPRECATION")
    private fun olderBundleRepository():Pair<ReleaseRepository,java.io.File> {
        val fixture=java.io.File(context.cacheDir,"catalog-review-${java.util.UUID.randomUUID()}").apply{mkdirs()}
        val older=bytes()
        val resources=object:android.content.res.Resources(context.assets,context.resources.displayMetrics,context.resources.configuration) {
            override fun openRawResource(id:Int):java.io.InputStream =
                if(id==R.raw.quiettv_install_catalog)older.inputStream() else context.resources.openRawResource(id)
        }
        val isolated=object:android.content.ContextWrapper(context) {
            override fun getFilesDir()=fixture
            override fun getResources()=resources
        }
        return ReleaseRepository(isolated) to java.io.File(fixture,"quiettv-install-catalog.json")
    }
    private fun commitCatalog(repo:ReleaseRepository,envelope:ByteArray,floor:Long) {
        val method=ReleaseRepository::class.java.getDeclaredMethod("writeVerifiedCatalog",ByteArray::class.java,java.lang.Long.TYPE).apply{isAccessible=true}
        try {method.invoke(repo,envelope,floor)} catch(e:java.lang.reflect.InvocationTargetException){throw e.targetException}
    }
    @Test fun actualPublicSignatureAndPlatformIndependentArtifactsAreAccepted() {
        val catalog = SignedRelease.verify(bytes(), key(), 12)
        assertEquals(12L, catalog.revision)
        val modern = requireNotNull(catalog.choose(31, listOf("armeabi-v7a")))
        assertEquals("1.3.3", modern.versionName); assertEquals(257L, modern.code)
        assertEquals("standard", modern.compatibility); assertTrue(modern.abis.isEmpty())
        assertEquals(3467736L, modern.bytes)
        assertEquals("8b148f56d05f221eda9820142021289267e7eb703bd39055bf06f986bb7c15f4", modern.sha256)
        val old = requireNotNull(catalog.choose(19, listOf("armeabi-v7a")))
        assertEquals("legacy14", old.compatibility); assertEquals(258L, old.code)
        assertNull(catalog.choose(31, listOf("arm64-v8a"), installedCode = 257))
        assertNull(catalog.choose(31, listOf("arm64-v8a"), installedSigners = listOf("0".repeat(64))))
    }
    @Test fun rollbackAndWrongTrustRootAreRejected() {
        try { SignedRelease.verify(bytes(), key(), 13); fail("rollback") } catch (_: IllegalArgumentException) { }
        val pair = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        try { SignedRelease.verify(bytes(), pair.public, 12); fail("wrong key") } catch (_: java.security.SignatureException) { }
        catch (_: IllegalArgumentException) { }
    }
    @Test fun releaseUrlsCannotEscapeTheProject() {
        listOf("http://github.com/BeatsAD/quiet-tv/releases/download/x/a.apk", "https://github.com/other/quiet-tv/releases/download/x/a.apk",
            "https://github.com/BeatsAD/quiet-tv/releases/download/../a.apk", "https://github.com/BeatsAD/quiet-tv/releases/download/x/a.apk?q=1",
            "https://github.com@evil.test/BeatsAD/quiet-tv/releases/download/x/a.apk").forEach { url ->
            try { SignedRelease.validateArtifactUrl(url); fail(url) } catch (_: IllegalArgumentException) { }
        }
    }
    @Test fun newerSignedCacheCannotRegressWhenCallerRevisionLags() {
        val (repo,file)=olderBundleRepository()
        val newer=context.resources.openRawResource(R.raw.quiettv_install_catalog).use{it.readBytes()}
        // The request began at revision12; revision15 became accepted before its cache commit.
        commitCatalog(repo,newer,12)
        assertEquals(15L,repo.trustedCatalog(12).revision)
        assertThrows(IllegalArgumentException::class.java){commitCatalog(repo,bytes(),12)}
        assertArrayEquals("A stale request cannot overwrite the newer signed envelope",newer,file.readBytes())
        assertEquals(15L,repo.trustedCatalog(12).revision)
    }
    @Test fun missingCacheCanBeRepairedAtAHigherCallerFloor() {
        val (repo,_)=olderBundleRepository()
        assertTrue(runCatching{repo.trustedCatalog(15)}.isFailure)
        val newer=context.resources.openRawResource(R.raw.quiettv_install_catalog).use{it.readBytes()}
        commitCatalog(repo,newer,15)
        assertEquals(15L,repo.trustedCatalog(15).revision)
        assertTrue(runCatching{repo.trustedCatalog(16)}.isFailure)
    }
}
