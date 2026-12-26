package id.sanggar.vpn.storage

import android.content.Context
import id.sanggar.vpn.model.VpnConfig

class ConfigRepository(context: Context) {
    private val prefs = context.getSharedPreferences("sanggar_vpn_prefs", Context.MODE_PRIVATE)

    fun saveConfig(config: VpnConfig) {
        prefs.edit().putString(KEY_ACTIVE_CONFIG, config.toJson()).apply()
    }

    fun loadConfig(): VpnConfig {
        val raw = prefs.getString(KEY_ACTIVE_CONFIG, null) ?: return VpnConfig()
        return runCatching { VpnConfig.fromJson(raw) }.getOrDefault(VpnConfig())
    }

    companion object {
        private const val KEY_ACTIVE_CONFIG = "active_config_json"
    }
}
