package home.quiet.mobile.release

import android.content.Context
import home.quiet.mobile.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID

/** Bounded HTTPS requests. Never changes the platform HTTPS trust configuration. */
class ReleaseRepository(private val context: Context) {
    private val raw = "https://raw.githubusercontent.com/BeatsAD/quiet-tv/main/updates/updates-v2.json"
    private val pages = "https://beatsad.github.io/quiet-tv/updates-v2.json"
    private val trustedHosts = GithubReleaseMirrors.mirrorHosts + GithubReleaseMirrors.githubHosts +
        GithubReleaseMirrors.assetHosts + "beatsad.github.io"
    fun catalog(minimumRevision: Long, checkActive: () -> Unit = {}): SignedCatalog {
        val key = context.resources.openRawResource(R.raw.quiettv_update_public).use { SignedRelease.publicKey(it.readBytes()) }
        val deadline = System.nanoTime() + 40_000_000_000L
        var best: SignedCatalog? = null; var bestBytes: ByteArray? = null; var received = false
        val floor=catalogFloor(minimumRevision)
        for (url in GithubReleaseMirrors.candidates(raw).dropLast(1) + listOf(pages, raw)) {
            checkActive(); if (System.nanoTime() >= deadline) break
            try {
                val out = ByteArrayOutputStream()
                request(url, SignedRelease.MAX_ENVELOPE.toLong(), minOf(deadline, System.nanoTime() + 7_000_000_000L), checkActive) { b, n -> out.write(b, 0, n) }
                received = true
                val parsed = SignedRelease.verify(out.toByteArray(), key, floor)
                if (parsed.revision > (best?.revision ?: 0)) { best = parsed; bestBytes=out.toByteArray() }
            } catch (e: Exception) { checkActive() /* invalid/unavailable sources never replace a valid catalog */ }
        }
        checkActive()
        if (best == null) throw ReleaseSourceUnavailable(
            if (received) "电视更新清单未通过验签或版本核对，可重试或选择本地 APK。"
            else "所有电视更新源均未返回清单，请检查手机网络后重试，或选择本地 APK。"
        )
        return writeVerifiedCatalog(requireNotNull(bestBytes),minimumRevision)
    }
    private fun bundled(): SignedCatalog = context.resources.openRawResource(R.raw.quiettv_install_catalog).use { input ->
        val key=context.resources.openRawResource(R.raw.quiettv_update_public).use { SignedRelease.publicKey(it.readBytes()) }
        SignedRelease.verify(input.readBytes(),key,12)
    }
    private fun cached(key:java.security.PublicKey,floor:Long):SignedCatalog? =
        runCatching { android.util.AtomicFile(File(context.filesDir,"quiettv-install-catalog.json")).openRead().use { input ->
            val out=ByteArrayOutputStream(); val buffer=ByteArray(8192)
            while(true) { val n=input.read(buffer); if(n<0)break; require(out.size()+n<=SignedRelease.MAX_ENVELOPE); out.write(buffer,0,n) }; val bytes=out.toByteArray()
            SignedRelease.verify(bytes,key,floor)
        } }.getOrNull()
    private fun catalogFloor(minimumRevision:Long):Long = synchronized(catalogLock) {
        val floor=maxOf(minimumRevision,bundled().revision)
        val key=context.resources.openRawResource(R.raw.quiettv_update_public).use { SignedRelease.publicKey(it.readBytes()) }
        maxOf(floor,cached(key,floor)?.revision ?: 0)
    }
    private fun writeVerifiedCatalog(bytes:ByteArray,minimumRevision:Long):SignedCatalog = synchronized(catalogLock) {
        val key=context.resources.openRawResource(R.raw.quiettv_update_public).use { SignedRelease.publicKey(it.readBytes()) }
        // Another request or a previous process may have saved a newer revision after fetching began.
        val result=SignedRelease.verify(bytes,key,catalogFloor(minimumRevision))
        val cache=android.util.AtomicFile(File(context.filesDir,"quiettv-install-catalog.json"));val out=cache.startWrite()
        try {out.write(bytes);cache.finishWrite(out)} catch(e:Exception){cache.failWrite(out);throw e}
        result
    }
    fun trustedCatalog(minimumRevision: Long): SignedCatalog = synchronized(catalogLock) {
        val bundled=bundled(); val floor=maxOf(minimumRevision,bundled.revision)
        val key=context.resources.openRawResource(R.raw.quiettv_update_public).use { SignedRelease.publicKey(it.readBytes()) }
        cached(key,floor) ?: bundled.takeIf{it.revision>=floor} ?: throw IOException("本机缺少当前受信清单，请先联网获取官方信息")
    }
    companion object { private val catalogLock=Any() }
    fun download(artifact: ReleaseArtifact, checkActive: () -> Unit = {}, progress: (Long, Long) -> Unit = { _, _ -> }): File {
        SignedRelease.validateArtifactUrl(artifact.url)
        val dir = File(context.filesDir, "apk_artifacts")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("手机安装包目录无法创建")
        val target = File(dir, "release-${UUID.randomUUID()}.apk")
        var received = false
        for (url in GithubReleaseMirrors.candidates(artifact.url)) {
            checkActive()
            progress(0L, artifact.bytes)
            try {
                var count = 0L
                FileOutputStream(target).use { out ->
                    request(url, artifact.bytes, System.nanoTime() + 600_000_000_000L, checkActive) { b, n ->
                        count += n; out.write(b, 0, n); progress(count, artifact.bytes)
                    }; out.fd.sync()
                }
                checkActive()
                received = true
                require(count == artifact.bytes && ApkInspector.sha256(target) == artifact.sha256) { "安装包长度或摘要校验失败" }
                return target
            } catch (e: Exception) { checkActive() }
        }
        throw ReleaseSourceUnavailable(
            if (received) "电视安装包长度或摘要未通过核对，可重试或选择本地 APK。"
            else "电视安装包下载失败，请检查手机网络后重试，或选择本地 APK。"
        )
    }
    private fun request(start: String, max: Long, deadline: Long, active: () -> Unit, chunk: (ByteArray, Int) -> Unit) {
        var url = start
        repeat(6) {
            active(); val remaining = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtMost(10000).toInt()
            if (remaining <= 0) throw IOException("下载超时")
            val uri = URI(url)
            require(GithubReleaseMirrors.redirectAllowed(start, uri, trustedHosts)) { "下载跳转地址不受信任" }
            val connection = uri.toURL().openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false; connection.connectTimeout = remaining; connection.readTimeout = remaining
                connection.setRequestProperty("Accept-Encoding", "identity"); connection.setRequestProperty("User-Agent", "QuietTV-Mobile/0.1")
                when (connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: throw IOException("下载跳转缺少地址")
                        url = uri.resolve(location).toString()
                    }
                    200 -> {
                        val declared = connection.contentLengthLong
                        require(declared <= max) { "下载内容超限" }
                        var size = 0L; val buffer = ByteArray(65536)
                        connection.inputStream.use { input -> while (true) {
                            active(); if (System.nanoTime() >= deadline) throw IOException("下载超时")
                            val n = input.read(buffer); if (n == -1) break
                            size += n; require(size <= max) { "下载内容超限" }; chunk(buffer, n)
                        } }
                        require(size > 0 && (declared < 0 || declared == size)) { "下载内容长度不一致" }; return
                    }
                    else -> throw IOException("下载服务未返回完整内容")
                }
            } finally { connection.disconnect() }
        }
        throw IOException("下载跳转次数超限")
    }
}
