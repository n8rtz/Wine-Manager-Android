"""Structural checks for:

1. Wine cards: exactly one space between the wine name and the vintage
   in the flowing identity text.
2. Wine Edit: Region and Appellation (subregion) fields are always
   shown and editable — previously they vanished entirely when the
   wine had none listed or the gazetteer had no suggestions, so they
   could never be added while editing.

Run with: python3 tools/tests/test_wine_edit_geography_and_card_spacing.py
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
MAIN = ROOT / "app/src/main/java/com/n8rtz/winetracker"
CARD = MAIN / "ui/components/WineCard.kt"
EDIT = MAIN / "ui/screens/WineEditScreen.kt"


class CardNameVintageSpacingTests(unittest.TestCase):
    def test_single_space_before_vintage(self):
        card = CARD.read_text()
        self.assertIn('append(" ")', card)
        self.assertNotIn('append("  ")', card)


class WineEditGeographyTests(unittest.TestCase):
    def test_region_and_appellation_always_rendered_editable(self):
        edit = EDIT.read_text()
        # No render-time guard may hide the fields when lists are empty.
        self.assertNotIn("if (availableRegions.isNotEmpty()) {\n                        var regionExpanded", edit)
        self.assertNotIn("if (availableAppellations.isNotEmpty()) {\n                        var appellationExpanded", edit)
        # Both fields exist, are editable text fields (not readOnly),
        # and write back to their state.
        self.assertIn('label = { Text("Region") }', edit)
        self.assertIn("onValueChange = { selectedRegion = it }", edit)
        self.assertIn('label = { Text("Appellation") }', edit)
        self.assertIn("onValueChange = { selectedAppellation = it }", edit)
        # Dropdown suggestions still offered when the gazetteer has any.
        self.assertIn("if (availableRegions.isNotEmpty()) {\n                            ExposedDropdownMenu(", edit)
        self.assertIn("if (availableAppellations.isNotEmpty()) {\n                            ExposedDropdownMenu(", edit)


if __name__ == "__main__":
    unittest.main()
