package xyz.nextalone.nagram.helper

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.Utilities
import xyz.nextalone.nagram.NaConfig
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Country and IP provider (ISP / organization) of a proxy server.
 *
 * The host is resolved and its address looked up in a public IP information service (ipwho.is, ipinfo.io as a
 * fallback). Results are kept in memory and on disk for a few days, failures for a few minutes, so every host is
 * asked rarely. Nothing at all goes out while the setting is off.
 */
object ProxyServerInfoHelper {

    class Info(
        @JvmField val ip: String,
        @JvmField val countryCode: String,
        @JvmField val country: String,
        @JvmField val provider: String,
    ) {
        /** Flag and country code, then the provider: "🇩🇪 DE · Hetzner Online GmbH". */
        fun shortText(): String {
            val sb = StringBuilder()
            if (countryCode.length == 2) {
                flag(countryCode)?.let { sb.append(it).append(' ') }
                sb.append(countryCode)
            }
            if (provider.isNotEmpty()) {
                if (sb.isNotEmpty()) sb.append(" · ")
                sb.append(provider)
            }
            return sb.toString()
        }

        /** Country name (or code) and provider, with the address: for the link sheet. */
        fun longText(): String {
            val sb = StringBuilder()
            if (countryCode.length == 2) {
                flag(countryCode)?.let { sb.append(it).append(' ') }
                sb.append(country.ifEmpty { countryCode })
            }
            if (provider.isNotEmpty()) {
                if (sb.isNotEmpty()) sb.append(" · ")
                sb.append(provider)
            }
            if (ip.isNotEmpty()) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(ip)
            }
            return sb.toString()
        }
    }

    private const val PREFS = "na_proxy_server_info"
    private const val CACHE_TTL_MS = 3L * 24 * 60 * 60 * 1000
    private const val FAILURE_TTL_MS = 10L * 60 * 1000
    private const val TIMEOUT_MS = 8000

    private val memory = ConcurrentHashMap<String, Info>()
    private val failedAt = ConcurrentHashMap<String, Long>()
    private val waiting = HashMap<String, MutableList<Utilities.Callback<Info?>>>()

    // own low priority thread: a slow DNS or HTTP answer never holds up the shared queues
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "proxy-server-info").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }

    @JvmStatic
    fun isEnabled(): Boolean = NaConfig.proxyServerInfo.Bool()

    private fun prefs(): SharedPreferences =
        ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The host part of a proxy address (a web proxy address may carry a path). */
    private fun key(address: String?): String {
        var host = address?.trim()?.lowercase(Locale.ROOT).orEmpty()
        host = host.substringAfter("://").substringBefore('/')
        if (host.startsWith("[")) {
            host = host.substringAfter('[').substringBefore(']')
        } else if (host.count { it == ':' } == 1) {
            host = host.substringBefore(':')
        }
        return host
    }

    /** What is known about this host, without any network request. */
    @JvmStatic
    fun peek(address: String?): Info? {
        if (!isEnabled()) return null
        val host = key(address)
        if (host.isEmpty()) return null
        memory[host]?.let { return it }
        return readDisk(host)?.also { memory[host] = it }
    }

    /**
     * Calls [callback] on the UI thread with the info of this host (null when unknown). Answers from the cache when it
     * can, else looks it up in the background. Does nothing while the setting is off.
     */
    @JvmStatic
    fun request(address: String?, callback: Utilities.Callback<Info?>) {
        if (!isEnabled()) return
        val host = key(address)
        if (host.isEmpty()) return
        peek(host)?.let { info ->
            AndroidUtilities.runOnUIThread { callback.run(info) }
            return
        }
        val failed = failedAt[host]
        if (failed != null && System.currentTimeMillis() - failed < FAILURE_TTL_MS) {
            AndroidUtilities.runOnUIThread { callback.run(null) }
            return
        }
        synchronized(waiting) {
            val list = waiting[host]
            if (list != null) {
                list.add(callback)
                return
            }
            waiting[host] = mutableListOf(callback)
        }
        executor.execute {
            val info = try {
                if (isEnabled()) lookup(host) else null
            } catch (e: Throwable) {
                FileLog.e(e)
                null
            }
            if (info != null) {
                memory[host] = info
                writeDisk(host, info)
                failedAt.remove(host)
            } else {
                failedAt[host] = System.currentTimeMillis()
            }
            val callbacks = synchronized(waiting) { waiting.remove(host) }.orEmpty()
            AndroidUtilities.runOnUIThread {
                for (c in callbacks) c.run(info)
            }
        }
    }

    /** Forgets everything stored (the setting was turned off). */
    @JvmStatic
    fun clearCache() {
        memory.clear()
        failedAt.clear()
        try {
            prefs().edit().clear().apply()
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    private fun lookup(host: String): Info? {
        val address = InetAddress.getAllByName(host).let { all -> all.firstOrNull { it is Inet4Address } ?: all.firstOrNull() }
            ?: return null
        if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress || address.isAnyLocalAddress) {
            return null
        }
        val ip = address.hostAddress ?: return null
        return fromIpWho(ip) ?: fromIpInfo(ip)
    }

    private fun fromIpWho(ip: String): Info? = try {
        val json = JSONObject(get("https://ipwho.is/$ip?fields=success,ip,country,country_code,connection"))
        if (!json.optBoolean("success", false)) {
            null
        } else {
            val connection = json.optJSONObject("connection")
            val provider = connection?.optString("isp").orEmpty().ifEmpty { connection?.optString("org").orEmpty() }
            val code = json.optString("country_code").uppercase(Locale.ROOT)
            Info(json.optString("ip").ifEmpty { ip }, if (code.length == 2) code else "", json.optString("country"), provider.trim())
                .takeIf { it.countryCode.isNotEmpty() || it.provider.isNotEmpty() }
        }
    } catch (e: Throwable) {
        null
    }

    private fun fromIpInfo(ip: String): Info? = try {
        val json = JSONObject(get("https://ipinfo.io/$ip/json"))
        if (json.has("bogon")) {
            null
        } else {
            val code = json.optString("country").uppercase(Locale.ROOT)
            // "AS24940 Hetzner Online GmbH" -> "Hetzner Online GmbH"
            val provider = json.optString("org").replace(Regex("^AS\\d+\\s*"), "").trim()
            val country = if (code.length == 2) Locale("", code).getDisplayCountry(Locale.ENGLISH) else ""
            Info(json.optString("ip").ifEmpty { ip }, if (code.length == 2) code else "", country, provider)
                .takeIf { it.countryCode.isNotEmpty() || it.provider.isNotEmpty() }
        }
    } catch (e: Throwable) {
        null
    }

    private fun get(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun readDisk(host: String): Info? = try {
        val raw = prefs().getString(host, null)
        if (raw == null) {
            null
        } else {
            val json = JSONObject(raw)
            if (System.currentTimeMillis() - json.optLong("t") > CACHE_TTL_MS) {
                null
            } else {
                Info(json.optString("ip"), json.optString("cc"), json.optString("c"), json.optString("p"))
            }
        }
    } catch (e: Throwable) {
        null
    }

    private fun writeDisk(host: String, info: Info) {
        try {
            val json = JSONObject()
                .put("ip", info.ip)
                .put("cc", info.countryCode)
                .put("c", info.country)
                .put("p", info.provider)
                .put("t", System.currentTimeMillis())
            prefs().edit().putString(host, json.toString()).apply()
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    private fun flag(code: String): String? {
        val upper = code.uppercase(Locale.ROOT)
        if (upper.length != 2 || upper.any { it !in 'A'..'Z' }) return null
        return String(Character.toChars(0x1F1E6 + (upper[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (upper[1] - 'A')))
    }
}
