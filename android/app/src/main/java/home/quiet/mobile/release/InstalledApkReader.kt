package home.quiet.mobile.release

import android.content.Context
import home.quiet.mobile.adb.AdbClient
import home.quiet.mobile.adb.DeviceSnapshot
import home.quiet.mobile.adb.PackageState
import java.io.File
import java.util.UUID
import java.security.MessageDigest
import java.io.IOException

/** Reuse only previously verified bytes whose local AND current TV SHA-256 still match. */
class InstalledApkReader(private val context: Context) {
    private val verified = linkedMapOf<String, ApkArtifact>()
    var pullCount = 0
        private set
    @Synchronized fun read(session: AdbClient, device: DeviceSnapshot, state: PackageState,
        active: () -> Unit, identityOnly: Boolean = false): ApkArtifact {
        val path = if (state.paths.size == 1) state.paths.single() else if (identityOnly) state.paths.singleOrNull { it.endsWith("/base.apk") } else null
        require(path != null) { "此应用包含分包，当前只支持完整单 APK" }
        active()
        val remoteHash = session.installedApkHash(path)
        val key = "${device.key}|${device.user}|${device.api}|${state.packageName}|${state.versionCode}|${state.paths}|$remoteHash"
        if (remoteHash != null) verified[key]?.let { archive ->
            val file = File(archive.path)
            active()
            if (matches(file, remoteHash, archive.bytes)) return archive
            verified.remove(key)
        }
        val index = File(context.cacheDir, "installed-index-" + MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })
        if (remoteHash != null) {
            val name = runCatching { if (index.length() in 1..100) index.readText() else null }.getOrNull()
            val previous = name?.takeIf { it.matches(Regex("installed-[a-f0-9-]{36}\\.apk")) }?.let { File(context.cacheDir, it) }
            if (previous != null && matches(previous, remoteHash)) {
                active()
                // The disk index is a hint, never trusted signature/role metadata.
                val archive = ApkInspector(context).inspect(previous, device.api)
                require(archive.packageName == state.packageName && archive.versionCode == state.versionCode)
                remember(key, archive)
                return archive
            }
        }
        val file = File(context.cacheDir, "installed-${UUID.randomUUID()}.apk")
        file.outputStream().use { session.pullInstalledApk(path, it) { active() } }
        pullCount++
        active()
        val archive = ApkInspector(context).inspect(file, device.api)
        require(archive.packageName == state.packageName && archive.versionCode == state.versionCode &&
            (remoteHash == null || archive.sha256 == remoteHash)) { "已安装包身份、版本或内容已变化，请重新核对" }
        if (remoteHash != null) {
            remember(key, archive)
            runCatching { index.writeText(file.name) }
        }
        return archive
    }
    private fun remember(key: String, archive: ApkArtifact) {
        verified[key] = archive
        if (verified.size > 64) verified.remove(verified.keys.first())
    }
    private fun matches(file: File, hash: String, bytes: Long? = null): Boolean = try {
        file.isFile && file.length() in 1..MAX_APK_BYTES && (bytes == null || file.length() == bytes) && ApkInspector.sha256(file) == hash
    } catch (_: IOException) { false }
}
