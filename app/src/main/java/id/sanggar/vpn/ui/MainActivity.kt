package id.sanggar.vpn.ui

import android.app.Activity
import android.content.Intent
import android.net.TrafficStats
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import id.sanggar.vpn.databinding.ActivityMainBinding
import id.sanggar.vpn.model.ConnectionMode
import id.sanggar.vpn.model.VpnConfig
import id.sanggar.vpn.service.SanggarVpnService
import id.sanggar.vpn.storage.ConfigRepository
import id.sanggar.vpn.util.LogBus

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repo: ConfigRepository
    private var isConnected = false
    private var connectStartMs = 0L
    private var baseTx = 0L
    private var baseRx = 0L
    private val handler = Handler(Looper.getMainLooper())

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            startVpnService()
        } else {
            Toast.makeText(this, "Izin VPNService ditolak", Toast.LENGTH_SHORT).show()
        }
    }

    private val exportConfigLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri ?: return@registerForActivityResult
        val cfg = collectConfigFromUi()
        contentResolver.openOutputStream(uri)?.use {
            it.write(cfg.toJson().toByteArray(Charsets.UTF_8))
        }
        LogBus.log("Config exported to JSON")
    }

    private val importConfigLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@registerForActivityResult
        val text = contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: return@registerForActivityResult
        val cfg = VpnConfig.fromJson(text)
        repo.saveConfig(cfg)
        applyConfigToUi(cfg)
        LogBus.log("Config imported: ${cfg.name}")
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (isConnected) {
                val elapsedSec = (System.currentTimeMillis() - connectStartMs) / 1000
                val h = elapsedSec / 3600
                val m = (elapsedSec % 3600) / 60
                val s = elapsedSec % 60
                binding.tvDuration.text = String.format("%02d:%02d:%02d", h, m, s)

                val tx = (TrafficStats.getTotalTxBytes() - baseTx).coerceAtLeast(0) / 1024
                val rx = (TrafficStats.getTotalRxBytes() - baseRx).coerceAtLeast(0) / 1024
                binding.tvSpeed.text = "TX: ${tx} KB | RX: ${rx} KB"
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repo = ConfigRepository(this)
        val modes = ConnectionMode.entries.map { it.label }
        binding.spinnerMode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, modes)

        applyConfigToUi(repo.loadConfig())
        refreshLogs()

        LogBus.subscribe { runOnUiThread { refreshLogs() } }

        binding.btnConnect.setOnClickListener {
            if (!isConnected) {
                val cfg = collectConfigFromUi()
                repo.saveConfig(cfg)
                val intent = VpnService.prepare(this)
                if (intent != null) vpnPermissionLauncher.launch(intent) else startVpnService()
            } else {
                stopVpnService()
            }
        }

        binding.btnSaveConfig.setOnClickListener {
            val cfg = collectConfigFromUi()
            repo.saveConfig(cfg)
            Toast.makeText(this, "Konfigurasi tersimpan", Toast.LENGTH_SHORT).show()
            LogBus.log("Saved config: ${cfg.name}")
        }

        binding.btnExportConfig.setOnClickListener {
            exportConfigLauncher.launch("sanggar-vpn-config.json")
        }

        binding.btnImportConfig.setOnClickListener {
            importConfigLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }

        binding.btnSplitTunnel.setOnClickListener {
            val current = repo.loadConfig()
            val input = android.widget.EditText(this).apply {
                hint = "com.example.app, org.telegram.messenger"
                setText(current.disallowedPackages.joinToString(", "))
            }
            AlertDialog.Builder(this)
                .setTitle("Split Tunneling (Bypass Apps)")
                .setView(input)
                .setPositiveButton("Simpan") { _, _ ->
                    val pkgs = input.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    val updated = current.copy(disallowedPackages = pkgs)
                    repo.saveConfig(updated)
                    LogBus.log("Bypass apps updated: ${pkgs.size} package(s)")
                }
                .setNegativeButton("Batal", null)
                .show()
        }

        binding.btnClearLogs.setOnClickListener {
            LogBus.clear()
            refreshLogs()
        }
    }

    private fun startVpnService() {
        isConnected = true
        connectStartMs = System.currentTimeMillis()
        baseTx = TrafficStats.getTotalTxBytes()
        baseRx = TrafficStats.getTotalRxBytes()
        binding.tvStatus.text = "Status: CONNECTING / ACTIVE"
        binding.btnConnect.text = "DISCONNECT"
        handler.post(ticker)

        val intent = Intent(this, SanggarVpnService::class.java).apply {
            action = SanggarVpnService.ACTION_START
        }
        startForegroundService(intent)
    }

    private fun stopVpnService() {
        isConnected = false
        handler.removeCallbacks(ticker)
        binding.tvStatus.text = "Status: DISCONNECTED"
        binding.btnConnect.text = "CONNECT"

        val intent = Intent(this, SanggarVpnService::class.java).apply {
            action = SanggarVpnService.ACTION_STOP
        }
        startService(intent)
    }

    private fun collectConfigFromUi(): VpnConfig {
        val current = repo.loadConfig()
        val mode = ConnectionMode.entries[binding.spinnerMode.selectedItemPosition]
        return current.copy(
            name = binding.etName.text.toString().ifBlank { "Sanggar Node" },
            mode = mode,
            sshHost = binding.etHost.text.toString().trim(),
            sshPort = binding.etPort.text.toString().toIntOrNull() ?: 22,
            username = binding.etUser.text.toString().trim(),
            password = binding.etPass.text.toString(),
            sni = binding.etSni.text.toString().trim(),
            payload = binding.etPayload.text.toString(),
            proxyHost = binding.etProxyHost.text.toString().trim(),
            proxyPort = binding.etProxyPort.text.toString().toIntOrNull() ?: 8080,
            dnsPrimary = binding.etDns.text.toString().trim().ifBlank { "1.1.1.1" }
        )
    }

    private fun applyConfigToUi(cfg: VpnConfig) {
        binding.etName.setText(cfg.name)
        binding.spinnerMode.setSelection(ConnectionMode.entries.indexOf(cfg.mode).coerceAtLeast(0))
        binding.etHost.setText(cfg.sshHost)
        binding.etPort.setText(cfg.sshPort.toString())
        binding.etUser.setText(cfg.username)
        binding.etPass.setText(cfg.password)
        binding.etSni.setText(cfg.sni)
        binding.etPayload.setText(cfg.payload)
        binding.etProxyHost.setText(cfg.proxyHost)
        binding.etProxyPort.setText(cfg.proxyPort.toString())
        binding.etDns.setText(cfg.dnsPrimary)
        binding.tvIp.text = "Host: ${cfg.sshHost.ifBlank { "-" }}"
    }

    private fun refreshLogs() {
        val lines = LogBus.snapshot()
        binding.tvLogs.text = if (lines.isEmpty()) "Belum ada log." else lines.joinToString("\n")
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        super.onDestroy()
    }
}
