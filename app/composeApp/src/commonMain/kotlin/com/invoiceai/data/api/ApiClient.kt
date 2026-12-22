package com.invoiceai.data.api

import com.invoiceai.platform.isWeb
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logging
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * The single app Json. explicitNulls = true is required: the contract LineItem needs all four keys
 * (null allowed), so PATCH line items must carry `"description": null`.
 */
val AppJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = true
    encodeDefaults = true
}

const val DEFAULT_TIMEOUT_MS: Long = 30_000
const val UPLOAD_TIMEOUT_MS: Long = 120_000

/** Platform default engine (OkHttp on Android, Js/fetch on wasm), picked from the classpath. */
fun createHttpClient(enableLogging: Boolean = false): HttpClient = HttpClient { configure(enableLogging) }

/** Same configuration with an explicit engine (tests use Ktor MockEngine). */
fun createHttpClient(engine: HttpClientEngine, enableLogging: Boolean = false): HttpClient =
    HttpClient(engine) { configure(enableLogging) }

private fun HttpClientConfig<*>.configure(enableLogging: Boolean) {
    expectSuccess = false
    install(ContentNegotiation) { json(AppJson) }
    install(HttpTimeout) {
        requestTimeoutMillis = DEFAULT_TIMEOUT_MS
        // The Ktor Js engine supports only the request timeout.
        if (!isWeb) connectTimeoutMillis = 10_000
    }
    if (enableLogging) install(Logging) { level = LogLevel.INFO }
}
