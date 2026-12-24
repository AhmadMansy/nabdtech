package app.nabd

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*

object Net {
    val client = HttpClient(OkHttp) { install(HttpTimeout) { requestTimeoutMillis = 25_000; connectTimeoutMillis = 12_000 }; expectSuccess = false }
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Mobile Safari/537.36 NabdReader/1.0"

    suspend fun get(url: String): String {
        val r = client.get(url) { header("User-Agent", UA); header("Accept", "application/rss+xml,application/atom+xml,application/xml,text/html;q=0.9,*/*;q=0.8"); header("Accept-Language", "en,ar;q=0.8") }
        if (!r.status.isSuccess()) throw HttpError(r.status.value)
        return r.bodyAsText()
    }
    suspend fun json(url: String, body: String?, headers: Map<String, String>): Pair<Int, String> {
        val r = client.request(url) {
            method = if (body == null) HttpMethod.Get else HttpMethod.Post
            timeout { requestTimeoutMillis = 180_000; socketTimeoutMillis = 180_000 }
            headers.forEach { (k, v) -> header(k, v) }
            if (body != null) { contentType(ContentType.Application.Json); setBody(body) }
        }
        return r.status.value to r.bodyAsText()
    }
}
class HttpError(val code: Int) : Exception("HTTP $code")
