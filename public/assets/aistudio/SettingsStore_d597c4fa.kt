package com.nexoracloud.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nexoracloud.app.data.tdlib.ProxyConfig
import com.nexoracloud.app.ui.theme.DarkMode
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.UiThemeId

/** Pengaturan tampilan; tersimpan di SharedPreferences dan reaktif untuk Compose. */
class SettingsStore(context: Context) {
    private val sp = context.getSharedPreferences("nexora_native_settings", Context.MODE_PRIVATE)

    private fun <E : Enum<E>> readEnum(key: String, default: E, parse: (String) -> E): E =
        runCatching { parse(sp.getString(key, default.name) ?: default.name) }.getOrDefault(default)

    var themeId by mutableStateOf(readEnum("theme", UiThemeId.LIQUID) { UiThemeId.valueOf(it) }); private set
    var darkMode by mutableStateOf(readEnum("dark", DarkMode.SYSTEM) { DarkMode.valueOf(it) }); private set
    var motion by mutableStateOf(readEnum("motion", MotionLevel.PREMIUM) { MotionLevel.valueOf(it) }); private set
    var animatedBg by mutableStateOf(sp.getBoolean("animbg", true)); private set
    var navLabels by mutableStateOf(sp.getBoolean("navlabels", true)); private set
    var gridColumns by mutableStateOf(sp.getInt("cols", 3)); private set
    var cardAlpha by mutableStateOf(sp.getFloat("alpha", 0.62f)); private set

    // --- Penyimpanan kunci-nilai generik (Drive, GitHub, auto-backup, dll) ---
    private val kv = mutableStateMapOf<String, String>().also { m ->
        sp.all.forEach { (k, v) -> if (k.startsWith("kv_") && v != null) m[k.removePrefix("kv_")] = v.toString() }
    }
    fun str(k: String, d: String = ""): String = kv[k] ?: d
    fun bool(k: String, d: Boolean = false): Boolean = kv[k]?.toBooleanStrictOrNull() ?: d
    fun int(k: String, d: Int = 0): Int = kv[k]?.toIntOrNull() ?: d
    fun long(k: String, d: Long = 0L): Long = kv[k]?.toLongOrNull() ?: d
    fun put(k: String, v: Any) { kv[k] = v.toString(); sp.edit().putString("kv_$k", v.toString()).apply() }
    fun strSet(k: String): Set<String> = str(k).split("\u001f").filter { it.isNotEmpty() }.toSet()
    fun putStrSet(k: String, v: Set<String>) = put(k, v.joinToString("\u001f"))

    // --- Telegram / cloud ---
    var apiId by mutableStateOf(sp.getString("tg_api_id", "") ?: ""); private set
    var apiHash by mutableStateOf(sp.getString("tg_api_hash", "") ?: ""); private set
    var cloudChatId by mutableStateOf(sp.getLong("cloud_chat_id", 0L)); private set
    var cloudChatTitle by mutableStateOf(sp.getString("cloud_chat_title", "Saved Messages (Pribadi)") ?: "Saved Messages (Pribadi)"); private set

    var proxyType by mutableStateOf(sp.getString("px_type", "none") ?: "none"); private set
    var proxyHost by mutableStateOf(sp.getString("px_host", "") ?: ""); private set
    var proxyPort by mutableStateOf(sp.getString("px_port", "1080") ?: "1080"); private set
    var proxyUser by mutableStateOf(sp.getString("px_user", "") ?: ""); private set
    var proxyPass by mutableStateOf(sp.getString("px_pass", "") ?: ""); private set
    var proxySecret by mutableStateOf(sp.getString("px_secret", "") ?: ""); private set

    fun setProxy(type: String, host: String, port: String, user: String, pass: String, secret: String) {
        proxyType = type; proxyHost = host.trim(); proxyPort = port.trim(); proxyUser = user; proxyPass = pass; proxySecret = secret.trim()
        sp.edit().putString("px_type", type).putString("px_host", proxyHost).putString("px_port", proxyPort)
            .putString("px_user", user).putString("px_pass", pass).putString("px_secret", proxySecret).apply()
    }

    fun proxyConfig(): ProxyConfig? =
        if (proxyType == "none" || proxyHost.isBlank()) null
        else ProxyConfig(proxyType, proxyHost, proxyPort.toIntOrNull() ?: 1080, proxyUser, proxyPass, proxySecret)

    fun setTelegramCreds(id: String, hash: String) {
        apiId = id.trim(); apiHash = hash.trim()
        sp.edit().putString("tg_api_id", apiId).putString("tg_api_hash", apiHash).apply()
    }
    fun setCloudChat(id: Long, title: String) {
        cloudChatId = id; cloudChatTitle = title
        sp.edit().putLong("cloud_chat_id", id).putString("cloud_chat_title", title).apply()
    }
    val hasTelegramCreds: Boolean get() = (apiId.toIntOrNull() ?: 0) > 0 && apiHash.length == 32

    fun setTheme(v: UiThemeId) { themeId = v; sp.edit().putString("theme", v.name).apply() }
    fun setDarkMode(v: DarkMode) { darkMode = v; sp.edit().putString("dark", v.name).apply() }
    fun setMotion(v: MotionLevel) { motion = v; sp.edit().putString("motion", v.name).apply() }
    fun setAnimatedBg(v: Boolean) { animatedBg = v; sp.edit().putBoolean("animbg", v).apply() }
    fun setNavLabels(v: Boolean) { navLabels = v; sp.edit().putBoolean("navlabels", v).apply() }
    fun setGridColumns(v: Int) { gridColumns = v.coerceIn(2, 5); sp.edit().putInt("cols", gridColumns).apply() }
    fun setCardAlpha(v: Float) { cardAlpha = v.coerceIn(0.3f, 0.95f); sp.edit().putFloat("alpha", cardAlpha).apply() }
}
