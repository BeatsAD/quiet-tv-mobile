package home.quiet.mobile.personal

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import home.quiet.mobile.release.ApkInspector

/** Service identity grants no ADB authority. The private key stays in Android Keystore. */
class ClientIdentity {
    val publicKey: ByteArray get() = load().public.encoded
    val fingerprint: String get() = ApkInspector.sha256(publicKey)
    fun sign(challenge: ByteArray): ByteArray {
        require(challenge.size in 1..8192)
        return Signature.getInstance("SHA256withECDSA").run { initSign(load().private); update(challenge); sign() }
    }
    companion object {
        private const val ALIAS = "quiet_mobile_service_identity_v1"
        @Synchronized private fun load(): KeyPair {
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keys.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry)?.let { return KeyPair(it.certificate.publicKey, it.privateKey) }
            return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256).build())
            }.generateKeyPair()
        }
    }
}
