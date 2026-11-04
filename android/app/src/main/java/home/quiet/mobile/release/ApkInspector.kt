package home.quiet.mobile.release

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import home.quiet.mobile.adb.sameHome
import com.android.apksig.ApkVerifier
import com.android.apksig.internal.apk.AndroidBinXmlParser
import java.io.File
import java.io.FileOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile
import org.json.JSONArray
import org.json.JSONObject

const val MAX_APK_BYTES = 512L * 1024 * 1024
class ApkValidationException(message: String, cause: Throwable? = null) : IOException(message, cause)
data class ApkArtifact(val id: String, val path: String, val name: String, val packageName: String, val label: String,
    val versionName: String, val versionCode: Long, val minimumSdk: Int, val targetSdk: Int, val abis: List<String>,
    val signers: List<String>, val bytes: Long, val sha256: String, val verifiedApi: Int, val homeComponents: List<String>,
    val splitRequired: Boolean, val origin: String = "LOCAL", val revision: Long = 0,
    val roles: List<String> = emptyList(), val launchers: List<String> = emptyList(),
    val defaultHomeComponents: List<String> = homeComponents) {
    fun defaultHome(observed: String?) = defaultHomeComponents.firstOrNull { sameHome(it, observed) }
        ?: defaultHomeComponents.singleOrNull()
    fun json() = JSONObject().apply {
        put("id", id); put("path", path); put("name", name); put("packageName", packageName); put("label", label)
        put("versionName", versionName); put("versionCode", versionCode); put("minimumSdk", minimumSdk); put("targetSdk", targetSdk)
        put("abis", JSONArray(abis)); put("signers", JSONArray(signers)); put("bytes", bytes); put("sha256", sha256)
        put("verifiedApi", verifiedApi); put("homeComponents", JSONArray(homeComponents)); put("splitRequired", splitRequired)
        put("origin", origin); put("revision", revision)
        put("roles", JSONArray(roles)); put("launchers", JSONArray(launchers))
        put("defaultHomeComponents", JSONArray(defaultHomeComponents))
    }.toString()
    companion object {
        fun parse(raw: String): ApkArtifact {
            val j = JSONObject(raw)
            fun list(key: String) = j.getJSONArray(key).let { a -> (0 until a.length()).map { a.getString(it) } }
            return ApkArtifact(j.getString("id"), j.getString("path"), j.getString("name"), j.getString("packageName"), j.getString("label"),
                j.getString("versionName"), j.getLong("versionCode"), j.getInt("minimumSdk"), j.getInt("targetSdk"), list("abis"), list("signers"),
                j.getLong("bytes"), j.getString("sha256"), j.getInt("verifiedApi"), list("homeComponents"), j.getBoolean("splitRequired"), j.optString("origin", "LOCAL"), j.optLong("revision"),
                if (j.has("roles")) list("roles") else emptyList(), if (j.has("launchers")) list("launchers") else emptyList(),
                if (j.has("defaultHomeComponents")) list("defaultHomeComponents") else list("homeComponents"))
        }
    }
}
internal data class ManifestShape(val packageName: String, val homes: List<String>, val requiresSplits: Boolean, val roles: List<String>, val launchers: List<String>, val defaultHomes: List<String>)

class ApkInspector(private val context: Context) {
    fun copy(uri: Uri, progress: (Long) -> Unit = {}, checkActive: () -> Unit = {}): File {
        require(uri.scheme == "content") { "请通过系统文件选择器选择安装包" }
        val directory = File(context.filesDir, "apk_artifacts")
        if (!directory.isDirectory && !directory.mkdirs()) throw ApkValidationException("手机安装包目录无法创建，请检查剩余空间")
        val file = File(directory, "import-${UUID.randomUUID()}.apk")
        try {
            val source = context.contentResolver.openInputStream(uri) ?: throw ApkValidationException("手机未提供安装包读取内容")
            source.use { input -> FileOutputStream(file).use { output ->
                val buffer = ByteArray(65536); var bytes = 0L
                while (true) {
                    checkActive(); val n = input.read(buffer); if (n == -1) break
                    bytes += n; if (bytes > MAX_APK_BYTES) throw ApkValidationException("单个安装包不能大于 512 MB")
                    output.write(buffer, 0, n); progress(bytes)
                }
                if (bytes == 0L) throw ApkValidationException("所选安装包为空")
                output.fd.sync()
            } }
        } catch (e: SecurityException) { throw ApkValidationException("安装包读取授权已失效，请重新选择", e) }
          catch (e: IOException) { if (e is ApkValidationException) throw e; throw ApkValidationException("安装包准备失败，请检查来源权限与手机空间", e) }
        checkActive(); return file
    }
    @Suppress("DEPRECATION")
    fun inspect(file: File, api: Int = Build.VERSION.SDK_INT, displayName: String = file.name): ApkArtifact {
        if (!file.isFile || file.length() !in 1..MAX_APK_BYTES) throw ApkValidationException("安装包不存在、为空或超过 512 MB")
        require(api >= 14) { "目标安卓版本无法核对" }
        val verified = try {
            ApkVerifier.Builder(file).setMinCheckedPlatformVersion(api).setMaxCheckedPlatformVersion(api).build().verify()
        } catch (e: Exception) { throw ApkValidationException("安装包完整签名无法核验，请重新选择完整单个 APK", e) }
        if (!verified.isVerified || verified.signerCertificates.isEmpty()) throw ApkValidationException("安装包完整签名校验未通过，停止安装")
        val signerHashes = verified.signerCertificates.map { sha256(it.encoded) }.distinct().sorted()
        val shape: ManifestShape
        val abis: List<String>
        try { ZipFile(file).use { zip ->
            var count = 0; val native = mutableSetOf<String>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (++count > 20000 || entry.name.startsWith('/') || entry.name.split('/').any { it == ".." } || entry.name.any { it.code < 32 }) throw ApkValidationException("安装包目录结构不受支持")
                val parts = entry.name.split('/')
                if (parts.size == 3 && parts[0] == "lib" && parts[2].endsWith(".so")) native.add(parts[1])
            }
            abis = native.sorted()
            val entry = zip.getEntry("AndroidManifest.xml") ?: throw ApkValidationException("安装包缺少 AndroidManifest.xml")
            if (entry.size !in 1..1048576) throw ApkValidationException("安装包清单大小不受支持")
            val bytes = zip.getInputStream(entry).use { input ->
                val out = ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) { val n = input.read(buffer); if (n == -1) break
                    if (out.size() + n > 1048576) throw ApkValidationException("安装包清单超限")
                    out.write(buffer, 0, n)
                }; out.toByteArray()
            }
            if (bytes.size > 1048576) throw ApkValidationException("安装包清单超限")
            shape = parseManifest(bytes)
        } } catch (e: ApkValidationException) { throw e }
            catch (e: Exception) { throw ApkValidationException("安装包结构或清单无法读取", e) }
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_ACTIVITIES)
            ?: throw ApkValidationException("当前手机无法解析此 APK 的应用信息")
        if (info.packageName != shape.packageName || !info.packageName.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*"))) throw ApkValidationException("安装包身份与清单不一致")
        val application = info.applicationInfo ?: throw ApkValidationException("安装包缺少应用信息")
        application.sourceDir = file.absolutePath; application.publicSourceDir = file.absolutePath
        val label = runCatching { application.loadLabel(context.packageManager).toString().replace(Regex("[\\p{Cntrl}]"), " ").take(120) }.getOrDefault(info.packageName)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (code < 1 || application.minSdkVersion < 1) throw ApkValidationException("安装包版本或最低系统无法核对")
        return ApkArtifact(UUID.randomUUID().toString(), file.absolutePath, displayName.replace(Regex("[\\p{Cntrl}]"), " ").take(120),
            info.packageName, label.ifBlank { info.packageName }, info.versionName.orEmpty().take(120), code, application.minSdkVersion, application.targetSdkVersion,
            abis, signerHashes, file.length(), sha256(file), api, shape.homes, shape.requiresSplits || !info.splitNames.isNullOrEmpty(), roles = shape.roles, launchers = shape.launchers,
            defaultHomeComponents = shape.defaultHomes)
    }
    companion object {
        fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input -> val b = ByteArray(65536); while (true) { val n = input.read(b); if (n == -1) break; digest.update(b, 0, n) } }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        internal fun parseManifest(bytes: ByteArray): ManifestShape {
            val xml = AndroidBinXmlParser(ByteBuffer.wrap(bytes))
            var pkg = ""; var component: String? = null; var main = false; var home = false; var launcher = false; var splits = false
            val homes = mutableSetOf<String>(); val roles = mutableSetOf<String>(); val launchers = mutableSetOf<String>()
            val defaultHomes = mutableSetOf<String>(); var applicationEnabled = true; var componentAvailable = false
            fun attr(name: String, android: Boolean = true): Int? = (0 until xml.attributeCount).firstOrNull {
                xml.getAttributeName(it) == name && (if (android) xml.getAttributeNamespace(it) == "http://schemas.android.com/apk/res/android" else xml.getAttributeNamespace(it).isNullOrBlank())
            }
            fun string(name: String, android: Boolean = true) = attr(name, android)?.let { runCatching { xml.getAttributeStringValue(it) }.getOrNull() }
            fun truth(name: String) = attr(name)?.let { i -> when (xml.getAttributeValueType(i)) {
                AndroidBinXmlParser.VALUE_TYPE_BOOLEAN -> xml.getAttributeBooleanValue(i)
                AndroidBinXmlParser.VALUE_TYPE_INT -> xml.getAttributeIntValue(i) != 0
                else -> true // an unresolved required-split reference cannot be treated as optional
            } } ?: false
            fun available(name: String) = attr(name)?.let { i -> when (xml.getAttributeValueType(i)) {
                AndroidBinXmlParser.VALUE_TYPE_BOOLEAN -> xml.getAttributeBooleanValue(i)
                AndroidBinXmlParser.VALUE_TYPE_INT -> xml.getAttributeIntValue(i) != 0
                else -> false
            } } ?: true
            while (true) {
                val event = xml.next(); if (event == AndroidBinXmlParser.EVENT_END_DOCUMENT) break
                if (event == AndroidBinXmlParser.EVENT_START_ELEMENT) when (xml.name) {
                    "manifest" -> { pkg = string("package", false).orEmpty(); splits = !string("split", false).isNullOrEmpty() }
                    "uses-split" -> splits = true
                    "application" -> { applicationEnabled = available("enabled"); splits = splits || truth("isSplitRequired"); if (truth("persistent")) roles.add("持久系统组件") }
                    "meta-data" -> if (string("name") == "com.android.vending.splits.required") splits = splits || truth("value")
                    "activity", "activity-alias" -> { component = string("name"); componentAvailable = applicationEnabled && available("enabled") && available("exported") }
                    "service", "receiver" -> when (string("permission")) {
                        "android.permission.BIND_INPUT_METHOD" -> roles.add("输入法组件")
                        "android.permission.BIND_ACCESSIBILITY_SERVICE" -> roles.add("无障碍服务组件")
                        "android.permission.BIND_DEVICE_ADMIN" -> roles.add("设备管理组件")
                        "android.permission.BIND_VPN_SERVICE" -> roles.add("VPN 与网络组件")
                        "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" -> roles.add("通知访问组件")
                    }
                    "intent-filter" -> { main = false; home = false; launcher = false }
                    "action" -> if (string("name") == "android.intent.action.MAIN") main = true
                    "category" -> when (string("name")) { "android.intent.category.HOME" -> home = true; "android.intent.category.LAUNCHER", "android.intent.category.LEANBACK_LAUNCHER" -> launcher = true }
                }
                if (event == AndroidBinXmlParser.EVENT_END_ELEMENT) when (xml.name) {
                    "intent-filter" -> if (main && (home || launcher) && component != null) {
                        val name = requireNotNull(component)
                        val full = if (name.startsWith('.')) pkg + name else if ('.' !in name) "$pkg.$name" else name
                        if (full.matches(Regex("[A-Za-z0-9_.\\$]+"))) {
                            if (home) { homes.add("$pkg/$full"); if (componentAvailable) defaultHomes.add("$pkg/$full") }
                            if (launcher) launchers.add("$pkg/$full")
                        } else throw ApkValidationException("桌面入口名称不受支持")
                    }
                    "activity", "activity-alias" -> component = null
                }
            }
            if (pkg.isBlank()) throw ApkValidationException("安装包没有有效包名")
            return ManifestShape(pkg, homes.toList(), splits, roles.toList(), launchers.toList(), defaultHomes.toList())
        }
    }
}
