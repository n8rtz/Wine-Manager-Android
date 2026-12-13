"""Structural checks for the Add Wine quantity selector.

The quantity control used to be a lone text field under Geography,
below the fold; it is now a − / value / + stepper beside Price,
directly under Vintage/Type. The draft and save wiring are unchanged
(blank still saves as 1).

Run with: python3 tools/tests/test_add_wine_quantity.py
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
SCREEN = ROOT / "app/src/main/java/com/n8rtz/winetracker/ui/screens/AddWineScreen.kt"


class AddWineQuantityTests(unittest.TestCase):
    def test_stepper_beside_price_above_geography(self):
        screen = SCREEN.read_text()
        # Stepper clamps to 1..999; the field in between stays editable.
        self.assertIn('contentDescription = "Decrease quantity"', screen)
        self.assertIn('contentDescription = "Increase quantity"', screen)
        self.assertIn("(quantityValue - 1).coerceAtLeast(1)", screen)
        self.assertIn("(quantityValue + 1).coerceAtMost(999)", screen)
        # Exactly one quantity control ("Qty" — "Quantity" wraps in
        # the narrow stepper field), and it sits before Geography.
        self.assertEqual(screen.count('label = { Text("Qty") }'), 1)
        self.assertLess(
            screen.index('label = { Text("Qty") }'),
            screen.index('Text("Geography"'),
        )
        # Save wiring unchanged: blank/invalid quantity saves as 1.
        self.assertIn("quantity = quantity.toIntOrNull() ?: 1,", screen)


if __name__ == "__main__":
    unittest.main()
