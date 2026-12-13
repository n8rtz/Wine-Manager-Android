"""Structural checks for two Add Wine form fixes:

1. The "also seen on the label" chips (words that can be added to the
   wine name) stay hidden — occupying no space — until the user taps
   into the Wine Name field to edit it.
2. The Price field shows a "$" prefix inside the box.

Run with: python3 tools/tests/test_add_wine_small_fixes.py
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
SCREEN = ROOT / "app/src/main/java/com/n8rtz/winetracker/ui/screens/AddWineScreen.kt"


class AddWineSmallFixesTests(unittest.TestCase):
    def test_name_addition_chips_require_name_focus(self):
        screen = SCREEN.read_text()
        self.assertIn("var nameFieldFocused by remember { mutableStateOf(false) }", screen)
        self.assertIn(".onFocusChanged { nameFieldFocused = it.isFocused }", screen)
        # Chips render only while the name field is focused; when the
        # condition is false nothing is composed, so no gap remains.
        self.assertIn("if (nameFieldFocused) UnassignedLineChips(unassignedLines)", screen)

    def test_price_field_has_dollar_prefix(self):
        screen = SCREEN.read_text()
        self.assertIn('label = { Text("Price") }, prefix = { Text("$") }', screen)


if __name__ == "__main__":
    unittest.main()
