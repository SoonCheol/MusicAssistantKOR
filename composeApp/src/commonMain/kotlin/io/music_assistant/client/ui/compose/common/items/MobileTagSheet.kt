package io.music_assistant.client.ui.compose.common.items

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.music_assistant.client.api.Request
import io.music_assistant.client.data.model.client.items.Track
import io.music_assistant.client.data.repository.MediaItemRepository
import io.music_assistant.client.data.repository.MobileTagRepository
import io.music_assistant.client.data.repository.MobileTagSession
import io.music_assistant.client.data.repository.MobileTagTarget
import io.music_assistant.client.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.koin.compose.koinInject
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Composable
internal fun MobileTagSettingsSection() {
    val settings = koinInject<SettingsRepository>()
    val repository = koinInject<MobileTagRepository>()
    val connection by settings.mobileTagConnection.collectAsState()
    val availability by repository.availability.collectAsState()
    val connectionError by repository.connectionError.collectAsState()
    val uriHandler = LocalUriHandler.current
    var tokenLinkError by remember { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(connection == null) }
    var address by remember(connection) { mutableStateOf(connection?.url.orEmpty().substringAfter("://")) }
    var https by remember(connection) { mutableStateOf(connection?.url?.startsWith("https://") ?: false) }
    var token by remember(connection) { mutableStateOf(connection?.token.orEmpty()) }
    val url = (if (https) "https://" else "http://") + address.trim().trimEnd('/')
    val valid = MobileTagRepository.validConnection(url, token.trim())
    val tokenPageEnabled = MobileTagRepository.validConnection(url, "link")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Music MetaFill", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        connection == null -> "설정되지 않음"
                        availability != null -> "연결됨"
                        connectionError != null -> "연결 실패"
                        else -> "연결 확인 중"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                connection?.let { Text(it.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            TextButton(onClick = {
                editing = !editing
                if (!editing) {
                    address = connection?.url.orEmpty().substringAfter("://")
                    https = connection?.url?.startsWith("https://") ?: false
                    token = connection?.token.orEmpty()
                }
            }) { Text(if (editing) "닫기" else "수정") }
        }
        connectionError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (editing) {
            OutlinedTextField(
                value = address,
                onValueChange = { value ->
                    val trimmed = value.trimStart()
                    when {
                        trimmed.startsWith("https://", ignoreCase = true) -> { https = true; address = trimmed.substring(8) }
                        trimmed.startsWith("http://", ignoreCase = true) -> { https = false; address = trimmed.substring(7) }
                        else -> address = value
                    }
                },
                label = { Text("서버 주소") },
                trailingIcon = {
                    if (address.isNotEmpty()) {
                        IconButton(onClick = { address = ""; tokenLinkError = null }) {
                            Icon(Icons.Default.Clear, contentDescription = "입력 내용 지우기")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = https, onCheckedChange = { https = it })
                Text("HTTPS 사용")
            }
            OutlinedTextField(
                value = token, onValueChange = { token = it }, label = { Text("모바일 편집 토큰") },
                trailingIcon = {
                    if (token.isNotEmpty()) {
                        IconButton(onClick = { token = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "입력 내용 지우기")
                        }
                    }
                },
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            TextButton(
                enabled = tokenPageEnabled,
                onClick = {
                    tokenLinkError = null
                    try {
                        uriHandler.openUri(url + "/mobile-tokens")
                    } catch (_: Exception) {
                        tokenLinkError = "브라우저를 열 수 없습니다. 서버 주소를 확인하세요."
                    }
                },
            ) { Text("토큰 생성 및 관리") }
            Text("MetaFill에 로그인하고 토큰을 복사한 뒤 이곳에 붙여넣으세요.", style = MaterialTheme.typography.bodySmall)
            tokenLinkError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = valid, onClick = {
                    settings.setMobileTagConnection(url, token.trim())
                    editing = false
                }) { Text("저장") }
                TextButton(onClick = {
                    address = connection?.url.orEmpty().substringAfter("://")
                    https = connection?.url?.startsWith("https://") ?: false
                    token = connection?.token.orEmpty()
                    editing = false
                }) { Text("취소") }
                if (connection != null) TextButton(onClick = {
                    settings.setMobileTagConnection("", "")
                    address = ""
                    token = ""
                    editing = true
                }) { Text("연결 해제") }
            }
        }
    }
}

/** Capture the selected track in the caller, not the changing player queue. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileTagSheet(track: Track, onDismiss: () -> Unit) {
    val repository = koinInject<MobileTagRepository>()
    val availability by repository.availability.collectAsState()
    val mediaRepository = koinInject<MediaItemRepository>()
    var resolvedTrack by remember(track) { mutableStateOf(track) }
    val targets = repository.targetsFor(resolvedTrack, availability)
    var chosenTarget by remember(track) { mutableStateOf<MobileTagTarget?>(null) }
    var session by remember(track) { mutableStateOf<MobileTagSession?>(null) }
    var loading by remember(track) { mutableStateOf(true) }
    var busy by remember(track) { mutableStateOf(false) }
    var message by remember(track) { mutableStateOf<String?>(null) }
    var retryRefresh by remember(track) { mutableStateOf(false) }
    var needsReload by remember(track) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun load() {
        loading = true
        try {
            var currentTargets = repository.targetsFor(resolvedTrack, availability)
            if (currentTargets.isEmpty() && availability != null) {
                val detail = track.uri?.let {
                    mediaRepository.fetchMediaItem(Request.Library.itemByUri(it)).getOrNull() as? Track
                }
                if (detail != null && (track.provider != "library" ||
                        (detail.provider == "library" && detail.uri == track.uri))) {
                    resolvedTrack = detail
                    currentTargets = repository.targetsFor(detail, availability)
                }
            }
            if (currentTargets.size > 1 && chosenTarget == null) {
                session = null
                message = "편집할 원본 파일을 선택하세요."
                return
            }
            session = repository.open(resolvedTrack, chosenTarget)
            needsReload = false
            retryRefresh = false
            message = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            session = null
            message = e.message ?: "원본 파일 태그를 읽을 수 없습니다."
        } catch (_: Exception) {
            session = null
            message = "원본 파일 태그 읽기 실패: 서버 연결 또는 응답 형식을 확인하세요."
        } finally {
            loading = false
        }
    }
    LaunchedEffect(track, chosenTarget) { load() }
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("태그 편집", style = MaterialTheme.typography.titleLarge)
                TextButton(enabled = !busy, onClick = onDismiss) { Text("닫기") }
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (loading) Text("원본 태그 불러오는 중…")
            if (session == null && !loading && targets.size > 1 && chosenTarget == null) {
                targets.forEach { target ->
                    OutlinedButton(onClick = { chosenTarget = target }, modifier = Modifier.fillMaxWidth()) {
                        Text(target.providerItemId)
                    }
                }
            }
            if (needsReload || (session == null && !loading && (targets.size <= 1 || chosenTarget != null))) {
                TextButton(enabled = !busy && !loading, onClick = { scope.launch { load() } }) { Text("다시 불러오기") }
            }
            val current = session
            if (current != null) {
                key(current.file.revision, current.file.filename) {
                    MobileTagFields(
                        session = current,
                        enabled = !busy && !needsReload && !retryRefresh,
                        onCancel = { if (!busy) onDismiss() },
                        onSave = { values, lyrics, cover, ids, filenameStem ->
                            if (!busy) {
                                busy = true
                                message = "원본 저장 및 MA 갱신 중…"
                                scope.launch {
                                    try {
                                        val result = repository.save(current, values, lyrics, cover, ids, filenameStem)
                                        result.file?.let { updated ->
                                            session = current.copy(
                                                file = updated,
                                                target = current.target.copy(providerItemId = result.providerItemId ?: current.target.providerItemId),
                                            )
                                        }
                                        retryRefresh = result.maStatus == "pending" && result.file != null
                                        needsReload = result.file == null
                                        val fileText = when (result.fileStatus) {
                                            "saved" -> "원본 파일 저장 완료"
                                            "skipped" -> "원본 변경 없음"
                                            else -> "원본 저장 결과를 다시 확인하세요"
                                        }
                                        message = fileText + when (result.maStatus) {
                                            "refreshed" -> " · MA 갱신 요청 완료"
                                            "not_in_library" -> " · MA 라이브러리 미등록"
                                            else -> " · MA 갱신 미완료"
                                        }
                                        result.message?.takeIf { it.isNotBlank() }?.let { message += "\n" + it }
                                        result.maMessage?.takeIf { it.isNotBlank() }?.let { message += "\n" + it }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        // A lost HTTP reply may follow a successful write. Never retry it blindly.
                                        needsReload = true
                                        message = "저장 결과를 확인할 수 없습니다. 원본을 다시 읽어 확인하세요."
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        },
                    )
                }
                if (retryRefresh) {
                    Button(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val result = repository.refresh(current)
                                retryRefresh = result.maStatus != "refreshed"
                                message = if (retryRefresh) "MA 갱신 미완료" else "MA 갱신 요청 완료"
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                message = "MA 갱신 실패. 원본은 다시 저장하지 않았습니다."
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text("MA 갱신만 재시도") }
                }
            }
        }
    }
}

private val idLabels = listOf(
    "mb_recording_id" to "곡 ID",
    "mb_artist_ids" to "가수 ID",
    "mb_album_id" to "앨범 ID",
    "mb_album_artist_ids" to "앨범 아티스트 ID",
)

private fun idText(element: JsonElement?): String = when (element) {
    is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(", ")
    is JsonPrimitive -> element.contentOrNull.orEmpty()
    else -> ""
}

@OptIn(ExperimentalEncodingApi::class)
@Composable
private fun MobileTagFields(
    session: MobileTagSession,
    enabled: Boolean,
    onCancel: () -> Unit,
    onSave: (Map<String, String>, String?, String?, Map<String, JsonElement>, String?) -> Unit,
) {
    val file = session.file
    val repository = koinInject<MobileTagRepository>()
    val availability by repository.availability.collectAsState()
    val renameEnabled = availability?.connection == session.connection && availability?.rename == true
    val originalStem = file.filename.substringBeforeLast('.', file.filename)
    val extension = file.filename.substringAfterLast('.', "")
    var filenameStem by remember(file.revision, file.filename) { mutableStateOf(originalStem) }
    var values by remember(file.revision) { mutableStateOf(file.values) }
    var lyrics by remember(file.revision) { mutableStateOf(file.lyrics) }
    var ids by remember(file.revision) { mutableStateOf(idLabels.associate { it.first to idText(file.ids[it.first]) }) }
    var cover by remember(file.revision) { mutableStateOf<ByteArray?>(null) }
    var showLyrics by remember { mutableStateOf(false) }
    var showIds by remember { mutableStateOf(false) }
    var validation by remember { mutableStateOf<String?>(null) }
    val picker = rememberMobileTagCoverPicker { bytes ->
        if (bytes == null) validation = "커버 파일을 읽을 수 없거나 6MB를 초과합니다."
        else {
            cover = bytes
            validation = null
        }
    }
    val coverBytes = remember(cover, file.coverBase64) {
        cover ?: file.coverBase64?.let { runCatching { Base64.decode(it) }.getOrNull() }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(108.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (coverBytes != null) {
                    AsyncImage(model = coverBytes, contentDescription = "음원 커버",
                        modifier = Modifier.size(108.dp), contentScale = ContentScale.Crop)
                } else Text(if (file.hasCover) "커버 있음" else "커버 없음",
                    style = MaterialTheme.typography.labelMedium)
            }
            TextButton(enabled = enabled && picker != null, onClick = { picker?.invoke() }) { Text("커버 변경") }
        }
        Column(Modifier.weight(1f).heightIn(min = 108.dp), verticalArrangement = Arrangement.SpaceBetween) {
            if (renameEnabled) {
                CompactTagField(
                    value = filenameStem,
                    onValueChange = { filenameStem = it },
                    label = if (extension.isEmpty()) "파일명" else ".$extension",
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                )
            } else {
                Text(file.filename, style = MaterialTheme.typography.bodyMedium)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                HorizontalDivider()
                Text(file.format + " · " + file.sampleRate + " Hz · " + file.bitrate + " kbps",
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((file.duration.toInt() / 60).toString() + ":" + (file.duration.toInt() % 60).toString().padStart(2, '0') +
                    " · " + (file.size / 1024) + " KB", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    HorizontalDivider()
    @Composable
    fun Field(name: String, label: String, modifier: Modifier = Modifier) {
        CompactTagField(
            value = values[name].orEmpty(),
            onValueChange = { value -> values = values + (name to value) },
            label = label, enabled = enabled, modifier = modifier,
        )
    }
    Field("title", "곡 제목", Modifier.fillMaxWidth())
    Field("artist", "가수", Modifier.fillMaxWidth())
    Field("album", "앨범", Modifier.fillMaxWidth())
    Field("albumartist", "앨범 아티스트", Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("genre", "장르", Modifier.weight(1.3f))
        Field("year", "년도", Modifier.weight(1f))
        Field("track", "트랙", Modifier.weight(0.9f))
    }
    HorizontalDivider()
    TextButton(onClick = { showLyrics = !showLyrics }) { Text(if (showLyrics) "가사 편집 ▴" else "가사 편집 ▾") }
    if (showLyrics) {
        if (file.hasSynced) Text("시간 동기화 가사는 원본 보호를 위해 편집하지 않습니다.")
        OutlinedTextField(lyrics, { lyrics = it }, enabled = enabled && !file.hasSynced,
            modifier = Modifier.fillMaxWidth(), minLines = 4, maxLines = 8)
    }
    HorizontalDivider()
    TextButton(onClick = { showIds = !showIds }) { Text(if (showIds) "MusicBrainz ID ▴" else "MusicBrainz ID ▾") }
    if (showIds) {
        idLabels.forEach { (name, label) ->
            OutlinedTextField(ids[name].orEmpty(), { ids = ids + (name to it) }, label = { Text(label) },
                modifier = Modifier.fillMaxWidth(), enabled = enabled, singleLine = true)
        }
        OutlinedTextField("", {}, label = { Text("앨범 그룹 ID") }, enabled = false,
            placeholder = { Text("미지원") }, modifier = Modifier.fillMaxWidth())
        Text("여러 가수 ID는 쉼표로 구분합니다. 기존 ID 삭제는 지원하지 않습니다.", style = MaterialTheme.typography.bodySmall)
    }
    validation?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    val changed = values.filter { (k, v) -> v != file.values[k].orEmpty() }
    val changedIds = ids.filter { (k, v) -> v != idText(file.ids[k]) }
    val lyricsChanged = lyrics != file.lyrics
    val filenameChanged = renameEnabled && filenameStem != originalStem
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = enabled, onClick = onCancel, modifier = Modifier.weight(1f)) { Text("취소") }
        Button(
            enabled = enabled && (changed.isNotEmpty() || changedIds.isNotEmpty() || lyricsChanged || cover != null || filenameChanged),
            modifier = Modifier.weight(1f),
            onClick = {
                if (filenameChanged && (filenameStem.isBlank() || filenameStem != filenameStem.trim() ||
                        filenameStem.any { it in "/\\:*?\"<>|" || it.isISOControl() } || filenameStem.endsWith('.'))) {
                    validation = "파일명에 금지 문자나 끝 공백/마침표를 사용할 수 없습니다."
                } else if (changedIds.values.any { it.isBlank() } || (lyricsChanged && lyrics.isBlank())) {
                    validation = "빈 ID나 가사로 기존 정보를 삭제할 수 없습니다."
                } else {
                    val edits: Map<String, JsonElement> = changedIds.mapValues { (k, v) ->
                        if (k.endsWith("_ids")) JsonArray(v.split(',').map { JsonPrimitive(it.trim()) })
                        else JsonPrimitive(v.trim())
                    }
                    validation = null
                    onSave(changed, lyrics.takeIf { lyricsChanged }, cover?.let { Base64.encode(it) }, edits, filenameStem.takeIf { filenameChanged })
                }
            },
        ) { Text("저장") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactTagField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = OutlinedTextFieldDefaults.colors()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else 3,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        interactionSource = interaction,
        modifier = modifier.padding(top = 6.dp).heightIn(min = 44.dp),
        decorationBox = { inner ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = inner,
                enabled = enabled,
                singleLine = singleLine,
                visualTransformation = VisualTransformation.None,
                interactionSource = interaction,
                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                colors = colors,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = enabled, isError = false,
                        interactionSource = interaction, colors = colors,
                        shape = RoundedCornerShape(8.dp),
                    )
                },
            )
        },
    )
}

@Composable
internal expect fun rememberMobileTagCoverPicker(onPicked: (ByteArray?) -> Unit): (() -> Unit)?
