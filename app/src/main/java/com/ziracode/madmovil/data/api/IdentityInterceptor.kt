package com.ziracode.madmovil.data.api

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Identifies the app to api.madmovil.es: the server answers 403 without a
 * User-Agent, and `X-Device-Id` (a random UUID that changes every day, see
 * DeviceId) lets it rate-limit per device behind a shared mobile IP.
 * Nothing else about the user travels.
 */
class IdentityInterceptor(
    private val userAgent: String,
    private val deviceId: () -> String,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(
            chain.request().newBuilder()
                .header("User-Agent", userAgent)
                .header("X-Device-Id", deviceId())
                .build(),
        )
}
