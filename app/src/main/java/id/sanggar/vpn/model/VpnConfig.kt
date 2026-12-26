package id.sanggar.vpn.model

import org.json.JSONArray
import org.json.JSONObject

data class VpnConfig(
    val name: String = "Sanggar SG-1",
    val mode: ConnectionMode = ConnectionMode.SSH_DIRECT,
    val sshHost: String = "",
    val sshPort: Int = 22,
    val username: String = "",
    val password: String = "",
    val payload: String = "GET / HTTP/1.1[crlf]Host: [host_port][crlf]Upgrade: websocket[crlf][crlf]",
    val sni: String = "",
    val proxyHost: String = "",
    val proxyPort: Int = 8080,
    val socksHost: String = "127.0.0.1",
    val socksPort: Int = 10808,
    val dnsPrimary: String = "1.1.1.1",
    val dnsSecondary: String = "8.8.8.8",
    val udpForwardPort: Int = 7300,
    val mtu: Int = 1380,
    val autoReconnect: Boolean = true,
    val disallowedPackages: List<String> = emptyList()
) {
    fun toJson(): String = JSONObject().apply {
        put("name", name)
        put("mode", mode.name)
        put("sshHost", sshHost)
        put("sshPort", sshPort)
        put("username", username)
        put("password", password)
        put("payload", payload)
        put("sni", sni)
        put("proxyHost", proxyHost)
        put("proxyPort", proxyPort)
        put("socksHost", socksHost)
        put("socksPort", socksPort)
        put("dnsPrimary", dnsPrimary)
        put("dnsSecondary", dnsSecondary)
        put("udpForwardPort", udpForwardPort)
        put("mtu", mtu)
        put("autoReconnect", autoReconnect)
        put("disallowedPackages", JSONArray(disallowedPackages))
    }.toString(2)

    companion object {
        fun fromJson(jsonStr: String): VpnConfig {
            val obj = JSONObject(jsonStr)
            val pkgs = mutableListOf<String>()
            obj.optJSONArray("disallowedPackages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    pkgs.add(arr.optString(i))
                }
            }
            val modeName = obj.optString("mode", ConnectionMode.SSH_DIRECT.name)
            val mode = runCatching { ConnectionMode.valueOf(modeName) }
                .getOrDefault(ConnectionMode.SSH_DIRECT)
            return VpnConfig(
                name = obj.optString("name", "Imported Config"),
                mode = mode,
                sshHost = obj.optString("sshHost", ""),
                sshPort = obj.optInt("sshPort", 22),
                username = obj.optString("username", ""),
                password = obj.optString("password", ""),
                payload = obj.optString("payload", ""),
                sni = obj.optString("sni", ""),
                proxyHost = obj.optString("proxyHost", ""),
                proxyPort = obj.optInt("proxyPort", 8080),
                socksHost = obj.optString("socksHost", "127.0.0.1"),
                socksPort = obj.optInt("socksPort", 10808),
                dnsPrimary = obj.optString("dnsPrimary", "1.1.1.1"),
                dnsSecondary = obj.optString("dnsSecondary", "8.8.8.8"),
                udpForwardPort = obj.optInt("udpForwardPort", 7300),
                mtu = obj.optInt("mtu", 1380),
                autoReconnect = obj.optBoolean("autoReconnect", true),
                disallowedPackages = pkgs.filter { it.isNotBlank() }
            )
        }
    }
}
