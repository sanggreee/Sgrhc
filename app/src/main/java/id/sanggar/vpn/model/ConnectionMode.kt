package id.sanggar.vpn.model

enum class ConnectionMode(val label: String) {
    SSH_DIRECT("SSH Direct"),
    SSH_PAYLOAD("SSH Payload"),
    SSH_SSL("SSH + SSL/TLS"),
    SSH_WS("SSH + WebSocket"),
    SSH_SSL_WS("SSH + SSL + WebSocket"),
    HTTP_PROXY("HTTP Proxy"),
    SOCKS5_PROXY("SOCKS5 Proxy")
}
