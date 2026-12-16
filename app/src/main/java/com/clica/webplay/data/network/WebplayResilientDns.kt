package com.clica.webplay.data.network

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class WebplayResilientDns : Dns {

    private data class CachedEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private val cache = ConcurrentHashMap<String, CachedEntry>()

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val normalizedHost = hostname.trim().lowercase(java.util.Locale.ROOT)
        val now = System.currentTimeMillis()

        cache[normalizedHost]?.let { entry ->
            if (entry.expiresAtMs > now && entry.addresses.isNotEmpty()) {
                return entry.addresses
            }
        }

        try {
            val systemResults = Dns.SYSTEM.lookup(normalizedHost)
            if (systemResults.isNotEmpty()) {
                cache[normalizedHost] = CachedEntry(systemResults, now + TimeUnit.MINUTES.toMillis(10))
                return systemResults
            }
        } catch (_: UnknownHostException) {
            // Segue para fallback DoH
        }

        resolveViaDoh("https://1.1.1.1/dns-query?name=$normalizedHost&type=A", normalizedHost)?.let { list ->
            cache[normalizedHost] = CachedEntry(list, now + TimeUnit.MINUTES.toMillis(15))
            return list
        }

        resolveViaDoh("https://8.8.8.8/resolve?name=$normalizedHost&type=A", normalizedHost)?.let { list ->
            cache[normalizedHost] = CachedEntry(list, now + TimeUnit.MINUTES.toMillis(15))
            return list
        }

        throw UnknownHostException("Falha ao resolver host via DNS do sistema e DoH: $hostname")
    }

    private fun resolveViaDoh(url: String, originalHost: String): List<InetAddress>? {
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/dns-json")
                .get()
                .build()

            dohClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string() ?: return@use null
                val json = JSONObject(body)
                val answers = json.optJSONArray("Answer") ?: return@use null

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
            }
        }.getOrNull()
    }
}
