package com.cinemind.feature.editor.timeline.autocut

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cinemind.core.common.CineMindLogger
import com.cinemind.core.domain.audio.MusicSettings
import com.cinemind.core.domain.editing.AutoCut
import com.cinemind.core.domain.editing.CutPace
import com.cinemind.core.domain.editing.CutSource
import com.cinemind.core.domain.model.MediaAsset
import com.cinemind.core.domain.repository.ProjectRepository
import com.cinemind.core.ui.components.GlassCard
import com.cinemind.core.ui.components.GradientButton
import com.cinemind.core.ui.components.Pill
import com.cinemind.core.ui.components.SectionHeader
import com.cinemind.core.ui.theme.CineMind
import com.cinemind.core.ui.theme.Spacing
import com.cinemind.feature.editor.timeline.audio.AudioAnalysis
import com.cinemind.feature.media.importer.MediaImporter
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class AutoCutUi(
    val clips: List<MediaAsset> = emptyList(),
    val song: MediaAsset? = null,
    val pace: CutPace = CutPace.NORMAL,
    /** Longest video to make, in seconds (0 = the whole song, up to a minute). */
    val maxSeconds: Int = 30,
    val busy: String? = null,
    val progress: Float = 0f,
    val message: String? = null,
    val createdProjectId: String? = null,
)

/**
 * AutoCut: pick clips and a song; CineMind finds the beats and cuts the clips so every cut lands
 * on one, then opens the result in the editor (everything stays editable).
 */
@HiltViewModel
class AutoCutViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val importer: MediaImporter,
    private val projects: ProjectRepository,
) : ViewModel() {

    private val analysis = AudioAnalysis(context)
    private val _ui = MutableStateFlow(AutoCutUi())
    val ui: StateFlow<AutoCutUi> = _ui.asStateFlow()

    fun addClips(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = "Adding clips", message = null) }
            val added = uris.mapNotNull { u ->
                runCatching { importer.import(u) }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.takeIf { it.isVideo || it.isImage }
            }
            _ui.update { it.copy(clips = it.clips + added, busy = null, message = if (added.size < uris.size) "Some files couldn't be read" else null) }
        }
    }

    fun removeClip(index: Int) = _ui.update { s -> s.copy(clips = s.clips.filterIndexed { i, _ -> i != index }) }

    fun setSong(uri: Uri) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = "Adding the song", message = null) }
            val a = runCatching { importer.import(uri) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            if (a == null || !a.isAudioFile) {
                _ui.update { it.copy(busy = null, message = "That file can't be used as the song") }
            } else {
                _ui.update { it.copy(song = a, busy = null) }
            }
        }
    }

    fun setPace(p: CutPace) = _ui.update { it.copy(pace = p) }
    fun setLength(seconds: Int) = _ui.update { it.copy(maxSeconds = seconds) }
    fun consumed() = _ui.update { it.copy(createdProjectId = null) }

    fun make() {
        val s = _ui.value
        val song = s.song ?: return
        if (s.clips.isEmpty() || s.busy != null) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = "Listening for the beat", progress = 0.2f, message = null) }
            try {
                val beats = analysis.beats(song)
                val bpm: Float
                val beatTimes: List<Long>
                if (beats == null || beats.beatsUs.size < 4) {
                    // No clear pulse: cut on a steady 120 BPM grid from the start.
                    bpm = 120f
                    beatTimes = (0 until 240).map { it * 500_000L }
                    _ui.update { it.copy(message = "No clear beat in this song, so the cuts follow a steady rhythm.") }
                } else {
                    bpm = beats.bpm
                    beatTimes = beats.beatsUs
                }
                _ui.update { it.copy(busy = "Cutting to the beat", progress = 0.6f) }
                val maxUs = if (s.maxSeconds > 0) s.maxSeconds * 1_000_000L else AutoCut.MAX_LENGTH_US
                val cuts = AutoCut.cutTimes(beatTimes, bpm, s.pace, song.durationUs, maxUs)
                val plan = AutoCut.plan(s.clips.map { CutSource(it.durationUs, it.isVideo) }, cuts, beatTimes.minOrNull() ?: 0L)
                if (plan.shots.isEmpty()) {
                    _ui.update { it.copy(busy = null, message = "The clips are too short for this song's beat. Try a slower pace or longer clips.") }
                    return@launch
                }
                val name = "AutoCut " + SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date())
                val id = projects.createProjectWithTimeline(AutoCut.timeline(name, s.clips, plan))
                projects.saveMusic(id, MusicSettings(assetId = song.id, startOffsetUs = plan.musicStartUs, volume = 1f, fadeInMs = 0, fadeOutMs = 800))
                _ui.update { it.copy(busy = null, progress = 1f, createdProjectId = id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CineMindLogger.e(e, "AutoCut failed")
                _ui.update { it.copy(busy = null, message = e.message ?: "AutoCut didn't work with these files") }
            }
        }
    }
}

@Composable
fun AutoCutScreen(onProjectCreated: (String) -> Unit, viewModel: AutoCutViewModel = hiltViewModel()) {
    val c = CineMind.colors
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    LaunchedEffect(ui.createdProjectId) {
        ui.createdProjectId?.let {
            viewModel.consumed()
            onProjectCreated(it)
        }
    }
    val clipPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)) { viewModel.addClips(it) }
    val songPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::setSong) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xl)) {
        Text(
            "Pick your clips and a song. AutoCut finds the beat and cuts every shot on it. You can change anything afterwards.",
            style = MaterialTheme.typography.bodyMedium,
            color = c.textSecondary,
            modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.s),
        )

        SectionHeader("1. Clips", hint = "Used in the order you pick them")
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)) {
            if (ui.clips.isEmpty()) {
                Text("No clips yet", style = MaterialTheme.typography.bodySmall, color = c.textTertiary)
            } else {
                Text("${ui.clips.size} clip${if (ui.clips.size == 1) "" else "s"}: " + ui.clips.joinToString(", ") { it.displayName }, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 3)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), modifier = Modifier.padding(top = Spacing.s)) {
                OutlinedButton(onClick = { clipPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }) {
                    androidx.compose.material3.Icon(Icons.Default.AddPhotoAlternate, contentDescription = null)
                    Text("  Add clips")
                }
                if (ui.clips.isNotEmpty()) {
                    androidx.compose.material3.TextButton(onClick = { viewModel.removeClip(ui.clips.lastIndex) }) { Text("Remove last", color = c.textSecondary) }
                }
            }
        }

        SectionHeader("2. Song", hint = "A song from your phone; its beat sets the cuts")
        GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)) {
            Text(ui.song?.displayName ?: "No song yet", style = MaterialTheme.typography.bodySmall, color = if (ui.song == null) c.textTertiary else c.textPrimary)
            OutlinedButton(onClick = { songPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.padding(top = Spacing.s)) {
                androidx.compose.material3.Icon(Icons.Default.MusicNote, contentDescription = null)
                Text(if (ui.song == null) "  Pick a song" else "  Change song")
            }
        }

        SectionHeader("3. Pace", hint = ui.pace.hint)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter)) {
            CutPace.entries.forEach { p -> Pill(text = p.label, selected = ui.pace == p, onClick = { viewModel.setPace(p) }) }
        }

        SectionHeader("4. Length")
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter)) {
            listOf(15 to "15 s", 30 to "30 s", 60 to "1 min", 0 to "Whole song").forEach { (sec, label) ->
                Pill(text = label, selected = ui.maxSeconds == sec, onClick = { viewModel.setLength(sec) })
            }
        }

        Spacer(Modifier.height(Spacing.l))
        ui.busy?.let {
            Text(it, style = MaterialTheme.typography.labelLarge, color = c.textSecondary, modifier = Modifier.padding(horizontal = Spacing.gutter))
            LinearProgressIndicator(progress = { ui.progress }, color = c.accent, trackColor = c.surfaceSunken, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.xs))
        }
        ui.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = c.warning, modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.xs))
        }
        GradientButton(
            text = "Make AutoCut",
            onClick = viewModel::make,
            icon = Icons.Default.Bolt,
            enabled = ui.clips.isNotEmpty() && ui.song != null && ui.busy == null,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter),
        )
    }
}
