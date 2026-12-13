package app.verbatim.ui.player

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.verbatim.playback.PlayerState
import app.verbatim.playback.SleepTimerState
import app.verbatim.ui.LocalRequestNotificationPermission
import app.verbatim.ui.components.BookCover
import app.verbatim.ui.components.formatDuration
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private data class CoverKey(val id: String, val coverPath: String?, val title: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sleepState by viewModel.sleepState.collectAsStateWithLifecycle()
    val chapterSeek by viewModel.chapterSeekBar.collectAsStateWithLifecycle()
    val accentTarget by viewModel.accent.collectAsStateWithLifecycle()
    val requestNotifications = LocalRequestNotificationPermission.current

    val hasBook = state.book != null
    LaunchedEffect(hasBook) {
        if (!hasBook) {
            // Small grace period: the book may still be loading right after tapping it.
            delay(1_000)
            onBack()
        }
    }
    val book = state.book ?: return

    val surface = MaterialTheme.colorScheme.surface
    val accent by animateColorAsState(
        targetValue = accentTarget?.readableOn(surface) ?: MaterialTheme.colorScheme.primary,
        animationSpec = tween(600),
        label = "accent",
    )
    val onAccent = if (accent.luminance() > 0.5f) Color.Black else Color.White

    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }

    val actions = PlayerActions(
        onTogglePlay = {
            if (!state.isPlaying) requestNotifications()
            viewModel.togglePlayPause()
        },
        onSkip = viewModel::skipBy,
        onPrevChapter = viewModel::previousChapter,
        onNextChapter = viewModel::nextChapter,
        onSeek = viewModel::seekTo,
        onToggleSeekMode = { viewModel.setChapterSeekBar(!chapterSeek) },
        onSpeed = { showSpeed = true },
        onSleep = { showSleep = true },
        onChapters = { showChapters = true },
    )

    Scaffold(
        containerColor = Color.Transparent,
        // A transparent container has no matching content color, so text would default to black.
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Collapse player", modifier = Modifier.size(32.dp))
                    }
                },
                actions = {
                    IconButton(onClick = actions.onChapters) {
                        Icon(Icons.AutoMirrored.Rounded.List, contentDescription = "Chapters")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
        modifier = Modifier
            .background(surface)
            .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.32f), accent.copy(alpha = 0.04f)))),
    ) { padding ->
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val landscape = maxWidth > maxHeight
            val coverKey = CoverKey(book.id, book.coverPath, book.title)
            if (landscape) {
                val coverSize = minOf(maxHeight - 16.dp, maxWidth * 0.4f, 360.dp)
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(coverKey, coverSize)
                    Column(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Controls(state, sleepState, chapterSeek, accent, onAccent, actions)
                    }
                }
            } else {
                val coverSize = minOf(maxWidth - 48.dp, 360.dp, maxHeight * 0.4f)
                Column(
                    Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(8.dp))
                    Cover(coverKey, coverSize)
                    Spacer(Modifier.height(24.dp))
                    Controls(state, sleepState, chapterSeek, accent, onAccent, actions)
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    if (showSpeed) {
        SpeedSheet(
            initial = state.speed,
            onSpeedChange = viewModel::setSpeed,
            onDismiss = { showSpeed = false },
        )
    }
    if (showSleep) {
        SleepSheet(
            active = sleepState != SleepTimerState.Off,
            chapterEndMs = state.currentChapter?.endMs,
            onMinutes = { viewModel.startSleepTimer(it); showSleep = false },
            onEndOfChapter = { viewModel.sleepAtEndOfChapter(it); showSleep = false },
            onCancel = { viewModel.cancelSleepTimer(); showSleep = false },
            onDismiss = { showSleep = false },
        )
    }
    if (showChapters) {
        ChaptersSheet(
            chapters = state.timeline?.chapters.orEmpty(),
            currentIndex = state.currentChapter?.index,
            accent = accent,
            onSelect = { viewModel.seekTo(it.startMs); showChapters = false },
            onDismiss = { showChapters = false },
        )
    }
}

private class PlayerActions(
    val onTogglePlay: () -> Unit,
    val onSkip: (Long) -> Unit,
    val onPrevChapter: () -> Unit,
    val onNextChapter: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onToggleSeekMode: () -> Unit,
    val onSpeed: () -> Unit,
    val onSleep: () -> Unit,
    val onChapters: () -> Unit,
)

@Composable
private fun Cover(key: CoverKey, size: Dp) {
    Crossfade(targetState = key, animationSpec = tween(400), label = "cover") { k ->
        BookCover(
            title = k.title,
            coverPath = k.coverPath,
            modifier = Modifier
                .size(size)
                .shadow(16.dp, RoundedCornerShape(20.dp)),
            cornerRadius = 20.dp,
        )
    }
}

/** Title block, seek bar, transport controls and bottom actions. */
@Composable
private fun Controls(
    state: PlayerState,
    sleepState: SleepTimerState,
    chapterSeek: Boolean,
    accent: Color,
    onAccent: Color,
    actions: PlayerActions,
) {
    val book = state.book ?: return
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text(
            book.title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!book.author.isNullOrBlank()) {
            Text(
                book.author,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))
        AnimatedContent(
            targetState = state.currentChapter?.title.orEmpty(),
            transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) },
            label = "chapterTitle",
        ) { title ->
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = accent,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(16.dp))
        SeekSection(state, chapterSeek, accent, actions)
        Spacer(Modifier.height(8.dp))
        TransportControls(state.isPlaying, accent, onAccent, actions)
        Spacer(Modifier.height(16.dp))
        BottomActions(state.speed, sleepState, actions)
    }
}

@Composable
private fun SeekSection(state: PlayerState, chapterSeek: Boolean, accent: Color, actions: PlayerActions) {
    val chapter = if (chapterSeek) state.currentChapter else null
    val start = chapter?.startMs ?: 0L
    val end = chapter?.endMs ?: state.durationMs
    val total = (end - start).coerceAtLeast(1L)
    val position = (state.positionMs - start).coerceIn(0L, total)
    var dragValue by remember { mutableFloatStateOf(-1f) }
    val dragging = dragValue >= 0f
    val shown = if (dragging) dragValue.toLong() else position

    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = if (dragging) dragValue else position.toFloat(),
            onValueChange = { dragValue = it },
            onValueChangeFinished = {
                if (dragging) actions.onSeek(start + dragValue.toLong())
                dragValue = -1f
            },
            valueRange = 0f..total.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = accent.copy(alpha = 0.24f),
            ),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                formatDuration(shown),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
            AssistChip(
                onClick = actions.onToggleSeekMode,
                label = { Text(if (chapterSeek) "Chapter" else "Book", style = MaterialTheme.typography.labelMedium) },
            )
            Text(
                "-" + formatDuration(total - shown),
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TransportControls(isPlaying: Boolean, accent: Color, onAccent: Color, actions: PlayerActions) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            IconButton(onClick = actions.onPrevChapter, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous chapter", modifier = Modifier.size(36.dp))
            }
            FilledIconButton(
                onClick = actions.onTogglePlay,
                modifier = Modifier.size(80.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = accent, contentColor = onAccent),
            ) {
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = {
                        (fadeIn(tween(150)) + scaleIn(initialScale = 0.7f)) togetherWith
                            (fadeOut(tween(100)) + scaleOut(targetScale = 0.7f))
                    },
                    label = "playPause",
                ) { playing ->
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        modifier = Modifier.size(44.dp),
                    )
                }
            }
            IconButton(onClick = actions.onNextChapter, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next chapter", modifier = Modifier.size(36.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SkipButton(Icons.Rounded.FastRewind, "1m", false, "Back 1 minute") { actions.onSkip(-60_000) }
            SkipButton(Icons.Rounded.Replay, "15", false, "Back 15 seconds") { actions.onSkip(-15_000) }
            SkipButton(Icons.Rounded.Replay, "15", true, "Forward 15 seconds") { actions.onSkip(15_000) }
            SkipButton(Icons.Rounded.FastForward, "1m", false, "Forward 1 minute") { actions.onSkip(60_000) }
        }
    }
}

@Composable
private fun SkipButton(
    icon: ImageVector,
    label: String,
    mirrored: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(width = 64.dp, height = 56.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                icon,
                contentDescription = description,
                modifier = Modifier
                    .size(28.dp)
                    .then(if (mirrored) Modifier.scale(scaleX = -1f, scaleY = 1f) else Modifier),
            )
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun BottomActions(speed: Float, sleepState: SleepTimerState, actions: PlayerActions) {
    val now by produceState(SystemClock.elapsedRealtime(), sleepState) {
        if (sleepState is SleepTimerState.Countdown) {
            while (true) {
                value = SystemClock.elapsedRealtime()
                delay(1_000)
            }
        }
    }
    val sleepLabel = when (sleepState) {
        SleepTimerState.Off -> "Sleep"
        is SleepTimerState.Countdown -> formatDuration((sleepState.endsAtElapsedMs - now).coerceAtLeast(0))
        is SleepTimerState.EndOfChapter -> "End of ch."
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        BottomAction(Modifier.weight(1f), Icons.Rounded.Speed, "%.1f×".format(speed), false, actions.onSpeed)
        BottomAction(Modifier.weight(1f), Icons.Rounded.Bedtime, sleepLabel, sleepState != SleepTimerState.Off, actions.onSleep)
        BottomAction(Modifier.weight(1f), Icons.AutoMirrored.Rounded.List, "Chapters", false, actions.onChapters)
    }
}

@Composable
private fun BottomAction(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
    }
}

private fun roundSpeed(v: Float): Float = ((v * 10f).roundToInt() / 10f).coerceIn(0.5f, 3f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedSheet(initial: Float, onSpeedChange: (Float) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableFloatStateOf(roundSpeed(initial)) }
    val apply = { v: Float ->
        val r = roundSpeed(v)
        if (r != value) {
            value = r
            onSpeedChange(r)
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Playback speed", style = MaterialTheme.typography.titleMedium)
            Text(
                "%.1f×".format(value),
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { apply(value - 0.1f) }) {
                    Icon(Icons.Rounded.Remove, contentDescription = "Slower")
                }
                Slider(
                    value = value,
                    onValueChange = { apply(it) },
                    valueRange = 0.5f..3f,
                    steps = 24,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                )
                FilledTonalIconButton(onClick = { apply(value + 0.1f) }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Faster")
                }
            }
            Spacer(Modifier.height(8.dp))
            listOf(listOf(0.8f, 1.0f, 1.2f), listOf(1.5f, 1.8f, 2.0f)).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { preset ->
                        FilterChip(
                            selected = value == preset,
                            onClick = { apply(preset) },
                            label = { Text("%.1f×".format(preset)) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepSheet(
    active: Boolean,
    chapterEndMs: Long?,
    onMinutes: (Int) -> Unit,
    onEndOfChapter: (Long) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Sleep timer", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            listOf(listOf(5, 10, 15), listOf(30, 45, 60)).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { minutes ->
                        FilledTonalButton(onClick = { onMinutes(minutes) }, modifier = Modifier.weight(1f)) {
                            Text("$minutes min", maxLines = 1)
                        }
                    }
                }
            }
            FilledTonalButton(
                onClick = { chapterEndMs?.let(onEndOfChapter) },
                enabled = chapterEndMs != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("End of chapter")
            }
            if (active) {
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                    Text("Turn off")
                }
            }
        }
    }
}

/** Lightens (on dark backgrounds) or darkens a cover-derived accent until it has at least 3:1 contrast. */
private fun Color.readableOn(background: Color): Color {
    val bg = background.toArgb()
    val towards = if (background.luminance() < 0.5f) android.graphics.Color.WHITE else android.graphics.Color.BLACK
    var c = toArgb()
    var step = 0
    while (ColorUtils.calculateContrast(c, bg) < 3.0 && step < 10) {
        c = ColorUtils.blendARGB(c, towards, 0.15f)
        step++
    }
    return Color(c)
}
