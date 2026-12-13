package app.verbatim.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** Invoked when the user starts playback; MainActivity requests POST_NOTIFICATIONS the first time. */
val LocalRequestNotificationPermission = staticCompositionLocalOf<() -> Unit> { {} }
