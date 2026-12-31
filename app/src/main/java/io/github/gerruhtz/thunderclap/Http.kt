package io.github.gerruhtz.thunderclap

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** [retryAfter] is how many seconds the server wants us to wait, if it says so. */
class HttpException(val status: Int, val body: String, val retryAfter: Int? = null) : IOException("Server answered $status")

/** Opens [url], or returns null when the server says there is no such thing. */
fun httpGet(url: String, token: String? = null): InputStream? = try {
    request(url, token) {}
} catch (e: HttpException) {
    if (e.status == HttpURLConnection.HTTP_NOT_FOUND) null else throw e
}

/** The rest of a file, from [start]. That is the beginning if the server has another version now. */
class Resumed(val stream: InputStream, val start: Long, val total: Long?, val version: String?) : Closeable by stream

/** Opens [url] from byte [have] on, if the server still has the [version] we have a part of. */
fun httpResume(url: String, token: String, have: Long, version: String?): Resumed {
    val connection = connect(url, token) {
        setRequestProperty("Accept-Encoding", "identity")
        if (have > 0 && version != null) {
            setRequestProperty("Range", "bytes=$have-")
            setRequestProperty("If-Range", version)
        }
    }
    val start = if (connection.responseCode == HttpURLConnection.HTTP_PARTIAL) have else 0
    val total = connection.contentLengthLong.takeIf { it >= 0 }?.let { start + it }
    return Resumed(connection.inputStream, start, total, connection.getHeaderField("ETag"))
}

fun httpPost(url: String, json: String, token: String? = null, headers: Map<String, String> = emptyMap()): String = request(url, token) {
    requestMethod = "POST"
    doOutput = true
    setRequestProperty("Content-Type", "application/json")
    headers.forEach(::setRequestProperty)
    outputStream.use { it.write(json.toByteArray()) }
}.use { it.readBytes().decodeToString() }

/** Sends one file the way a web form does. */
fun httpUpload(url: String, token: String, field: String, fileName: String, bytes: ByteArray): String {
    val boundary = "thunderclap-${UUID.randomUUID()}"
    val name = fileName.replace("\"", "%22")
    val head = "--$boundary\r\nContent-Disposition: form-data; name=\"$field\"; filename=\"$name\"\r\n" +
        "Content-Type: application/octet-stream\r\n\r\n"
    val body = head.toByteArray() + bytes + "\r\n--$boundary--\r\n".toByteArray()
    return request(url, token) {
        requestMethod = "POST"
        doOutput = true
        setFixedLengthStreamingMode(body.size)
        setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        outputStream.use { it.write(body) }
    }.use { it.readBytes().decodeToString() }
}

/** Waits long for an answer when [patient], for work that takes the server a while. */
fun httpSend(method: String, url: String, token: String, bytes: ByteArray, headers: Map<String, String>, patient: Boolean = false) {
    request(url, token) {
        requestMethod = method
        if (patient) readTimeout = PATIENT_MS
        doOutput = true
        setFixedLengthStreamingMode(bytes.size)
        setRequestProperty("Content-Type", "application/octet-stream")
        headers.forEach(::setRequestProperty)
        outputStream.use { it.write(bytes) }
    }.close()
}

private const val PATIENT_MS = 15 * 60 * 1000

private fun request(url: String, token: String?, prepare: HttpURLConnection.() -> Unit): InputStream =
    connect(url, token, prepare).inputStream

private fun connect(url: String, token: String?, prepare: HttpURLConnection.() -> Unit): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).run {
        connectTimeout = 10_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Thunderclap")
        if (token != null) setRequestProperty("Authorization", "Bearer $token")
        prepare()
        if (responseCode !in 200..299) {
            throw HttpException(responseCode, errorStream?.use { it.readBytes().decodeToString() }.orEmpty(), getHeaderField("Retry-After")?.toIntOrNull())
        }
        this
    }
