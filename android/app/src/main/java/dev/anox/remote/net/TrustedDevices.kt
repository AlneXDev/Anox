package dev.anox.remote.net

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Remembered hosts and per-device trust tokens, encrypted at rest using Android Keystore
 * AES-256-GCM rather than storing raw tokens in plain SharedPreferences.
 */
data class SavedHost(
    val host: String,
    val port: Int,
    val hostName: String,
    val pin: String,
    val trustToken: String? = null,
    val macAddress: String? = null,
    val lastConnectedMs: Long = 0L,
    val lastLatencyMs: Float? = null,
)

object TrustedDevices {
    private const val PREF_FILE = "anox_trusted"
    private const val KEY_ALIAS = "dev.anox.remote.trusted.v1"
    private const val PREF_HOSTS_BLOB = "hosts.enc"
    private const val PREF_DEVICE_ID = "device.id"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_LEN = 12

    private val storeLock = Any()

    private fun transportBucket(host: String): Int {
        if (host.startsWith("bt://", ignoreCase = true)) return 0
        val parts = host.trim().split('.')
        if (parts.size == 4) {
            val a = parts[0].toIntOrNull()
            val b = parts[1].toIntOrNull()
            if (a == 100 && b != null && b in 64..127) return 1
        }
        return 2
    }

    fun deviceId(context: Context): String = synchronized(storeLock) {
        val prefs = context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        val existing = prefs.getString(PREF_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(PREF_DEVICE_ID, created).apply()
        created
    }

    fun loadAll(context: Context): List<SavedHost> = synchronized(storeLock) {
        val prefs = context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        val encoded = prefs.getString(PREF_HOSTS_BLOB, null) ?: return emptyList()
        val json = decrypt(encoded) ?: return emptyList()
        parseList(json)
    }

    fun saveOrUpdate(context: Context, entry: SavedHost): List<SavedHost> = synchronized(storeLock) {
        val current = loadAll(context).toMutableList()
        val entryBucket = transportBucket(entry.host)
        val entryIsBt = entryBucket == 0
        val idx = current.indexOfFirst {
            (transportBucket(it.host) == entryBucket && it.pin.isNotEmpty() && it.pin == entry.pin) ||
                (it.host.equals(entry.host, ignoreCase = entryIsBt) && it.port == entry.port)
        }
        if (idx >= 0) {
            val prev = current[idx]
            current[idx] = entry.copy(
                trustToken = entry.trustToken ?: prev.trustToken,
                macAddress = entry.macAddress ?: prev.macAddress,
                lastLatencyMs = entry.lastLatencyMs ?: prev.lastLatencyMs,
            )
        } else {
            current.add(entry)
        }
        val sorted = current.sortedByDescending { it.lastConnectedMs }.take(12)
        persist(context, sorted)
        sorted
    }

    fun updateLatency(context: Context, host: String, port: Int, latencyMs: Float) = synchronized(storeLock) {
        val current = loadAll(context)
        var changed = false
        val updated = current.map { item ->
            if (item.host == host && item.port == port) {
                changed = true
                item.copy(lastLatencyMs = latencyMs)
            } else {
                item
            }
        }
        if (changed) persist(context, updated)
    }

    fun remove(context: Context, host: String, port: Int): List<SavedHost> = synchronized(storeLock) {
        val next = loadAll(context).filterNot { it.host == host && it.port == port }
        persist(context, next)
        next
    }

    fun findByHostOrPin(context: Context, host: String, port: Int, pin: String?): SavedHost? = synchronized(storeLock) {
        val all = loadAll(context)
        val bucket = transportBucket(host)
        val targetIsBt = bucket == 0
        if (!pin.isNullOrBlank()) {
            all.firstOrNull {
                transportBucket(it.host) == bucket && it.pin == pin
            }?.let { return it }
        }
        all.firstOrNull { it.host.equals(host, ignoreCase = targetIsBt) && it.port == port }
    }

    private fun persist(context: Context, list: List<SavedHost>) {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject()
                    .put("host", item.host)
                    .put("port", item.port)
                    .put("host_name", item.hostName)
                    .put("pin", item.pin)
                    .put("trust_token", item.trustToken ?: JSONObject.NULL)
                    .put("mac_address", item.macAddress ?: JSONObject.NULL)
                    .put("last_connected_ms", item.lastConnectedMs)
                    .put("last_latency_ms", item.lastLatencyMs?.toDouble() ?: JSONObject.NULL),
            )
        }
        val encrypted = encrypt(array.toString()) ?: return
        context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_HOSTS_BLOB, encrypted)
            .apply()
    }

    private fun parseList(raw: String): List<SavedHost> = runCatching {
        val array = JSONArray(raw)
        buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                add(
                    SavedHost(
                        host = obj.optString("host"),
                        port = obj.optInt("port", AnoxClient.DEFAULT_PORT),
                        hostName = obj.optString("host_name", "Anox Host"),
                        pin = obj.optString("pin"),
                        trustToken = if (obj.isNull("trust_token")) null else obj.optString("trust_token"),
                        macAddress = if (obj.isNull("mac_address")) null else obj.optString("mac_address"),
                        lastConnectedMs = obj.optLong("last_connected_ms", 0L),
                        lastLatencyMs = if (obj.isNull("last_latency_ms")) {
                            null
                        } else {
                            obj.optDouble("last_latency_ms").toFloat()
                        },
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val sealed = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val packed = ByteBuffer.allocate(1 + iv.size + sealed.size)
            .put(iv.size.toByte())
            .put(iv)
            .put(sealed)
            .array()
        Base64.encodeToString(packed, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(encoded: String): String? = runCatching {
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        val buf = ByteBuffer.wrap(packed)
        val ivLen = buf.get().toInt() and 0xFF
        require(ivLen in 12..16 && packed.size > 1 + ivLen)
        val iv = ByteArray(ivLen)
        buf.get(iv)
        val sealed = ByteArray(buf.remaining())
        buf.get(sealed)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(sealed), Charsets.UTF_8)
    }.getOrNull()
}
