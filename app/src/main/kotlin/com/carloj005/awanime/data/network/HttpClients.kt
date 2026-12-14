package com.carloj005.awanime.data.network

import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Shared OkHttp infrastructure.
 * All specialized clients derive from [baseClient] via `newBuilder()`, sharing a single [Dispatcher]
 * thread pool while preserving cookie isolation and dedicated media/download connection pools.
 */
class HttpClients {

    companion object {
        const val DEFAULT_ANIME_UNITY_DOMAIN = "animeunity.cv"
        private val VALID_APEX_DOMAIN_REGEX = Regex("""^animeunity\.[a-z]{2,10}$""")
        private val REWRITABLE_IMAGE_HOST_REGEX =
            Regex("""^((?:img|cdn|static)\.)?animeunity\.[a-z]{2,10}$""")

        fun rewriteAnimeUnityImageHost(url: HttpUrl, activeDomain: String): HttpUrl {
            val cleanDomain = activeDomain.trim().lowercase(Locale.ROOT).removePrefix("www.")
            if (!VALID_APEX_DOMAIN_REGEX.matches(cleanDomain)) return url
            val host = url.host.lowercase(Locale.ROOT)
            val match = REWRITABLE_IMAGE_HOST_REGEX.matchEntire(host) ?: return url
            val prefix = match.groupValues[1]
            val targetHost = "$prefix$cleanDomain"
            if (targetHost == host) return url
            return url.newBuilder().host(targetHost).build()
        }
    }

    val sharedDispatcher = Dispatcher()
    val dohDns = DohFallbackDns(sharedDispatcher)
    private val sessionCookieJar = MemoryCookieJar()

    @Volatile
    var activeAnimeUnityDomain: String = DEFAULT_ANIME_UNITY_DOMAIN
        private set

    fun updateActiveAnimeUnityOrigin(originUrl: String) {
        if (!UrlSecurityPolicy.isTrustedAnimeUnityOrigin(originUrl)) return
        val host = originUrl.trim().toHttpUrlOrNull()?.host?.lowercase(Locale.ROOT)
            ?.removePrefix("www.")
            ?: return
        if (VALID_APEX_DOMAIN_REGEX.matches(host)) {
            activeAnimeUnityDomain = host
        }
    }

    fun clearSessionCookies() {
        sessionCookieJar.clear()
    }

    private val httpsOnlyInterceptor = Interceptor { chain ->
        val req = chain.request()
        if (req.url.scheme != "https") {
            throw IOException("Connessione HTTP non cifrata bloccata: ${req.url.host}")
        }
        chain.proceed(req)
    }

    val baseClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(sharedDispatcher)
        .dns(dohDns)
        .cookieJar(CookieJar.NO_COOKIES)
        .addInterceptor(httpsOnlyInterceptor)
        .addNetworkInterceptor(httpsOnlyInterceptor)
        .followRedirects(true)
        .followSslRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    /** Client con cookie di sessione isolati per AnimeUnity (Laravel / Inertia). */
    val sessionClient: OkHttpClient = baseClient.newBuilder()
        .cookieJar(sessionCookieJar)
        .build()

    /** Client senza auto-redirect per ispezionare header `Location` di download diretti. */
    val noRedirectSessionClient: OkHttpClient = sessionClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** Client isolato SENZA cookie per domini terzi (VixCloud). */
    val externalClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .build()

    /** Client rapido SENZA cookie per API di skip (AniSkip / Anime-Skip). */
    val fastExternalClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    /** Client dedicato a Media3 ExoPlayer (pool compatto anti-503 su CDN nginx). */
    val mediaClient: OkHttpClient = baseClient.newBuilder()
        .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Client separato per download MP4 in background (evita contesa col player). */
    val downloadClient: OkHttpClient = baseClient.newBuilder()
        .connectionPool(ConnectionPool(2, 1, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()

    /** Client per caricamento locandine/banner via Coil (con User-Agent browser mobile e rewrite TLD AnimeUnity). */
    val imageClient: OkHttpClient = baseClient.newBuilder()
        .addInterceptor { chain ->
            val origReq = chain.request()
            val targetUrl = rewriteAnimeUnityImageHost(origReq.url, activeAnimeUnityDomain)
            val builder = origReq.newBuilder().url(targetUrl)
            if (origReq.header("User-Agent") == null) {
                builder.header("User-Agent", AnimeUnityClient.USER_AGENT)
            }
            val preparedReq = builder.build()
            val response = chain.proceed(preparedReq)
            if ((response.code == 400 || response.code == 403) &&
                REWRITABLE_IMAGE_HOST_REGEX.matches(preparedReq.url.host.lowercase(Locale.ROOT))
            ) {
                val fallbackDomain = activeAnimeUnityDomain
                    .takeIf { rewriteAnimeUnityImageHost(preparedReq.url, it).host != preparedReq.url.host }
                    ?: DEFAULT_ANIME_UNITY_DOMAIN
                val retryUrl = rewriteAnimeUnityImageHost(preparedReq.url, fallbackDomain)
                if (retryUrl.host != preparedReq.url.host) {
                    response.close()
                    return@addInterceptor chain.proceed(preparedReq.newBuilder().url(retryUrl).build())
                }
            }
            response
        }
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
}
