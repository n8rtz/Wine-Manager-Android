@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.n8rtz.winetracker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.n8rtz.winetracker.R
import com.n8rtz.winetracker.data.local.WineBottleWithDefinition
import com.n8rtz.winetracker.data.local.TastingNoteWithDefinition
import com.n8rtz.winetracker.image.resolveWineImageModel
import com.n8rtz.winetracker.ui.components.WineCard
import com.n8rtz.winetracker.ui.components.AromaChips
import java.io.File

internal val DEFAULT_CELLAR_RACK_NAMES = listOf("Long-term aging", "Daily drinkers", "Special occasions")
internal const val NEW_ADDITIONS_RACK = "New additions"

@Composable
internal fun RackAssignmentControl(
    currentRacks: Set<String>,
    automaticNewAddition: Boolean,
    onOpenRackSelection: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AssistChip(
            onClick = onOpenRackSelection,
            label = {
                val assignedLabel = currentRacks.takeIf { it.isNotEmpty() }?.joinToString(", ")
                Text(if (automaticNewAddition) {
                    if (currentRacks.isEmpty()) "New additions · add rack" else "New additions · +${currentRacks.size} racks"
                } else assignedLabel ?: "Add to rack")
            },
            trailingIcon = { RackGlyph(Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
        )
    }
}

@Composable
internal fun RackQuickAddButton(
    automaticNewAddition: Boolean,
    onOpenRackSelection: () -> Unit,
    onLongPress: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 40.dp)
            // The glyph (which carries its own plus badge) is centred in
            // this button, so it sits over the expand caret in the WineCard
            // trailing column below it (both are centred in that column);
            // the upward shift lifts it away from the rating number now
            // sitting between the button and the caret.
            .offset(y = (-8).dp)
            .semantics {
                contentDescription = if (automaticNewAddition) "Add wine to another rack" else "Choose wine racks"
            }
            .combinedClickable(onClick = onOpenRackSelection, onLongClick = onLongPress),
        contentAlignment = Alignment.Center
    ) {
        RackGlyph(
            modifier = Modifier.size(34.dp),
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun RackGlyph(
    modifier: Modifier = Modifier,
    color: Color
) {
    Icon(
        painter = painterResource(R.drawable.ic_add_to_rack),
        contentDescription = null,
        modifier = modifier,
        tint = color
    )
}

@Composable
internal fun CellarRacks(
    inventory: List<WineBottleWithDefinition>,
    ratingsMap: Map<Pair<Long, String>, String>,
    notesMap: Map<Pair<Long, String>, List<TastingNoteWithDefinition>>,
    assignments: Map<Long, Set<String>>,
    excludedNewAdditions: Set<Long>,
    rackOrder: List<String>,
    selectedRack: String?,
    onRackSelected: (String?) -> Unit,
    assignmentBottleId: Long?,
    selectedAssignmentRacks: Set<String>,
    onAssignmentRackToggle: (String) -> Unit,
    onCancelAssignment: () -> Unit,
    onConfirmAssignment: () -> Unit,
    onOpenRackSelection: (Long) -> Unit,
    onCreateRack: (String) -> Unit,
    onRenameRack: (String, String) -> Unit,
    onDeleteRacks: (Set<String>) -> Unit,
    onMoveRack: (String, String) -> Unit,
    onRackDragActiveChange: (Boolean) -> Unit = {},
    onRemoveFromRack: (Set<Long>, String) -> Unit,
    onWineClick: (Long) -> Unit,
    onTastingNotesClick: (definitionId: Long, vintage: String) -> Unit,
    onNoteClick: (Long) -> Unit = {},
    // Multi-wine rack pick: when non-null, tapping a rack assigns all the
    // wines the user selected over in the Bottles tab to that rack.
    rackPickWineCount: Int = 0,
    onRackPicked: ((String) -> Unit)? = null
) {
    val rackNames = rackOrder
    val gridState = rememberLazyGridState()
    var showCreateRackDialog by remember { mutableStateOf(false) }
    var newRackName by remember { mutableStateOf("") }
    var selectedForRemoval by remember(selectedRack) { mutableStateOf<Set<Long>>(emptySet()) }
    var selectedRackNamesForDeletion by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showRackDeleteConfirmation by remember { mutableStateOf(false) }
    var rackBeingEdited by remember { mutableStateOf<String?>(null) }
    var editedRackName by remember { mutableStateOf("") }
    var draggingRack by remember { mutableStateOf<String?>(null) }
    // Keep the Bottles/Racks pager from stealing horizontal rack-reorder drags.
    LaunchedEffect(draggingRack != null) { onRackDragActiveChange(draggingRack != null) }
    var dragPointerInGrid by remember { mutableStateOf(Offset.Zero) }
    var grabOffsetInCard by remember { mutableStateOf(Offset.Zero) }
    var lastDownPosInGrid by remember { mutableStateOf(Offset.Zero) }
    val latestRackNames by rememberUpdatedState(rackNames)
    val latestSelectedRackNames by rememberUpdatedState(selectedRackNamesForDeletion)
    val latestOnMoveRack by rememberUpdatedState(onMoveRack)
    val rackDeletionMode = selectedRackNamesForDeletion.isNotEmpty()
    val deletableSelectedRackNames = selectedRackNamesForDeletion - NEW_ADDITIONS_RACK
    val canRemoveFromRack = selectedRack != null
    val findRackItemAt: (Offset) -> LazyGridItemInfo? = { pos ->
        gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
            val key = info.key as? String
            key != null && key in latestRackNames &&
                pos.x >= info.offset.x && pos.x <= info.offset.x + info.size.width &&
                pos.y >= info.offset.y && pos.y <= info.offset.y + info.size.height
        }
    }
    val updateDraggedRackPosition: (String, Offset) -> Unit = { activeRack, pointerPos ->
        dragPointerInGrid = pointerPos
        val activeInfo = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == activeRack }
        val probePoint = if (activeInfo != null) {
            val desiredTopLeft = pointerPos - grabOffsetInCard
            Offset(
                desiredTopLeft.x + activeInfo.size.width / 2f,
                desiredTopLeft.y + activeInfo.size.height / 2f
            )
        } else {
            pointerPos
        }
        val targetRack = findRackItemAt(probePoint)?.key as? String
        if (targetRack != null && targetRack != activeRack) {
            latestOnMoveRack(activeRack, targetRack)
        }
    }
    BackHandler(enabled = (canRemoveFromRack && selectedForRemoval.isNotEmpty()) ||
        (selectedRack == null && rackDeletionMode)) {
        if (canRemoveFromRack) selectedForRemoval = emptySet()
        else selectedRackNamesForDeletion = emptySet()
    }
    val newAdditions = remember(inventory, notesMap, excludedNewAdditions) {
        inventory.filter { bottle ->
            val vintage = com.n8rtz.winetracker.data.local.displayVintage(bottle.bottle.vintage)
            bottle.bottle.bottleId !in excludedNewAdditions &&
                notesMap[bottle.definition.definitionId to vintage].orEmpty()
                    .none { it.note.rating > 0.0 || !it.note.notes.isNullOrBlank() }
        }.map { it.bottle.bottleId }.toSet()
    }
    val displayed = remember(inventory, selectedRack, assignments, newAdditions) {
        when (selectedRack) {
            null -> emptyList()
            NEW_ADDITIONS_RACK -> inventory.filter { it.bottle.bottleId in newAdditions }
            else -> inventory.filter { selectedRack in assignments[it.bottle.bottleId].orEmpty() }
        }
    }
    val context = LocalContext.current

    if (selectedRack == null) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            if (assignmentBottleId != null) {
                Text("Choose one or more racks", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                Text("Selected wine will be added to each rack you choose.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp))
            } else if (onRackPicked != null) {
                Text("Choose a rack", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                Text(
                    if (rackPickWineCount == 1) "The selected wine will be added to the rack you tap."
                    else "$rackPickWineCount selected wines will be added to the rack you tap.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
            LazyVerticalGrid(
                state = gridState,
                userScrollEnabled = draggingRack == null,
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 8.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            lastDownPosInGrid = awaitFirstDown(requireUnconsumed = false).position
                        }
                    }
                    .pointerInput(rackDeletionMode, assignmentBottleId) {
                        if (rackDeletionMode && assignmentBottleId == null) {
                            var activeRack: String? = null
                            detectDragGestures(
                                onDragStart = { startOffset ->
                                    if (draggingRack != null) return@detectDragGestures
                                    val hitInfo = findRackItemAt(lastDownPosInGrid) ?: findRackItemAt(startOffset)
                                    val hitRack = hitInfo?.key as? String ?: return@detectDragGestures
                                    activeRack = hitRack
                                    if (hitRack !in latestSelectedRackNames) {
                                        selectedRackNamesForDeletion = setOf(hitRack)
                                    }
                                    grabOffsetInCard = Offset(
                                        (lastDownPosInGrid.x - hitInfo.offset.x).coerceIn(0f, hitInfo.size.width.toFloat().coerceAtLeast(0f)),
                                        (lastDownPosInGrid.y - hitInfo.offset.y).coerceIn(0f, hitInfo.size.height.toFloat().coerceAtLeast(0f))
                                    )
                                    dragPointerInGrid = startOffset
                                    draggingRack = hitRack
                                },
                                onDragEnd = {
                                    if (activeRack != null) draggingRack = null
                                    activeRack = null
                                },
                                onDragCancel = {
                                    if (activeRack != null) draggingRack = null
                                    activeRack = null
                                },
                                onDrag = { change, _ ->
                                    val rack = activeRack ?: return@detectDragGestures
                                    change.consume()
                                    updateDraggedRackPosition(rack, change.position)
                                }
                            )
                        }
                    }
                    .pointerInput(assignmentBottleId) {
                        if (assignmentBottleId == null) {
                            var activeRack: String? = null
                            var wasSelectedAtStart = false
                            var didMove = false
                            detectDragGesturesAfterLongPress(
                                onDragStart = { startOffset ->
                                    val hitInfo = findRackItemAt(startOffset) ?: findRackItemAt(lastDownPosInGrid)
                                    val hitRack = hitInfo?.key as? String ?: return@detectDragGesturesAfterLongPress
                                    activeRack = hitRack
                                    wasSelectedAtStart = hitRack in latestSelectedRackNames
                                    didMove = false
                                    if (!wasSelectedAtStart) {
                                        selectedRackNamesForDeletion = latestSelectedRackNames + hitRack
                                    }
                                    grabOffsetInCard = Offset(
                                        (startOffset.x - hitInfo.offset.x).coerceIn(0f, hitInfo.size.width.toFloat().coerceAtLeast(0f)),
                                        (startOffset.y - hitInfo.offset.y).coerceIn(0f, hitInfo.size.height.toFloat().coerceAtLeast(0f))
                                    )
                                    dragPointerInGrid = startOffset
                                    draggingRack = hitRack
                                },
                                onDragEnd = {
                                    if (activeRack != null) {
                                        if (wasSelectedAtStart && !didMove) {
                                            selectedRackNamesForDeletion = emptySet()
                                        }
                                        draggingRack = null
                                    }
                                    activeRack = null
                                },
                                onDragCancel = {
                                    if (activeRack != null) draggingRack = null
                                    activeRack = null
                                },
                                onDrag = { change, dragAmount ->
                                    val rack = activeRack ?: return@detectDragGesturesAfterLongPress
                                    change.consume()
                                    if (dragAmount != Offset.Zero) didMove = true
                                    updateDraggedRackPosition(rack, change.position)
                                }
                            )
                        }
                    },
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(rackNames, key = { it }) { rack ->
                    val rackItems = when (rack) {
                        NEW_ADDITIONS_RACK -> inventory.filter { it.bottle.bottleId in newAdditions }
                        else -> inventory.filter { rack in assignments[it.bottle.bottleId].orEmpty() }
                    }
                    val cover = rackItems.firstOrNull()?.let { wine ->
                        resolveWineImageModel(context, wine.imageAsset?.relativePath,
                            wine.definition.imageUrl.takeIf { wine.imageAsset == null })
                    }
                    val accent = when (rack) {
                        NEW_ADDITIONS_RACK -> Color(0xFF9B7734)
                        "Long-term aging" -> Color(0xFF6F3342)
                        "Daily drinkers" -> Color(0xFF647D5D)
                        else -> Color(0xFF77739A)
                    }
                    val manageable = rack != NEW_ADDITIONS_RACK
                    val selectable = assignmentBottleId != null && manageable
                    val selectedForDeletion = rack in selectedRackNamesForDeletion
                    val isDragging = draggingRack == rack
                    Card(
                        modifier = (if (isDragging) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().animateItem())
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                if (draggingRack == rack) {
                                    val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == rack }
                                    if (info != null) {
                                        val desiredTopLeft = dragPointerInGrid - grabOffsetInCard
                                        translationX = desiredTopLeft.x - info.offset.x
                                        translationY = desiredTopLeft.y - info.offset.y
                                    }
                                    scaleX = 1.04f
                                    scaleY = 1.04f
                                } else {
                                    translationX = 0f
                                    translationY = 0f
                                    scaleX = 1f
                                    scaleY = 1f
                                }
                            }
                            .clickable {
                                if (draggingRack != null) return@clickable
                                when {
                                    onRackPicked != null && manageable -> onRackPicked(rack)
                                    onRackPicked != null -> Unit
                                    selectable -> onAssignmentRackToggle(rack)
                                    assignmentBottleId != null -> Unit
                                    rackDeletionMode -> {
                                        selectedRackNamesForDeletion = if (selectedForDeletion) selectedRackNamesForDeletion - rack
                                        else selectedRackNamesForDeletion + rack
                                    }
                                    else -> onRackSelected(rack)
                                }
                            },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = if (isDragging) 8.dp else 2.dp)
                    ) {
                        Column {
                            Box(Modifier.fillMaxWidth().height(116.dp).background(
                                Brush.verticalGradient(listOf(accent.copy(alpha = .78f), accent))
                            )) {
                                if (cover != null) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context).data(cover).crossfade(true)
                                            .memoryCachePolicy(CachePolicy.ENABLED)
                                            .diskCachePolicy(if (cover is File) CachePolicy.DISABLED else CachePolicy.ENABLED).build(),
                                        contentDescription = "Bottle photo for $rack",
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .3f)))
                                }
                                if (selectable || rackDeletionMode) {
                                    Checkbox(
                                        checked = if (selectable) rack in selectedAssignmentRacks else selectedForDeletion,
                                        onCheckedChange = if (selectable) ({ onAssignmentRackToggle(rack) }) else null,
                                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                    )
                                }
                                Text(
                                    rack.take(1).uppercase(),
                                    style = MaterialTheme.typography.displayMedium,
                                    color = Color.White.copy(alpha = if (cover == null) .9f else .55f),
                                    fontWeight = FontWeight.Light,
                                    modifier = Modifier.align(Alignment.Center)
                                )
                                Surface(
                                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                                    shape = RoundedCornerShape(50), color = Color.White.copy(alpha = .92f)
                                ) {
                                    Text("${rackItems.sumOf { it.bottle.quantity }}", modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = accent)
                                }
                            }
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // The name spans the tile width; short
                                    // names that don't fill it are centred,
                                    // long ones still ellipsize.
                                    Text(rack, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        modifier = Modifier.weight(1f))
                                    if (rackDeletionMode && selectedForDeletion) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = "Selected for rack management",
                                            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    }
                                }
                                // Counts as two stacked pairs split by a
                                // vertical rule: number over its word
                                // (centred), wines on the left, total
                                // bottles on the right. Equal spacers
                                // either side put the rule equidistant
                                // from the two text blocks (not necessarily
                                // at the tile's centre).
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("${rackItems.size}",
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(if (rackItems.size == 1) "wine" else "wines",
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Box(Modifier.width(1.dp).height(26.dp)
                                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)))
                                    Spacer(Modifier.weight(1f))
                                    val bottleCount = rackItems.sumOf { it.bottle.quantity }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("$bottleCount",
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(if (bottleCount == 1) "bottle" else "bottles",
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                if (assignmentBottleId == null && !rackDeletionMode) {
                    item(key = "add_rack_tile") {
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                newRackName = ""
                                showCreateRackDialog = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column {
                                Box(
                                    Modifier.fillMaxWidth().height(116.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Create rack", tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(56.dp))
                                }
                                Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
                                    Text("New Rack", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            }
            if (rackDeletionMode) {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { selectedRackNamesForDeletion = emptySet() }, modifier = Modifier.weight(1f)) {
                        Text("Cancel")
                    }
                    if (selectedRackNamesForDeletion.size == 1 && deletableSelectedRackNames.isNotEmpty()) {
                        OutlinedButton(onClick = {
                            rackBeingEdited = deletableSelectedRackNames.single()
                            editedRackName = rackBeingEdited.orEmpty()
                            selectedRackNamesForDeletion = emptySet()
                        }, modifier = Modifier.weight(1f)) {
                            Text("Edit")
                        }
                    }
                    if (deletableSelectedRackNames.isNotEmpty()) {
                        Button(onClick = { showRackDeleteConfirmation = true }, modifier = Modifier.weight(1f)) {
                            Text(if (deletableSelectedRackNames.size == 1) "Delete" else "Delete ${deletableSelectedRackNames.size}")
                        }
                    }
                }
            }
            if (assignmentBottleId != null) {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = onCancelAssignment, modifier = Modifier.weight(1f)) { Text("Cancel") }
                    val canRemoveExisting = assignments[assignmentBottleId].orEmpty().isNotEmpty()
                    Button(onClick = onConfirmAssignment,
                        enabled = selectedAssignmentRacks.isNotEmpty() || canRemoveExisting,
                        modifier = Modifier.weight(1f)) {
                        Text(if (selectedAssignmentRacks.isEmpty() && canRemoveExisting) "Remove from racks"
                            else "Add to ${selectedAssignmentRacks.size} racks")
                    }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onRackSelected(null) }) { Icon(Icons.Default.ArrowBack, "All racks") }
                Column(Modifier.weight(1f)) {
                    Text(selectedRack, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("${displayed.sumOf { it.bottle.quantity }} bottles", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (canRemoveFromRack && selectedForRemoval.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${selectedForRemoval.size} selected", style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f))
                }
            }
            if (displayed.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(if (selectedRack == NEW_ADDITIONS_RACK) "Everything here has a tasting note or rating." else "No wines in this rack yet.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                androidx.compose.foundation.lazy.LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(displayed, key = { it.bottle.bottleId }) { item ->
                        val vintage = com.n8rtz.winetracker.data.local.displayVintage(item.bottle.vintage)
                        val key = item.definition.definitionId to vintage
                        val notes = notesMap[key].orEmpty()
                        val automaticNewAddition = notes.none { it.note.rating > 0.0 || !it.note.notes.isNullOrBlank() }
                        val selectionMode = selectedForRemoval.isNotEmpty()
                        val isSelected = item.bottle.bottleId in selectedForRemoval
                        WineCard(
                            producer = item.definition.maker,
                            wineName = item.definition.name,
                            vintage = vintage,
                            subregion = item.definition.subregion,
                            region = item.definition.region,
                            country = item.definition.country,
                            type = item.definition.type,
                            metadata = "Qty: ${item.bottle.quantity}",
                            price = item.bottle.price,
                            imageUrl = item.definition.imageUrl.takeIf { item.imageAsset == null },
                            imageLocalPath = item.imageAsset?.relativePath,
                            rating = ratingsMap[key],
                            trailingAction = if (selectionMode) {
                                {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = null,
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = MaterialTheme.colorScheme.primary,
                                            disabledCheckedColor = MaterialTheme.colorScheme.primary,
                                            disabledUncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                }
                            } else {
                                {
                                    RackQuickAddButton(
                                        automaticNewAddition = automaticNewAddition,
                                        onOpenRackSelection = { onOpenRackSelection(item.bottle.bottleId) }
                                    )
                                }
                            },
                            details = if (selectionMode) null else {
                                {
                                    RackAssignmentControl(
                                        currentRacks = assignments[item.bottle.bottleId].orEmpty(),
                                        automaticNewAddition = automaticNewAddition,
                                        onOpenRackSelection = { onOpenRackSelection(item.bottle.bottleId) }
                                    )
                                    val aromaNote = notes
                                        .sortedByDescending { it.note.dateTasted }
                                        .firstOrNull { it.note.sensoryData?.aromas.orEmpty().isNotEmpty() }
                                    if (aromaNote != null) {
                                        Text("Aromas · ${java.text.SimpleDateFormat("M/d/yy", java.util.Locale.getDefault()).format(java.util.Date(aromaNote.note.dateTasted))}",
                                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        AromaChips(
                                            aromaNote.note.sensoryData?.aromas.orEmpty(),
                                            maxVisible = 7,
                                            onOverflowClick = { onNoteClick(aromaNote.note.noteId) }
                                        )
                                    }
                                    if (notes.isNotEmpty()) {
                                        OutlinedButton(onClick = { onTastingNotesClick(item.definition.definitionId, item.bottle.vintage) }) {
                                            Icon(Icons.Default.Description, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Notes")
                                        }
                                    }
                                    TextButton(onClick = { onWineClick(item.bottle.bottleId) }, contentPadding = PaddingValues(0.dp)) {
                                        Text("Wine details")
                                    }
                                }
                            },
                            onClick = {
                                if (selectionMode) {
                                    selectedForRemoval = if (isSelected) selectedForRemoval - item.bottle.bottleId
                                    else selectedForRemoval + item.bottle.bottleId
                                }
                            },
                            onLongClick = if (canRemoveFromRack) {
                                { selectedForRemoval = selectedForRemoval + item.bottle.bottleId }
                            } else null
                        )
                    }
                }
            }
            if (canRemoveFromRack && selectedForRemoval.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(onClick = { selectedForRemoval = emptySet() }, modifier = Modifier.weight(1f)) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            selectedRack?.let { onRemoveFromRack(selectedForRemoval, it) }
                            selectedForRemoval = emptySet()
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Remove from rack") }
                }
            }
        }
    }
    if (showRackDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showRackDeleteConfirmation = false },
            title = { Text(if (deletableSelectedRackNames.size == 1) "Delete rack?" else "Delete racks?") },
            text = {
                Text("${deletableSelectedRackNames.joinToString(", ")} will be deleted. Wines will remain in your cellar, but their assignments to these racks will be removed.")
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteRacks(deletableSelectedRackNames)
                    selectedRackNamesForDeletion = emptySet()
                    showRackDeleteConfirmation = false
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showRackDeleteConfirmation = false }) { Text("Cancel") } }
        )
    }
    if (rackBeingEdited != null) {
        val oldName = rackBeingEdited!!
        val candidate = editedRackName.trim()
        val duplicate = rackNames.any { it != oldName && it.equals(candidate, ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { rackBeingEdited = null },
            title = { Text("Edit rack name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editedRackName,
                        onValueChange = { editedRackName = it },
                        label = { Text("Rack name") },
                        singleLine = true,
                        isError = candidate.isNotEmpty() && (duplicate || '|' in candidate)
                    )
                    if (candidate.isNotEmpty() && duplicate) {
                        Text("A rack with this name already exists.", color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = candidate.isNotEmpty() && !duplicate && '|' !in candidate,
                    onClick = {
                        onRenameRack(oldName, candidate)
                        rackBeingEdited = null
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { rackBeingEdited = null }) { Text("Cancel") } }
        )
    }
    if (showCreateRackDialog) {
        val candidate = newRackName.trim()
        val duplicate = rackNames.any { it.equals(candidate, ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { showCreateRackDialog = false },
            title = { Text("Create rack") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Give this rack a name.")
                    OutlinedTextField(
                        value = newRackName,
                        onValueChange = { newRackName = it },
                        label = { Text("Rack name") },
                        singleLine = true,
                        isError = candidate.isNotEmpty() && (duplicate || '|' in candidate)
                    )
                    if (candidate.isNotEmpty() && duplicate) {
                        Text("A rack with this name already exists.", color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = candidate.isNotEmpty() && !duplicate && '|' !in candidate,
                    onClick = {
                        onCreateRack(candidate)
                        showCreateRackDialog = false
                        newRackName = ""
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateRackDialog = false }) { Text("Cancel") }
            }
        )
    }
}
