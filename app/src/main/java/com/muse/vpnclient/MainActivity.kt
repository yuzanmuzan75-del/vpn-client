package com.muse.vpnclient

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.ByteArrayInputStream
import java.io.File

/**
 * VPN Client v1 — client WireGuard sederhana, resep dari:
 *  - WireGuard resmi (wireguard-android, Apache-2.0): library tunnel
 *    `com.wireguard.android:tunnel` di Maven Central + GoBackend.
 *  - KabelWacht (muelli/KabelWacht, AGPL-3.0): UX-nya — import .conf,
 *    switch per-tunnel, always-on lewat pengaturan sistem, tanpa tracker.
 *
 * JUJUR: ini CLIENT saja. App ini TIDAK menyediakan server VPN gratis
 * dan TIDAK bisa jalan tanpa config WireGuard (.conf) dari server milik
 * user sendiri / penyedia yang user punya. Tanpa .conf yang valid,
 * tombol Connect tidak akan bisa tersambung ke mana pun.
 * Tanpa iklan, tanpa tracker, tanpa root. Tunnel jalan via VpnService
 * (userspace backend GoBackend), tanpa root.
 */
class MainActivity : Activity() {

    private lateinit var spTunnel: Spinner
    private lateinit var tvStatus: TextView
    private lateinit var tvDetail: TextView
    private lateinit var tvStats: TextView
    private lateinit var etName: EditText
    private lateinit var etConfigText: EditText
    private lateinit var btnConnect: Button

    private var backend: GoBackend? = null
    private var backendError: String? = null
    private var currentState: Tunnel.State = Tunnel.State.DOWN
    private var pendingConnect = false

    companion object {
        private const val REQ_IMPORT = 1001
        private const val REQ_VPN = 1002
    }

    private class WgTunnel(
        private val tunnelName: String,
        private val onState: (Tunnel.State) -> Unit
    ) : Tunnel {
        override fun getName(): String = tunnelName
        override fun onStateChange(newState: Tunnel.State) {
            onState(newState)
        }
    }

    private fun tunnelsDir(): File {
        return File(filesDir, "tunnels").apply { mkdirs() }
    }

    private fun tunnelNames(): List<String> {
        return tunnelsDir().listFiles()
            ?.filter { it.isFile && it.name.endsWith(".conf") }
            ?.map { it.name.removeSuffix(".conf") }
            ?.sorted() ?: emptyList()
    }

    private fun sanitizeName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9_=+.-]"), "_")
        return if (cleaned.length > Tunnel.NAME_MAX_LENGTH) {
            cleaned.substring(0, Tunnel.NAME_MAX_LENGTH)
        } else {
            cleaned
        }
    }

    private fun selectedName(): String? {
        val pos = spTunnel.selectedItemPosition
        if (pos < 0) return null
        return spTunnel.selectedItem as? String
    }

    private fun loadConfig(name: String): Pair<Config, String>? {
        return try {
            val file = File(tunnelsDir(), "$name.conf")
            val text = file.readText()
            val config = Config.parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
            Pair(config, text)
        } catch (e: Exception) {
            null
        }
    }

    private fun refreshList() {
        val names = tunnelNames()
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, names)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spTunnel.adapter = adapter
        if (names.isNotEmpty()) {
            spTunnel.setSelection(0)
            showDetail()
        } else {
            tvDetail.text = "Belum ada tunnel. Import file .conf dulu."
            tvStatus.text = "Status: -"
            btnConnect.text = "CONNECT"
        }
    }

    private fun showDetail() {
        val name = selectedName() ?: return
        val loaded = loadConfig(name)
        if (loaded == null) {
            tvDetail.text = "Tunnel $name: config rusak / tidak bisa dibaca."
            return
        }
        val config = loaded.first
        val peers = config.peers
        val endpoint = if (peers.isNotEmpty()) {
            peers[0].endpoint.map { it.toString() }.orElse("-")
        } else {
            "-"
        }
        val allowed = if (peers.isNotEmpty()) {
            peers[0].allowedIps.joinToString(", ")
        } else {
            "-"
        }
        val addresses = config.`interface`.addresses.joinToString(", ")
        tvDetail.text = "Tunnel: $name\nAlamat: $addresses\nEndpoint: $endpoint\nAllowedIPs: $allowed\nPeer: ${peers.size}"
    }

    private fun setStatus(state: Tunnel.State) {
        currentState = state
        runOnUiThread {
            tvStatus.text = "Status: $state"
            btnConnect.text = if (state == Tunnel.State.UP) "DISCONNECT" else "CONNECT"
        }
    }

    private fun getBackend(): GoBackend? {
        if (backend != null) return backend
        return try {
            val created = GoBackend(this)
            backend = created
            created
        } catch (e: Exception) {
            backendError = e.message ?: e.toString()
            null
        }
    }

    private fun doConnect() {
        val name = selectedName()
        if (name == null) {
            Toast.makeText(this, "Pilih tunnel dulu", Toast.LENGTH_SHORT).show()
            return
        }
        val loaded = loadConfig(name)
        if (loaded == null) {
            Toast.makeText(this, "Config $name rusak", Toast.LENGTH_SHORT).show()
            return
        }
        Thread {
            val be = getBackend()
            if (be == null) {
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "GoBackend gagal: ${backendError ?: "unknown"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
                return@Thread
            }
            try {
                val tunnel = WgTunnel(name) { state -> setStatus(state) }
                val target = if (currentState == Tunnel.State.UP) {
                    Tunnel.State.DOWN
                } else {
                    Tunnel.State.UP
                }
                val result = be.setState(tunnel, target, loaded.first)
                setStatus(result)
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (result == Tunnel.State.UP) "Terhubung: $name" else "Terputus: $name",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "Gagal: ${e.message ?: e.toString()}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun onConnectPressed() {
        if (currentState == Tunnel.State.UP) {
            doConnect()
            return
        }
        val prepare = VpnService.prepare(this)
        if (prepare != null) {
            pendingConnect = true
            @Suppress("DEPRECATION")
            startActivityForResult(prepare, REQ_VPN)
        } else {
            doConnect()
        }
    }

    private fun importFromUri(uri: Uri, fallbackName: String) {
        Thread {
            try {
                val bytes = contentResolver.openInputStream(uri)?.readBytes()
                    ?: throw IllegalStateException("Tidak bisa membaca file")
                val text = String(bytes, Charsets.UTF_8)
                Config.parse(ByteArrayInputStream(bytes))
                var name = sanitizeName(fallbackName)
                if (name.isEmpty()) name = "tunnel1"
                if (Tunnel.isNameInvalid(name)) {
                    throw IllegalStateException("Nama tunnel tidak valid: $name")
                }
                File(tunnelsDir(), "$name.conf").writeText(text)
                runOnUiThread {
                    Toast.makeText(this, "Import berhasil: $name", Toast.LENGTH_SHORT).show()
                    refreshList()
                    val idx = tunnelNames().indexOf(name)
                    if (idx >= 0) spTunnel.setSelection(idx)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "Import gagal: ${e.message ?: e.toString()}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT && resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            var fallback = "tunnel1"
            try {
                val cursor = contentResolver.query(uri, null, null, null, null)
                cursor?.use {
                    val idx = it.getColumnIndex("_display_name")
                    if (it.moveToFirst() && idx >= 0) {
                        val shown = it.getString(idx) ?: ""
                        if (shown.isNotEmpty()) fallback = shown.removeSuffix(".conf")
                    }
                }
            } catch (e: Exception) {
                // Pakai nama fallback.
            }
            importFromUri(uri, fallback)
        } else if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK && pendingConnect) {
                pendingConnect = false
                doConnect()
            } else {
                pendingConnect = false
                Toast.makeText(this, "Izin VPN ditolak", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 28)
        }
        val scroll = ScrollView(this).apply { addView(root) }

        fun title(text: String): TextView {
            return TextView(this).apply {
                this.text = text
                textSize = 20f
                setPadding(0, 8, 0, 8)
            }
        }
        fun button(text: String, onClick: () -> Unit): Button {
            return Button(this).apply {
                this.text = text
                setOnClickListener { onClick() }
            }
        }
        fun label(text: String): TextView {
            return TextView(this).apply {
                this.text = text
                setPadding(0, 12, 0, 4)
            }
        }

        root.addView(title("VPN Client (WireGuard)"))
        root.addView(TextView(this).apply {
            text = "CLIENT SAJA — app ini tidak menyediakan server VPN gratis. " +
                "Butuh file .conf WireGuard dari server milikmu / penyedia yang kamu punya. " +
                "Tanpa .conf yang valid, VPN tidak bisa tersambung ke mana pun."
            setPadding(0, 0, 0, 12)
        })

        tvStatus = TextView(this).apply {
            text = "Status: -"
            textSize = 18f
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 8, 0, 8)
        }
        root.addView(tvStatus)

        root.addView(label("Pilih tunnel:"))
        spTunnel = Spinner(this)
        root.addView(spTunnel)
        spTunnel.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>?,
                view: android.view.View?,
                position: Int,
                id: Long
            ) {
                showDetail()
                refreshStateFromBackend()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        tvDetail = TextView(this).apply { setPadding(0, 8, 0, 8) }
        root.addView(tvDetail)

        tvStats = TextView(this).apply { setPadding(0, 4, 0, 8) }
        root.addView(tvStats)

        btnConnect = button("CONNECT") { onConnectPressed() }
        root.addView(btnConnect)

        root.addView(button("Statistik (RX/TX)") {
            val name = selectedName()
            if (name == null) {
                Toast.makeText(this, "Pilih tunnel dulu", Toast.LENGTH_SHORT).show()
                return@button
            }
            Thread {
                try {
                    val be = getBackend()
                    if (be == null) throw IllegalStateException(backendError ?: "GoBackend gagal")
                    val tunnel = WgTunnel(name) { state -> setStatus(state) }
                    val stats = be.getStatistics(tunnel)
                    runOnUiThread {
                        tvStats.text = "RX: ${stats.totalRx()} byte\nTX: ${stats.totalTx()} byte"
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(this, "Statistik gagal: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        })

        root.addView(button("Import .conf (pilih file)") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_IMPORT)
        })

        root.addView(label("Atau tempel config (.conf) di bawah, beri nama, lalu simpan:"))
        etName = EditText(this).apply { hint = "Nama tunnel (maks 15 karakter)" }
        root.addView(etName)
        etConfigText = EditText(this).apply {
            hint = "[Interface]\nPrivateKey = ...\nAddress = 10.0.0.2/32\n\n[Peer]\nPublicKey = ...\nEndpoint = vpn.contoh.com:51820\nAllowedIPs = 0.0.0.0/0"
            minLines = 6
            setSingleLine(false)
        }
        root.addView(etConfigText)
        root.addView(button("Simpan config dari teks") {
            val name = sanitizeName(etName.text.toString())
            val text = etConfigText.text.toString()
            if (name.isEmpty() || Tunnel.isNameInvalid(name)) {
                Toast.makeText(this, "Nama tunnel tidak valid (maks 15 karakter)", Toast.LENGTH_SHORT).show()
                return@button
            }
            try {
                Config.parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
                File(tunnelsDir(), "$name.conf").writeText(text)
                Toast.makeText(this, "Tersimpan: $name", Toast.LENGTH_SHORT).show()
                refreshList()
                val idx = tunnelNames().indexOf(name)
                if (idx >= 0) spTunnel.setSelection(idx)
            } catch (e: Exception) {
                Toast.makeText(this, "Config tidak valid: ${e.message}", Toast.LENGTH_LONG).show()
            }
        })

        root.addView(button("Salin config tunnel ini (berisi private key!)") {
            val name = selectedName()
            if (name == null) {
                Toast.makeText(this, "Pilih tunnel dulu", Toast.LENGTH_SHORT).show()
                return@button
            }
            val loaded = loadConfig(name)
            if (loaded == null) {
                Toast.makeText(this, "Config rusak", Toast.LENGTH_SHORT).show()
                return@button
            }
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("wireguard-conf", loaded.second))
            Toast.makeText(this, "Disalin. JANGAN dibagikan — ada private key.", Toast.LENGTH_LONG).show()
        })

        root.addView(button("Hapus tunnel ini") {
            val name = selectedName()
            if (name == null) {
                Toast.makeText(this, "Pilih tunnel dulu", Toast.LENGTH_SHORT).show()
                return@button
            }
            if (currentState == Tunnel.State.UP) {
                Toast.makeText(this, "Disconnect dulu sebelum hapus", Toast.LENGTH_SHORT).show()
                return@button
            }
            if (File(tunnelsDir(), "$name.conf").delete()) {
                Toast.makeText(this, "Dihapus: $name", Toast.LENGTH_SHORT).show()
                refreshList()
            }
        })

        root.addView(button("Always-on / Kill-switch (pengaturan sistem)") {
            startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
            Toast.makeText(
                this,
                "Di pengaturan VPN: ketuk VPN Client > Always-on VPN, dan 'Block connections without VPN' untuk kill-switch.",
                Toast.LENGTH_LONG
            ).show()
        })

        root.addView(TextView(this).apply {
            text = "Resep: WireGuard resmi (Apache-2.0, library tunnel) + " +
                "UX KabelWacht (AGPL-3.0, import .conf, always-on via sistem). " +
                "Tanpa iklan, tanpa tracker, tanpa root. " +
                "Yang TIDAK ada di v1: QR scan, split-tunnel per-app, " +
                "auto-connect per WiFi — itu fitur KabelWacht penuh (butuh NDK/Compose)."
            setPadding(0, 16, 0, 8)
        })

        setContentView(scroll)
        refreshList()
    }

    private fun refreshStateFromBackend() {
        val name = selectedName() ?: return
        Thread {
            try {
                val be = getBackend() ?: return@Thread
                val tunnel = WgTunnel(name) { state -> setStatus(state) }
                val state = be.getState(tunnel)
                setStatus(state)
            } catch (e: Exception) {
                // Status tetap apa adanya; backend mungkin belum siap.
            }
        }.start()
    }
}
