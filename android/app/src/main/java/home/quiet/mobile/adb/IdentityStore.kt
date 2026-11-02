package home.quiet.mobile.adb

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class IdentityStore(private val context: Context) {
    companion object { private val lock = Any() }
    fun load(): AdbIdentity = synchronized(lock) { loadLocked() }
    private fun loadLocked(): AdbIdentity {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "quiet_mobile_adb_wrap_v1"
        val prefs = context.getSharedPreferences("protected_adb_identity", Context.MODE_PRIVATE)
        val saved = prefs.getString("ciphertext", null)
        if (saved != null && !keys.containsAlias(alias)) error("ADB 凭据保护密钥不可用，请先核对手机系统安全设置")
        val secret = if (keys.containsAlias(alias)) keys.getKey(alias, null) as SecretKey else {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                generateKey()
            }
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val factory = KeyFactory.getInstance("RSA")
        if (saved != null) {
            val iv = Base64.getDecoder().decode(requireNotNull(prefs.getString("iv", null)))
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, iv))
            val privateBytes = cipher.doFinal(Base64.getDecoder().decode(saved))
            try {
                val public = factory.generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(requireNotNull(prefs.getString("public", null)))))
                return AdbIdentity(KeyPair(public, factory.generatePrivate(PKCS8EncodedKeySpec(privateBytes))))
            } finally { privateBytes.fill(0) }
        }
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        val privateBytes = pair.private.encoded
        val encrypted = try { cipher.doFinal(privateBytes) } finally { privateBytes.fill(0) }
        check(prefs.edit().putString("ciphertext", Base64.getEncoder().encodeToString(encrypted))
            .putString("iv", Base64.getEncoder().encodeToString(cipher.iv))
            .putString("public", Base64.getEncoder().encodeToString(pair.public.encoded)).commit()) { "无法保存 ADB 凭据" }
        return AdbIdentity(pair)
    }
}
