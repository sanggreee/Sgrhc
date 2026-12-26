# SANGGAR VPN (Android Studio Source Code)

Proyek Android VPNService berbasis Kotlin + SSHJ + JNI (`hev-socks5-tunnel` bridge).

## Status Jujur & Transparansi Pengujian
- **Belum diuji di perangkat Android nyata oleh asisten** (tidak ada klaim 100% selesai).
- **Sudah diimplementasikan di kode:**
  - Struktur Android Studio lengkap (`settings.gradle.kts`, `build.gradle.kts`, `AndroidManifest.xml`, GitHub Actions `.github/workflows/build-apk.yml`).
  - `SanggarVpnService` (foreground VPNService, MTU, DNS, bypass/split tunneling).
  - `SshForwarder` (SSHJ auth, socket `protect()`, payload injection, TLS/SNI handshake, SOCKS5 relay).
  - `ConfigRepository` & JSON Import/Export (`Storage Access Framework`).
  - `LogBus` & UI statistik/durasi/logs.
  - JNI C bridge (`hev_tunnel_jni.c`) dengan lifecycle & thread safety dasar.
- **Belum selesai / butuh integrasi lanjutan sebelum produksi:**
  - **lwIP / IP-packet-to-SOCKS5 forwarding penuh di C:** `hev_tunnel_jni.c` membaca `tun_fd` untuk validasi lifecycle, namun relay paket IP penuh memerlukan penautan sumber upstream `heiher/hev-socks5-tunnel` (lwIP + `hev_socks5_tunnel_main`).
  - **UDP Forwarding (UDPGW / SOCKS5 UDP ASSOCIATE):** belum diimplementasikan di `SshForwarder`.
  - **WebSocket framing RFC 6455 penuh:** saat ini mengirim raw payload string, belum full WebSocket mask/frame parser.

## Build APK via GitHub Actions
1. Upload isi ZIP ke repository GitHub (`main` atau `master`).
2. Buka tab **Actions** → jalankan **Build Sanggar VPN APK**.
3. Unduh artifact `SanggarVPN-debug-apk`.
