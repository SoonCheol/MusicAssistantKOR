package io.music_assistant.client.ui.compose.common.items

import androidx.compose.runtime.Composable

// KOR targets Android. Keep iOS compilation and tag viewing intact; no iOS picker yet.
@Composable
internal actual fun rememberMobileTagCoverPicker(onPicked: (ByteArray?) -> Unit): (() -> Unit)? = null
