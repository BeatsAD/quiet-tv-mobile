package home.quiet.mobile.adb

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPair
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64

class AdbIdentity(val pair: KeyPair) {
    fun sign(token: ByteArray): ByteArray {
        require(token.size == 20) { "ADB 认证挑战长度无效" }
        // adbd supplies the SHA-1 digest, so signing must not hash it a second time.
        val prefix = byteArrayOf(0x30,0x21,0x30,0x09,0x06,0x05,0x2b,0x0e,0x03,0x02,0x1a,0x05,0x00,0x04,0x14)
        return Signature.getInstance("NONEwithRSA").run { initSign(pair.private); update(prefix + token); sign() }
    }
    fun publicKey(): ByteArray {
        val key = pair.public as RSAPublicKey
        require(key.modulus.bitLength() == 2048)
        val mod32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = mod32.subtract(key.modulus.mod(mod32).modInverse(mod32)).toInt()
        val rr = BigInteger.ONE.shiftLeft(4096).mod(key.modulus)
        fun little(value: BigInteger): ByteArray {
            val bytes = value.toByteArray().reversedArray()
            return ByteArray(256) { index -> bytes.getOrElse(index) { 0 } }
        }
        val buffer = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(64).putInt(n0inv).put(little(key.modulus)).put(little(rr)).putInt(key.publicExponent.toInt())
        return (Base64.getEncoder().encodeToString(buffer.array()) + " quiet-mobile@android\u0000").toByteArray(Charsets.UTF_8)
    }
}
