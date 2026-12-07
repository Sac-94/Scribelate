package com.sac.scribelate.api

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Shared HTTP client so API calls reuse the same connection pool and dispatcher. */
object HttpClient {
    val shared: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()
}
