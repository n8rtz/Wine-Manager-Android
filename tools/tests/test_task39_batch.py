"""Structural checks for the task-39 batch:

1. Post-clear scan alternatives render as one-tap chips under each field.
2. Add Wine / Add Note saves trim errant leading/trailing spaces.
3. Cellar-card geography flows on one line (subregion, region, country).
4. Cellar cards show the bottle price beside the vintage ("$"-prefixed).
6. Wine Edit drops the stock-image banner for a left type-colour stripe.

(Item 5, the drinking-window redesign, is explicitly deferred.)

Run with: python3 tools/tests/test_task39_batch.py
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
MAIN = ROOT / "app/src/main/java/com/n8rtz/winetracker"
ADD_WINE = MAIN / "ui/screens/AddWineScreen.kt"
CELLAR = MAIN / "ui/screens/CellarScreen.kt"
WINE_EDIT = MAIN / "ui/screens/WineEditScreen.kt"
WINE_CARD = MAIN / "ui/components/WineCard.kt"
WINE_VM = MAIN / "viewmodels/WineViewModel.kt"
NOTE_VM = MAIN / "viewmodels/TastingNoteViewModel.kt"


class ScanAlternativeChipsTests(unittest.TestCase):
    def test_chips_render_for_every_scanned_field(self):
        screen = ADD_WINE.read_text()
        # Rendering is gated on the explicit-clear state and feeds the
        # existing selectChoice machinery (no new selection logic).
        self.assertIn("review.clearedByUser && review.value.isBlank()", screen)
        self.assertIn("ScanAlternativeChips(review.choices.map { it.value })", screen)
        self.assertIn("scanForm.selectChoice(field, value)", screen)
        for field in ("PRODUCER", "WINE_NAME", "VINTAGE", "COUNTRY", "REGION", "SUBREGION"):
            self.assertIn(f"scanChoiceChips(FieldId.{field})", screen)

    def test_chips_component_labels_and_taps(self):
        screen = ADD_WINE.read_text()
        self.assertIn('private fun ScanAlternativeChips', screen)
        self.assertIn('"Also detected — tap to use"', screen)


class SaveTrimmingTests(unittest.TestCase):
    def test_add_wine_trims(self):
        vm = WINE_VM.read_text()
        self.assertIn("maker.trim(), name.trim(), vintage.trim(), type.trim(), country.trim()", vm)
        self.assertIn("region?.trim()?.takeIf { it.isNotEmpty() }", vm)

    def test_update_paths_trim(self):
        vm = WINE_VM.read_text()
        self.assertIn("private fun WineDefinition.trimmed()", vm)
        self.assertIn("definition.trimmed(), bottle.copy(vintage = bottle.vintage.trim())", vm)

    def test_note_saves_trim(self):
        vm = NOTE_VM.read_text()
        self.assertIn("vintage = note.vintage.trim()", vm)
        self.assertIn("maker.trim(), name.trim(), country.trim()", vm)


class WineCardPresentationTests(unittest.TestCase):
    def test_geography_flows_on_one_line(self):
        card = WINE_CARD.read_text()
        self.assertIn(
            "listOfNotNull(valid(subregion), valid(region), valid(country))",
            card,
        )

    def test_price_beside_vintage(self):
        card = WINE_CARD.read_text()
        self.assertIn("price: Double? = null", card)
        self.assertIn("price?.takeIf { it > 0 }", card)
        self.assertIn("formatCardPrice(it)", card)
        self.assertIn('"$${price.toInt()}"', card)
        # Only the cellar passes a price (the bottle's recorded cost).
        self.assertIn("price = item.bottle.price", CELLAR.read_text())


class WineEditStripeTests(unittest.TestCase):
    def test_banner_gone_stripe_present(self):
        screen = WINE_EDIT.read_text()
        self.assertNotIn("height(200.dp)", screen)
        self.assertNotIn("Wine bottle", screen)
        self.assertIn("wineTypeColor(type)", screen)
        self.assertIn(".fillMaxHeight()", screen)
        self.assertIn(".width(6.dp)", screen)
        # The shared helper went public for this reuse.
        self.assertIn("fun wineTypeColor(type: String): Color", WINE_CARD.read_text())


if __name__ == "__main__":
    unittest.main()
