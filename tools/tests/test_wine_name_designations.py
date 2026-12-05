"""Structural checks for the wine-name designation features.

1) Settings toggle + editable phrase dictionary: when a scan reads a
dictionary phrase on the label, it is appended to the suggested wine
name (owner's naming scheme, e.g. "Ribera del Duero Gran Reserva").
2) The Add Wine form offers OCR lines the scan assigned nowhere as
one-tap chips under the wine name (max two lines' worth); a tap
appends the line and consumes the chip.

Run with: python3 tools/tests/test_wine_name_designations.py
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/com/n8rtz/winetracker"
SETTINGS = APP / "scanner/WineNameDesignationSettings.kt"
ADD_WINE = APP / "ui/screens/AddWineScreen.kt"
PROFILE = APP / "ui/screens/ProfileScreen.kt"


class WineNameDesignationTests(unittest.TestCase):
    def test_settings_store_toggle_and_editable_dictionary(self):
        settings = SETTINGS.read_text()
        self.assertIn('PREFS_FILE = "wine_name_designations"', settings)
        # Opt-in: appending to the user's wine name is off by default,
        # with a starter dictionary ready when they flip it on.
        self.assertIn("getBoolean(KEY_ENABLED, false)", settings)
        self.assertIn('"Gran Reserva"', settings)
        self.assertIn("fun setEnabled(context: Context, enabled: Boolean)", settings)
        self.assertIn("fun setDesignations(context: Context, designations: List<String>)", settings)
        # One phrase per line; duplicates collapse by normalized form.
        self.assertIn("fun parseDesignations(text: String): List<String>", settings)
        self.assertIn("seen.add(TextNorm.normalize(it))", settings)

    def test_append_rule_longest_match_once_never_invents_a_name(self):
        settings = SETTINGS.read_text()
        body = settings[settings.index("fun appendDetectedDesignation"):]
        self.assertIn("if (!enabled || designations.isEmpty()) return fill", body)
        self.assertIn("if (candidate.value.isBlank()) return fill", body)
        # Whole-phrase (space-delimited) match against the OCR text,
        # skipped when the name already carries the phrase.
        self.assertIn('haystack.contains(" $normalized ")', body)
        self.assertIn('!nameNorm.contains(" $normalized ")', body)
        # "Gran Reserva" must win over "Reserva".
        self.assertIn("maxByOrNull { TextNorm.normalize(it).length }", body)
        # The suggestion flows through untouched state/reason.
        self.assertIn("candidate.copy(value = appended)", body)

    def test_add_wine_applies_designation_then_offers_unassigned_lines(self):
        add = ADD_WINE.read_text()
        # Auto-append transforms the fill before the form applies it.
        self.assertIn("WineNameDesignationSettings.appendDetectedDesignation(", add)
        self.assertLess(add.index("appendDetectedDesignation("), add.index("scanForm.apply(formFill, values)"))
        # Chips come from the scan's OCR lines minus every field value.
        self.assertIn("unassignedLines = unassignedOcrLines(review.result.tokens, scanForm.fields.values.map { it.value })", add)
        helper = add[add.index("internal fun unassignedOcrLines"):]
        self.assertIn("it.length in 3..40", helper)
        self.assertIn("0.6f", helper)
        # One tap appends to the wine name, marks it as a user edit so
        # retakes keep it, and consumes the chip; row capped at 2 lines.
        self.assertIn("UnassignedLineChips(unassignedLines) { line ->", add)
        self.assertIn('val appended = if (name.isBlank()) line else "$name $line"', add)
        self.assertIn("scanForm = scanForm.edit(FieldId.WINE_NAME, appended)", add)
        self.assertIn("unassignedLines = unassignedLines - line", add)
        self.assertIn("maxLines = 2", add)

    def test_settings_screen_toggle_and_phrase_editor(self):
        profile = PROFILE.read_text()
        self.assertIn('Text("Append designations to wine name")', profile)
        self.assertIn("WineNameDesignationSettings.setEnabled(context, enabled)", profile)
        # Tapping the row (not the switch) opens the phrase editor.
        self.assertIn("showDesignationEditor = true", profile)
        self.assertIn('Text("Designation phrases")', profile)
        self.assertIn("WineNameDesignationSettings.parseDesignations(designationDraft)", profile)


if __name__ == "__main__":
    unittest.main()
