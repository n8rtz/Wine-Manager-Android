package com.n8rtz.winetracker.scanner

import android.content.Context
import com.yourapp.wine.fill.FieldId
import com.yourapp.wine.fill.FillResult
import com.yourapp.wine.merge.TextNorm

/**
 * Naming-scheme option: when a label scan detects one of the user's
 * designation phrases on the label (e.g. "Gran Reserva"), the phrase is
 * appended to the suggested wine name so cellar names follow the
 * owner's scheme ("Ribera del Duero" -> "Ribera del Duero Gran
 * Reserva"). Off by default; the phrase list is editable in Settings,
 * one phrase per line. Stored in its own small preferences file.
 */
object WineNameDesignationSettings {
    private const val PREFS_FILE = "wine_name_designations"
    private const val KEY_ENABLED = "append_designations_enabled"
    private const val KEY_DESIGNATIONS = "designation_phrases"

    /** Starter list used until the user edits the phrases in Settings. */
    val DEFAULT_DESIGNATIONS: List<String> = listOf(
        "Gran Reserva", "Gran Riserva", "Reserva", "Riserva", "Reserve",
        "Premier Cru", "Grand Cru", "Grand Cru Classé", "Classico", "Superiore",
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** Saved phrases, or the starter list when the user never edited them. */
    fun designations(context: Context): List<String> =
        prefs(context).getString(KEY_DESIGNATIONS, null)?.let(::parseDesignations) ?: DEFAULT_DESIGNATIONS

    fun setDesignations(context: Context, designations: List<String>) {
        prefs(context).edit().putString(KEY_DESIGNATIONS, designations.joinToString("\n")).apply()
    }

    /** One phrase per line; blanks dropped, duplicates by normalized form (first casing kept). */
    fun parseDesignations(text: String): List<String> {
        val seen = mutableSetOf<String>()
        return text.lines().map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { seen.add(TextNorm.normalize(it)) }
    }

    /**
     * If a designation phrase appears in the OCR lines but is not yet in
     * the suggested wine name, return the fill with the longest matching
     * phrase appended (so "Gran Reserva" wins over "Reserva"). The
     * candidate's state and reason are untouched — the form treats the
     * result like any other scanner suggestion. No-op when disabled,
     * when the suggested name is blank (nothing to extend), or when no
     * phrase matches.
     */
    fun appendDetectedDesignation(
        fill: FillResult,
        ocrLines: List<String>,
        enabled: Boolean,
        designations: List<String>,
    ): FillResult {
        if (!enabled || designations.isEmpty()) return fill
        val candidate = fill.fields[FieldId.WINE_NAME] ?: return fill
        if (candidate.value.isBlank()) return fill
        val haystack = " " + TextNorm.normalize(ocrLines.joinToString(" ")) + " "
        val nameNorm = " " + TextNorm.normalize(candidate.value) + " "
        val match = designations
            .filter { phrase ->
                val normalized = TextNorm.normalize(phrase)
                normalized.isNotEmpty() && haystack.contains(" $normalized ") && !nameNorm.contains(" $normalized ")
            }
            .maxByOrNull { TextNorm.normalize(it).length } ?: return fill
        val appended = candidate.value.trimEnd() + " " + match.trim()
        return fill.copy(fields = fill.fields + (FieldId.WINE_NAME to candidate.copy(value = appended)))
    }
}
