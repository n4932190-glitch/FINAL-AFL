package com.autoframelite.documentary.domain.validation

import com.autoframelite.documentary.domain.models.ScriptEntry
import com.autoframelite.documentary.domain.models.ScriptValidationResult
import com.autoframelite.documentary.domain.models.ValidationError

object TimestampScriptParser {

    private val LINE_REGEX = Regex(
        """^\s*(\d{2,}:\d{2}:\d{2}(?:\.\d{1,3})?)\s*-\s*(\d{2,}:\d{2}:\d{2}(?:\.\d{1,3})?)\s*\|\s*[Ii]mage\s+(\d+)\s*$"""
    )

    fun parseTimestampToMs(timestamp: String): Long? {
        val trimmed = timestamp.trim()
        val mainAndMillis = trimmed.split('.')
        if (mainAndMillis.size > 2) return null

        val hmsParts = mainAndMillis[0].split(':')
        if (hmsParts.size != 3) return null

        val hours = hmsParts[0].toLongOrNull() ?: return null
        val minutes = hmsParts[1].toLongOrNull() ?: return null
        val seconds = hmsParts[2].toLongOrNull() ?: return null

        if (hours < 0 || minutes !in 0..59 || seconds !in 0..59) return null

        val millis = if (mainAndMillis.size == 2) {
            val frac = mainAndMillis[1]
            if (frac.isEmpty() || frac.length > 3 || !frac.all { it.isDigit() }) return null
            frac.padEnd(3, '0').toLong()
        } else {
            0L
        }

        return ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + millis
    }

    fun formatMsToTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return "%02d:%02d:%02d".format(hours, minutes, seconds)
    }

    fun validate(scriptText: String, importedImageCount: Int): ScriptValidationResult {
        val lines = scriptText
            .lines()
            .mapIndexed { idx, line -> idx + 1 to line.trim() }
            .filter { (_, line) -> line.isNotEmpty() }

        if (lines.isEmpty()) {
            return ScriptValidationResult.Invalid(
                listOf(
                    ValidationError(
                        lineNumber = null,
                        entryText = null,
                        message = "Timestamp script is empty. Paste lines like \"00:00:00 - 00:00:05 | Image 1\".",
                    )
                )
            )
        }

        val errors = mutableListOf<ValidationError>()
        val parsedEntries = mutableListOf<ScriptEntry>()

        for ((lineNumber, line) in lines) {
            val match = LINE_REGEX.matchEntire(line)
            if (match == null) {
                errors += ValidationError(
                    lineNumber = lineNumber,
                    entryText = line,
                    message = "Line $lineNumber (\"$line\"): Invalid format. Expected \"HH:MM:SS - HH:MM:SS | Image N\".",
                )
                continue
            }

            val startStr = match.groupValues[1]
            val endStr = match.groupValues[2]
            val imageNumStr = match.groupValues[3]

            val startMs = parseTimestampToMs(startStr)
            val endMs = parseTimestampToMs(endStr)
            val imageNumber = imageNumStr.toIntOrNull()

            if (startMs == null) {
                errors += ValidationError(
                    lineNumber = lineNumber,
                    entryText = line,
                    message = "Line $lineNumber (\"$line\"): Invalid start timestamp \"$startStr\".",
                )
                continue
            }

            if (endMs == null) {
                errors += ValidationError(
                    lineNumber = lineNumber,
                    entryText = line,
                    message = "Line $lineNumber (\"$line\"): Invalid end timestamp \"$endStr\".",
                )
                continue
            }

            if (endMs <= startMs) {
                errors += ValidationError(
                    lineNumber = lineNumber,
                    entryText = line,
                    message = "Line $lineNumber (\"$line\"): End time must be greater than start time.",
                )
                continue
            }

            if (imageNumber == null || imageNumber < 1) {
                errors += ValidationError(
                    lineNumber = lineNumber,
                    entryText = line,
                    message = "Line $lineNumber (\"$line\"): Image number must be 1 or greater.",
                )
                continue
            }

            parsedEntries += ScriptEntry(
                lineNumber = lineNumber,
                startMs = startMs,
                endMs = endMs,
                imageNumber = imageNumber,
                rawLine = line,
            )
        }

        if (errors.isNotEmpty()) {
            return ScriptValidationResult.Invalid(errors)
        }

        // Chronological order, overlap, and gap checks
        val first = parsedEntries.first()
        if (first.startMs != 0L) {
            errors += ValidationError(
                lineNumber = first.lineNumber,
                entryText = first.rawLine,
                message = "Line ${first.lineNumber} (\"${first.rawLine}\"): First entry must start at 00:00:00 to avoid blank opening frames.",
            )
        }

        for (i in 1 until parsedEntries.size) {
            val prev = parsedEntries[i - 1]
            val curr = parsedEntries[i]

            when {
                curr.startMs < prev.startMs -> {
                    errors += ValidationError(
                        lineNumber = curr.lineNumber,
                        entryText = curr.rawLine,
                        message = "Line ${curr.lineNumber} (\"${curr.rawLine}\"): Timestamps are out of chronological order (starts before previous entry at ${formatMsToTimestamp(prev.startMs)}).",
                    )
                }
                curr.startMs < prev.endMs -> {
                    errors += ValidationError(
                        lineNumber = curr.lineNumber,
                        entryText = curr.rawLine,
                        message = "Line ${curr.lineNumber} (\"${curr.rawLine}\"): Interval overlaps previous entry ending at ${formatMsToTimestamp(prev.endMs)}.",
                    )
                }
                curr.startMs > prev.endMs -> {
                    errors += ValidationError(
                        lineNumber = curr.lineNumber,
                        entryText = curr.rawLine,
                        message = "Line ${curr.lineNumber} (\"${curr.rawLine}\"): Unintended gap detected between ${formatMsToTimestamp(prev.endMs)} and ${formatMsToTimestamp(curr.startMs)}.",
                    )
                }
            }
        }

        // Duplicate image references
        val seenImages = mutableMapOf<Int, ScriptEntry>()
        for (entry in parsedEntries) {
            val existing = seenImages[entry.imageNumber]
            if (existing != null) {
                errors += ValidationError(
                    lineNumber = entry.lineNumber,
                    entryText = entry.rawLine,
                    message = "Line ${entry.lineNumber} (\"${entry.rawLine}\"): Image ${entry.imageNumber} is duplicated (already referenced on line ${existing.lineNumber}).",
                )
            } else {
                seenImages[entry.imageNumber] = entry
            }
        }

        // Imported image count & missing/extra image references
        if (importedImageCount <= 0) {
            errors += ValidationError(
                lineNumber = null,
                entryText = null,
                message = "No images imported yet. Add $importedImageCount -> ${parsedEntries.size} images via the Document Picker to match this script.",
            )
        } else {
            for (entry in parsedEntries) {
                if (entry.imageNumber > importedImageCount) {
                    errors += ValidationError(
                        lineNumber = entry.lineNumber,
                        entryText = entry.rawLine,
                        message = "Line ${entry.lineNumber} (\"${entry.rawLine}\"): References Image ${entry.imageNumber}, but only $importedImageCount image(s) were imported.",
                    )
                }
            }

            if (parsedEntries.size != importedImageCount) {
                errors += ValidationError(
                    lineNumber = null,
                    entryText = null,
                    message = "Image count mismatch: ${parsedEntries.size} timestamp entries vs $importedImageCount imported image(s).",
                )
            }

            val missingImages = (1..importedImageCount).filter { it !in seenImages }
            if (missingImages.isNotEmpty()) {
                errors += ValidationError(
                    lineNumber = null,
                    entryText = null,
                    message = "Imported image(s) missing from timestamp script: ${missingImages.joinToString(", ") { "Image $it" }}.",
                )
            }
        }

        return if (errors.isEmpty()) {
            ScriptValidationResult.Valid(
                entries = parsedEntries,
                totalDurationMs = parsedEntries.last().endMs,
            )
        } else {
            ScriptValidationResult.Invalid(errors)
        }
    }
}
