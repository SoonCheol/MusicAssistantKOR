package io.music_assistant.client.ui.compose.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.music_assistant.client.data.model.client.ClickContext
import io.music_assistant.client.data.model.client.items.AppMediaItem
import io.music_assistant.client.data.model.client.items.RecommendationFolder
import io.music_assistant.client.settings.ViewMode
import io.music_assistant.client.ui.compose.common.DataState
import io.music_assistant.client.ui.compose.common.ToastHost
import io.music_assistant.client.ui.compose.common.items.FolderTitleWithMenu
import io.music_assistant.client.ui.compose.common.items.FolderFavoriteActions
import io.music_assistant.client.ui.compose.common.items.LocalFolderFavoriteActions
import io.music_assistant.client.ui.compose.common.items.LocalPlayFolderOnly
import io.music_assistant.client.ui.compose.common.items.LocalPlayFolderFromTrack
import io.music_assistant.client.ui.compose.common.items.ProvideClickActions
import io.music_assistant.client.ui.compose.common.rememberToastState
import io.music_assistant.client.ui.compose.common.viewmodel.ActionsViewModel
import io.music_assistant.client.ui.compose.nav.TopBarLayout
import musicassistantclient.composeapp.generated.resources.Res
import musicassistantclient.composeapp.generated.resources.common_back
import musicassistantclient.composeapp.generated.resources.kor_favorite_folders
import musicassistantclient.composeapp.generated.resources.library_empty
import musicassistantclient.composeapp.generated.resources.library_error
import musicassistantclient.composeapp.generated.resources.nav_browse
import org.jetbrains.compose.resources.stringResource

/**
 * Folder-style browser for one level of the server's `music/browse` tree. Folders drill down
 * (handled by [onNavigateClick] at the call site); playable/openable items reuse the shared
 * library item cards via [AdaptiveMediaGrid].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    browseViewModel: BrowseViewModel,
    title: String?,
    currentFolder: RecommendationFolder?,
    contentPadding: PaddingValues,
    actionsViewModel: ActionsViewModel,
    onNavigateClick: (AppMediaItem) -> Unit,
    onBack: () -> Unit,
) {
    val toastState = rememberToastState()
    LaunchedEffect(Unit) {
        actionsViewModel.toasts.collect { toastState.showToast(it) }
    }

    LaunchedEffect(browseViewModel) {
        browseViewModel.folderPlayToasts.collect { toastState.showToast(it) }
    }

    val dataState by browseViewModel.state.collectAsStateWithLifecycle()
    val favoritesState by browseViewModel.folderFavorites.collectAsStateWithLifecycle()
    val (serverId, favorites) = favoritesState
    val favoriteActions = if (serverId != null) FolderFavoriteActions(
        canFavorite = { folder ->
            val path = folder.path ?: folder.uri
            !folder.isParentLink && !path.isNullOrBlank() && path != FAVORITE_FOLDERS_PATH
        },
        isFavorite = { folder ->
            favorites.any { it.provider == folder.provider && it.path == (folder.path ?: folder.uri) }
        },
        toggle = browseViewModel::toggleFavorite,
    ) else null
    val favoriteItems = favorites.sortedBy { it.name.lowercase() }.map {
        RecommendationFolder(
            itemId = it.itemId,
            provider = it.provider,
            name = it.name,
            uri = it.uri,
            images = emptyMap(),
            path = it.path,
            isPlayable = it.isPlayable,
        )
    }
    val visibleState: DataState<List<AppMediaItem>> =
        if (browseViewModel.isFavorites) DataState.Data(favoriteItems) else dataState
    val favoritesLabel = stringResource(Res.string.kor_favorite_folders)

    CompositionLocalProvider(
        LocalFolderFavoriteActions provides favoriteActions,
        LocalPlayFolderOnly provides browseViewModel::playFolderOnly,
        LocalPlayFolderFromTrack provides (if (browseViewModel.isFavorites) null else browseViewModel::playFolderFromTrack),
    ) {
        TopBarLayout(
            topBar = {
                TopAppBar(
                    title = {
                        if (currentFolder != null) {
                            ProvideClickActions(ClickContext.BROWSE) {
                                FolderTitleWithMenu(
                                    item = currentFolder,
                                    onPlayOption = browseViewModel::onPlayClick,
                                    libraryActions = actionsViewModel,
                                )
                            }
                        } else {
                            Text(title ?: stringResource(Res.string.nav_browse))
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.common_back),
                            )
                        }
                    },
                )
            },
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                ProvideClickActions(ClickContext.BROWSE) {
                    when (val state = visibleState) {
                        is DataState.Loading -> CenteredContent { CircularProgressIndicator() }

                        is DataState.Error -> CenteredMessage(
                            text = stringResource(Res.string.library_error),
                            color = MaterialTheme.colorScheme.error,
                        )

                        is DataState.NoData -> CenteredMessage(stringResource(Res.string.library_empty))

                        is DataState.Data,
                        is DataState.Stale,
                        -> {
                            val items = if (browseViewModel.isRoot) {
                                listOf(RecommendationFolder(
                                    itemId = FAVORITE_FOLDERS_PATH,
                                    provider = "kor-local",
                                    name = favoritesLabel,
                                    uri = null,
                                    images = emptyMap(),
                                    path = FAVORITE_FOLDERS_PATH,
                                )) + state.dataOrNull.orEmpty()
                            } else state.dataOrNull.orEmpty()
                            if (items.isEmpty()) {
                                CenteredMessage(stringResource(Res.string.library_empty))
                            } else {
                                AdaptiveMediaGrid(
                                    modifier = Modifier.fillMaxSize(),
                                    items = items,
                                    isLoadingMore = false,
                                    hasMore = false,
                                    viewMode = ViewMode.LIST,
                                    onNavigateClick = onNavigateClick,
                                    onPlayClick = browseViewModel::onPlayClick,
                                    playlistActions = actionsViewModel,
                                    libraryActions = actionsViewModel,
                                    progressActions = actionsViewModel,
                                    contentPadding = contentPadding,
                                )
                            }
                        }
                    }
                }

                ToastHost(
                    toastState = toastState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 48.dp),
                )
            }
        }
    }
}

@Composable
private fun CenteredContent(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun CenteredMessage(
    text: String,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    CenteredContent {
        Text(text = text, style = MaterialTheme.typography.titleMedium, color = color)
    }
}
