package io.music_assistant.client.ui.compose.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import io.music_assistant.client.api.Request
import io.music_assistant.client.data.MainDataSource
import io.music_assistant.client.data.model.client.items.AppMediaItem
import io.music_assistant.client.data.model.client.QueueOption
import io.music_assistant.client.data.model.client.items.Genre
import io.music_assistant.client.data.model.client.items.RecommendationFolder
import io.music_assistant.client.data.model.client.items.Track
import io.music_assistant.client.data.play.PlayDispatcher
import io.music_assistant.client.data.play.PlayMode
import io.music_assistant.client.data.play.PlayRequest
import io.music_assistant.client.data.repository.MediaItemRepository
import io.music_assistant.client.settings.SettingsRepository
import io.music_assistant.client.settings.SettingsRepository.FavoriteBrowseFolder
import io.music_assistant.client.utils.HasConnectionData
import io.music_assistant.client.ui.compose.common.DataState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import musicassistantclient.composeapp.generated.resources.Res
import musicassistantclient.composeapp.generated.resources.kor_folder_no_tracks
import musicassistantclient.composeapp.generated.resources.library_error
import org.jetbrains.compose.resources.getString

/**
 * Backs one level of the folder-style Browse screen. [path] is the server browse path for this
 * level (null = provider root); a folder's [AppMediaItem.uri] becomes the next level's path.
 * The server returns the full level in one shot, so folder ordering is local; no pagination.
 */
class BrowseViewModel(
    private val path: String?,
    private val playDispatcher: PlayDispatcher,
    private val mainDataSource: MainDataSource,
    private val mediaItemRepository: MediaItemRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<DataState<List<AppMediaItem>>>(DataState.Loading())
    val state = _state.asStateFlow()
    private val _folderPlayToasts = MutableSharedFlow<String>()
    val folderPlayToasts = _folderPlayToasts.asSharedFlow()
    private var folderOnlyPlayJob: Job? = null

    val isRoot = path == null
    val isFavorites = path == FAVORITE_FOLDERS_PATH

    val folderFavorites = combine(
        settings.favoriteBrowseFolders,
        mainDataSource.apiClient.sessionState,
    ) { stored, session ->
        val serverId = (session as? HasConnectionData)?.serverInfo?.serverId
        serverId to (serverId?.let { stored[it] }.orEmpty())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null to emptyList<FavoriteBrowseFolder>())

    fun toggleFavorite(folder: RecommendationFolder) {
        val serverId = (mainDataSource.apiClient.sessionState.value as? HasConnectionData)
            ?.serverInfo?.serverId ?: return
        val folderPath = folder.path ?: folder.uri ?: return
        if (folder.isParentLink || folderPath == FAVORITE_FOLDERS_PATH || folderPath.isBlank()) return
        settings.toggleFavoriteBrowseFolder(
            serverId,
            FavoriteBrowseFolder(folder.provider, folder.itemId, folderPath,
                folder.displayName, folder.uri, folder.isPlayable),
        )
    }

    init {
        if (!isFavorites) load()
    }

    fun load() {
        if (isFavorites) return
        viewModelScope.launch {
            _state.update { DataState.Loading() }
            // KOR convenience: from the Browse entry, skip the provider picker when a
            // single Filesystem source can be resolved from the live server response.
            // Never guess a provider ID or hard-code a server browse URI.
            val rootResult = mediaItemRepository.fetchMediaItems(Request.Browse.atPath(path))
            val rootItems = rootResult.getOrNull()
            val filesystemRoots = if (path == null) {
                rootItems.orEmpty().filterIsInstance<RecommendationFolder>()
                    .filter { folder ->
                        !folder.isParentLink &&
                            folder.displayName.startsWith("Filesystem", ignoreCase = true) &&
                            !folder.path.isNullOrBlank()
                    }
            } else {
                emptyList()
            }
            val result = if (filesystemRoots.size == 1) {
                val folderPath = requireNotNull(filesystemRoots.single().path)
                val filesystemResult = mediaItemRepository.fetchMediaItems(Request.Browse.atPath(folderPath))
                // If the source is unavailable, retain the ordinary provider list.
                if (filesystemResult.isSuccess) filesystemResult else rootResult
            } else {
                rootResult
            }
            result.getOrNull()
                ?.let { items ->
                    // Keep the provider picker unchanged; within folders, show subfolders first.
                    val sortedItems = if (path == null && result == rootResult) {
                        items
                    } else {
                        val folders = items.filterIsInstance<RecommendationFolder>()
                        folders.filter { it.isParentLink } +
                            folders.filterNot { it.isParentLink }
                                .sortedBy { it.displayName.lowercase() } +
                            items.filterNot { it is RecommendationFolder }
                    }
                    _state.update { DataState.Data(sortedItems) }
                }
                ?: run {
                    Logger.e("Error browsing path=$path:", result.exceptionOrNull())
                    _state.update { DataState.Error() }
                }
        }
    }

    // Browse only the selected level, then enqueue explicit track URIs; never enqueue a folder URI.
    fun playFolderOnly(folder: RecommendationFolder) {
        val folderPath = folder.path ?: folder.uri ?: return
        if (folder.isParentLink || folderPath.isBlank() || folderPath == FAVORITE_FOLDERS_PATH) return
        val queueId = mainDataSource.selectedPlayer?.queueOrPlayerId ?: return
        folderOnlyPlayJob?.cancel()
        folderOnlyPlayJob = viewModelScope.launch {
            val items = mediaItemRepository.fetchMediaItems(Request.Browse.atPath(folderPath))
                .getOrElse { failure ->
                    if (failure is CancellationException) throw failure
                    Logger.e("Error browsing folder for direct playback: $folderPath", failure)
                    _folderPlayToasts.emit(getString(Res.string.library_error))
                    return@launch
                }
            val media = items.filterIsInstance<Track>()
                .filter { it.isPlayable }
                .mapNotNull { it.mediaUri?.takeIf { uri -> uri.isNotBlank() } }
            if (media.isEmpty()) {
                _folderPlayToasts.emit(getString(Res.string.kor_folder_no_tracks))
                return@launch
            }
            playDispatcher.play(PlayRequest(queueId, media, QueueOption.REPLACE))
        }
    }

    // The loaded browse level already has the exact on-screen order, with no pagination.
    fun playFolderFromTrack(selected: Track) {
        if (isFavorites) return
        val player = mainDataSource.selectedPlayer ?: return
        val media = state.value.dataOrNull.orEmpty().filterIsInstance<Track>()
            .filter { it.isPlayable }
            .mapNotNull { it.mediaUri?.takeIf(String::isNotBlank) }
        val uri = selected.mediaUri ?: return
        if (uri !in media) return
        folderOnlyPlayJob?.cancel()
        playDispatcher.play(PlayRequest(
            queueOrPlayerId = player.queueOrPlayerId,
            media = media,
            option = QueueOption.REPLACE,
            folderStart = selected,
            disableAutoplay = player.queueInfo?.autoPlayEnabled == true,
        ))
    }

    // Mirrors ItemListViewModel.onPlayClick — play a browsed item on the selected player.
    fun onPlayClick(item: AppMediaItem, mode: PlayMode) {
        folderOnlyPlayJob?.cancel()
        val queueId = mainDataSource.selectedPlayer?.queueOrPlayerId ?: return
        item.mediaUri?.let { mediaUri ->
            Logger.withTag("PlayDispatch")
                .i { "BrowseViewModel: uri=$mediaUri mode=$mode queue=$queueId" }
            playDispatcher.play(
                PlayRequest(
                    queueOrPlayerId = queueId,
                    media = listOf(mediaUri),
                    option = mode.option,
                    endlessMixMode = mode.endlessMix && item !is Genre,
                    shuffle = mode.shuffle,
                    startFromBeginning = mode.startFromBeginning,
                ),
            )
        }
    }
}

internal const val FAVORITE_FOLDERS_PATH = "kor-local://favorite-folders"
