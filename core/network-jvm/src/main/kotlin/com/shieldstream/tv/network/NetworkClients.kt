package com.shieldstream.tv.network

import com.shieldstream.tv.network.api.AllDebridApi
import com.shieldstream.tv.network.api.DoubanApi
import com.shieldstream.tv.network.api.RealDebridApi
import com.shieldstream.tv.network.api.TorrentioApi
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

object ApiConfig {
    const val ALLDEBRID_BASE_URL = "https://api.alldebrid.com/"
    const val REAL_DEBRID_BASE_URL = "https://api.real-debrid.com/"
    const val TORRENTIO_BASE_URL = "https://torrentio.strem.fun/"
    const val TMDB_BASE_URL = "https://api.themoviedb.org/"
    const val DOUBAN_BASE_URL = "https://movie.douban.com/"
}

/** Shared pure-JVM network client and Retrofit API builders used by both Android and Desktop. */
object NetworkClients {
    fun createJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    fun createOkHttpClient(httpLogger: ((String) -> Unit)? = null): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .dns(CloudflareFallbackDns)
        .eventListener(CloudflareFallbackDns.failureListener)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .apply {
            if (httpLogger != null) {
                addInterceptor { chain ->
                    val request = chain.request()
                    val response = chain.proceed(request)
                    httpLogger("${request.method} ${request.url.host} -> ${response.code}")
                    response
                }
            }
        }
        .build()

    fun buildRetrofit(baseUrl: String, client: OkHttpClient, json: Json): Retrofit =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    fun createAllDebridApi(client: OkHttpClient, json: Json): AllDebridApi =
        buildRetrofit(ApiConfig.ALLDEBRID_BASE_URL, client, json).create(AllDebridApi::class.java)

    fun createRealDebridApi(client: OkHttpClient, json: Json): RealDebridApi =
        buildRetrofit(ApiConfig.REAL_DEBRID_BASE_URL, client, json).create(RealDebridApi::class.java)

    fun createTorrentioApi(client: OkHttpClient, json: Json): TorrentioApi =
        buildRetrofit(ApiConfig.TORRENTIO_BASE_URL, client, json).create(TorrentioApi::class.java)

    fun createDoubanApi(client: OkHttpClient, json: Json): DoubanApi {
        // Douban blocks requests without a browser UA + matching Referer (HTTP 418/404).
        val doubanClient = client.newBuilder()
            .addInterceptor { chain ->
                val orig = chain.request()
                val isMobileApi = orig.url.host.contains("m.douban.com")
                val request = orig.newBuilder()
                    .header(
                        "User-Agent",
                        if (isMobileApi) {
                            "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Mobile Safari/537.36"
                        } else {
                            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                        },
                    )
                    .header("Referer", if (isMobileApi) "https://m.douban.com/" else "https://movie.douban.com/")
                    .build()
                chain.proceed(request)
            }
            .build()
        return buildRetrofit(ApiConfig.DOUBAN_BASE_URL, doubanClient, json).create(DoubanApi::class.java)
    }
}
