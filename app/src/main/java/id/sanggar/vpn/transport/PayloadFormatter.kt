package id.sanggar.vpn.transport

import id.sanggar.vpn.model.VpnConfig

object PayloadFormatter {
    fun render(config: VpnConfig): String {
        val hostPort = "${config.sshHost}:${config.sshPort}"
        return config.payload
            .replace("[host_port]", hostPort)
            .replace("[host]", config.sshHost)
            .replace("[port]", config.sshPort.toString())
            .replace("[sni]", config.sni.ifBlank { config.sshHost })
            .replace("[crlf]", "\r\n")
            .replace("[lf]", "\n")
    }
}
