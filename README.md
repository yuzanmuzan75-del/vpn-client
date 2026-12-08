# VPN Client v1 — WireGuard client sederhana (Android)

Client WireGuard saja untuk HP sendiri, pemakaian pribadi sebagai bahan
riset/pembelajaran. **Bukan penyedia VPN, tidak ada server gratis di sini.**

## Yang dilakukan app ini

- Import config WireGuard `.conf` (pilih file, atau tempel teks + nama)
- Simpan tunnel di penyimpanan privat app (satu file `.conf` per tunnel)
- Connect / Disconnect via `GoBackend` resmi (userspace, tanpa root)
- Minta izin VPN sistem (VpnService) sebelum connect pertama
- Statistik RX/TX per tunnel
- Salin / hapus config (config berisi private key — jangan dibagikan)
- Always-on / kill-switch lewat pengaturan VPN sistem
  (Pengaturan > VPN > VPN Client > Always-on VPN + "Block connections
  without VPN")

## Yang TIDAK ada di v1

- Tidak ada server VPN. Tanpa `.conf` valid dari server milikmu /
  penyedia yang kamu punya, app tidak bisa tersambung ke mana pun.
- Tidak ada QR scan, split-tunnel per-app, auto-connect per WiFi.
- Tidak ada iklan, tracker, akun, atau server.

## Resep — perbandingan repo yang dibaca (2026-12-08)

| Repo | Lisensi | Kenapa tidak dipakai utuh |
|---|---|---|
| Lantern `getlantern/lantern` (17k bintang) | GPL-3.0 | Jaringan circumvention sendiri, codebase besar (Go + Flutter), bukan client WireGuard sederhana |
| Rethink `celzero/rethink-app` | Apache-2.0 | Firewall + DNS + WireGuard sekaligus — terlalu besar untuk v1 di HP 4 GB |
| v2rayNG `2dust/v2rayNG` (67k bintang) | GPL-3.0 | Client V2Ray/Xray, butuh core Xray native + config proxy, bukan WireGuard |
| Hiddify `hiddify/hiddify-app` (34k bintang) | — | Flutter + multi-protokol, berat untuk build Actions gratis |
| WireGuard resmi `WireGuard/wireguard-android` | Apache-2.0 | **Dipakai: library tunnel-nya** — `com.wireguard.android:tunnel:1.0.20250531` dari Maven Central + docs embedding resmi |
| KabelWacht `muelli/KabelWacht` | AGPL-3.0 | **Dipakai UX-nya** (import .conf, switch per-tunnel, always-on via sistem, tanpa tracker). Codebase utuhnya TIDAK dipakai: AGP 9.5.3, compileSdk 37 minor 1, NDK 27 + CMake, Compose, modul `:tunnel` dibangun dari source — tidak bisa build di runner Actions yang stabil (android-37 tidak ada di indeks) |
| WG Tunnel `wgtunnel/android` | — | Butuh JDK 21 + NDK + core native terpisah — terlalu berat untuk v1 |

**Keputusan:** kode baru (Apache-2.0) yang memakai library tunnel resmi
dari Maven Central — tanpa NDK, tanpa submodule, tanpa Compose — dengan
toolchain yang sudah terbukti jalan di GitHub Actions (AGP 8.9.1,
Gradle 8.11.1, Kotlin 2.0.21, JDK 17, compileSdk/targetSdk 36,
minSdk 26). Library tunnel itu sendiri bytecode Java 17, jadi
`coreLibraryDesugaring` diaktifkan sesuai docs embedding WireGuard.

## Lisensi

- Kode app ini: Apache License 2.0.
- `com.wireguard.android:tunnel:1.0.20250531`: Apache-2.0
  (WireGuard, https://www.wireguard.com/).
- Native di dalam AAR (`libwg-go.so` MIT, `libwg.so`/`libwg-quick.so`
  dari wireguard-tools GPL-2.0) mengikuti lisensi masing-masing.

## Build

Gratis via GitHub Actions (`.github/workflows/android.yml`,
dibuat via web UI — file workflow tidak bisa di-push via API):
JDK 17, SDK `platforms;android-36` + `build-tools;36.0.0`,
Gradle 8.11.1, `gradle assembleDebug`, verifikasi aapt2 + apksigner
+ SHA256, upload artifact `vpn-client-debug`.

## Cara pakai

1. Siapkan file `.conf` WireGuard dari servermu (atau dari penyedia VPN
   yang kamu punya — mereka yang memberi PrivateKey/PublicKey/Endpoint).
2. Buka app > "Import .conf (pilih file)" > pilih file itu.
3. Pilih tunnel > CONNECT > izinkan VPN saat diminta.
4. Untuk always-on/kill-switch: tombol "Always-on / Kill-switch"
   membuka pengaturan VPN sistem.

## Batasan jujur

- v1 belum dites tersambung ke server WireGuard sungguhan — baru
  compile-check lokal 0 error dan (setelah build) verifikasi APK.
  Tes connect sungguhan butuh config server milik user.
- Kalau server/config salah, Connect akan gagal dengan pesan error —
  itu normal, periksa Endpoint/keys di config.
