package com.n8rtz.winetracker.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.n8rtz.winetracker.image.resolveWineImageModel
import java.io.File

/** Shared compact wine row used by Cellar, Tasting Notes, and Rankings. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WineCard(
    producer: String,
    wineName: String,
    vintage: String,
    subregion: String? = null,
    region: String? = null,
    country: String? = null,
    type: String,
    metadata: String,
    imageUrl: String? = null,
    imageLocalPath: String? = null,
    rating: String? = null,
    isExpanded: Boolean? = null,
    onExpandToggle: (() -> Unit)? = null,
    details: @Composable (() -> Unit)? = null,
    trailingAction: @Composable (() -> Unit)? = null,
    dateAdded: String? = null,
    price: Double? = null,
    drinkingWindow: Pair<Int, Int>? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    var internalExpanded by remember { mutableStateOf(false) }
    val expanded = isExpanded ?: internalExpanded
    val context = LocalContext.current
    val imageModel = remember(context, imageLocalPath, imageUrl) {
        resolveWineImageModel(context, imageLocalPath, imageUrl)
    }
    val stripeColor = wineTypeColor(type)
    // The rating no longer rides along in this left-hand metadata line: it is
    // shown as a bare number in the right rail, centred between the
    // add-to-rack button above it and the expand caret below it.
    val compactMetadata = metadata
    // The right rail overlays the header (see below) instead of taking
    // part in an intrinsic-sized row — intrinsic measurement crashes
    // on the BoxWithConstraints used for the short-name vintage fit.
    // The width reserved for the rail is the MEASURED width of the
    // rating box (its bold text plus 16dp of box padding), floored at
    // 52dp for the 48dp caret / rack button and plus a 6dp gap: a
    // fixed guess under-reserved wide ranges like "88-100" and the
    // geography text wrapped underneath the rating box (device-noted).
    val hasRail = trailingAction != null || details != null || !rating.isNullOrBlank()
    val railReservedWidth = if (!hasRail) 0.dp else {
        val ratingBoxText = rating?.takeIf { it.isNotBlank() } ?: "NR"
        val ratingBoxWidth = with(LocalDensity.current) {
            textMeasurer.measure(
                ratingBoxText,
                MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            ).size.width.toDp()
        } + 16.dp
        maxOf(52.dp, ratingBoxWidth + 6.dp)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription = "$producer $wineName, $type wine" },
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = stripeColor)
    ) {
        Column(
            Modifier.fillMaxWidth()
                .padding(start = 5.dp)
                .background(MaterialTheme.colorScheme.surface)
        ) {
            Box(
                modifier = Modifier.fillMaxWidth()
                    .padding(start = 12.dp, end = 10.dp, top = 10.dp,
                        bottom = 2.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(end = railReservedWidth),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // Standardized card layout, one field per line:
                    //   Producer -
                    //   Name
                    //   (Vintage) — at the end of the name line when
                    //   the name is short enough, else on its own line
                    //   Subregion, Region, Country (one flowing line,
                    //   wrapping only when it has to)
                    //   metadata (e.g. "Cellar: X")  + centred $Price — sharing its line
                    //   with the expand caret at the right rail's bottom
                    // Styling hierarchy: the eye lands on the producer
                    // (largest, bold, full-contrast) and the wine name
                    // (next size down, semibold) first; vintage, place
                    // and country are smaller, italic and muted
                    // so they read as secondary detail. Blank fields
                    // omit their line entirely (no empty lines, no large
                    // white gaps), and text is never cut off: a long
                    // line wraps instead of ellipsising.
                    fun valid(value: String?): String? =
                        value?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                    // The vintage joins the wine-name line when the
                    // name is short enough for both to sit comfortably
                    // side by side (measured, with a 10dp gap and 6dp
                    // of breathing room to spare); otherwise the
                    // vintage drops to its own line as before. A wine
                    // with no vintage holds the slot with a (---)
                    // placeholder either way. (The price used to share
                    // the vintage line; it now rides on the counting
                    // line below.)
                    val validVintage = valid(vintage)
                    val shownPrice = price?.takeIf { it > 0 }
                    val vintageLabel = "(${validVintage ?: "---"})"
                    val nameStyle = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 20.sp
                    )
                    val vintageStyle = MaterialTheme.typography.bodyMedium
                    val producerStyle = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 22.sp
                    )
                    val producerValue = valid(producer)
                    val wineNameValue = valid(wineName)
                    if (wineNameValue != null) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            // Producer and wine name are ONE flowing
                            // text: the name starts on the producer's
                            // line when words fit there ("Juan Gil -
                            // Silver Label ...") instead of always
                            // dropping to its own line. Each segment
                            // keeps its own style (producer larger and
                            // bold, name smaller and semibold).
                            val identityText = androidx.compose.ui.text.buildAnnotatedString {
                                producerValue?.let {
                                    withStyle(producerStyle.toSpanStyle()) { append("$it - ") }
                                }
                                withStyle(nameStyle.toSpanStyle()) { append(wineNameValue) }
                            }
                            // Measured directly (no remember): this
                            // sits inside a lazy-list item whose inputs
                            // change as rows are recycled. The name is
                            // measured at its NATURAL wrapping (the full
                            // column width — reserving space for the
                            // vintage first would change the wrap, e.g.
                            // pushing "Sauvignon" onto a second line it
                            // never needed). The vintage joins the name
                            // only if the name's last natural line still
                            // leaves it comfortable room; otherwise the
                            // vintage goes on its own line underneath,
                            // with the name keeping its natural lines.
                            val vintageWidth = textMeasurer.measure(
                                vintageLabel, vintageStyle,
                                constraints = androidx.compose.ui.unit.Constraints(maxWidth = Int.MAX_VALUE)
                            ).size.width
                            // 10dp visual gap + only 6dp of spare
                            // room required: the earlier 26dp total
                            // was too conservative and pushed vintages
                            // that visibly fit onto their own line
                            // (device-noted).
                            val gapAndComfortPx = with(LocalDensity.current) { 16.dp.roundToPx() }
                            val naturalName = textMeasurer.measure(
                                identityText, producerStyle,
                                constraints = androidx.compose.ui.unit.Constraints(maxWidth = constraints.maxWidth)
                            )
                            val lastLineWidthPx = if (naturalName.lineCount > 0)
                                naturalName.getLineRight(naturalName.lineCount - 1) else 0f
                            val fitsOnNameLine = lastLineWidthPx + vintageWidth +
                                gapAndComfortPx <= constraints.maxWidth
                            if (fitsOnNameLine) {
                                // One flowing text (name style + vintage
                                // style in a single Text) so the vintage
                                // lands immediately after the name's last
                                // word — NOT anchored to the right edge.
                                Text(
                                    text = androidx.compose.ui.text.buildAnnotatedString {
                                        append(identityText)
                                        append(" ")
                                        withStyle(
                                            vintageStyle.copy(
                                                color = MaterialTheme.colorScheme.onSurface
                                            ).toSpanStyle()
                                        ) { append(vintageLabel) }
                                    },
                                    style = producerStyle
                                )
                            } else {
                                Column {
                                    Text(text = identityText, style = producerStyle)
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = vintageLabel,
                                        style = vintageStyle,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    } else {
                        producerValue?.let {
                            Text(text = "$it -", style = producerStyle)
                        }
                        // Small breathing gap between the primary block
                        // (producer/name) and the secondary details.
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = vintageLabel,
                            style = vintageStyle,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    // Breathing room under the vintage line before the
                    // geography: with the column's 2dp spacing either
                    // side of this spacer it totals ~12dp, matching the
                    // gap between the geography and the "Cellar: X"
                    // line below it.
                    Spacer(Modifier.height(8.dp))
                    // One flowing geography line: Subregion, Region,
                    // Country — commas between, wrapping as needed
                    // instead of one line per field.
                    // US state names show as their 2-letter codes
                    // ("Poconos, Pennsylvania" -> "Poconos, PA").
                    val place = listOfNotNull(valid(subregion), valid(region), valid(country))
                        .joinToString(", ") { abbreviateUsStates(it, valid(country)) }
                    if (place.isNotBlank()) {
                        Text(
                            text = place,
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // The counting line ("Cellar: X") follows the
                    // geography on a 36dp line whose centre the right
                    // rail's bottom caret aligns with (within a few dp —
                    // the caret keeps its 48dp tap target) — the count
                    // and the caret share the line, and neither is pushed
                    // down by the rail's height. The tighter line plus
                    // the reduced card-bottom padding below keep the
                    // space under the count small; the centred text
                    // leaves ~10dp above it, matching the gap under
                    // the vintage line.
                    if (compactMetadata.isNotBlank() || shownPrice != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(36.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (compactMetadata.isNotBlank()) {
                                Text(
                                    text = compactMetadata,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            // The price rides on the counting line,
                            // centred in the space between the count on
                            // the left and the rating/caret rail on the
                            // right — the same centring it had on the
                            // vintage line. Blank when no price is
                            // recorded.
                            shownPrice?.let {
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = formatCardPrice(it),
                                        style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else if (details != null) {
                        // Keep a caret line even with no count to show.
                        Spacer(Modifier.height(36.dp))
                    }
                }
                if (trailingAction != null || details != null || !rating.isNullOrBlank()) {
                    // Full-height right rail, right-aligned to the card
                    // edge: the add-to-rack icon is pinned to the top in
                    // the same spot on every card (a wide rating-range
                    // box simply grows leftward from the same edge), the
                    // expand caret sits at the bottom on the counting
                    // line's centre, and the rating box floats between
                    // them on equal weighted spacers, so it is the same
                    // distance from the rack button's bottom edge as
                    // from the caret's top edge, whatever the card's
                    // height. The rail overlays the full header height
                    // via matchParentSize (it does not affect the
                    // header's measured size).
                    Column(
                        modifier = Modifier.matchParentSize(),
                        horizontalAlignment = Alignment.End
                    ) {
                        trailingAction?.let { action ->
                            Column(
                                modifier = Modifier.offset(y = 6.dp),
                                horizontalAlignment = Alignment.End
                            ) { action() }
                        }
                        // Equal gaps above and below the rating: it is
                        // centred between the rack button's bottom edge
                        // and the caret's top edge, by construction.
                        if (details != null) Spacer(Modifier.weight(1f))
                        // Bare number (no star) in a bordered box. The
                        // box is filled with the colour assigned to the
                        // rating (see ratingColor); for a rating range
                        // it is an ombre from the lower bound's colour
                        // (left) to the upper bound's colour (right),
                        // each bound solid across its own side with the
                        // blend confined to a narrow centre band. Wines
                        // with no rating show "NR" on a plain grey fill.
                        val rated = !rating.isNullOrBlank()
                        val ratingText = rating?.takeIf { it.isNotBlank() } ?: "NR"
                        val ratingValues = if (rated) {
                            ratingText.split("-").mapNotNull { it.trim().toIntOrNull() }
                        } else {
                            emptyList()
                        }
                        val ratingShape = RoundedCornerShape(6.dp)
                        Box(
                            modifier = Modifier
                                .padding(vertical = 2.dp)
                                .clip(ratingShape)
                                .then(
                                    if (ratingValues.size >= 2) {
                                        val lowerColor = ratingColor(ratingValues.first())
                                        val upperColor = ratingColor(ratingValues.last())
                                        Modifier.background(
                                            Brush.horizontalGradient(
                                                0.0f to lowerColor,
                                                0.42f to lowerColor,
                                                0.58f to upperColor,
                                                1.0f to upperColor
                                            )
                                        )
                                    } else if (ratingValues.size == 1) {
                                        Modifier.background(ratingColor(ratingValues.first()))
                                    } else if (!rated) {
                                        Modifier.background(Color(0xFF9E9E9E))
                                    } else {
                                        Modifier.background(MaterialTheme.colorScheme.primary)
                                    }
                                )
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .semantics { contentDescription = if (rated) "Rating $ratingText" else "Not rated" },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = ratingText,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                        if (details != null) {
                            Spacer(Modifier.weight(1f))
                            Box(
                                modifier = Modifier.size(48.dp).clip(CircleShape).clickable {
                                    if (onExpandToggle != null) onExpandToggle.invoke() else internalExpanded = !internalExpanded
                                },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (expanded) "Collapse wine" else "Expand wine",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (!dateAdded.isNullOrBlank()) {
                Text(
                    text = dateAdded,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 17.dp, end = 10.dp, bottom = 8.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    if (imageModel != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(imageModel)
                                    .crossfade(true)
                                    .memoryCachePolicy(CachePolicy.ENABLED)
                                    .diskCachePolicy(if (imageModel is File) CachePolicy.DISABLED else CachePolicy.ENABLED)
                                    .build(),
                                contentDescription = "Bottle photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(width = 48.dp, height = 64.dp)
                                    .clip(RoundedCornerShape(7.dp))
                            )
                            if (drinkingWindow != null) {
                                DrinkingWindowScale(drinkingWindow.first, drinkingWindow.second, Modifier.weight(1f))
                            }
                        }
                    } else if (drinkingWindow != null) {
                        DrinkingWindowScale(drinkingWindow.first, drinkingWindow.second)
                    }
                    details?.invoke()
                }
            }
        }
    }
}

/** "$45" for whole dollars, "$45.50" when there are cents — as the user typed it. */
private fun formatCardPrice(price: Double): String =
    if (price % 1.0 == 0.0) "$${price.toInt()}"
    else "$${String.format(java.util.Locale.US, "%.2f", price)}"

/** Full US state (and DC) names -> their 2-letter postal codes. */
private val US_STATE_CODES = mapOf(
    "Alabama" to "AL", "Alaska" to "AK", "Arizona" to "AZ", "Arkansas" to "AR",
    "California" to "CA", "Colorado" to "CO", "Connecticut" to "CT", "Delaware" to "DE",
    "District of Columbia" to "DC", "Florida" to "FL", "Georgia" to "GA", "Hawaii" to "HI",
    "Idaho" to "ID", "Illinois" to "IL", "Indiana" to "IN", "Iowa" to "IA",
    "Kansas" to "KS", "Kentucky" to "KY", "Louisiana" to "LA", "Maine" to "ME",
    "Maryland" to "MD", "Massachusetts" to "MA", "Michigan" to "MI", "Minnesota" to "MN",
    "Mississippi" to "MS", "Missouri" to "MO", "Montana" to "MT", "Nebraska" to "NE",
    "Nevada" to "NV", "New Hampshire" to "NH", "New Jersey" to "NJ", "New Mexico" to "NM",
    "New York" to "NY", "North Carolina" to "NC", "North Dakota" to "ND", "Ohio" to "OH",
    "Oklahoma" to "OK", "Oregon" to "OR", "Pennsylvania" to "PA", "Rhode Island" to "RI",
    "South Carolina" to "SC", "South Dakota" to "SD", "Tennessee" to "TN", "Texas" to "TX",
    "Utah" to "UT", "Vermont" to "VT", "Virginia" to "VA", "Washington" to "WA",
    "West Virginia" to "WV", "Wisconsin" to "WI", "Wyoming" to "WY"
)

private val US_COUNTRY_NAMES = setOf("united states", "united states of america", "usa", "us", "u.s.", "u.s.a.")

/**
 * Replaces full US state names in [text] with their 2-letter codes, but
 * only for US wines (so e.g. a Georgian wine's region is never touched).
 * Longest names first so "West Virginia" wins over "Virginia".
 */
private fun abbreviateUsStates(text: String, country: String?): String {
    if (country?.trim()?.lowercase() !in US_COUNTRY_NAMES) return text
    var result = text
    for ((name, code) in US_STATE_CODES.entries.sortedByDescending { it.key.length }) {
        result = Regex("(?i)\\b${Regex.escape(name)}\\b").replace(result, code)
    }
    return result
}

/** Type colours shared by the cellar cards and the Edit Wine page stripe. */
fun wineTypeColor(type: String): Color = when (type.trim().lowercase()) {
    "red" -> Color(0xFF8B2635)
    "white" -> Color(0xFFB88A20)
    "rosé", "rose" -> Color(0xFFC66D7A)
    "sparkling" -> Color(0xFF728C61)
    else -> Color(0xFF897C72)
}

/** Passive reference scale; deliberately not an interactive control. */
@Composable
private fun DrinkingWindowScale(startYear: Int, endYear: Int, modifier: Modifier = Modifier) {
    val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    val fraction = ((year - startYear).toFloat() / (endYear - startYear).coerceAtLeast(1))
        .coerceIn(0f, 1f)
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Drink", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            BoxWithConstraints(Modifier.weight(1f).height(12.dp), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(8.dp))) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFFD8B25E)))
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF71966B)))
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFFA87754)))
                }
                Box(
                    Modifier.offset(x = (maxWidth * fraction) - 5.dp).size(10.dp)
                        .background(MaterialTheme.colorScheme.onSurface, RoundedCornerShape(50))
                )
            }
            Spacer(Modifier.width(8.dp))
            Text("$year", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("$startYear", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("$endYear", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
