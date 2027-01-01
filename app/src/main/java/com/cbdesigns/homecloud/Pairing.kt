package com.cbdesigns.homecloud

import android.app.Application
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLException
import kotlinx.coroutines.*
import org.json.JSONObject

private const val alias = "homecloud.device.v1"

private fun deviceKey(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(alias, null) as? SecretKey)?.let { return it }
    return KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
        generateKey()
    }
}

internal fun restoreServer(prefs: android.content.SharedPreferences): JSONObject {
    val data = Base64.decode(prefs.getString("server", null)!!, Base64.NO_WRAP)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, deviceKey(), GCMParameterSpec(128, data, 0, 12))
    return JSONObject(String(cipher.doFinal(data, 12, data.size - 12), Charsets.UTF_8))
}

class Pairing(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("connection", 0)
    internal val cloud = app as CloudApp
    internal val restore = Restore(cloud, viewModelScope)
    internal val health = BackupHealth(cloud, viewModelScope)
    internal val diagnostics = Diagnostics(cloud, viewModelScope)
    val rules = cloud.rules
    val manual = cloud.manual
    val schedule = cloud.schedule
    fun backup(only: Rule? = null) {
        if (!busy && !cloud.restoring && !cloud.testing && folders != null) server?.let {
            manual.begin(viewModelScope, it, if (only == null) rules.items else listOf(only))
        }
    }
    private var server: JSONObject? = null
    fun retryManual() {
        val selection = rules.items.filter { it.id in manual.retryIds }
        if (!busy && !cloud.restoring && folders != null && selection.size == manual.retryIds.size)
            server?.let { manual.begin(viewModelScope, it, selection, isRetry = true) }
    }
    internal fun browser() = LibraryClient(checkNotNull(server))
    var pending by mutableStateOf<JSONObject?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var paired by mutableStateOf(prefs.contains("server"))
    var name by mutableStateOf("HomeCloud")
    var address by mutableStateOf("")
    var folders by mutableStateOf<List<Destination>?>(null)

    init { if (paired) refresh() }

    var selectedEndpoint by mutableStateOf<String?>(null)
    fun scan(raw: String) {
        val expected = selectedEndpoint
        selectedEndpoint = null
        pending = runCatching { invitation(raw) }.getOrNull()
        if (pending != null && expected != null && pending?.getString("url") != expected) {
            pending = null
            error = "The QR address doesn’t match the selected server. Check the NAS and try again."
            return
        }
        error = if (pending == null) "Use a HomeCloud device QR with a private IPv4 address from Devices on your NAS." else null
    }

    private fun save(value: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deviceKey())
        val bytes = cipher.iv + cipher.doFinal(value.toString().toByteArray())
        if (!prefs.edit().putString("server", Base64.encodeToString(bytes, Base64.NO_WRAP)).commit())
            throw PairProblem("Could not save pairing. Check phone storage and generate a new QR.")
    }

    fun refresh() {
        if (busy || manual.running) return
        val invite = pending
        pending = null
        busy = true
        error = null
        folders = null
        viewModelScope.launch {
            try {
                val active = server ?: withContext(Dispatchers.IO) {
                    deviceKey()
                    if (invite == null) restoreServer(prefs) else exchange(invite).also { save(it) }
                }
                server = active
                paired = true
                name = active.getString("name")
                address = active.getString("url")
                folders = withContext(Dispatchers.IO) { destinations(active, checkAccess = true) }
                cloud.reminders.review(folders)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = when (e) {
                    is PairProblem -> e.detail
                    is SSLException -> "Certificate verification or TLS failed. Check the NAS certificate and phone clock."
                    is java.io.IOException -> "Cannot reach HomeCloud. Check Wi-Fi and the NAS address."
                    is java.security.GeneralSecurityException -> "Secure storage unavailable. Unlock the phone or forget and pair again."
                    else -> "Could not read HomeCloud data. Check the server version and pairing."
                }
            } finally { busy = false }
        }
    }

    fun forget() {
        if (busy || manual.running || cloud.testing) return
        if (!restore.discardQueue()) {
            error = "Wait for the restore to finish or check phone storage before forgetting this server."
            return
        }
        diagnostics.clear()
        manual.reset()
        schedule.reset()
        cloud.checks.reset()
        prefs.edit().clear().apply()
        rules.clear()
        server = null
        paired = false
        folders = null
        address = ""
        name = "HomeCloud"
        error = null
    }
}
