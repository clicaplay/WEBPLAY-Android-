package com.clica.webplay.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class RemoteClientProfile(
    val id: Long,
    val name: String,
    val login: String,
    val status: String,
    val expiresAt: String?
)

data class RemoteClientServer(
    val associationId: Long,
    val serverId: Long,
    val name: String,
    val baseUrl: String,
    val authType: String,
    val username: String,
    val password: String,
    val isDefault: Boolean,
    val displayOrder: Int,
    val serverStatus: String,
    val healthStatus: String
)

data class CentralAuthResponse(
    val token: String,
    val expiresAt: String?,
    val deviceId: Long,
    val client: RemoteClientProfile,
    val servers: List<RemoteClientServer>
)

data class ActivationRequestResponse(
    val code: String,
    val status: String,
    val expiresAt: String?,
    val expiresInSeconds: Int
)

data class ActivationStatusResponse(
    val status: String,
    val message: String?,
    val auth: CentralAuthResponse?
)

class CentralApiException(
    val httpCode: Int,
    val errorCode: String,
    override val message: String
) : Exception(message) {
    val isSessionInvalid: Boolean
        get() = httpCode == 401 || httpCode == 403 || errorCode in setOf(
            "unauthorized",
            "invalid_token",
            "token_revoked",
            "token_expired",
            "device_revoked",
            "client_blocked",
            "client_expired",
            "client_inactive"
        )
}

/**
 * Cliente REST HTTPS do painel central WEBPLAY (https://webplay.clica.my/api).
 * Usa HttpURLConnection nativo + org.json, mantendo o mesmo padrão leve do projeto.
 */
class WebplayCentralApiService(
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL
) {

    suspend fun login(
        login: String,
        password: String,
        deviceUid: String,
        deviceName: String,
        deviceType: String,
        appVersion: String
    ): CentralAuthResponse = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("login", login.trim())
            put("password", password)
            put("device_uid", deviceUid)
            put("device_name", deviceName)
            put("device_type", deviceType)
            put("app_version", appVersion)
        }
        val json = requestJson("POST", "/auth/login", body = body)
        parseAuthResponse(json)
    }

    suspend fun logout(token: String) = withContext(Dispatchers.IO) {
        runCatching {
            requestJson("POST", "/auth/logout", token = token, body = JSONObject())
        }
    }

    suspend fun requestActivationCode(
        deviceUid: String,
        deviceName: String,
        deviceType: String,
        appVersion: String
    ): ActivationRequestResponse = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("device_uid", deviceUid)
            put("device_name", deviceName)
            put("device_type", deviceType)
            put("app_version", appVersion)
        }
        val json = requestJson("POST", "/activation/request", body = body)
        ActivationRequestResponse(
            code = json.optString("code", ""),
            status = json.optString("status", "pending"),
            expiresAt = json.optString("expires_at", "").takeIf { it.isNotBlank() && it != "null" },
            expiresInSeconds = json.optInt("expires_in_seconds", 600)
        )
    }

    suspend fun checkActivationStatus(
        code: String,
        deviceUid: String
    ): ActivationStatusResponse = withContext(Dispatchers.IO) {
        val qCode = URLEncoder.encode(code.trim(), "UTF-8")
        val qUid = URLEncoder.encode(deviceUid.trim(), "UTF-8")
        val json = requestJson("GET", "/activation/status?code=$qCode&device_uid=$qUid")
        val status = json.optString("status", "pending")
        val msg = json.optString("message", "").takeIf { it.isNotBlank() && it != "null" }
        val auth = if (status == "activated" && json.has("token")) {
            parseAuthResponse(json)
        } else {
            null
        }
        ActivationStatusResponse(status = status, message = msg, auth = auth)
    }

    suspend fun registerDevice(
        token: String,
        deviceName: String,
        deviceType: String,
        appVersion: String
    ) = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("device_name", deviceName)
            put("device_type", deviceType)
            put("app_version", appVersion)
        }
        requestJson("POST", "/device/register", token = token, body = body)
    }

    suspend fun fetchClientProfile(token: String): RemoteClientProfile = withContext(Dispatchers.IO) {
        val json = requestJson("GET", "/client/profile", token = token)
        parseClientProfile(json.optJSONObject("client") ?: JSONObject())
    }

    suspend fun fetchClientServers(token: String): List<RemoteClientServer> = withContext(Dispatchers.IO) {
        val json = requestJson("GET", "/client/servers", token = token)
        parseServersList(json.optJSONArray("servers"))
    }

    private fun parseAuthResponse(json: JSONObject): CentralAuthResponse {
        val token = json.optString("token", "")
        if (token.isBlank()) {
            throw CentralApiException(500, "invalid_response", "A API não retornou um token de acesso.")
        }
        return CentralAuthResponse(
            token = token,
            expiresAt = json.optString("expires_at", "").takeIf { it.isNotBlank() && it != "null" },
            deviceId = json.optLong("device_id", 0L),
            client = parseClientProfile(json.optJSONObject("client") ?: JSONObject()),
            servers = parseServersList(json.optJSONArray("servers"))
        )
    }

    private fun parseClientProfile(obj: JSONObject): RemoteClientProfile {
        return RemoteClientProfile(
            id = obj.optLong("id", 0L),
            name = obj.optString("name", ""),
            login = obj.optString("login", ""),
            status = obj.optString("status", "active"),
            expiresAt = obj.optString("expires_at", "").takeIf { it.isNotBlank() && it != "null" }
        )
    }

    private fun parseServersList(arr: JSONArray?): List<RemoteClientServer> {
        if (arr == null) return emptyList()
        val list = mutableListOf<RemoteClientServer>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val baseUrl = o.optString("base_url", "").trim()
            if (baseUrl.isBlank()) continue
            list.add(
                RemoteClientServer(
                    associationId = o.optLong("association_id", 0L),
                    serverId = o.optLong("server_id", 0L),
                    name = o.optString("name", "Servidor #${i + 1}").ifBlank { "Servidor #${i + 1}" },
                    baseUrl = baseUrl,
                    authType = o.optString("auth_type", "xtream"),
                    username = o.optString("username", ""),
                    password = o.optString("password", ""),
                    isDefault = o.optBoolean("is_default", false),
                    displayOrder = o.optInt("display_order", i),
                    serverStatus = o.optString("server_status", "active"),
                    healthStatus = o.optString("health_status", "unknown")
                )
            )
        }
        return list
    }

    private fun requestJson(
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null
    ): JSONObject {
        val fullUrl = apiBaseUrl.trimEnd('/') + path
        val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "WEBPLAY-Android/1.0")
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null && method in setOf("POST", "PUT", "PATCH")) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }

        try {
            if (body != null && conn.doOutput) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                    writer.flush()
                }
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            val json = try {
                if (responseText.isNotBlank()) JSONObject(responseText) else JSONObject()
            } catch (_: Throwable) {
                throw CentralApiException(code, "invalid_json", "Resposta inválida do servidor WEBPLAY (HTTP $code).")
            }

            val success = json.optBoolean("success", code in 200..299)
            if (code !in 200..299 || !success) {
                val errCode = json.optString("error", "http_$code")
                val errMsg = json.optString("message", "").ifBlank { "Erro na comunicação com o servidor (HTTP $code)." }
                throw CentralApiException(code, errCode, errMsg)
            }
            return json
        } catch (e: CentralApiException) {
            throw e
        } catch (e: Throwable) {
            throw CentralApiException(0, "network_error", "Sem conexão com o servidor WEBPLAY. Verifique sua internet.")
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val DEFAULT_API_BASE_URL = "https://webplay.clica.my/api"
    }
}
