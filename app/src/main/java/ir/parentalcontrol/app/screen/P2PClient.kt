package ir.parentalcontrol.app.screen

import android.util.Base64
import ir.parentalcontrol.core.util.ShareRequest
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * کلاینت مستقیم نقطه‌به‌نقطه (P2P) روی شبکهٔ محلی Wi-Fi.
 * بدون هیچ سرور، واسط یا Relay: کشف گوشی فرزند با UDP Broadcast و سپس درخواست
 * مستقیم HTTP با احراز هویت والدین.
 */
object P2PClient {

    data class Endpoint(val host: String, val port: Int)

    fun authHeader(user: String, pass: String): String =
        "Basic " + Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    /**
     * پیدا کردن گوشی فرزند با UID در شبکهٔ محلی:
     *  ۱) UDP Broadcast (سریع)
     *  ۲) اگر Broadcast مسدود بود و نام کاربری/رمز داده شده باشد: اسکن مستقیم زیرشبکهٔ Wi-Fi
     *     روی پورت سرویس و تأیید هویت با endpoint محافظت‌شدهٔ `/info`.
     */
    fun discover(
        uid: String,
        user: String? = null,
        pass: String? = null,
        attempts: Int = 4
    ): Endpoint? {
        val normalized = ShareUid.normalize(uid)
        if (!ShareUid.isValid(normalized)) return null
        discoverUdp(normalized, attempts)?.let { return it }
        if (!user.isNullOrEmpty() && pass != null) {
            return scanSubnet(normalized, user, pass)
        }
        return null
    }

    private fun discoverUdp(normalized: String, attempts: Int): Endpoint? {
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

    /** اسکن /24 محلی روی پورت پیش‌فرض سرویس (8089) با تأیید UID از `/info` */
    private fun scanSubnet(normalizedUid: String, user: String, pass: String): Endpoint? {
        val localIp = localWifiIpv4() ?: return null
        val prefix = localIp.substringBeforeLast('.', "")
        if (prefix.isEmpty()) return null
        val auth = authHeader(user, pass)
        val found = AtomicReference<Endpoint?>(null)
        val pool = Executors.newFixedThreadPool(48)
        try {
            for (i in 1..254) {
                pool.execute {
                    if (found.get() != null) return@execute
                    val ep = Endpoint("$prefix.$i", ScreenShareService.DEFAULT_PORT)
                    if (probeInfo(ep, auth, normalizedUid)) {
                        found.compareAndSet(null, ep)
                    }
                }
            }
            val deadline = System.currentTimeMillis() + 3500
            while (found.get() == null && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(40)
                } catch (e: InterruptedException) {
                    break
                }
            }
        } catch (e: Exception) {
            // نادیده
        } finally {
            pool.shutdownNow()
        }
        return found.get()
    }

    private fun probeInfo(endpoint: Endpoint, auth: String, normalizedUid: String): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL("http://${endpoint.host}:${endpoint.port}/info").openConnection() as HttpURLConnection).apply {
                connectTimeout = 250
                readTimeout = 400
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Authorization", auth)
                setRequestProperty("Cache-Control", "no-store")
            }
            conn = c
            if (c.responseCode != HttpURLConnection.HTTP_OK) return false
            val text = c.inputStream.use { input ->
                val buf = ByteArray(64)
                val n = input.read(buf)
                if (n <= 0) "" else String(buf, 0, n, Charsets.US_ASCII).trim()
            }
            text.equals(normalizedUid, ignoreCase = true)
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

    /** فقط آی‌پی‌های خصوصی/محلی (یا loopback) برای اتصال مستقیم مجاز هستند؛ نه اینترنت */
    fun isLocalHost(host: String): Boolean {
        return try {
            val addr = InetAddress.getByName(host)
            addr.isSiteLocalAddress || addr.isLoopbackAddress
        } catch (e: Exception) {
            false
        }
    }

    /** آی‌پی IPv4 شبکهٔ Wi-Fi/محلی/هات‌اسپات (نه داده همراه یا VPN)؛ در اینترنت همراه null است */
    fun localWifiIpv4(): String? {
        try {
            for (nif in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name.lowercase()
                if (name.startsWith("rmnet") || name.startsWith("ccmni") ||
                    name.startsWith("tun") || name.startsWith("dummy") ||
                    name.startsWith("p2p")
                ) continue
                for (addr in Collections.list(nif.inetAddresses)) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
        } catch (e: Exception) {
            // نادیده
        }
        return null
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

    /**
     * ارسال درخواست فعال‌سازی اشتراک زنده به گوشی فرزند در شبکهٔ محلی.
     * اگر [targetHost] داده شود، بسته مستقیماً (Unicast UDP 8091) به همان گوشی
     * ارسال می‌شود؛ در غیر این صورت Broadcast روی UDP 8091 فرستاده می‌شود.
     * گوشی فرزند در صورت تطابق UID و نام کاربری والدین، اعلان شروع اشتراک را نمایش می‌دهد.
     */
    fun sendShareRequest(uid: String, username: String, targetHost: String? = null): Boolean {
        val normalized = ShareUid.normalize(uid)
        if (!ShareUid.isValid(normalized) || username.isBlank()) return false
        val payload = ShareRequest.packet(normalized, username)
        if (!targetHost.isNullOrBlank()) {
            // ارسال مستقیم (Unicast) به آی‌پی کشف‌شدهٔ گوشی فرزند؛ روی برخی گوشی‌ها
            // (مثل MIUI) یا روترهایی که Broadcast را محدود می‌کنند این مسیر مطمئن‌تر است.
            return try {
                DatagramSocket().use { socket ->
                    val addr = InetAddress.getByName(targetHost)
                    repeat(3) {
                        try {
                            socket.send(
                                DatagramPacket(payload, payload.size, addr, ShareRequest.UDP_PORT)
                            )
                        } catch (e: Exception) {
                            // تلاش بعدی
                        }
                        try {
                            Thread.sleep(100)
                        } catch (e: InterruptedException) {
                            // نادیده
                        }
                    }
                    true
                }
            } catch (e: Exception) {
                false
            }
        }
        val targets = localBroadcastAddresses()
        if (targets.isEmpty()) return false
        return try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                var sent = false
                repeat(3) {
                    for (addr in targets) {
                        try {
                            socket.send(
                                DatagramPacket(payload, payload.size, addr, ShareRequest.UDP_PORT)
                            )
                            sent = true
                        } catch (e: Exception) {
                            // نادیده
                        }
                    }
                    try {
                        Thread.sleep(120)
                    } catch (e: InterruptedException) {
                        // نادیده
                    }
                }
                sent
            }
        } catch (e: Exception) {
            false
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
