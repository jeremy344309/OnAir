package com.israeliradio.app.songid

import io.github.hitenpatel.songprint.SignatureGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

/** A song Shazam recognised. [offsetSec] is how far into the recording the clip was. */
data class ShazamMatch(
    val title: String,
    val artist: String,
    val album: String? = null,
    val year: Int? = null,
    val artworkUrl: String? = null,
    val genre: String? = null,
    val offsetSec: Double = 0.0,
    /** False when Shazam named the song but not the place in it. */
    val hasOffset: Boolean = false,
    val shazamUrl: String? = null,
    /** Standard recording code and Apple Music song ID, when Shazam gives them. */
    val isrc: String? = null,
    val appleId: String? = null,
)

/** Identification was turned off while the request waited for its turn: nothing was sent. */
class RecognitionSkipped : IOException("identification turned off")

/** Shazam asked us to slow down or refused the request. */
class ShazamThrottled(code: Int) : IOException("Shazam HTTP $code")

/**
 * Identifies a song from a short clip: the clip is turned into a fingerprint on the phone
 * (songprint, compatible with Shazam's format) and only that fingerprint (a few KB) is sent to
 * Shazam's recognition service — the same one the Shazam app uses. This service is not an
 * official public API; if it stops answering, identification simply stops.
 */
class ShazamClient(baseClient: OkHttpClient, private val userAgent: String) {
    private val http = baseClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
    private val gate = Mutex()
    private var lastRequest = 0L

    /** @return the match, or null when Shazam doesn't know the audio (speech, ads, rare songs). */
    suspend fun recognize(mono16k: ShortArray, allowed: () -> Boolean = { true }): ShazamMatch? {
        val signature = withContext(Dispatchers.Default) { SignatureGenerator().generateSignature(mono16k) }
        val sampleMs = mono16k.size * 1000L / SignatureGenerator.SAMPLE_RATE
        val body = buildJsonObject {
            putJsonObject("signature") {
                put("uri", "data:audio/vnd.shazam.sig;base64," + Base64.getEncoder().encodeToString(signature))
                put("samplems", sampleMs)
            }
            put("timestamp", System.currentTimeMillis())
            putJsonObject("context") {}
            putJsonObject("geolocation") {}
        }.toString()
        val url = "https://amp.shazam.com/discovery/v5/en/GB/android/-/tag/" +
            "${UUID.randomUUID().toString().uppercase()}/${UUID.randomUUID().toString().uppercase()}" +
            "?sync=true&webv3=true&sampling=true&connected=&shazamapiversion=v3&sharehub=true&video=v3"
        // Never more than one request every 15 seconds from this phone.
        gate.withLock {
            val wait = lastRequest + 15_000L - System.currentTimeMillis()
            if (wait > 0) kotlinx.coroutines.delay(wait)
            if (!allowed()) throw RecognitionSkipped()
            lastRequest = System.currentTimeMillis()
        }
        val text = withContext(Dispatchers.IO) {
            http.newCall(
                Request.Builder().url(url)
                    .header("User-Agent", userAgent)
                    .header("Content-Language", "en_US")
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build(),
            ).execute().use { r ->
                if (r.code == 429 || r.code == 403) throw ShazamThrottled(r.code)
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                r.body?.string().orEmpty()
            }
        }
        return parse(text)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private fun JsonObject.s(k: String): String? =
            (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

        fun parse(text: String): ShazamMatch? {
            val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            val track = root["track"] as? JsonObject ?: return null
            val title = track.s("title") ?: return null
            val artist = track.s("subtitle") ?: return null
            val images = track["images"] as? JsonObject
            val meta = (track["sections"] as? JsonArray)
                ?.mapNotNull { it as? JsonObject }
                ?.firstOrNull { it.s("type") == "SONG" }
                ?.let { it["metadata"] as? JsonArray }
                ?.mapNotNull { it as? JsonObject }
                ?.associate { (it.s("title") ?: "") to (it.s("text") ?: "") }
                .orEmpty()
            val offset = ((root["matches"] as? JsonArray)?.firstOrNull() as? JsonObject)
                ?.let { (it["offset"] as? JsonPrimitive)?.content?.toDoubleOrNull() }
            return ShazamMatch(
                title = title,
                artist = artist,
                album = meta["Album"]?.takeIf { it.isNotBlank() },
                year = meta["Released"]?.let { Regex("(19|20)\\d{2}").find(it)?.value?.toIntOrNull() },
                artworkUrl = images?.s("coverarthq") ?: images?.s("coverart"),
                genre = (track["genres"] as? JsonObject)?.s("primary"),
                offsetSec = offset ?: 0.0,
                hasOffset = offset != null,
                shazamUrl = (track["share"] as? JsonObject)?.s("href"),
                isrc = track.s("isrc"),
                appleId = ((track["hub"] as? JsonObject)?.get("actions") as? JsonArray)?.mapNotNull { it as? JsonObject }
                    ?.firstOrNull { it.s("type") == "applemusicplay" }?.s("id")?.takeIf { id -> id.all { it.isDigit() } },
            )
        }
    }
}
