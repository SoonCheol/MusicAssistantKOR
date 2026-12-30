package io.music_assistant.client.ui.compose.common.items

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.music_assistant.client.data.model.client.QueueOption
import org.jetbrains.compose.resources.StringResource
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import io.music_assistant.client.data.model.client.ClickContext
import io.music_assistant.client.ui.compose.common.OverflowMenuOption
import musicassistantclient.composeapp.generated.resources.Res
import musicassistantclient.composeapp.generated.resources.menu_default_label
import musicassistantclient.composeapp.generated.resources.kor_menu_playback
import musicassistantclient.composeapp.generated.resources.kor_menu_queue
import musicassistantclient.composeapp.generated.resources.kor_menu_management
import musicassistantclient.composeapp.generated.resources.kor_menu_navigation
import musicassistantclient.composeapp.generated.resources.kor_play_this_track
import org.jetbrains.compose.resources.stringResource

/**
 * Renders [actions] as [DropdownMenuItem]s, inserting a single [HorizontalDivider]
 * between the trailing [ItemAction.Kind.PLAYBACK] entry and the first
 * [ItemAction.Kind.OTHER] entry. No divider if either group is empty.
 *
 * Must be called inside a Material 3 menu container (e.g. `DropdownMenu { ... }`).
 */
@Composable
fun ItemActionMenuItems(
    clickContext: ClickContext?,
    actions: List<ItemAction>,
    defaultAction: ItemAction? = null,
    onAction: (ItemAction) -> Unit,
) {
    val lastPlayback = actions.indexOfLast { it.kind == ItemAction.Kind.PLAYBACK }
    val firstOther = actions.indexOfFirst { it.kind == ItemAction.Kind.OTHER }
    val dividerAfter = if (lastPlayback in 0 until firstOther) lastPlayback else -1

    actions.forEachIndexed { index, action ->
        val title = stringResource(action.title(clickContext))
        DropdownMenuItem(
            text = {
                when (action) {
                    defaultAction -> {
                        Column {
                            Text(title)
                            Text(
                                text = stringResource(Res.string.menu_default_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    else -> {
                        Text(title)
                    }
                }
            },
            onClick = { onAction(action) },
            leadingIcon = {
                Icon(imageVector = action.icon(clickContext), contentDescription = title)
            },
        )
        if (index == dividerAfter) HorizontalDivider()
    }
}

@Composable
fun ItemAction.toOverflowOption(clickContext: ClickContext?, onAction: (ItemAction) -> Unit): OverflowMenuOption {
    val action = this
    return OverflowMenuOption(
        title = stringResource(title(clickContext)),
        icon = icon(clickContext),
        onClick = { onAction(action) },
    )
}

/** Long-press-only sections; retain the shared action handlers and default marker. */
@Composable
internal fun GroupedItemActionMenuItems(
    clickContext: ClickContext?,
    actions: List<ItemAction>,
    defaultAction: ItemAction? = null,
    trackSpecific: Boolean = false,
    playbackExtra: (@Composable () -> Unit)? = null,
    managementExtra: (@Composable () -> Unit)? = null,
    navigationExtra: (@Composable () -> Unit)? = null,
    onAction: (ItemAction) -> Unit,
) {
    val immediate = ItemAction.Play(QueueOption.REPLACE)
    val queue = actions.filter { it is ItemAction.Play && it.queueOption != QueueOption.REPLACE }
    val playback = actions.filter { it.kind == ItemAction.Kind.PLAYBACK && it !in queue }
    val management = actions.filter { it.kind == ItemAction.Kind.OTHER }
    val destructive = management.filter {
        it == ItemAction.RemoveFromLibrary || it == ItemAction.RemoveFromPlaylist
    }
    val prominent = management.filter {
        it == ItemAction.Favorite || it == ItemAction.Unfavorite || it == ItemAction.AddToPlaylist
    }
    val other = management.filter { it !in prominent && it !in destructive }
    val hasPlayback = playback.isNotEmpty() || playbackExtra != null
    val hasManagement = management.isNotEmpty() || managementExtra != null

    @Composable
    fun section(label: StringResource, divider: Boolean) {
        if (divider) HorizontalDivider()
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 7.dp, bottom = 3.dp),
        )
    }

    @Composable
    fun entry(action: ItemAction) {
        val title = stringResource(
            if (trackSpecific && action == immediate) Res.string.kor_play_this_track
            else action.title(clickContext),
        )
        DropdownMenuItem(
            modifier = Modifier.height(if (action == defaultAction) 48.dp else 44.dp),
            text = {
                Column {
                    Text(title)
                    if (action == defaultAction) Text(
                        stringResource(Res.string.menu_default_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            leadingIcon = { Icon(action.icon(clickContext), contentDescription = null) },
            onClick = { onAction(action) },
        )
    }

    if (hasPlayback) {
        section(Res.string.kor_menu_playback, false)
        if (immediate in playback) entry(immediate)
        playbackExtra?.invoke()
        playback.filterNot { it == immediate }.forEach { entry(it) }
    }
    if (queue.isNotEmpty()) {
        section(Res.string.kor_menu_queue, hasPlayback)
        queue.sortedBy { (it as ItemAction.Play).queueOption.ordinal }.forEach { entry(it) }
    }
    if (hasManagement) {
        section(Res.string.kor_menu_management, hasPlayback || queue.isNotEmpty())
        prominent.forEach { entry(it) }
        managementExtra?.invoke()
        other.forEach { entry(it) }
        destructive.forEach { entry(it) }
    }
    if (navigationExtra != null) {
        section(Res.string.kor_menu_navigation, hasPlayback || queue.isNotEmpty() || hasManagement)
        navigationExtra()
    }
}
