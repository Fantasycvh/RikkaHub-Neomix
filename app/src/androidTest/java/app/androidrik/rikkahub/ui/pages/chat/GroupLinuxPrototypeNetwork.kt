package app.androidrik.rikkahub.ui.pages.chat

import java.io.Closeable
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Prototype-only bounded WISP v1 transport. Two explicit destinations, no general proxy API. */
internal class GroupLinuxPrototypeNetwork(private val fixturePort: Int, private val emit: (ByteArray) -> Unit) : Closeable {
    private val sockets = ConcurrentHashMap<Int, Socket>()
    private val sentBytes = ConcurrentHashMap<Int, Int>()
    private val closed = AtomicBoolean()
    private val allowed = AtomicBoolean()
    val denied = AtomicInteger()
    val established = AtomicInteger()
    val active: Int get() = sockets.size
    fun setEnabled(value: Boolean) {
        allowed.set(value)
        if (!value) sockets.keys.toList().forEach { end(it, 0x48) }
    }
    private fun packet(type: Int, id: Int, bytes: ByteArray) = ByteBuffer.allocate(5 + bytes.size).order(ByteOrder.LITTLE_ENDIAN)
        .put(type.toByte()).putInt(id).put(bytes).array()
    private fun send(type: Int, id: Int, bytes: ByteArray) { if (!closed.get()) emit(packet(type,id,bytes)) }
    private fun end(id: Int, reason: Int) {
        sentBytes.remove(id)
        sockets.remove(id)?.runCatching { close() }
        send(4,id,byteArrayOf(reason.toByte()))
    }
    fun receive(bytes: ByteArray) {
        if (closed.get() || bytes.size !in 5..16384) return
        val frame = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val type = frame.get().toInt() and 255; val id = frame.int
        if (id <= 0) return
        when (type) {
            1 -> {
                if (!allowed.get() || sockets.size >= 2 || bytes.size < 9 || sockets.containsKey(id)) { denied.incrementAndGet();end(id,0x48);return }
                val protocol = frame.get().toInt() and 255; val port = frame.short.toInt() and 65535
                val host = bytes.copyOfRange(8,bytes.size).toString(Charsets.UTF_8)
                val destination = when {
                    protocol == 1 && host == "192.0.2.1" && port == 80 -> InetSocketAddress("127.0.0.1",fixturePort)
                    protocol == 1 && host == "192.0.2.2" && port == 443 -> InetSocketAddress("example.com",443)
                    else -> null
                }
                if (destination == null) { denied.incrementAndGet();end(id,0x48);return }
                val socket = Socket()
                try {
                    socket.sendBufferSize = 128 * 1024; socket.soTimeout = 30_000
                    socket.connect(destination,3000)
                    if (!allowed.get() || closed.get()) { socket.close();end(id,0x48);return }
                    sockets[id] = socket; sentBytes[id] = 0; established.incrementAndGet()
                    send(3,id,ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(4).array())
                    thread(isDaemon = true, name = "Linux-probe-network") {
                        var total = 0
                        try {
                            val input = socket.getInputStream(); val buffer = ByteArray(4096)
                            while (allowed.get() && !closed.get()) {
                                val n = input.read(buffer); if(n < 0) break; total += n
                                if (total > 128 * 1024) break
                                send(2,id,buffer.copyOf(n))
                            }
                        } catch (_: Exception) { } finally { end(id,2) }
                    }
                } catch (_: Exception) { socket.runCatching { close() };end(id,0x43) }
            }
            2 -> {
                if (!allowed.get()) { end(id,0x48);return }
                val socket = sockets[id] ?: return
                val total = (sentBytes[id] ?: 0) + bytes.size - 5
                if(total > 65536) { end(id,0x49);return }
                sentBytes[id] = total
                try {
                    socket.getOutputStream().write(bytes,5,bytes.size-5)
                    send(3,id,ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(4).array())
                } catch (_: Exception) { end(id,3) }
            }
            4 -> sockets.remove(id)?.runCatching { close() }
        }
    }
    override fun close() { if (closed.compareAndSet(false,true)) { allowed.set(false);sockets.values.forEach { it.runCatching { close() } };sockets.clear();sentBytes.clear() } }
}
