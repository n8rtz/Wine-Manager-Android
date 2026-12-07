"""Contracts for the standardized 6-line wine-card layout and the fixed
add-to-rack icon anchor (same spot regardless of review count/score)."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/com/n8rtz/winetracker"
CARD = APP / "ui/components/WineCard.kt"


class CardLayoutTests(unittest.TestCase):
    def test_standardized_six_line_layout(self):
        s = CARD.read_text()
        # One field per line, in order: producer -, name, (vintage) $price,
        # subregion/region/country as one flowing line, metadata ("Cellar: X").
        for token in (
            "producer: String", "wineName: String", "vintage: String",
            "subregion: String? = null", "region: String? = null", "country: String? = null",
            'text = "$it -"', '"(${validVintage ?: "---"})"',
            'listOfNotNull(valid(subregion), valid(region), valid(country))',
        ):
            self.assertIn(token, s)
        # Blank fields omit their line: no fixed spacers between lines,
        # just a tight 2.dp arrangement so no large white gaps appear.
        self.assertIn("verticalArrangement = Arrangement.spacedBy(2.dp)", s)

    def test_text_hierarchy_draws_eye_to_producer_and_name(self):
        s = CARD.read_text()
        # Primary tier: producer segment (titleLarge + Bold) and wine
        # name segment (titleMedium + SemiBold) in ONE flowing text, so
        # the name fills the producer's line when words fit there; both
        # styles render before any muted text.
        producer_block = s.split("val producerStyle =", 1)[1].split("val producerValue", 1)[0]
        self.assertIn("typography.titleLarge", producer_block)
        self.assertIn("FontWeight.Bold", producer_block)
        name_block = s.split("val nameStyle =", 1)[1].split("val vintageStyle", 1)[0]
        self.assertIn("typography.titleMedium", name_block)
        self.assertIn("FontWeight.SemiBold", name_block)
        self.assertIn("val identityText = ", s)
        self.assertIn('append("$it - ")', s)
        # Secondary tier stays small/italic/muted, and a breathing gap
        # separates the primary block from the details.
        self.assertIn("FontStyle.Italic", s)
        self.assertIn("Spacer(Modifier.height(3.dp))", s)
        vintage_block = s.split("val validVintage = valid(vintage)", 1)[1].split("val place", 1)[0]
        # The vintage is deliberately NOT part of the italic muted tier:
        # it is slightly larger (bodyMedium), upright, and in the same
        # colour as the producer and wine name (theme onSurface).
        self.assertIn("typography.bodyMedium", vintage_block)
        self.assertIn("color = MaterialTheme.colorScheme.onSurface", vintage_block)
        self.assertNotIn("FontStyle.Italic", vintage_block)
        # Geography and the price remain italic muted: exactly two
        # italic secondary text styles on the card.
        self.assertEqual(s.count("copy(fontStyle = FontStyle.Italic)"), 2)

    def test_cellar_count_line_shares_its_line_with_the_caret(self):
        s = CARD.read_text()
        # The metadata line ("Cellar: X") must NOT be bottom-anchored or
        # forced onto a line of its own below the header row: it lives in
        # the text column on a 48dp line, and the expand caret sits at
        # the bottom of the full-height right rail on the same line's
        # centre. (The old bottom-anchored line sat below a header row
        # whose height the rack-icon/rating/caret stack could inflate,
        # leaving dead space between the geography and the count.)
        text_col = s.split("verticalArrangement = Arrangement.spacedBy(2.dp)", 1)[1].split("if (trailingAction", 1)[0]
        self.assertIn("text = compactMetadata", text_col)
        self.assertIn("Modifier.fillMaxWidth().height(36.dp)", text_col)
        rail = s.split("if (trailingAction != null", 1)[1].split("if (!dateAdded.isNullOrBlank())", 1)[0]
        self.assertIn("Icons.Default.ExpandMore", rail)
        self.assertIn("Modifier.matchParentSize()", rail)
        # No intrinsic sizing anywhere: it crashes on the
        # BoxWithConstraints in the text column (device-proven).
        self.assertNotIn("IntrinsicSize.Max", s)

    def test_detail_line_spacing_balanced_and_tight_under_cellar(self):
        s = CARD.read_text()
        # Vintage -> geography gap is opened up with an 8dp spacer (plus
        # the column's 2dp either side), matching the ~12dp the centred
        # count text gets above it in its 36dp line; the space under the
        # count line is kept small (36dp line, 2dp card-bottom padding).
        vintage_line = s.split("val validVintage = valid(vintage)", 1)[1].split("val place", 1)[0]
        self.assertIn("Spacer(Modifier.height(8.dp))", vintage_line)
        self.assertIn("Modifier.fillMaxWidth().height(36.dp)", s)
        self.assertIn("bottom = 2.dp)", s)
        self.assertNotIn("height(48.dp)", s.split("text = compactMetadata", 1)[0].rsplit("val place", 1)[-1])

    def test_us_states_abbreviated_on_cards(self):
        s = CARD.read_text()
        # US wines show 2-letter state codes in the geography line;
        # the mapping covers all states + DC and is gated on a US
        # country so non-US places are never rewritten.
        for pair in ('"Pennsylvania" to "PA"', '"California" to "CA"', '"New York" to "NY"',
                     '"West Virginia" to "WV"', '"District of Columbia" to "DC"'):
            self.assertIn(pair, s)
        self.assertIn("abbreviateUsStates(it, valid(country))", s)
        self.assertIn('"united states"', s)
        self.assertIn("sortedByDescending { it.key.length }", s)

    def test_short_names_carry_the_vintage_on_their_line(self):
        s = CARD.read_text()
        # The vintage joins the wine-name line only when both measured
        # texts fit the column width with a gap + breathing room to
        # spare; otherwise it stacks on its own line as before.
        self.assertIn("rememberTextMeasurer()", s)
        # The fit is judged on the name's NATURAL wrapping at the full
        # column width (never a vintage-reserved width, which changed
        # the wrap and pushed words like "Sauvignon" onto a new line),
        # and when it fits, name+vintage render as ONE flowing text so
        # the vintage sits immediately after the last word — not
        # anchored to the right edge (device-proven, twice).
        self.assertIn("naturalName.getLineRight(naturalName.lineCount - 1)", s)
        self.assertIn("val fitsOnNameLine = lastLineWidthPx + vintageWidth +", s)
        self.assertIn("gapAndComfortPx <= constraints.maxWidth", s)
        self.assertIn("with(LocalDensity.current) { 16.dp.roundToPx() }", s)
        # Right-rail reserve is the MEASURED rating-box width (floored
        # at 52dp for the caret/rack button), so wide ranges like
        # "88-100" can't underlap the geography text.
        self.assertIn("maxOf(52.dp, ratingBoxWidth + 6.dp)", s)
        self.assertIn('val ratingBoxText = rating?.takeIf { it.isNotBlank() } ?: "NR"', s)
        self.assertIn("if (fitsOnNameLine) {", s)
        self.assertIn("buildAnnotatedString", s)
        self.assertIn("append(wineNameValue)", s)

    def test_missing_vintage_shows_placeholder(self):
        s = CARD.read_text()
        # No vintage (blank/"null") still holds the slot with (---), so
        # the vintage line and the centred price never jump between wines.
        self.assertIn('"(${validVintage ?: "---"})"', s)

    def test_price_centered_on_cellar_line(self):
        s = CARD.read_text()
        # The price rides on the counting ("Cellar: X") line, centred in
        # the space between the count and the right rail — the same
        # weight(1f) centred box it had when it shared the vintage line.
        cellar_line = s.split("if (compactMetadata.isNotBlank() || shownPrice != null)", 1)[1].split("else if (details != null)", 1)[0]
        self.assertIn("text = compactMetadata", cellar_line)
        self.assertIn("Modifier.weight(1f)", cellar_line)
        self.assertIn("contentAlignment = Alignment.Center", cellar_line)
        self.assertIn("formatCardPrice(it)", cellar_line)
        # And it no longer sits on the vintage line.
        vintage_line = s.split("val validVintage = valid(vintage)", 1)[1].split("val place", 1)[0]
        self.assertNotIn("formatCardPrice", vintage_line)

    def test_rating_centered_between_rack_icon_and_caret(self):
        s = CARD.read_text()
        # The rating is centred BETWEEN the two right-side features in
        # the gap sense: equal weighted spacers above and below it, so
        # its distance from the rack button's bottom edge equals its
        # distance from the caret's top edge, at any card height. (Not
        # merely aligned to the rail's own centre, which drifted it
        # toward the rack button — device-noted.) Weights are safe
        # here ONLY because no intrinsic sizing remains above the rail.
        rail = s.split("if (trailingAction != null", 1)[1].split("if (!dateAdded.isNullOrBlank())", 1)[0]
        self.assertEqual(rail.count("Spacer(Modifier.weight(1f))"), 2)
        self.assertIn("Modifier.matchParentSize()", rail)
        rating_at = rail.index('contentDescription = if (rated) "Rating $ratingText"')
        self.assertLess(rail.index("trailingAction?.let"), rail.index("Spacer(Modifier.weight(1f))"))
        self.assertLess(rating_at, rail.rindex("Spacer(Modifier.weight(1f))"))
        self.assertLess(rail.rindex("Spacer(Modifier.weight(1f))"), rail.index("Icons.Default.ExpandMore"))
        self.assertNotIn("IntrinsicSize.Max", s)

    def test_call_sites_pass_structured_fields(self):
        for rel in (
            "ui/screens/CellarScreen.kt",
            "ui/screens/CellarRackViews.kt",
            "ui/screens/TastingNotesScreen.kt",
            "ui/screens/RankingsScreen.kt",
        ):
            src = (APP / rel).read_text()
            self.assertIn("producer = ", src, rel)
            self.assertIn("wineName = ", src, rel)
            self.assertIn("vintage = ", src, rel)
            self.assertNotIn('title = "${', src, rel)

    def test_icon_anchor_does_not_depend_on_rating(self):
        s = CARD.read_text()
        # The rail overlays the header (matchParentSize) with its
        # children aligned top/centre/bottom at the END edge: children
        # right-align to the card edge, so the icon's spot is the same
        # with no rating, a single score, or a wide multi-review range
        # (which grows leftward from the same right edge rather than
        # shifting the icon or clipping). The text column reserves a
        # wider rail width for ranges so they never underlap the text.
        self.assertIn("trailingAction?.let { action ->", s)
        self.assertIn("railReservedWidth", s)
        self.assertIn("if (trailingAction != null", s)
        self.assertNotIn("wrapContentWidth", s)
        self.assertNotIn("Modifier.width(52.dp)", s)


if __name__ == "__main__":
    unittest.main()
