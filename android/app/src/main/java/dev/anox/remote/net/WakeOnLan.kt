package dev.anox.remote.net

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread

/** Sends a Wake-on-LAN magic packet (`6×0xFF + 16×MAC`) over UDP port 9. */
object WakeOnLan {
    fun sendAsync(macAddress: String, hostIp: String? = null, onResult: (Boolean) -> Unit = {}) {
        thread(name = "anox-wol") {
            val ok = send(macAddress, hostIp)
            onResult(ok)
        }
    }

    fun send(macAddress: String, hostIp: String? = null): Boolean {
        val mac = parseMac(macAddress) ?: return false
        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) packet[i] = 0xFF.toByte()
        for (repeat in 0 until 16) {
            mac.copyInto(packet, 6 + repeat * 6)
        }

        val targets = buildList {
            add("255.255.255.255")
            if (!hostIp.isNullOrBlank()) {
                val parts = hostIp.split('.')
                if (parts.size == 4) {
                    add("${parts[0]}.${parts[1]}.${parts[2]}.255")
                }
            }
        }

        return runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                for (ip in targets) {
                    val addr = InetAddress.getByName(ip)
                    socket.send(DatagramPacket(packet, packet.size, addr, 9))
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun parseMac(raw: String): ByteArray? {
        val clean = raw.trim().replace(":", "").replace("-", "")
        if (clean.length != 12) return null
        return runCatching {
            ByteArray(6) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }
}
