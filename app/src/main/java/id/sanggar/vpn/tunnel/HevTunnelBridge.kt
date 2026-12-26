package id.sanggar.vpn.tunnel

import id.sanggar.vpn.util.LogBus

object HevTunnelBridge {
    private var libraryLoaded = false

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

    fun start(tunFd: Int, socksHost: String, socksPort: Int, mtu: Int): Boolean {
        if (!libraryLoaded) return false
        return nativeStart(tunFd, socksHost, socksPort, mtu)
    }

    fun stop() {
        runCatching {
            // no external stop function in HevTunnelBridge
        }
    }
}
