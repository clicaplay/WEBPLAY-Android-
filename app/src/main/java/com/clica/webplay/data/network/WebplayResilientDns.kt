package com.clica.webplay.data.network

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/**
 * Resolvedor DNS resiliente 100% nativo (sem dependências externas) com fallback
 * automático para DNS-over-HTTPS (Cloudflare 1.1.1.1 + Google 8.8.8.8).
 */
object WebplayResilientDns {

    private data class CachedEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private val cache = ConcurrentHashMap<String, CachedEntry>()

    fun resolveHost(hostname: String): List<InetAddress> {
        val normalizedHost = hostname.trim().lowercase(Locale.ROOT)
        val now = System.currentTimeMillis()

        cache[normalizedHost]?.let { entry ->
            if (entry.expiresAtMs > now && entry.addresses.isNotEmpty()) {
                return entry.addresses
            }
        }

        // 1. DNS nativo do sistema
        try {
            val systemResults = InetAddress.getAllByName(normalizedHost).toList()
            if (systemResults.isNotEmpty()) {
                cache[normalizedHost] = CachedEntry(systemResults, now + TimeUnit.MINUTES.toMillis(10))
                return systemResults
            }
        } catch (_: UnknownHostException) {
            // Segue para fallback DoH
        }

        // 2. Fallback 1: Cloudflare DoH (1.1.1.1)
        resolveViaDoh("https://1.1.1.1/dns-query?name=$normalizedHost&type=A", normalizedHost)?.let { list ->
            cache[normalizedHost] = CachedEntry(list, now + TimeUnit.MINUTES.toMillis(15))
            return list
        }

        // 3. Fallback 2: Google Public DoH (8.8.8.8)
        resolveViaDoh("https://8.8.8.8/resolve?name=$normalizedHost&type=A", normalizedHost)?.let { list ->
            cache[normalizedHost] = CachedEntry(list, now + TimeUnit.MINUTES.toMillis(15))
            return list
        }

        throw UnknownHostException("Falha ao resolver host via DNS do sistema e DoH: $hostname")
    }

    /**
     * Abre conexão HTTP/HTTPS com fallback automático de IP via DoH caso o DNS da operadora falhe.
     */
    fun openResilientConnection(
        urlString: String,
        connectTimeoutMs: Int = 8_000,
        readTimeoutMs: Int = 10_000
    ): HttpURLConnection {
        val parsed = URL(urlString)
        val host = parsed.host

        val resolvedAddresses = runCatching { resolveHost(host) }.getOrNull()

        return try {
            (parsed.openConnection() as HttpURLConnection).apply {
                this.connectTimeout = connectTimeoutMs
                this.readTimeout = readTimeoutMs
            }
        } catch (e: UnknownHostException) {
            val fallbackIp = resolvedAddresses?.firstOrNull()?.hostAddress ?: throw e
            val ipUrl = URL(parsed.protocol, fallbackIp, parsed.port, parsed.file)
            (ipUrl.openConnection() as HttpURLConnection).apply {
                this.connectTimeout = connectTimeoutMs
                this.readTimeout = readTimeoutMs
                setRequestProperty("Host", host)
                if (this is HttpsURLConnection) {
                    setHostnameVerifier { _, session ->
                        HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)
                    }
                }
            }
        }
    }

    private fun resolveViaDoh(dohUrl: String, originalHost: String): List<InetAddress>? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(dohUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 4_000
                setRequestProperty("Accept", "application/dns-json")
            }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val answers = json.optJSONArray("Answer") ?: return null

            val resolved = mutableListOf<InetAddress>()
            for (i in 0 until answers.length()) {
                val record = answers.optJSONObject(i) ?: continue
                if (record.optInt("type") == 1) {
                    val ip = record.optString("data")
                    if (ip.isNotBlank()) {
                        val rawBytes = InetAddress.getByName(ip).address
                        resolved.add(InetAddress.getByAddress(originalHost, rawBytes))
                    }
                }
            }
            resolved.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
