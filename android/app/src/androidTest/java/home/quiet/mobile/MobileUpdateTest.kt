package home.quiet.mobile

import android.content.Context
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.release.*
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MobileUpdateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun pair() = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private fun trust(pair: KeyPair) = MobileTrust(pair.public, "quiettv-mobile-update-fixture", listOf("https://releases.example.test/mobile/catalog.json"),
        listOf("https://releases.example.test/mobile/"), setOf("releases.example.test"), 4, "test")
    private fun payload(artifact: ApkArtifact) = JSONObject().put("schemaVersion", 1).put("revision", 4).put("releases", JSONArray().put(JSONObject()
        .put("packageName", artifact.packageName).put("versionName", artifact.versionName).put("versionCode", artifact.versionCode).put("minSdk", artifact.minimumSdk)
        .put("abis", JSONArray(artifact.abis)).put("signerSha256", JSONArray(artifact.signers)).put("bytes", artifact.bytes).put("sha256", artifact.sha256)
        .put("url", "https://releases.example.test/mobile/assistant.apk").put("channel", "test").put("notes", "phone-only signed fixture")))
    private fun signed(payload: JSONObject, pair: KeyPair): ByteArray {
        val bytes = payload.toString().toByteArray()
        val signature = Signature.getInstance("SHA256withRSA").run { initSign(pair.private); update(bytes); sign() }
        return JSONObject().put("keyId", "quiettv-mobile-update-fixture").put("payload", Base64.getEncoder().encodeToString(bytes)).put("signature", Base64.getEncoder().encodeToString(signature)).toString().toByteArray()
    }
    @Test fun independentSignedCatalogAndActualApkAreVerifiedWithoutLaunchingAnInstaller() {
        val directory = File(context.filesDir, "mobile_updates"); check(directory.isDirectory || directory.mkdirs())
        val file = File(directory, "validation-${UUID.randomUUID()}.apk")
        File(context.applicationInfo.sourceDir).copyTo(file)
        val artifact = ApkInspector(context).inspect(file)
        val pair = pair(); val repository = MobileUpdates(context)
        // Hypothetical previous build with the same signer; the APK bytes are the actual installed app.
        val catalog = repository.verify(signed(payload(artifact), pair), trust(pair), 4, artifact.versionCode - 1)
        val candidate = requireNotNull(catalog.release)
        assertEquals(artifact.versionCode, candidate.code)
        assertEquals(artifact.sha256, repository.validateFile(file, candidate, artifact.versionCode - 1).sha256)
        try { repository.validateFile(file, candidate); fail("An equal/current code must not be installed as an update") } catch (_: IllegalArgumentException) { }
        try { repository.validateFile(file, candidate.copy(sha256 = "0".repeat(64)), artifact.versionCode - 1); fail("Wrong hash") } catch (_: IllegalArgumentException) { }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".apkfiles", file)
        assertEquals("content", uri.scheme)
        context.contentResolver.openInputStream(uri)!!.use { assertEquals(0x50, it.read()) }
        try { FileProvider.getUriForFile(context, context.packageName + ".apkfiles", File(context.filesDir, "outside-update-scope.txt")); fail("Provider scope") } catch (_: IllegalArgumentException) { }
    }
    @Test fun rollbackCrossProductAndTelevisionTrustRootAreRejected() {
        val artifact = ApkInspector(context).inspect(File(context.applicationInfo.sourceDir))
        val repository = MobileUpdates(context); val pair = pair(); val original = payload(artifact)
        try { repository.verify(signed(original, pair), trust(pair), 5, artifact.versionCode - 1); fail("Rollback") } catch (_: IllegalArgumentException) { }
        val other = payload(artifact); other.getJSONArray("releases").getJSONObject(0).put("packageName", "home.quiet.tv")
        try { repository.verify(signed(other, pair), trust(pair), 4, artifact.versionCode - 1); fail("TV package") } catch (_: IllegalArgumentException) { }
        val signer = payload(artifact); signer.getJSONArray("releases").getJSONObject(0).put("signerSha256", JSONArray().put("0".repeat(64)))
        assertNull(repository.verify(signed(signer, pair), trust(pair), 4, artifact.versionCode - 1).release)
        val television = context.resources.openRawResource(R.raw.quiettv_update_public).use { SignedRelease.publicKey(it.readBytes()) }
        try { MobileTrust(television, "quiettv-mobile-update-fixture", trust(pair).manifests, trust(pair).downloadPrefixes, trust(pair).redirectHosts, 4, "test"); fail("TV root") } catch (_: IllegalArgumentException) { }
    }
}
