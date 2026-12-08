package dev.anox.remote.net

import android.util.Base64
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * P-256 ECDH + HKDF-SHA256 + AES-256-GCM, all from `javax.crypto` so there is no crypto
 * dependency to ship or audit beyond the platform.
 *
 * This must stay byte-for-byte compatible with `anox_net::crypto` on the host:
 * - shared secret is the raw x-coordinate
 * - both directions use distinct HKDF info strings, same 16-byte salt
 * - nonce = counter (8 bytes BE) || session prefix (4 bytes)
 * - the 20-byte packet header is the AEAD additional data
 */
object AnoxCrypto {

    private const val INFO_CLIENT_TO_HOST = "anox v1 client->host"
    private const val INFO_HOST_TO_CLIENT = "anox v1 host->client"

    private val random = SecureRandom()

    fun generateKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"), random)
        return generator.generateKeyPair()
    }

    fun encodePublic(key: PublicKey): ByteArray {
        val ec = key as java.security.interfaces.ECPublicKey
        val field = ec.params.curve.field as ECFieldFp
        val size = (field.p.bitLength() + 7) / 8
        return byteArrayOf(4) + fixedWidth(ec.w.affineX, size) + fixedWidth(ec.w.affineY, size)
    }

    fun parsePublic(sec1: ByteArray): PublicKey {
        require(sec1.size == 65 && sec1[0] == 4.toByte()) { "expected an uncompressed P-256 point" }
        val point = ECPoint(
            BigInteger(1, sec1.copyOfRange(1, 33)),
            BigInteger(1, sec1.copyOfRange(33, 65)),
        )
        val spec = ECPublicKeySpec(point, ecParams())
        return KeyFactory.getInstance("EC").generatePublic(spec)
    }

    fun sharedSecret(privateKey: PrivateKey, peer: PublicKey): ByteArray {
        val agreement = javax.crypto.KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(peer, true)
        return agreement.generateSecret()
    }

    /** RFC 5869, SHA-256, single output block. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: String, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")

        mac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val infoBytes = info.toByteArray(Charsets.UTF_8)

        var previous = ByteArray(0)
        val output = java.io.ByteArrayOutputStream()
        var counter = 1
        while (output.size() < length) {
            mac.update(previous)
            mac.update(infoBytes)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            output.write(previous)
            counter++
        }
        return output.toByteArray().copyOf(length)
    }

    fun deriveKeys(
        privateKey: PrivateKey,
        peer: PublicKey,
        salt: ByteArray,
    ): SessionKeys {
        val shared = sharedSecret(privateKey, peer)
        return SessionKeys(
            toHost = hkdf(shared, salt, INFO_CLIENT_TO_HOST, 32),
            toClient = hkdf(shared, salt, INFO_HOST_TO_CLIENT, 32),
        )
    }

    fun base64Decode(value: String): ByteArray = Base64.decode(value, Base64.DEFAULT)

    fun base64Encode(value: ByteArray): String = Base64.encodeToString(value, Base64.NO_WRAP)

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun fixedWidth(value: BigInteger, size: Int): ByteArray {
        val raw = value.toByteArray()
        return when {
            raw.size == size -> raw
            raw.size == size + 1 && raw[0] == 0.toByte() -> raw.copyOfRange(1, raw.size)
            raw.size > size -> raw.copyOfRange(raw.size - size, raw.size)
            else -> ByteArray(size).also { raw.copyInto(it, size - raw.size) }
        }
    }

    private fun ecParams(): ECParameterSpec {
        val parameters = AlgorithmParameters.getInstance("EC")
        parameters.init(ECGenParameterSpec("secp256r1"))
        return parameters.getParameterSpec(ECParameterSpec::class.java)
    }
}

data class SessionKeys(val toHost: ByteArray, val toClient: ByteArray)

/**
 * One direction of the sealed input channel. Not thread-safe: the owner serialises calls,
 * which also keeps the counter monotonic.
 */
class PacketCipher(key: ByteArray, private val prefix: ByteArray) {
    private val secret = SecretKeySpec(key, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")

    init {
        require(prefix.size == 4) { "nonce prefix must be 4 bytes" }
    }

    /**
     * Android's provider appends the 16-byte tag to `doFinal` (unlike desktop JCE, where it
     * is returned separately by `getAuthTag`). So the result is already `ciphertext || tag`,
     * matching Rust's `Aes256Gcm::encrypt`.
     */
    fun seal(counter: Long, header: ByteArray, plaintext: ByteArray): ByteArray {
        val nonce = ByteBuffer.allocate(12).putLong(counter).put(prefix).array()
        cipher.init(Cipher.ENCRYPT_MODE, secret, GCMParameterSpec(128, nonce))
        cipher.updateAAD(header)
        return cipher.doFinal(plaintext)
    }
}
