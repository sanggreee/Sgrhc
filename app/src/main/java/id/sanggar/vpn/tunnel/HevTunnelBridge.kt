package id.sanggar.vpn.tunnel

import id.sanggar.vpn.util.LogBus
import java.util.concurrent.atomic.AtomicBoolean

object HevTunnelBridge {
    private var libraryLoaded = false
    private val running = AtomicBoolean(false)

    init {
        libraryLoaded = runCatching {
            System.loadLibrary("hev-socks5-tunnel")
            true
        }.getOrElse {
            LogBus.log("JNI load warning: ${it.message}")
            false
        }
    }

    fun isLibraryLoaded(): Boolean = libraryLoaded

    @JvmStatic
    private external fun nativeStart(tunFd: Int, socksHost: String, socksPort: Int, mtu: Int): Boolean

    @JvmStatic
    private external fun nativeStop()

    fun start(tunFd: Int, socksHost: String, socksPort: Int, mtu: Int): Boolean {
        if (!libraryLoaded || tunFd < 0) return false
        return runCatching {
            val ok = nativeStart(tunFd, socksHost, socksPort, mtu)
            running.set(ok)
            ok
        }.getOrElse {
            LogBus.log("HevTunnel start error: ${it.message}")
            running.set(false)
            false
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        if (!libraryLoaded) return
        runCatching {
            nativeStop()
        }.onFailure {
            LogBus.log("HevTunnel stop warning: ${it.message}")
        }
    }
}
