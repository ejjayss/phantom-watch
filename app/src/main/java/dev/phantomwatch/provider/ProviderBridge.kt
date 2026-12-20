package dev.phantomwatch.provider

import org.json.JSONObject

// webview in prod, fake in tests: kotlin side resolve and pick logic stays testable without a webview
interface ProviderBridge {
    suspend fun resolve(leg: String, args: JSONObject, timeoutSec: Long = 20): JSONObject?

    suspend fun sortOrder(formats: List<VideoFormat>): List<VideoFormat>?
}
