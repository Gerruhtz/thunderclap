package io.github.gerruhtz.thunderclap

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class HttpException(val status: Int, val body: String) : IOException("Server answered $status")

/** Opens [url], or returns null when the server says there is no such thing. */
fun httpGet(url: String, token: String? = null): InputStream? = try {
    request(url, token) {}
} catch (e: HttpException) {
    if (e.status == HttpURLConnection.HTTP_NOT_FOUND) null else throw e
}

fun httpPost(url: String, json: String): String = request(url, null) {
    requestMethod = "POST"
    doOutput = true
    setRequestProperty("Content-Type", "application/json")
    outputStream.use { it.write(json.toByteArray()) }
}.use { it.readBytes().decodeToString() }

private fun request(url: String, token: String?, prepare: HttpURLConnection.() -> Unit): InputStream =
    (URL(url).openConnection() as HttpURLConnection).run {
        connectTimeout = 10_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Thunderclap")
        if (token != null) setRequestProperty("Authorization", "Bearer $token")
        prepare()
        if (responseCode !in 200..299) {
            throw HttpException(responseCode, errorStream?.use { it.readBytes().decodeToString() }.orEmpty())
        }
        inputStream
    }
