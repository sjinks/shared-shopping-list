package com.example.sharedshopping

import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val CONNECT_TIMEOUT_MS = 8_000
private const val READ_TIMEOUT_MS = 12_000
private const val MAX_REQUEST_BYTES = 128 * 1024
private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
private const val READ_BUFFER_BYTES = 8192

internal class SyncException(val status: Int) : Exception()
internal fun validEndpoint(raw: String, debug: Boolean): String? = runCatching {
    val uri = URI(raw.trim().trimEnd('/'))
    require(
        uri.host != null && uri.userInfo == null && uri.query == null && uri.fragment == null &&
            uri.path.isNullOrEmpty()
    )
    require(
        uri.scheme == "https" || (
            debug && uri.scheme == "http" && uri.host in listOf(
                "localhost",
                "127.0.0.1",
                "10.0.2.2"
            )
            )
    )
    uri.toASCIIString()
}.getOrNull()

internal interface SyncTransport {
    suspend fun call(
        endpoint: String,
        path: String,
        method: String,
        token: String? = null,
        body: JSONObject? = null
    ): JSONObject
}
internal class HttpTransport : SyncTransport {
    override suspend fun call(
        endpoint: String,
        path: String,
        method: String,
        token: String?,
        body: JSONObject?
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = URI(endpoint + path).toURL()
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                require(bytes.size <= MAX_REQUEST_BYTES)
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw SyncException(status)
            if (status == HttpURLConnection.HTTP_NO_CONTENT) {
                JSONObject()
            } else {
                connection.inputStream.use { input ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val bytes = ByteArray(READ_BUFFER_BYTES)
                    while (true) {
                        val count = input.read(bytes)
                        if (count < 0) break
                        require(buffer.size() + count <= MAX_RESPONSE_BYTES)
                        buffer.write(bytes, 0, count)
                    }
                    JSONObject(buffer.toString("UTF-8"))
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
