package com.autoframelite.documentary

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.autoframelite.documentary.data.storage.MediaStoreVideoSaver
import com.autoframelite.documentary.media.OpenGLRenderer
import com.autoframelite.documentary.picker.AudioDocumentPicker
import com.autoframelite.documentary.picker.ImageDocumentPicker
import com.example.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RobolectricIntegrationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `image document picker intent configures SAF multi-select correctly`() {
        val intent = ImageDocumentPicker.createPickerIntent()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE))
        assertEquals("image/*", intent.type)
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        assertTrue((intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertTrue((intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0)
    }

    @Test
    fun `image document picker preserves exact ClipData URI order and handles single URI`() {
        val uri1 = Uri.parse("content://com.android.providers.media.documents/document/image%3A30")
        val uri2 = Uri.parse("content://com.android.providers.media.documents/document/image%3A10")
        val uri3 = Uri.parse("content://com.android.providers.media.documents/document/image%3A20")

        val multiIntent = Intent().apply {
            clipData = ClipData.newRawUri("images", uri1).apply {
                addItem(ClipData.Item(uri2))
                addItem(ClipData.Item(uri3))
            }
        }
        val ordered = ImageDocumentPicker.extractOrderedUris(multiIntent)
        assertEquals(listOf(uri1, uri2, uri3), ordered)

        val singleIntent = Intent().apply { data = uri2 }
        assertEquals(listOf(uri2), ImageDocumentPicker.extractOrderedUris(singleIntent))
    }

    @Test
    fun `audio document picker intent configures SAF audio selection correctly`() {
        val intent = AudioDocumentPicker.createPickerIntent()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE))
        assertEquals("audio/*", intent.type)
        assertTrue((intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    }

    @Test
    fun `mediastore output folder matches Movies AutoFrameLite`() {
        assertEquals("Movies/AutoFrameLite/", MediaStoreVideoSaver.TARGET_RELATIVE_PATH)
    }

    @Test
    fun `opengl shader defines distinct branches for all 32 transitions`() {
        val shader = OpenGLRenderer.FRAGMENT_SHADER

        for (id in 0..30) {
            assertTrue(
                "Missing shader branch for transition id $id",
                shader.contains("uTransitionType == $id"),
            )
        }
        assertTrue("Missing final branch for transition id 31", shader.contains("31. Light Leak"))
    }

    @Test
    fun `main screen renders required controls and validates pasted script`() {
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("add_images_button").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("add_audio_button").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("timestamp_script_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("preview_button").performScrollTo().assertIsDisplayed().assertIsNotEnabled()

        composeRule.onNodeWithTag("timestamp_script_input")
            .performScrollTo()
            .performTextInput("00:00:00 - 00:00:05 | Image 1")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("validation_status_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("preview_button").performScrollTo().assertIsNotEnabled()
    }
}
