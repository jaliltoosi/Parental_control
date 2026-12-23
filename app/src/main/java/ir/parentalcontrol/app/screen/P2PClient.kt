package ir.parentalcontrol.app.screen

import android.util.Base64
import ir.parentalcontrol.core.util.ShareUid
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Collections

/**
 * کلاینت مستقیم نقطه‌به‌نقطه (P2P) روی شبکهٔ محلی Wi-Fi.
 * بدون هیچ سرور، واسط یا Relay: کشف گوشی فرزند با UDP Broadcast و سپس درخواست
 * مستقیم HTTP با احراز هویت والدین.
 */
object P2PClient {

    data class Endpoint(val host: String, val port: Int)

    fun authHeader(user: String, pass: String): String =
        "Basic " + Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    /** پیدا کردن گوشی فرزند با UID در شبکهٔ محلی (چند تلاش کوتاه UDP Broadcast) */
    fun discover(uid: String, attempts: Int = 4): Endpoint? {
        val normalized = ShareUid.normalize(uid)
        if (!ShareUid.isValid(normalized)) return null
        val targets = localBroadcastAddresses()
        if (targets.isEmpty()) return null
        val payload = ShareDiscovery.discoverPacket(normalized)
        return try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val buf = ByteArray(ShareDiscovery.MAX_PACKET)
                repeat(attempts) {
                    for (addr in targets) {
                        try {
                            socket.send(
                                DatagramPacket(payload, payload.size, addr, ShareDiscovery.UDP_PORT)
                            )
                        } catch (e: Exception) {
                            // این نشانی پخش در دسترس نیست؛ بقیه امتحان می‌شوند
                        }
                    }
                    val deadline = System.currentTimeMillis() + 900
                    while (System.currentTimeMillis() < deadline) {
                        val resp = DatagramPacket(buf, buf.size)
                        socket.soTimeout =
                            (deadline - System.currentTimeMillis()).coerceAtLeast(50).toInt()
                        try {
                            socket.receive(resp)
                        } catch (e: SocketTimeoutException) {
                            break
                        }
                        val text = String(
                            resp.data, resp.offset, resp.length, Charsets.US_ASCII
                        )
                        val parsed = ShareDiscovery.parseReply(text) ?: continue
                        if (parsed.uid == normalized) {
                            val host = resp.address?.hostAddress ?: continue
                            return Endpoint(host, parsed.httpPort)
                        }
                    }
                }
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    fun getBytes(endpoint: Endpoint, path: String, auth: String, readTimeoutMs: Int = 8000): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL("http://${endpoint.host}:${endpoint.port}$path").openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Authorization", auth)
                setRequestProperty("Cache-Control", "no-store")
            }
            conn = c
            if (c.responseCode == HttpURLConnection.HTTP_OK) {
                c.inputStream.use { it.readBytes() }
            } else null
        } catch (e: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                // نادیده
            }
        }
    }

    /** ارسال POST مستقیم (برای اعمال تنظیمات روی گوشی فرزند) */
    fun postBytes(
        endpoint: Endpoint,
        path: String,
        auth: String,
        body: ByteArray,
        readTimeoutMs: Int = 8000
    ): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL("http://${endpoint.host}:${endpoint.port}$path").openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = readTimeoutMs
                requestMethod = "POST"
                doOutput = true
                useCaches = false
                setRequestProperty("Authorization", auth)
                setRequestProperty("Content-Type", "application/octet-stream")
                setRequestProperty("Content-Length", body.size.toString())
                setRequestProperty("Cache-Control", "no-store")
            }
            conn = c
            c.outputStream.use { it.write(body) }
            c.responseCode in 200..299
        } catch (e: Exception) {
            false
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                // نادیده
            }
        }
    }

    private fun localBroadcastAddresses(): List<InetAddress> {
        val out = LinkedHashSet<InetAddress>()
        try {
            for (nif in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp || nif.isLoopback) continue
                for (ia in nif.interfaceAddresses) {
                    val addr = ia.address
                    if (addr is Inet4Address && addr.isSiteLocalAddress) {
                        ia.broadcast?.let { out.add(it) }
                    }
                }
            }
        } catch (e: Exception) {
            // نادیده
        }
        try {
            out.add(InetAddress.getByName("255.255.255.255"))
        } catch (e: Exception) {
            // نادیده
        }
        return out.toList()
    }
}
