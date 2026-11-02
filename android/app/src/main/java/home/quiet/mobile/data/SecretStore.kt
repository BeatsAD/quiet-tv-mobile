package home.quiet.mobile.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** App-private credentials sealed by a non-exportable Android Keystore key. */
class SecretStore(private val context: Context) {
    private fun file(name: String): File {
        require(name.matches(Regex("[a-zA-Z0-9:_-]{1,160}"))) { "凭据名称无效" }
        val hash = MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, "sealed_credentials"), "$hash.bin")
    }
    private fun aad(name: String) = (context.packageName + ":secret-v1:" + name).toByteArray()
    fun put(name: String, bytes: ByteArray, active: () -> Unit = {}) {
        synchronized(IO_LOCK) { active(); putLocked(name, bytes) }
    }
    private fun putLocked(name: String, bytes: ByteArray) {
        require(bytes.size <= 32768) { "凭据大小超限" }
        val target = file(name); check(target.parentFile?.let { it.isDirectory || it.mkdirs() } == true) { "凭据目录无法创建" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(create = true)); updateAAD(aad(name)) }
        val ciphertext = cipher.doFinal(bytes)
        val atomic = AtomicFile(target); val output = atomic.startWrite()
        try {
            output.write(byteArrayOf(1, cipher.iv.size.toByte())); output.write(cipher.iv); output.write(ciphertext)
            atomic.finishWrite(output)
        } catch (e: Exception) { atomic.failWrite(output); throw IOException("凭据未能安全保存，请重试", e) }
    }
    fun read(name: String): ByteArray? = synchronized(IO_LOCK) { readLocked(name) }
    private fun readLocked(name: String): ByteArray? {
        val target = file(name); if (!target.exists() && !File(target.path + ".bak").exists()) return null
        try {
            val bytes = AtomicFile(target).openRead().use { input ->
                val buffer = ByteArray(33000); var n = 0
                while (true) { val count = input.read(buffer, n, buffer.size - n); if (count == -1) break
                    n += count; require(n < buffer.size) { "凭据文件超限" }
                }; buffer.copyOf(n)
            }
            require(bytes.size >= 30 && bytes[0].toInt() == 1 && bytes[1].toInt() == 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, bytes.copyOfRange(2, 14))); updateAAD(aad(name))
            }
            return cipher.doFinal(bytes.copyOfRange(14, bytes.size)).takeIf { it.isNotEmpty() }
        } catch (e: Exception) { throw IOException("凭据无法解密，请重新授权此服务，原资料保留", e) }
    }
    /** One explicit credential is tombstoned. No directory or batch deletion. */
    fun revoke(name: String) = put(name, byteArrayOf())
    companion object {
        private val IO_LOCK = Any()
        private const val ALIAS = "quiet_mobile_sealed_credentials_v1"
        @Synchronized private fun key(create: Boolean): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            check(create) { "原凭据加密密钥不可用" }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            }.generateKey()
        }
    }
}
