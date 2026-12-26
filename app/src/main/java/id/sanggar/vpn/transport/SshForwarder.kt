package id.sanggar.vpn.transport

import id.sanggar.vpn.model.ConnectionMode
import id.sanggar.vpn.model.VpnConfig
import id.sanggar.vpn.util.LogBus
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

class SshForwarder(
    private val config: VpnConfig,
    private val protectSocket: (Socket) -> Boolean
) {
    private val running = AtomicBoolean(false)
    private val stopping = java.util.concurrent.atomic.AtomicBoolean(false)
    private var sshClient: SSHClient? = null
    private var localSocksServer: ServerSocket? = null
    private var transportSocket: Socket? = null

    fun start(): Boolean {
        if (config.sshHost.isBlank() || config.username.isBlank()) {
            LogBus.log("ERROR: SSH Host dan Username wajib diisi.")
            return false
        }
        return runCatching {
            running.set(true)
            val rawSocket = openTransportSocket()
            transportSocket = rawSocket

            val ssh = SSHClient()
            ssh.addHostKeyVerifier(PromiscuousVerifier())
            ssh.setSocketFactory(object : javax.net.SocketFactory() {
                override fun createSocket(): Socket = rawSocket
                override fun createSocket(host: String?, port: Int): Socket = rawSocket
                override fun createSocket(host: String?, port: Int, localHost: java.net.InetAddress?, localPort: Int): Socket = rawSocket
                override fun createSocket(host: java.net.InetAddress?, port: Int): Socket = rawSocket
                override fun createSocket(host: java.net.InetAddress?, port: Int, localAddress: java.net.InetAddress?, localPort: Int): Socket = rawSocket
            })
            ssh.connect(config.sshHost, config.sshPort)
            ssh.authPassword(config.username, config.password)
            sshClient = ssh
            LogBus.log("SSH authenticated to ${config.sshHost}:${config.sshPort}")

            startLocalSocks5Relay(config.socksPort)
            true
        }.getOrElse {
            LogBus.log("SSH connection failed: ${it.message}")
            stop()
            false
        }
    }

    private fun openTransportSocket(): Socket {
        val baseSocket = Socket()
        protectSocket(baseSocket)
        val targetHost = if (config.mode == ConnectionMode.HTTP_PROXY && config.proxyHost.isNotBlank()) {
            config.proxyHost
        } else {
            config.sshHost
        }
        val targetPort = if (config.mode == ConnectionMode.HTTP_PROXY && config.proxyHost.isNotBlank()) {
            config.proxyPort
        } else {
            config.sshPort
        }
        baseSocket.connect(InetSocketAddress(targetHost, targetPort), 15000)

        var current: Socket = baseSocket
        if (config.mode == ConnectionMode.SSH_PAYLOAD ||
            config.mode == ConnectionMode.SSH_WS ||
            config.mode == ConnectionMode.SSH_SSL_WS
        ) {
            val rendered = PayloadFormatter.render(config)
            current.getOutputStream().write(rendered.toByteArray(Charsets.ISO_8859_1))
            current.getOutputStream().flush()
            LogBus.log("Payload sent (${rendered.length} bytes)")
        }

        if (config.mode == ConnectionMode.SSH_SSL || config.mode == ConnectionMode.SSH_SSL_WS) {
            val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            })
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, trustAll, null)
            val sniHost = config.sni.ifBlank { config.sshHost }
            val sslSocket = ctx.socketFactory.createSocket(current, sniHost, targetPort, true) as SSLSocket
            sslSocket.startHandshake()
            LogBus.log("TLS handshake complete (SNI=$sniHost)")
            current = sslSocket
        }
        return current
    }

    private fun startLocalSocks5Relay(port: Int) {
        val server = ServerSocket(port)
        localSocksServer = server
        LogBus.log("Local SOCKS5 relay listening on 127.0.0.1:$port")
        Thread {
            while (running.get()) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                Thread { handleSocks5Client(client) }.start()
            }
        }.start()
    }

    private fun handleSocks5Client(client: Socket) {
        client.use { sock ->
            val input = sock.getInputStream()
            val out = sock.getOutputStream()
            val greeting = ByteArray(2)
            if (input.read(greeting) < 2) return
            // No auth
            out.write(byteArrayOf(0x05, 0x00))
            out.flush()

            val header = ByteArray(4)
            if (input.read(header) < 4) return
            val cmd = header[1].toInt()
            val atyp = header[3].toInt()

            val dstHost = when (atysToInt(atyp)) {
                1 -> {
                    val b = ByteArray(4)
                    input.readNBytes(b, 0, 4)
                    b.joinToString(".") { (it.toInt() and 0xFF).toString() }
                }
                3 -> {
                    val len = input.read()
                    val b = ByteArray(len)
                    input.readNBytes(b, 0, len)
                    String(b, Charsets.UTF_8)
                }
                else -> return
            }
            val portBytes = ByteArray(2)
            input.readNBytes(portBytes, 0, 2)
            val dstPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

            if (cmd != 1) {
                out.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                out.flush()
                return
            }

            val ssh = sshClient ?: return
            val targetSock = Socket(dstHost, dstPort)
            targetSock.tcpNoDelay = true
            val reply = byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0)
            out.write(reply)
            out.flush()
            val tIn = targetSock.getInputStream()
            val tOut = targetSock.getOutputStream()
            val t1 = Thread { try { pipe(input, tOut) } finally { runCatching { targetSock.close() } } }
            val t2 = Thread { try { pipe(tIn, out) } finally { runCatching { targetSock.close() } } }
            t1.start(); t2.start(); t1.join(); t2.join()
        }
    }

    private fun atysToInt(atyp: Int) = atyp

    private fun pipe(input: InputStream, output: OutputStream) {
        val buf = ByteArray(4096)
        runCatching {
            while (running.get()) {
                val n = input.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
                output.flush()
            }
        }
    }

    fun stop() {
        running.set(false)
        runCatching { localSocksServer?.close() }
        runCatching { transportSocket?.close() }
        runCatching { sshClient?.disconnect() }
    }
}
