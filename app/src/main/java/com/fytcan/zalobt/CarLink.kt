package com.fytcan.zalobt

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.os.PowerManager
import android.os.SystemClock
import com.fytcan.zalobt.core.Outbox
import com.fytcan.zalobt.core.link.LinkMessage
import com.fytcan.zalobt.core.link.LinkSpec
import com.fytcan.zalobt.core.link.SecureLink
import com.fytcan.zalobt.core.link.WrongCodeException
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Đường gửi tin nhắn sang màn xe. Điện thoại là máy chủ, chờ DoorAlert nối tới bằng một trong hai đường:
 * - Bluetooth (RFCOMM, không cần ghép đôi: bảo mật bằng mã ghép nối, xem SecureLink);
 * - Wi-Fi: điện thoại và xe cùng mạng, hoặc một bên phát Wi-Fi cho bên kia.
 * Chỉ gửi, không nhận lệnh nào từ xe.
 */
@SuppressLint("MissingPermission")
object CarLink {
    private class Client(val link: SecureLink, val via: String) {
        @Volatile var lastRx = SystemClock.elapsedRealtime()
    }

    private lateinit var app: Context
    private val clients = CopyOnWriteArrayList<Client>()
    private val outbox = Outbox<LinkMessage.Note>()
    /** Gửi tin / nhịp (có thể bị chặn khi mất sóng) tách khỏi luồng canh chừng (đóng kết nối chết). */
    private val sender = Executors.newSingleThreadExecutor()
    private val watchdog = Executors.newSingleThreadScheduledExecutor()
    private val handshaking = AtomicInteger(0)

    @Volatile private var running = false
    /** Tăng mỗi lần bật/tắt: luồng của lần chạy cũ tự thoát. */
    @Volatile private var epoch = 0
    @Volatile private var key: ByteArray? = null
    @Volatile private var btServer: BluetoothServerSocket? = null
    @Volatile private var tcpServer: ServerSocket? = null
    @Volatile private var udp: DatagramSocket? = null
    @Volatile private var btError: String? = null
    private var wake: PowerManager.WakeLock? = null
    @Volatile var onChange: (() -> Unit)? = null

    fun init(ctx: Context) {
        app = ctx.applicationContext
        wake = app.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZaloQuaXe:car").apply { setReferenceCounted(false) }
        watchdog.scheduleWithFixedDelay({ runCatching { beat() } }, LinkSpec.PING_MS, LinkSpec.PING_MS, TimeUnit.MILLISECONDS)
        apply()
    }

    /** Bật/tắt theo cài đặt. Gọi lại nhiều lần được. */
    @Synchronized
    fun apply() {
        val prefs = Prefs(app)
        if (prefs.msgEnabled && !running) start(prefs) else if (!prefs.msgEnabled && running) stop()
        LinkService.sync(app)
    }

    /** Đổi mã hoặc vừa được cấp quyền: chạy lại từ đầu. */
    @Synchronized
    fun restart() {
        stop()
        apply()
    }

    private fun start(prefs: Prefs) {
        running = true
        val my = ++epoch
        val code = prefs.linkCode
        thread(name = "link-start") {
            val k = LinkSpec.deriveKey(code)
            if (my != epoch) return@thread
            key = k
            thread(name = "link-bt") { bluetoothLoop(my) }
            thread(name = "link-tcp") { tcpLoop(my) }
            thread(name = "link-udp") { udpLoop(my) }
        }
    }

    private fun stop() {
        running = false
        epoch++
        runCatching { btServer?.close() }
        runCatching { tcpServer?.close() }
        runCatching { udp?.close() }
        clients.forEach { drop(it) }
        key = null
    }

    val connected: Boolean get() = clients.isNotEmpty()

    fun statusText(): String = when {
        !running -> "đang tắt"
        clients.isNotEmpty() -> "đã nối với xe qua " + clients.joinToString { it.via }
        btError != null -> "đang chờ xe (Bluetooth: $btError)"
        else -> "đang chờ xe nối tới"
    }

    // ---------- Gửi ----------

    fun send(n: LinkMessage.Note) {
        outbox.add(n, SystemClock.elapsedRealtime())
        flush()
    }

    /** Đang nghe gọi thì giữ tin lại, gọi xong mới gửi (ZaloListener gọi hàm này khi hết cuộc gọi). */
    fun flush() = sender.execute {
        if (!running || clients.isEmpty() || inCall()) return@execute
        // Xét lại danh sách app lúc gửi: người dùng có thể vừa bỏ chọn app của tin đang chờ.
        val apps = Prefs(app).msgApps + app.packageName   // packageName: tin thử
        outbox.drain(SystemClock::elapsedRealtime, { it.pkg in apps }) { n -> clients.map { trySend(it, n) }.any { it } }
    }

    private fun inCall() = app.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL

    private fun trySend(c: Client, m: LinkMessage): Boolean =
        runCatching { synchronized(c.link) { c.link.send(m) } }.onFailure { drop(c) }.isSuccess

    /** Cuộc gọi Zalo gần nhất báo cho xe (gửi lại khi xe vừa nối). */
    @Volatile private var lastCall: LinkMessage.Call? = null

    /** Báo trạng thái cuộc gọi Zalo cho màn xe (DoorAlert hiện thẻ Nghe / Từ chối / Gác máy). Gửi ngay, kể cả lúc đang gọi. */
    fun sendCall(c: LinkMessage.Call) {
        lastCall = c
        sender.execute { if (running) clients.forEach { trySend(it, c) } }
    }

    private fun beat() {
        val now = SystemClock.elapsedRealtime()
        clients.filter { now - it.lastRx > LinkSpec.DEAD_MS }.forEach { drop(it) }
        if (clients.isNotEmpty()) sender.execute { clients.forEach { trySend(it, LinkMessage.Ping) } }
    }

    private fun drop(c: Client) {
        runCatching { c.link.close() }
        if (clients.remove(c)) {
            EventLog.add("Mất kết nối với xe (${c.via})")
            changed()
        }
    }

    private fun changed() {
        // Giữ máy thức chỉ trong lúc đang nối với xe, để tin tới là gửi ngay.
        runCatching { if (clients.isEmpty()) wake?.release() else wake?.acquire(12 * 3600_000L) }
        LinkService.refresh(app)
        onChange?.invoke()
    }

    // ---------- Nhận kết nối ----------

    private fun serve(my: Int, i: InputStream, o: OutputStream, sock: Closeable, via: String) {
        if (handshaking.get() >= 4) { runCatching { sock.close() }; return }
        handshaking.incrementAndGet()
        thread(name = "link-client") {
            val late = watchdog.schedule({ runCatching { sock.close() } }, LinkSpec.HANDSHAKE_MS, TimeUnit.MILLISECONDS)
            val link = try {
                SecureLink.server(i, o, key ?: error("đã tắt"), sock)
            } catch (e: Exception) {
                if (e is WrongCodeException) EventLog.add("Có máy nối tới ($via) nhưng sai mã ghép nối")
                runCatching { sock.close() }
                return@thread
            } finally {
                late.cancel(false)
                handshaking.decrementAndGet()
            }
            val c = Client(link, via)
            clients.add(c)
            if (my != epoch) { drop(c); return@thread }
            EventLog.add("Đã nối với xe ($via)")
            changed()
            flush()
            lastCall?.takeIf { it.state != LinkMessage.CALL_NONE }?.let { m -> sender.execute { trySend(c, m) } }
            try {
                while (my == epoch) {
                    val m = link.receive()
                    c.lastRx = SystemClock.elapsedRealtime()
                    // Màn xe bấm Nghe / Từ chối / Gác máy: bấm hộ nút trên thông báo Zalo.
                    if (m is LinkMessage.CallAction) CallBridge.main.post { CallBridge.carAction(m.action) }
                }
            } catch (_: Exception) {
            }
            drop(c)
        }
    }

    private fun bluetoothLoop(my: Int) {
        while (my == epoch) {
            try {
                btError = when {
                    app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED -> "chưa cấp quyền"
                    adapter()?.isEnabled != true -> "đang tắt"
                    else -> null
                }
                if (btError == null) {
                    val s = adapter()!!.listenUsingInsecureRfcommWithServiceRecord(LinkSpec.BT_NAME, UUID.fromString(LinkSpec.BT_UUID))
                    btServer = s
                    s.use {
                        while (my == epoch) {
                            val c = s.accept()
                            serve(my, c.inputStream, c.outputStream, c, "Bluetooth")
                        }
                    }
                }
            } catch (e: Exception) {
                if (my == epoch) btError = e.message
            }
            pause(my, 15_000)
        }
    }

    private fun tcpLoop(my: Int) {
        while (my == epoch) {
            try {
                ServerSocket(LinkSpec.TCP_PORT).use { s ->
                    tcpServer = s
                    while (my == epoch) {
                        val c = s.accept()
                        c.tcpNoDelay = true
                        serve(my, c.getInputStream(), c.getOutputStream(), c, "Wi-Fi")
                    }
                }
            } catch (_: Exception) {
            }
            pause(my, 15_000)
        }
    }

    /** Trả lời câu hỏi "điện thoại ở đâu" của màn xe trong cùng mạng Wi-Fi. */
    private fun udpLoop(my: Int) {
        while (my == epoch) {
            try {
                DatagramSocket(LinkSpec.UDP_PORT).use { s ->
                    udp = s
                    val buf = ByteArray(64)
                    while (my == epoch) {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        if (String(p.data, 0, p.length) != LinkSpec.UDP_ASK) continue
                        runCatching { reply(p.address, p.port) }
                    }
                }
            } catch (_: Exception) {
            }
            pause(my, 15_000)
        }
    }

    /** Điện thoại có thể đang dùng 4G làm mạng chính: phải gửi đúng qua mạng Wi-Fi chứa địa chỉ của xe. */
    private fun reply(to: InetAddress, port: Int) {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val net = cm.allNetworks.firstOrNull { n ->
            cm.getLinkProperties(n)?.routes?.any { !it.isDefaultRoute && it.matches(to) } == true
        }
        DatagramSocket().use { s ->
            net?.bindSocket(s)
            val b = LinkSpec.UDP_HERE.toByteArray()
            s.send(DatagramPacket(b, b.size, to, port))
        }
    }

    private fun adapter() = app.getSystemService(BluetoothManager::class.java)?.adapter

    fun bluetoothName(): String? = runCatching { adapter()?.name }.getOrNull()

    private fun pause(my: Int, ms: Long) {
        val end = SystemClock.elapsedRealtime() + ms
        while (my == epoch && SystemClock.elapsedRealtime() < end) Thread.sleep(500)
    }
}
