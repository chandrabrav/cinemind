package com.cinemind.feature.editor.timeline.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cinemind.core.domain.editing.ClipLimits
import com.cinemind.core.domain.editing.TimelineEditing
import com.cinemind.core.domain.model.Clip
import com.cinemind.core.ui.components.AppBackground
import com.cinemind.core.ui.theme.CineMindTheme
import com.cinemind.core.ui.theme.LightCineMindColors
import com.cinemind.feature.editor.timeline.preview.PreviewClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Timeline zoom gestures on the emulator: pinch and buttons change zoom, never the edit. */
@RunWith(AndroidJUnit4::class)
class TimelineGestureTest {

    @get:Rule
    val compose = createComposeRule()

    private val clips = TimelineEditing.relayout(
        listOf(
            Clip(id = "1", trackId = "t", assetId = "a", timelineInUs = 0, timelineOutUs = 0, sourceInUs = 0, sourceOutUs = 3_000_000),
            Clip(id = "2", trackId = "t", assetId = "a", timelineInUs = 0, timelineOutUs = 0, sourceInUs = 0, sourceOutUs = 3_000_000),
        ),
    ).map { PreviewClip(it, asset = null) }

    private var trims = 0
    private var seeks = 0
    private val moves = mutableListOf<Pair<String, Int>>()

    private fun show(layers: List<com.cinemind.core.domain.text.LayerEntry> = emptyList(), texts: List<com.cinemind.core.domain.text.TextLayer> = emptyList()) {
        compose.setContent {
            CineMindTheme(colors = LightCineMindColors) {
                AppBackground {
                    MultiTrackTimeline(
                        clips = clips,
                        music = null,
                        totalUs = 6_000_000,
                        positionUs = 1_000_000,
                        isPlaying = false,
                        selectedClipId = "1",
                        limitsFor = { ClipLimits(sourceDurationUs = 10_000_000, isStill = false) },
                        onSeek = { seeks++ },
                        onClipTap = {},
                        onTrim = { _, _ -> trims++ },
                        onMusicTap = {},
                        modifier = Modifier.fillMaxWidth(),
                        fps = 30,
                        texts = texts,
                        layers = layers,
                        onLayerMove = { key, steps -> moves += key to steps },
                    )
                }
            }
        }
    }

    private fun clipWidth(): Float =
        compose.onNodeWithContentDescription("Clip 1", substring = true).getUnclippedBoundsInRoot().width.value

    @Test
    fun pinchOutZoomsInWithoutTrimming() {
        show()
        val before = clipWidth()
        compose.onNodeWithContentDescription("Timeline. Pinch", substring = true).performTouchInput {
            pinch(
                start0 = Offset(centerX - 20f, centerY), end0 = Offset(centerX - 200f, centerY),
                start1 = Offset(centerX + 20f, centerY), end1 = Offset(centerX + 200f, centerY),
                durationMillis = 400,
            )
        }
        compose.waitForIdle()
        val after = clipWidth()
        assertTrue("pinch out widens clips ($before → $after)", after > before * 1.5f)
        assertEquals("a pinch never trims", 0, trims)
    }

    @Test
    fun fitFramesTheSelectedClip() {
        show()
        // A clip is selected, so "fit" frames that clip: it fills most of the width.
        compose.onNodeWithContentDescription("Zoom to selected clip").performClick()
        compose.waitForIdle()
        val root = compose.onNodeWithContentDescription("Timeline. Pinch", substring = true).getUnclippedBoundsInRoot().width.value
        assertTrue("selected clip fills the view (${clipWidth()} of $root)", clipWidth() > root * 0.7f)
        assertEquals(0, trims)
    }

    @Test
    fun newProjectShowsTapToAddLanes() {
        show()
        // Empty lanes invite adding music, text and an overlay; each lane has its icon at the left.
        compose.onNodeWithText("Tap to add music").assertExists()
        compose.onNodeWithText("Tap to add text or stickers").assertExists()
        compose.onNodeWithText("Tap to add sticker photo or video overlay").assertExists()
        compose.onNodeWithContentDescription("Add or change music").assertExists()
        compose.onNodeWithContentDescription("Add clips").assertExists()
        listOf("Record a voiceover", "Add a sound effect", "Captions").forEach {
            compose.onNodeWithContentDescription(it).assertDoesNotExist()
        }
        // Music sits above the video.
        assertTrue(
            compose.onNodeWithContentDescription("Add or change music").getUnclippedBoundsInRoot().top <
                compose.onNodeWithContentDescription("Add clips").getUnclippedBoundsInRoot().top,
        )
    }

    @Test
    fun titlesGetTheirOwnLanesAndDragUpChangesTheOrder() {
        val a = com.cinemind.core.domain.text.TextLayer(id = "a", projectId = "p", startUs = 0, endUs = 2_000_000, text = "Back", lane = 0)
        val b = com.cinemind.core.domain.text.TextLayer(id = "b", projectId = "p", startUs = 0, endUs = 2_000_000, text = "Front", lane = 1)
        val layers = com.cinemind.core.domain.text.LayerStack.entries(listOf(a, b), com.cinemind.core.domain.text.LayerOrder(), false, false)
            .filter { it != com.cinemind.core.domain.text.LayerEntry.MainVideo }
        show(layers, listOf(a, b))
        compose.onAllNodesWithContentDescription("Add text or stickers").assertCountEquals(2)
        compose.onNodeWithText("Tap to add text or stickers").assertDoesNotExist()
        // Front-most title is the upper lane.
        assertTrue(compose.onNodeWithText("Front").getUnclippedBoundsInRoot().top < compose.onNodeWithText("Back").getUnclippedBoundsInRoot().top)
        // Long-press "Back" and drag it straight up one lane: one move of one step to the front, no time change.
        compose.onNodeWithText("Back").performTouchInput {
            down(center)
            advanceEventTime(800)
            moveBy(Offset(0f, -10f))
            moveBy(Offset(0f, -40f * density))
            moveBy(Offset(0f, -2f))
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("title:a" to -1), moves)
    }

    @Test
    fun sidewaysDragMovesInTimeNotLayers() {
        val a = com.cinemind.core.domain.text.TextLayer(id = "a", projectId = "p", startUs = 0, endUs = 2_000_000, text = "Title", lane = 0)
        val layers = listOf(com.cinemind.core.domain.text.LayerEntry.Title(a))
        show(layers, listOf(a))
        compose.onNodeWithText("Title").performTouchInput {
            down(center)
            advanceEventTime(800)
            moveBy(Offset(10f, 0f))
            moveBy(Offset(60f * density, 8f))
            up()
        }
        compose.waitForIdle()
        assertTrue("a sideways drag never reorders layers", moves.isEmpty())
    }
}
