package io.music_assistant.client.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.music_assistant.client.data.model.client.items.Track
import io.music_assistant.client.settings.SettingsRepository
import io.music_assistant.client.settings.SettingsRepository.MobileTagConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Serializable
private data class AlbumCountResponse(
    @SerialName("server_id") val serverId: String,
    val counts: Map<String, Int>,
)

private data class AlbumCountCache(
    val connection: MobileTagConnection,
    val response: AlbumCountResponse,
    val fetched: TimeMark,
)

@Serializable
private data class MobileTagCapabilities(
    val version: Int,
    @SerialName("provider_instance") val providerInstance: String,
    val fields: List<String>,
    val extensions: List<String> = listOf(".flac", ".mp3", ".m4a", ".ogg"),
    val rename: Boolean = false,
)

@Serializable
data class MobileTagFile(
    @SerialName("library_uri") val libraryUri: String,
    val revision: String,
    val filename: String,
    val size: Long,
    val format: String,
    val duration: Double,
    @SerialName("sample_rate") val sampleRate: Int,
    val bitrate: Int,
    val values: Map<String, String>,
    val lyrics: String = "",
    @SerialName("has_synced") val hasSynced: Boolean = false,
    val ids: Map<String, JsonElement> = emptyMap(),
    @SerialName("has_cover") val hasCover: Boolean = false,
    @SerialName("cover_base64") val coverBase64: String? = null,
)

@Serializable
data class MobileTagSaveResult(
    @SerialName("file_status") val fileStatus: String? = null,
    @SerialName("provider_item_id") val providerItemId: String? = null,
    val file: MobileTagFile? = null,
    @SerialName("ma_status") val maStatus: String,
    val message: String? = null,
    @SerialName("ma_message") val maMessage: String? = null,
)

data class MobileTagAvailability internal constructor(
    internal val connection: MobileTagConnection,
    val providerInstance: String,
    val fields: Set<String>,
    val extensions: Set<String>,
    val rename: Boolean,
)

data class MobileTagTarget internal constructor(val providerInstance: String, val providerItemId: String)
data class MobileTagSession internal constructor(
    internal val connection: MobileTagConnection,
    val target: MobileTagTarget,
    val file: MobileTagFile,
)

/**
 * Separate HTTP client, token, and polling state. MA connections/playback never wait for MetaFill.
 * The backend binds the provider item to a library track, writes the file, and refreshes that
 * same MA server. Do not send a second refresh from a potentially changed app session.
 */
class MobileTagRepository(private val settings: SettingsRepository, private val scope: CoroutineScope) {
    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy {
        HttpClient {
            followRedirects = false
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = 5_000
                socketTimeoutMillis = 210_000
                requestTimeoutMillis = 210_000
            }
        }
    }
    private val albumCountCache = MutableStateFlow<AlbumCountCache?>(null)

    suspend fun albumCounts(serverId: String): Map<String, Int> {
        val connection = checkNotNull(settings.mobileTagConnection.value) { "MetaFill 연결 설정이 필요합니다." }
        albumCountCache.value?.takeIf { it.connection == connection && it.response.serverId == serverId && it.fetched.elapsedNow() < 1.minutes }
            ?.let { return it.response.counts }
        val response = json.decodeFromString(AlbumCountResponse.serializer(), request(connection, "album-counts", timeoutMs = 15_000))
        check(response.serverId == serverId) { "현재 Music Assistant 서버와 MetaFill 서버가 다릅니다." }
        check(settings.mobileTagConnection.value == connection) { "MetaFill 연결 설정이 변경되었습니다." }
        check(response.counts.values.all { it >= 0 }) { "앨범 곡 수 응답 오류" }
        albumCountCache.value = AlbumCountCache(connection, response, TimeSource.Monotonic.markNow())
        return response.counts
    }

    private val _availability = MutableStateFlow<MobileTagAvailability?>(null)
    val availability = _availability.asStateFlow()
    private val _connectionError = MutableStateFlow<String?>(null)
    val connectionError = _connectionError.asStateFlow()

    init {
        scope.launch {
            settings.mobileTagConnection.collectLatest { connection ->
                _availability.value = null
                _connectionError.value = null
                if (connection == null) return@collectLatest
                if (!validConnection(connection.url, connection.token)) {
                    _connectionError.value = "서버 주소 또는 토큰 형식이 올바르지 않습니다."
                    return@collectLatest
                }
                while (true) {
                    try {
                        val info = json.decodeFromString(
                            MobileTagCapabilities.serializer(),
                            request(connection, "capabilities", timeoutMs = 5_000),
                        )
                        _availability.value = if (info.version == 1 && info.providerInstance.isNotBlank()
                            && REQUIRED_FIELDS.all { it in info.fields }
                        ) MobileTagAvailability(
                            connection, info.providerInstance, info.fields.toSet(),
                            info.extensions.map { it.trim().removePrefix(".").lowercase() }
                                .filter { it in SUPPORTED_EXTENSIONS }.toSet(),
                            info.rename,
                        ) else null
                        _connectionError.value = if (_availability.value == null) "서버의 모바일 태그 편집 API 버전 또는 필드가 호환되지 않습니다." else null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _availability.value = null
                        _connectionError.value = when {
                            e is MetaFillHttpError -> "HTTP " + e.status + ": " + when (e.status) {
                                401, 403 -> "인증 실패: 토큰 또는 접근 권한을 확인하세요."
                                404 -> "모바일 태그 편집 API를 찾을 수 없습니다."
                                502, 503, 504 -> "서버 또는 MA 연결을 확인하세요."
                                in 300..399 -> "서버가 다른 주소로 이동을 요청했습니다."
                                else -> "서버 요청 실패"
                            }
                            e::class.simpleName?.contains("Timeout", ignoreCase = true) == true -> "연결 시간 초과"
                            e::class.simpleName?.contains("SSL", ignoreCase = true) == true -> "HTTPS 인증서 오류"
                            e::class.simpleName?.contains("UnknownHost", ignoreCase = true) == true -> "서버 주소를 찾을 수 없습니다."
                            e::class.simpleName?.contains("Connect", ignoreCase = true) == true -> "서버 연결 실패: 주소와 포트를 확인하세요."
                            e is kotlinx.serialization.SerializationException -> "서버 응답 형식이 올바르지 않습니다."
                            else -> "연결 실패 (" + (e::class.simpleName ?: "알 수 없는 오류") + ")"
                        }
                    }
                    delay(10_000)
                }
            }
        }
    }

    fun targetsFor(track: Track, available: MobileTagAvailability?): List<MobileTagTarget> {
        if (available == null || settings.mobileTagConnection.value != available.connection) return emptyList()
        fun validPath(path: String) = path.isNotBlank() && !path.startsWith("/") &&
            !path.startsWith("\\") && path.split('/').none { it == ".." } &&
            path.substringAfterLast('.', "").lowercase() in available.extensions
        // Browse/provider tracks already carry an exact provider-specific ID.
        // The server must still verify this ID against MA and the actual file.
        if (track.provider == available.providerInstance && validPath(track.itemId)) {
            return listOf(MobileTagTarget(track.provider, track.itemId))
        }
        val candidates = track.providerMappings.orEmpty().filter {
            it.providerDomain == "filesystem_local" &&
                it.providerInstance == available.providerInstance
        }.mapNotNull { mapping ->
            val path = mapping.itemId
            if (validPath(path)) MobileTagTarget(mapping.providerInstance, path) else null
        }.distinct()
        // A folder/provider track already identifies the exact file.
        return candidates.firstOrNull {
            track.provider == it.providerInstance && track.itemId == it.providerItemId
        }?.let { listOf(it) } ?: candidates
    }

    suspend fun open(track: Track, selectedTarget: MobileTagTarget? = null): MobileTagSession {
        val status = availability.value ?: error("Music MetaFill에 연결되지 않았습니다.")
        val targets = targetsFor(track, status)
        val target = selectedTarget?.takeIf { it in targets } ?: targets.singleOrNull()
            ?: error(if (targets.isEmpty()) "등록된 NAS 원본 파일을 찾을 수 없습니다." else "편집할 원본 파일을 선택하세요.")
        val file = json.decodeFromString(
            MobileTagFile.serializer(),
            request(status.connection, "read", target.body()),
        )
        check(file.libraryUri.isEmpty() || file.libraryUri.startsWith("library://track/")) { "MA 라이브러리 곡을 확인할 수 없습니다." }
        if (track.provider == "library") {
            check(track.uri == file.libraryUri) { "MA 라이브러리 곡이 일치하지 않습니다." }
        }
        check(file.revision.matches(Regex("[0-9a-f]{64}"))) { "파일 리비전이 올바르지 않습니다." }
        return MobileTagSession(status.connection, target, file)
    }

    suspend fun save(
        session: MobileTagSession,
        values: Map<String, String>,
        lyrics: String?,
        coverBase64: String?,
        ids: Map<String, JsonElement>,
        filenameStem: String? = null,
    ): MobileTagSaveResult = scope.async {
        val body = buildJsonObject {
            session.target.body().forEach { (k, v) -> put(k, v) }
            put("library_uri", session.file.libraryUri)
            put("expected_revision", session.file.revision)
            put("values", JsonObject(values.mapValues { JsonPrimitive(it.value) }))
            lyrics?.let { put("lyrics", it) }
            coverBase64?.let { put("cover_base64", it) }
            if (ids.isNotEmpty()) put("ids", JsonObject(ids))
            filenameStem?.let {
                check(availability.value?.rename == true) { "서버가 파일명 변경을 지원하지 않습니다." }
                put("filename_stem", it)
            }
        }
        json.decodeFromString(MobileTagSaveResult.serializer(), request(session.connection, "save", body))
    }.await()

    suspend fun refresh(session: MobileTagSession): MobileTagSaveResult = scope.async {
        val body = buildJsonObject {
            session.target.body().forEach { (k, v) -> put(k, v) }
            put("library_uri", session.file.libraryUri)
            put("expected_revision", session.file.revision)
        }
        json.decodeFromString(MobileTagSaveResult.serializer(), request(session.connection, "refresh", body))
    }.await()

    private fun MobileTagTarget.body() = buildJsonObject {
        put("provider_instance", providerInstance)
        put("provider_item_id", providerItemId)
    }

    private suspend fun request(
        connection: MobileTagConnection,
        endpoint: String,
        body: JsonObject? = null,
        timeoutMs: Long = 210_000,
    ): String {
        check(settings.mobileTagConnection.value == connection) { "MetaFill 연결 설정이 변경되었습니다." }
        check(validConnection(connection.url, connection.token)) { "MetaFill 연결 설정이 올바르지 않습니다." }
        val url = connection.url.trimEnd('/') + "/api/mobile-tags/" + endpoint
        val response = if (body == null) client.get(url) {
            header(HttpHeaders.Authorization, "Bearer " + connection.token)
            timeout { requestTimeoutMillis = timeoutMs }
        } else client.post(url) {
            header(HttpHeaders.Authorization, "Bearer " + connection.token)
            contentType(ContentType.Application.Json)
            setBody(body.toString())
            timeout { requestTimeoutMillis = timeoutMs }
        }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            val detail = runCatching {
                (json.parseToJsonElement(text) as? JsonObject)?.get("detail") as? JsonPrimitive
            }.getOrNull()?.contentOrNull
            throw MetaFillHttpError(response.status.value, detail)
        }
        return text
    }

    private class MetaFillHttpError(val status: Int, detail: String?) : IllegalStateException("HTTP $status: " + (detail ?: "MetaFill 요청 실패"))

    companion object {
        private val SUPPORTED_EXTENSIONS = setOf("flac", "mp3", "m4a", "ogg", "opus")
        val REQUIRED_FIELDS = setOf("title", "artist", "album", "albumartist", "year", "track", "genre")
        fun validConnection(url: String, token: String): Boolean =
            url.matches(Regex("""https?://[^/\s@?#]+(?:/[^\s?#]*)?""")) &&
                token.isNotBlank() && token.none { it.isWhitespace() }
    }
}
