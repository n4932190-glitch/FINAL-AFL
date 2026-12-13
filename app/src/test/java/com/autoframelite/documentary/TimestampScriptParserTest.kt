package com.autoframelite.documentary

import com.autoframelite.documentary.domain.models.ScriptValidationResult
import com.autoframelite.documentary.domain.validation.TimestampScriptParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampScriptParserTest {

    @Test
    fun `parses valid timestamps to milliseconds`() {
        assertEquals(0L, TimestampScriptParser.parseTimestampToMs("00:00:00"))
        assertEquals(5_000L, TimestampScriptParser.parseTimestampToMs("00:00:05"))
        assertEquals(65_000L, TimestampScriptParser.parseTimestampToMs("00:01:05"))
        assertEquals(3_661_500L, TimestampScriptParser.parseTimestampToMs("01:01:01.5"))
    }

    @Test
    fun `rejects invalid timestamp syntax and out of range minutes or seconds`() {
        assertNull(TimestampScriptParser.parseTimestampToMs("00:60:00"))
        assertNull(TimestampScriptParser.parseTimestampToMs("00:00:60"))
        assertNull(TimestampScriptParser.parseTimestampToMs("05:00"))
        assertNull(TimestampScriptParser.parseTimestampToMs("abc"))
    }

    @Test
    fun `validates complete documentary script and preserves total duration`() {
        val script = """
            00:00:00 - 00:00:05 | Image 1
            00:00:05 - 00:00:09 | Image 2
            00:00:09 - 00:00:14 | Image 3
            00:00:14 - 00:00:18 | Image 4
        """.trimIndent()

        val result = TimestampScriptParser.validate(script, importedImageCount = 4)
        assertTrue(result is ScriptValidationResult.Valid)
        val valid = result as ScriptValidationResult.Valid
        assertEquals(4, valid.entries.size)
        assertEquals(18_000L, valid.totalDurationMs)
        assertEquals(1, valid.entries[0].imageNumber)
        assertEquals(4, valid.entries[3].imageNumber)
    }

    @Test
    fun `detects gaps between consecutive entries`() {
        val script = """
            00:00:00 - 00:00:05 | Image 1
            00:00:06 - 00:00:10 | Image 2
        """.trimIndent()

        val result = TimestampScriptParser.validate(script, importedImageCount = 2)
        assertTrue(result is ScriptValidationResult.Invalid)
        val errors = (result as ScriptValidationResult.Invalid).errors
        assertTrue(errors.any { it.message.contains("gap", ignoreCase = true) })
    }

    @Test
    fun `detects overlapping intervals`() {
        val script = """
            00:00:00 - 00:00:06 | Image 1
            00:00:05 - 00:00:10 | Image 2
        """.trimIndent()

        val result = TimestampScriptParser.validate(script, importedImageCount = 2)
        assertTrue(result is ScriptValidationResult.Invalid)
        val errors = (result as ScriptValidationResult.Invalid).errors
        assertTrue(errors.any { it.message.contains("overlap", ignoreCase = true) })
    }

    @Test
    fun `detects duplicate image references and missing imported image`() {
        val script = """
            00:00:00 - 00:00:05 | Image 1
            00:00:05 - 00:00:10 | Image 1
        """.trimIndent()

        val result = TimestampScriptParser.validate(script, importedImageCount = 2)
        assertTrue(result is ScriptValidationResult.Invalid)
        val errors = (result as ScriptValidationResult.Invalid).errors
        assertTrue(errors.any { it.message.contains("duplicated", ignoreCase = true) })
        assertTrue(errors.any { it.message.contains("missing", ignoreCase = true) })
    }

    @Test
    fun `detects image count mismatch and out of bounds image reference`() {
        val script = """
            00:00:00 - 00:00:05 | Image 1
            00:00:05 - 00:00:10 | Image 3
        """.trimIndent()

        val result = TimestampScriptParser.validate(script, importedImageCount = 2)
        assertTrue(result is ScriptValidationResult.Invalid)
        val errors = (result as ScriptValidationResult.Invalid).errors
        assertTrue(errors.any { it.message.contains("References Image 3", ignoreCase = true) })
    }

    @Test
    fun `detects end time less than or equal to start time`() {
        val script = """
            00:00:00 - 00:00:00 | Image 1
        """.trimIndent()

        val result = TimestampScriptParser.validate(script, importedImageCount = 1)
        assertTrue(result is ScriptValidationResult.Invalid)
        val errors = (result as ScriptValidationResult.Invalid).errors
        assertTrue(errors.any { it.message.contains("End time must be greater", ignoreCase = true) })
    }
}
