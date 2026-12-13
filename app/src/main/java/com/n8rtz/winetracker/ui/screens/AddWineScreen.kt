package com.n8rtz.winetracker.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.n8rtz.winetracker.data.repository.WineRepository
import com.n8rtz.winetracker.data.local.HsvColor
import com.n8rtz.winetracker.data.local.matchesWineSearch
import com.n8rtz.winetracker.ui.components.DefaultColorField
import com.n8rtz.winetracker.scanner.LabelScanState
import com.n8rtz.winetracker.scanner.ScanTimerSettings
import com.n8rtz.winetracker.scanner.WineNameDesignationSettings
import com.n8rtz.winetracker.scanner.AddWineDraft
import com.n8rtz.winetracker.scanner.AddWineDraftStore
import com.n8rtz.winetracker.scanner.isBusy
import com.n8rtz.winetracker.scanner.scanProgressFraction
import com.n8rtz.winetracker.scanner.scanStepLabel
import com.n8rtz.winetracker.scanner.WineLabelFraming
import com.n8rtz.winetracker.ui.components.LabelScanCameraPreview
import com.n8rtz.winetracker.ui.components.UnsavedChangesDialog
import com.n8rtz.winetracker.viewmodels.WineViewModel
import com.n8rtz.winetracker.viewmodels.ScannerViewModel
import java.util.Calendar
import com.yourapp.wine.capture.ScanReport
import com.yourapp.wine.fill.FieldId
import com.yourapp.wine.merge.TextNorm
import com.yourapp.wine.ocr.TokenRecord
import com.yourapp.wine.ui.ScanFormState
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddWineScreen(
    viewModel: WineViewModel,
    scannerViewModel: ScannerViewModel,
    onWineAdded: () -> Unit,
    onClose: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val formScrollState = rememberScrollState()
    val labelScanState by scannerViewModel.labelScanState.collectAsState()
    // Developer option (Settings): time the whole label recognition.
    val showScanTimer = ScanTimerSettings.isEnabled(context)
    val allDefinitions by viewModel.allDefinitions.collectAsState(initial = emptyList())
    var cameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraReady by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    // Informational scan notices (unreadable label, busy picker, backup failure): shown like
    // cameraError but never disables the shutter — a stale notice must not wedge the camera.
    var scanHint by remember { mutableStateOf<String?>(null) }
    // Bumped by bind-failure retry to force a full preview remount (fresh CameraX binding).
    var cameraMountKey by remember { mutableStateOf(0) }
    // Confirm/retake hold: the photo waits here until the user confirms (scan starts) or retakes.
    // Rotation-safe (id + path only); the file is deleted unless the scan consumes it.
    var holdRequestId by rememberSaveable { mutableStateOf<Long?>(null) }
    var holdPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
    var holdConsumed by remember { mutableStateOf(false) }
    val scaffoldState = rememberBottomSheetScaffoldState()
    val scope = rememberCoroutineScope()
    var drawerPeekHeight by remember { mutableStateOf(IDLE_PEEK_HEIGHT) }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraPermissionGranted = granted
        if (granted) {
            cameraError = null
            scanHint = null
        } else {
            cameraError = "Camera permission is needed to scan a wine label. You can still enter the wine manually."
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            cameraError = null
            scanHint = null
            if (!scannerViewModel.onLabelPhotoSelected(uri)) scanHint = "Wait for the previous scan to finish, then choose the photo again."
        }
    }
    // Rotation must not cancel the confirm hold's pending request (the hold id/path survive
    // via rememberSaveable); only a real leave/stop cancels it.
    DisposableEffect(lifecycleOwner, scannerViewModel) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && !isChangingConfigurations(context))
                scannerViewModel.cancelPendingLabelCapture()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (!isChangingConfigurations(context)) scannerViewModel.cancelPendingLabelCapture()
        }
    }
    
    val draftStore = remember(context) { AddWineDraftStore(context) }
    val initialDraft = remember { draftStore.load() }
    var keepDraft by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var maker by remember { mutableStateOf(initialDraft.maker) }
    var name by remember { mutableStateOf(initialDraft.name) }
    var vintage by remember { mutableStateOf(initialDraft.vintage) }
    var type by remember { mutableStateOf(initialDraft.type) }
    var quantity by remember { mutableStateOf(initialDraft.quantity) }
    var price by remember { mutableStateOf(initialDraft.price) }
    var drinkingWindowStart by remember { mutableStateOf(initialDraft.windowStart) }
    var drinkingWindowEnd by remember { mutableStateOf(initialDraft.windowEnd) }
    var defaultColorHsv by remember { mutableStateOf<HsvColor?>(null) }

    var selectedCountry by remember { mutableStateOf(initialDraft.country) }
    var selectedRegion by remember { mutableStateOf(initialDraft.region) }
    var selectedAppellation by remember { mutableStateOf(initialDraft.subregion) }

    var scanForm by remember { mutableStateOf(initialDraft.formState()) }
    var lastScanReport by remember { mutableStateOf<ScanReport?>(null) }
    // OCR lines the last scan did not assign to any field; offered as
    // one-tap additions under the wine name (see UnassignedLineChips).
    var unassignedLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var showScanTimingsPopup by remember { mutableStateOf(false) }
    var lastScanId by remember { mutableStateOf(0L) }
    // Camera-first screen: ask once ever, so re-entering Add Wine never re-prompts.
    LaunchedEffect(Unit) {
        if (!cameraPermissionGranted && !draftStore.wasCameraPrompted()) {
            draftStore.markCameraPrompted()
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    // Leaving Add Wine blanks the form: back, tab switch and Save all dispose this screen, and
    // the states above are fresh on return. Rotation keeps the draft (recreated below); process
    // death keeps it for scan-return recovery; a running scan is never cancelled by leaving.
    DisposableEffect(Unit) {
        onDispose { if (!isChangingConfigurations(context)) draftStore.clear() }
    }
    // An unconfirmed hold file is orphaned by leaving (or by rotation-safe clearing); the scan
    // owns it once confirmed. Deletion is idempotent, so the retake path shares this cleanup.
    val latestHoldConsumed = rememberUpdatedState(holdConsumed)
    DisposableEffect(holdPhotoPath) {
        val heldPath = holdPhotoPath
        onDispose {
            if (!isChangingConfigurations(context) && latestHoldConsumed.value != true) {
                heldPath?.let { runCatching { File(it).delete() } }
            }
        }
    }
    val currentYear = Calendar.getInstance().get(Calendar.YEAR)
    val syncFormToInputs = {
        maker = scanForm.fields.getValue(FieldId.PRODUCER).value
        name = scanForm.fields.getValue(FieldId.WINE_NAME).value
        vintage = scanForm.fields.getValue(FieldId.VINTAGE).value
        selectedCountry = scanForm.fields.getValue(FieldId.COUNTRY).value
        selectedRegion = scanForm.fields.getValue(FieldId.REGION).value
        selectedAppellation = scanForm.fields.getValue(FieldId.SUBREGION).value
    }
    val formValues = { mapOf(FieldId.PRODUCER to maker, FieldId.WINE_NAME to name, FieldId.VINTAGE to vintage,
        FieldId.COUNTRY to selectedCountry, FieldId.REGION to selectedRegion, FieldId.SUBREGION to selectedAppellation) }
    val currentDraft = {
        AddWineDraft(maker, name, vintage, type, quantity, price, drinkingWindowStart, drinkingWindowEnd,
            selectedCountry, selectedRegion, selectedAppellation,
            scanForm.fields.filterValues { it.edited }.keys)
    }
    // Same unsaved-changes prompt as the other editors: leaving with a
    // changed form asks first. "Save" keeps the auto-saved draft for next
    // time; "Don't save" clears it.
    var showUnsavedChangesDialog by remember { mutableStateOf(false) }
    fun requestClose() {
        if (currentDraft() != initialDraft) showUnsavedChangesDialog = true else onClose()
    }
    BackHandler(onBack = ::requestClose)
    SideEffect { if (keepDraft) draftStore.save(currentDraft()) }
    val clearField: (FieldId) -> Unit = { field ->
        scanForm = scanForm.clearSuggestion(field, lastScanReport?.fill, formValues(), currentYear)
        syncFormToInputs()
    }
    val requestScan: () -> Unit = {
        Log.d("WineTracker", "Shutter tapped: state=" + labelScanState.javaClass.simpleName +
            " busy=" + labelScanState.isBusy + " permission=" + cameraPermissionGranted +
            " ready=" + cameraReady + " error=" + cameraError)
        if (!labelScanState.isBusy) {
            cameraError = null
            scanHint = null
            if (cameraPermissionGranted) Log.d("WineTracker", "Shutter: requestCapture returned " + scannerViewModel.requestLabelScan())
            else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    val clearIcon: @Composable (FieldId, String) -> Unit = { field, value ->
        if (value.isNotBlank()) IconButton(onClick = { clearField(field) }, enabled = !labelScanState.isBusy) {
            Icon(Icons.Default.Close, contentDescription = "Clear ${field.name.lowercase().replace('_', ' ')}")
        }
    }
    // After a field's X is used, the smoothed candidates the pipeline
    // detected but didn't choose become one-tap chips under that field
    // (choices are computed by clearSuggestion; selectChoice applies one).
    val scanChoiceChips: @Composable (FieldId) -> Unit = { field ->
        val review = scanForm.fields.getValue(field)
        if (review.clearedByUser && review.value.isBlank() && review.choices.isNotEmpty()) {
            ScanAlternativeChips(review.choices.map { it.value }) { value ->
                scanForm = scanForm.selectChoice(field, value)
                syncFormToInputs()
            }
        }
    }
    LaunchedEffect(cameraPermissionGranted) {
        if (cameraPermissionGranted) {
            focusManager.clearFocus()
            scannerViewModel.warmLabelScanner()
        }
    }
    // OCR done: the drawer slides up to the full entry form, then the form scrolls to top.
    // Separated from the dismissal above so interrupting the animation loses nothing.
    LaunchedEffect(lastScanId) {
        if (lastScanId != 0L) {
            if (showScanTimer) showScanTimingsPopup = true
            scaffoldState.bottomSheetState.expand()
            formScrollState.scrollTo(0)
        }
    }
    // Drawer detents: skinny handle card at rest, progress peek while busy — never during the
    // confirm hold, when the user is deciding rather than waiting. Only steers a collapsed
    // drawer; an expanded drawer stays where the user put it.
    val showDrawerProgress = labelScanState.isBusy && holdPhotoPath == null
    LaunchedEffect(showDrawerProgress) {
        drawerPeekHeight = if (showDrawerProgress) PROGRESS_PEEK_HEIGHT else IDLE_PEEK_HEIGHT
        withFrameNanos {}; withFrameNanos {}
        val sheet = scaffoldState.bottomSheetState
        // Never yank a drawer that's on its way to full: the completion expand runs
        // concurrently with this reset, and retargeting it to peek kills the slide-up.
        if (sheet.currentValue == SheetValue.PartiallyExpanded &&
            sheet.targetValue == SheetValue.PartiallyExpanded) sheet.partialExpand()
    }
    LaunchedEffect((labelScanState as? LabelScanState.Review)?.requestId) {
        val review = labelScanState as? LabelScanState.Review ?: return@LaunchedEffect
        val values = mapOf(FieldId.PRODUCER to maker, FieldId.WINE_NAME to name, FieldId.VINTAGE to vintage,
            FieldId.COUNTRY to selectedCountry, FieldId.REGION to selectedRegion, FieldId.SUBREGION to selectedAppellation)
        // Naming scheme (Settings): append a detected designation phrase
        // (e.g. Gran Reserva) to the suggested wine name before the form
        // applies it, so it lands as an ordinary scanner suggestion.
        val formFill = WineNameDesignationSettings.appendDetectedDesignation(
            review.result.fill, review.result.tokens.map { it.textRaw },
            WineNameDesignationSettings.isEnabled(context), WineNameDesignationSettings.designations(context))
        scanForm = scanForm.apply(formFill, values)
        maker = scanForm.fields.getValue(FieldId.PRODUCER).value
        name = scanForm.fields.getValue(FieldId.WINE_NAME).value
        vintage = scanForm.fields.getValue(FieldId.VINTAGE).value
        selectedCountry = scanForm.fields.getValue(FieldId.COUNTRY).value
        selectedRegion = scanForm.fields.getValue(FieldId.REGION).value
        selectedAppellation = scanForm.fields.getValue(FieldId.SUBREGION).value
        lastScanReport = review.result
        // Whatever the scan read but assigned nowhere becomes one-tap
        // additions under the wine name.
        unassignedLines = unassignedOcrLines(review.result.tokens, scanForm.fields.values.map { it.value })
        scanHint = if (review.result.fill.fields.values.all { it.state == com.yourapp.wine.fill.UiState.RED })
            review.result.fill.overallHint ?: "Could not read the label — retake or enter details manually" else null
        // Acknowledge the result even if the draft backup fails: a stuck Review bricks the
        // whole scanner (shutter silently rejected, gallery "wait"), while a lost backup
        // only costs restart recovery — and the filled form above is kept either way.
        val draftSaved = draftStore.save(currentDraft(), synchronous = true) || draftStore.save(currentDraft(), synchronous = true)
        if (!draftSaved) scanHint = "Scan result kept, but this device refused the backup — it won't survive a restart"
        scannerViewModel.dismissLabelScan(review.requestId)
        // Last: drives the completion-UI effect below. Everything above is non-suspending,
        // so a mid-animation drag, tab switch or rotation can never skip the dismissal.
        lastScanId = review.requestId
    }

    val availableCountries = (
        WineRepository.Companion.locationData.keys +
            allDefinitions.mapNotNull { it.country.trim().takeIf(String::isNotEmpty) } +
            listOfNotNull(selectedCountry.takeIf(String::isNotEmpty))
        ).distinct().sorted()
    val availableRegions = if (selectedCountry.isNotEmpty()) {
        (
            WineRepository.Companion.locationData[selectedCountry]?.keys.orEmpty() +
                allDefinitions
                    .filter { it.country.trim().equals(selectedCountry, ignoreCase = true) }
                    .mapNotNull { it.region?.trim()?.takeIf(String::isNotEmpty) } +
                listOfNotNull(selectedRegion.takeIf(String::isNotEmpty))
            ).distinct().sorted()
    } else emptyList()
    val availableAppellations = if (selectedCountry.isNotEmpty() && selectedRegion.isNotEmpty()) {
        (
            WineRepository.Companion.locationData[selectedCountry]?.get(selectedRegion).orEmpty() +
                allDefinitions
                    .filter {
                        it.country.trim().equals(selectedCountry, ignoreCase = true) &&
                            it.region?.trim().equals(selectedRegion, ignoreCase = true)
                    }
                    .mapNotNull { it.subregion?.trim()?.takeIf(String::isNotEmpty) } +
                listOfNotNull(selectedAppellation.takeIf(String::isNotEmpty))
            ).distinct().sorted()
    } else emptyList()

    // NV first: the most common non-year choice shouldn't sit below a century of scrolling.
    val vintages = listOf("NV") + (currentYear downTo 1900).map { it.toString() }
    val processingStill = (labelScanState as? LabelScanState.Processing)?.photoPath
    val confirmingPhoto = holdPhotoPath
    // The camera is only on while the user is actively framing a shot: the preview unmounts
    // (releasing the camera) for the confirm still, for the analysis, and whenever the drawer
    // is expanded to the form. Readiness is re-reported when the preview remounts, and
    // backgrounding releases the camera via the lifecycle binding.
    val drawerExpanded = scaffoldState.bottomSheetState.currentValue == SheetValue.Expanded
    val liveCamera = cameraPermissionGranted && confirmingPhoto == null && processingStill == null && !drawerExpanded
    LaunchedEffect(processingStill != null) {
        if (processingStill != null) cameraReady = false
    }
    BottomSheetScaffold(
        scaffoldState = scaffoldState,
        sheetPeekHeight = drawerPeekHeight,
        sheetDragHandle = { DrawerHandleCard() },
        sheetContent = {
            if (showDrawerProgress) DrawerScanProgress(labelScanState, showScanTimer)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(formScrollState)
                    .imePadding()
            ) {
            // Form Section
            Column(modifier = Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Add New Wine", style = MaterialTheme.typography.titleLarge)
                (cameraError ?: scanHint ?: (labelScanState as? LabelScanState.Error)?.message)?.let { message ->
                    Text(
                        message,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (showScanTimer) lastScanReport?.let { report ->
                    Text(
                        "Recognition took ${ScanTimerSettings.formatDuration(report.elapsedMs)}",
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (showScanTimingsPopup && showScanTimer) lastScanReport?.let { report ->
                    val stageLines = report.diagnostics.stages.map { timing ->
                        scanStageLabel(timing.stage) to timing.ms
                    }
                    val detailLines = report.diagnostics.detailStages.map { timing ->
                        scanStageLabel(timing.stage) to timing.ms
                    }
                    val shareText = buildString {
                        appendLine("Label recognition time")
                        report.diagnostics.stages.forEach { timing ->
                            appendLine("${scanStageLabel(timing.stage)}: ${ScanTimerSettings.formatDurationWithMs(timing.ms)}")
                            if (timing.stage == com.yourapp.wine.diagnostics.ScanStage.FILL) {
                                detailLines.forEach { (label, ms) ->
                                    appendLine("  $label: ${ScanTimerSettings.formatDurationWithMs(ms)}")
                                }
                            }
                        }
                        if (stageLines.isNotEmpty()) appendLine("—")
                        appendLine("Total: ${ScanTimerSettings.formatDurationWithMs(report.elapsedMs)}")
                    }.trimEnd()
                    AlertDialog(
                        onDismissRequest = { showScanTimingsPopup = false },
                        title = { Text("Recognition time") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                report.diagnostics.stages.forEach { timing ->
                                    Row(Modifier.fillMaxWidth()) {
                                        Text(scanStageLabel(timing.stage), style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f))
                                        Text(ScanTimerSettings.formatDurationWithMs(timing.ms),
                                            style = MaterialTheme.typography.bodyMedium)
                                    }
                                    if (timing.stage == com.yourapp.wine.diagnostics.ScanStage.FILL) {
                                        detailLines.forEach { (label, ms) ->
                                            Row(Modifier.fillMaxWidth().padding(start = 16.dp)) {
                                                Text(label, style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.weight(1f))
                                                Text(ScanTimerSettings.formatDurationWithMs(ms),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                                if (stageLines.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                Row(Modifier.fillMaxWidth()) {
                                    Text("Total", style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Text(ScanTimerSettings.formatDurationWithMs(report.elapsedMs),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold)
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(shareText))
                                showScanTimingsPopup = false
                            }) { Text("Copy to clipboard") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showScanTimingsPopup = false }) { Text("Close") }
                        }
                    )
                }

                // Autocomplete Producer Search
                var producerSearchExpanded by remember(lastScanId) { mutableStateOf(false) }
                ExposedDropdownMenuBox(
                    expanded = producerSearchExpanded,
                    onExpandedChange = { producerSearchExpanded = !producerSearchExpanded },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = maker,
                        onValueChange = { 
                            maker = it
                            scanForm = scanForm.edit(FieldId.PRODUCER, it)
                            producerSearchExpanded = true
                        },
                        label = { Text("Producer / Winery") },
                        trailingIcon = { Row(verticalAlignment = Alignment.CenterVertically) {
                            clearIcon(FieldId.PRODUCER, maker)
                            Icon(Icons.Default.Search, contentDescription = "Search producers")
                        } },
                        modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, true)
                    )
                    
                    val filteredDefs = allDefinitions.filter { matchesWineSearch(maker, it.maker) }.distinctBy { it.maker }
                    if (maker.isNotEmpty() && filteredDefs.isNotEmpty()) {
                        ExposedDropdownMenu(
                            expanded = producerSearchExpanded, 
                            onDismissRequest = { producerSearchExpanded = false },
                            modifier = Modifier.heightIn(max = 200.dp)
                        ) {
                            filteredDefs.take(5).forEach { def ->
                                DropdownMenuItem(
                                    text = { Text(def.maker) },
                                    onClick = {
                                        maker = def.maker
                                        scanForm = scanForm.edit(FieldId.PRODUCER, def.maker)
                                        // Auto-fill location if known
                                        selectedCountry = def.country
                                        selectedRegion = def.region ?: ""
                                        selectedAppellation = def.subregion ?: ""
                                        scanForm = scanForm.edit(FieldId.COUNTRY, selectedCountry)
                                            .edit(FieldId.REGION, selectedRegion).edit(FieldId.SUBREGION, selectedAppellation)
                                        type = def.type
                                        defaultColorHsv = def.defaultColorHsv
                                        producerSearchExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }


                scanChoiceChips(FieldId.PRODUCER)

                // Autocomplete Wine Name Search
                var nameSearchExpanded by remember(lastScanId) { mutableStateOf(false) }
                // The "also seen on the label" addition chips stay
                // hidden until the user taps into the wine-name field
                // (i.e. signals they are about to edit it); while
                // hidden they occupy no space in the form at all.
                var nameFieldFocused by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(
                    expanded = nameSearchExpanded,
                    onExpandedChange = { nameSearchExpanded = !nameSearchExpanded },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { 
                            name = it
                            scanForm = scanForm.edit(FieldId.WINE_NAME, it)
                            nameSearchExpanded = true
                        },
                        label = { Text("Wine Name") },
                        trailingIcon = { Row(verticalAlignment = Alignment.CenterVertically) {
                            clearIcon(FieldId.WINE_NAME, name)
                            Icon(Icons.Default.Search, contentDescription = "Search wine names")
                        } },
                        modifier = Modifier.fillMaxWidth()
                            .onFocusChanged { nameFieldFocused = it.isFocused }
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, true)
                    )

                    val filteredNames = allDefinitions
                        .filter { 
                            (maker.isBlank() || it.maker.equals(maker, ignoreCase = true)) && 
                            it.name.contains(name, ignoreCase = true) 
                        }
                        .distinctBy { it.name }
                    
                    if (name.isNotEmpty() && filteredNames.isNotEmpty()) {
                        ExposedDropdownMenu(
                            expanded = nameSearchExpanded, 
                            onDismissRequest = { nameSearchExpanded = false },
                            modifier = Modifier.heightIn(max = 200.dp)
                        ) {
                            filteredNames.take(5).forEach { def ->
                                DropdownMenuItem(
                                    text = { Text(def.name) },
                                    onClick = {
                                        name = def.name
                                        scanForm = scanForm.edit(FieldId.WINE_NAME, def.name)
                                        // Auto-fill other details if not already set or if selecting this name provides them
                                        if (maker.isBlank()) {
                                            maker = def.maker
                                            scanForm = scanForm.edit(FieldId.PRODUCER, def.maker)
                                        }
                                        selectedCountry = def.country
                                        selectedRegion = def.region ?: ""
                                        selectedAppellation = def.subregion ?: ""
                                        scanForm = scanForm.edit(FieldId.COUNTRY, selectedCountry)
                                            .edit(FieldId.REGION, selectedRegion).edit(FieldId.SUBREGION, selectedAppellation)
                                        type = def.type
                                        defaultColorHsv = def.defaultColorHsv
                                        nameSearchExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                // One-tap additions: lines the scan read but assigned to
                // no field (e.g. a designation). Tapping appends the line
                // to the wine name and removes its chip.
                scanChoiceChips(FieldId.WINE_NAME)
                if (nameFieldFocused) UnassignedLineChips(unassignedLines) { line ->
                    val appended = if (name.isBlank()) line else "$name $line"
                    name = appended
                    scanForm = scanForm.edit(FieldId.WINE_NAME, appended)
                    unassignedLines = unassignedLines - line
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Vintage Dropdown
                    var vintageExpanded by remember(lastScanId) { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = vintageExpanded,
                        onExpandedChange = { vintageExpanded = !vintageExpanded },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = vintage,
                            onValueChange = { vintage = it; scanForm = scanForm.edit(FieldId.VINTAGE, it) },
                            label = { Text("Vintage") },
                            trailingIcon = { Row(verticalAlignment = Alignment.CenterVertically) {
                                clearIcon(FieldId.VINTAGE, vintage)
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = vintageExpanded)
                            } },
                            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, true),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        ExposedDropdownMenu(
                            expanded = vintageExpanded, 
                            onDismissRequest = { vintageExpanded = false },
                            modifier = Modifier.heightIn(max = 200.dp) // Scrollable list constraint
                        ) {
                            vintages.forEach { year ->
                                DropdownMenuItem(
                                    text = { Text(year) },
                                    onClick = {
                                        vintage = year
                                        scanForm = scanForm.edit(FieldId.VINTAGE, year)
                                        vintageExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    
                    // Simple Type Dropdown
                    var typeExpanded by remember(lastScanId) { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = typeExpanded,
                        onExpandedChange = { typeExpanded = !typeExpanded },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = type,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Type") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) },
                            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true)
                        )
                        ExposedDropdownMenu(expanded = typeExpanded, onDismissRequest = { typeExpanded = false }) {
                            listOf("Red", "White", "Sparkling", "Rose", "Dessert").forEach { selection ->
                                DropdownMenuItem(
                                    text = { Text(selection) },
                                    onClick = {
                                        type = selection
                                        typeExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }


                // Quantity sits with the headline fields, not buried
                // under Geography: stepper buttons flank the editable
                // count, clamped to 1..999 (a blank field saves as 1).
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val quantityValue = quantity.toIntOrNull() ?: 1
                    Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { quantity = (quantityValue - 1).coerceAtLeast(1).toString() },
                            enabled = quantityValue > 1,
                            modifier = Modifier.size(36.dp)
                        ) { Icon(Icons.Default.Remove, contentDescription = "Decrease quantity") }
                        OutlinedTextField(
                            value = quantity,
                            onValueChange = { quantity = it.filter { character -> character.isDigit() }.take(3) },
                            label = { Text("Qty") },
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true
                        )
                        IconButton(
                            onClick = { quantity = (quantityValue + 1).coerceAtMost(999).toString() },
                            modifier = Modifier.size(36.dp)
                        ) { Icon(Icons.Default.Add, contentDescription = "Increase quantity") }
                    }
                    OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Price") }, prefix = { Text("$") }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }

                scanChoiceChips(FieldId.VINTAGE)

                // Cascading Geography Section
                Text("Geography", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))

                // Country Dropdown
                var countryExpanded by remember(lastScanId) { mutableStateOf(false) }
                ExposedDropdownMenuBox(
                    expanded = countryExpanded,
                    onExpandedChange = { countryExpanded = !countryExpanded },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = selectedCountry,
                        onValueChange = { selectedCountry = it; scanForm = scanForm.edit(FieldId.COUNTRY, it) },
                        label = { Text("Country") },
                        trailingIcon = { Row(verticalAlignment = Alignment.CenterVertically) {
                            clearIcon(FieldId.COUNTRY, selectedCountry)
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = countryExpanded)
                        } },
                        modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, true)
                    )
                    ExposedDropdownMenu(
                        expanded = countryExpanded, 
                        onDismissRequest = { countryExpanded = false },
                        modifier = Modifier.heightIn(max = 300.dp)
                    ) {
                        availableCountries.forEach { country ->
                            DropdownMenuItem(
                                text = { Text(country) },
                                onClick = {
                                    if (selectedCountry != country.toString()) {
                                        selectedCountry = country.toString()
                                        scanForm = scanForm.edit(FieldId.COUNTRY, selectedCountry)
                                        selectedRegion = "" // Reset children
                                        selectedAppellation = ""
                                        scanForm = scanForm.edit(FieldId.REGION, "").edit(FieldId.SUBREGION, "")
                                    }
                                    countryExpanded = false
                                }
                            )
                        }
                    }
                }


                scanChoiceChips(FieldId.COUNTRY)

                // Region stays visible and editable even when the fixture gazetteer has no suggestions.
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {

                    var regionExpanded by remember(lastScanId) { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = regionExpanded,
                        onExpandedChange = { regionExpanded = !regionExpanded },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = selectedRegion,
                            onValueChange = { selectedRegion = it; scanForm = scanForm.edit(FieldId.REGION, it) },
                            label = { Text("Region") },
                            trailingIcon = { Row(verticalAlignment = Alignment.CenterVertically) {
                                clearIcon(FieldId.REGION, selectedRegion)
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = regionExpanded)
                            } },
                            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, true)
                        )
                        ExposedDropdownMenu(
                            expanded = regionExpanded, 
                            onDismissRequest = { regionExpanded = false },
                            modifier = Modifier.heightIn(max = 300.dp)
                        ) {
                            availableRegions.forEach { region ->
                                DropdownMenuItem(
                                    text = { Text(region) },
                                    onClick = {
                                        if (selectedRegion != region.toString()) {
                                            selectedRegion = region.toString()
                                            scanForm = scanForm.edit(FieldId.REGION, selectedRegion)
                                            selectedAppellation = "" // Reset child
                                            scanForm = scanForm.edit(FieldId.SUBREGION, "")
                                        }
                                        regionExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    scanChoiceChips(FieldId.REGION)
                }

                if(selectedAppellation.isNotBlank() && selectedRegion.isBlank()) {
                    Text("Select or enter a Region before saving a Subregion.",color=MaterialTheme.colorScheme.error)
                }
                // Subregion stays visible and editable for boutique/unknown wines.
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {

                    var appellationExpanded by remember(lastScanId) { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = appellationExpanded,
                        onExpandedChange = { appellationExpanded = !appellationExpanded },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = selectedAppellation,
                            onValueChange = { selectedAppellation = it; scanForm = scanForm.edit(FieldId.SUBREGION, it) },
                            label = { Text("Subregion / Appellation") },
                            trailingIcon = { Row(verticalAlignment = Alignment.CenterVertically) {
                                clearIcon(FieldId.SUBREGION, selectedAppellation)
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = appellationExpanded)
                            } },
                            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, true)
                        )
                        ExposedDropdownMenu(
                            expanded = appellationExpanded, 
                            onDismissRequest = { appellationExpanded = false },
                            modifier = Modifier.heightIn(max = 300.dp)
                        ) {
                            availableAppellations.forEach { appellation ->
                                DropdownMenuItem(
                                    text = { Text(appellation) },
                                    onClick = {
                                        selectedAppellation = appellation
                                        scanForm = scanForm.edit(FieldId.SUBREGION, selectedAppellation)
                                        appellationExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    scanChoiceChips(FieldId.SUBREGION)
                }

                Text("Drinking Window (Optional)", style = MaterialTheme.typography.titleSmall)
                val startYear = drinkingWindowStart.toIntOrNull()
                val endYear = drinkingWindowEnd.toIntOrNull()
                val yearsAreComplete = (drinkingWindowStart.isBlank() || drinkingWindowStart.length == 4) &&
                        (drinkingWindowEnd.isBlank() || drinkingWindowEnd.length == 4)
                val isWindowValid = yearsAreComplete && (startYear == null || endYear == null || startYear <= endYear)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = drinkingWindowStart,
                        onValueChange = { drinkingWindowStart = it.filter { character -> character.isDigit() }.take(4) },
                        label = { Text("Start year") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = drinkingWindowEnd,
                        onValueChange = { drinkingWindowEnd = it.filter { character -> character.isDigit() }.take(4) },
                        label = { Text("End year") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }

                if (!isWindowValid) {
                    Text(
                        if (!yearsAreComplete) "Enter each drinking-window year as four digits."
                        else "Start year must be no later than the end year.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
                DefaultColorField(
                    color = defaultColorHsv,
                    onColorChange = { defaultColorHsv = it }
                )
                saveError?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Button(
                    enabled = (selectedAppellation.isBlank() || selectedRegion.isNotBlank()) && isWindowValid && maker.isNotBlank() && name.isNotBlank() && !labelScanState.isBusy && !saving,
                    onClick = {
                        saving = true
                        saveError = null
                        viewModel.addWine(
                            maker = maker,
                            name = name,
                            vintage = vintage,
                            type = type,
                            country = selectedCountry,
                            region = selectedRegion.takeIf { it.isNotEmpty() },
                            subregion = selectedAppellation.takeIf { it.isNotEmpty() },
                            quantity = quantity.toIntOrNull() ?: 1,
                            price = price.toDoubleOrNull(),
                            drinkingWindowStart = drinkingWindowStart.toIntOrNull(),
                            drinkingWindowEnd = drinkingWindowEnd.toIntOrNull(),
                            defaultColorHsv = defaultColorHsv,
                            onComplete = { success ->
                                saving = false
                                if (success) {
                                    keepDraft = false
                                    draftStore.clear()
                                    onWineAdded()
                                } else saveError = "Could not save the wine. Your draft is still here; please try again."
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Save to Cellar")
                }
            }
            }
        }
    ) {
        AddWineCameraLayer(
            liveCamera = liveCamera,
            previewKey = cameraMountKey,
            drawerExpanded = drawerExpanded,
            frozenPath = confirmingPhoto ?: processingStill,
            showGuide = cameraPermissionGranted && confirmingPhoto == null,
            cameraReady = cameraReady,
            cameraError = cameraError,
            scanHint = scanHint,
            scanState = labelScanState,
            isConfirming = confirmingPhoto != null,
            controlsBottomPadding = drawerPeekHeight + 16.dp,
            scannerViewModel = scannerViewModel,
            onCameraError = { cameraError = it },
            onCameraReadyChanged = { ready ->
                cameraReady = ready
                if (ready) { cameraError = null; scanHint = null }
            },
            onPhotoTaken = { requestId, photoFile ->
                holdConsumed = false
                holdRequestId = requestId
                holdPhotoPath = photoFile.absolutePath
                // Start recognizing speculatively behind the confirm
                // screen; retaking cancels it. The timer still starts
                // at confirmation.
                scannerViewModel.onLabelPhotoTaken(requestId, photoFile)
            },
            onShutter = requestScan,
            onGallery = {
                cameraError = null
                scanHint = null
                scannerViewModel.warmLabelScanner()
                runCatching { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    .onFailure { scanHint = "Photo picker could not open. You can still use the camera or enter details manually." }
            },
            onConfirmPhoto = {
                val id = holdRequestId
                val path = holdPhotoPath
                if (id != null && path != null) {
                    // A stale confirm (capture watchdog already fired) deletes the file and
                    // no-ops inside captured(); the Review effect has already shown the error.
                    scannerViewModel.onLabelPhotoCaptured(id, File(path))
                    holdConsumed = true
                    holdRequestId = null
                    holdPhotoPath = null
                }
            },
            onRetakePhoto = {
                holdRequestId = null
                holdPhotoPath = null
                scannerViewModel.cancelPendingLabelCapture()
            },
            onRetryCamera = { cameraError = null; scanHint = null; cameraMountKey++ },
            onAllowCamera = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
            onEnterManually = { scope.launch { scaffoldState.bottomSheetState.expand() } },
            onClose = ::requestClose
        )
    }

    if (showUnsavedChangesDialog) {
        UnsavedChangesDialog(
            text = "You have unsaved changes to this wine. Save them before leaving?",
            onSave = {
                // The draft is already auto-saved as you type; keeping it
                // is the save.
                showUnsavedChangesDialog = false
                onClose()
            },
            onDiscard = {
                showUnsavedChangesDialog = false
                keepDraft = false
                draftStore.clear()
                onClose()
            },
            onCancel = { showUnsavedChangesDialog = false }
        )
    }
}

private const val CAMERA_BIND_TIMEOUT_MS = 8_000L

private val DRAWER_HANDLE_HEIGHT = 40.dp
private val DRAWER_PROGRESS_HEIGHT = 76.dp
private val IDLE_PEEK_HEIGHT = DRAWER_HANDLE_HEIGHT
private val PROGRESS_PEEK_HEIGHT = DRAWER_HANDLE_HEIGHT + DRAWER_PROGRESS_HEIGHT

private fun isChangingConfigurations(context: Context): Boolean {
    var current: Context? = context
    while (current is ContextWrapper) current = current.baseContext
    return (current as? Activity)?.isChangingConfigurations == true
}

/** Full-width skinny card with a centered handle: the drawer's collapsed face. */
@Composable
private fun DrawerHandleCard() {
    Box(modifier = Modifier.fillMaxWidth().height(DRAWER_HANDLE_HEIGHT), contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.width(48.dp).height(5.dp).clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)))
    }
}

/** Loading bar plus one-line status, sized to fit the progress peek exactly. */
@Composable
private fun DrawerScanProgress(scanState: LabelScanState, showTimer: Boolean = false) {
    val message = scanState.scanStepLabel ?: return
    val progress = scanState.scanProgressFraction
    val animated by animateFloatAsState(targetValue = progress ?: 0f, label = "labelScanProgress")
    // Developer-option timer: whole recognition, from shutter/import to
    // the finished result. Ticks live here; the final total is the
    // report's own elapsedMs, shown next to the form.
    val startedMs = when (scanState) {
        is LabelScanState.CapturingPhoto -> scanState.shutterMs
        is LabelScanState.ImportingPhoto -> scanState.startedMs
        is LabelScanState.Processing -> scanState.shutterMs
        else -> null
    }
    var nowMs by remember(startedMs) { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(showTimer, startedMs) {
        if (showTimer && startedMs != null) {
            while (true) {
                nowMs = android.os.SystemClock.elapsedRealtime()
                delay(100)
            }
        }
    }
    Column(modifier = Modifier.fillMaxWidth().height(DRAWER_PROGRESS_HEIGHT).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.Center) {
        if (progress == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(message, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            if (showTimer && startedMs != null) {
                Text(ScanTimerSettings.formatDuration(nowMs - startedMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Full-screen camera behind the drawer: live preview with the portrait label guide, the frozen
 * confirm/processing still, or the permission prompt. Bottom controls sit above the drawer peek.
 */
@Composable
private fun AddWineCameraLayer(
    liveCamera: Boolean,
    drawerExpanded: Boolean,
    previewKey: Int,
    frozenPath: String?,
    showGuide: Boolean,
    cameraReady: Boolean,
    cameraError: String?,
    scanHint: String?,
    scanState: LabelScanState,
    isConfirming: Boolean,
    controlsBottomPadding: Dp,
    scannerViewModel: ScannerViewModel,
    onCameraError: (String) -> Unit,
    onCameraReadyChanged: (Boolean) -> Unit,
    onPhotoTaken: (Long, File) -> Unit,
    onShutter: () -> Unit,
    onGallery: () -> Unit,
    onConfirmPhoto: () -> Unit,
    onRetakePhoto: () -> Unit,
    onAllowCamera: () -> Unit,
    onEnterManually: () -> Unit,
    onRetryCamera: () -> Unit,
    onClose: () -> Unit
) {
    val errorMessage = cameraError ?: scanHint ?: (scanState as? LabelScanState.Error)?.message
    // Bind watchdog: a camera that never reports ready (stalled provider, wedged HAL) must
    // surface instead of leaving a dead shutter. Only runs while the preview is mounted and
    // silent; a late bind success clears the error via onCameraReadyChanged(true), and Retry
    // remounts the preview for a fresh bind.
    if (liveCamera && !cameraReady && cameraError == null) {
        LaunchedEffect(previewKey) {
            delay(CAMERA_BIND_TIMEOUT_MS)
            Log.w("LabelScanCamera", "Camera bind timed out; offering retry")
            onCameraError("The camera is taking too long to start. Retry, or enter details manually.")
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when {
            frozenPath != null -> AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(File(frozenPath))
                    // Display-only decode: the recognition pipeline
                    // reads the file itself, so bounding the bitmap to
                    // screen size and skipping the crossfade only makes
                    // the confirm still appear sooner after the shutter.
                    .size(1600)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build(),
                contentDescription = "Label photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            liveCamera -> key(previewKey) {
                LabelScanCameraPreview(
                    scannerViewModel = scannerViewModel,
                    onCameraError = onCameraError,
                    onCameraReadyChanged = onCameraReadyChanged,
                    modifier = Modifier.fillMaxSize(),
                    onPhotoCaptured = onPhotoTaken
                )
            }
            // Drawer expanded over an otherwise live camera: plain black from the Box behind,
            // camera off, no permission prompt.
            else -> if (!drawerExpanded) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        cameraError ?: "Allow the camera to scan a label.",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onAllowCamera, modifier = Modifier.fillMaxWidth()) {
                        Text("Allow camera")
                    }
                    TextButton(onClick = onEnterManually) { Text("Enter manually", color = Color.White) }
                }
            }
        }

        // A bottle label is portrait, so the guide is portrait too. WineLabelFraming holds the
        // shape and the guarantee that whatever the user fits inside it is inside every crop the
        // scanner reads. It stays up over the frozen still while the photo is processed, and hides
        // only while the user inspects the confirm still.
        if (showGuide) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight(WineLabelFraming.GUIDE_HEIGHT_FRACTION)
                    .aspectRatio(WineLabelFraming.ASPECT_RATIO)
                    .border(2.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(16.dp))
            )
        }

        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 8.dp, top = 8.dp)
                .background(Color.Black.copy(alpha = 0.35f), CircleShape)
        ) {
            Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
        }

        // While busy the drawer carries the loading bar and status line, and the permission
        // placeholder carries its own buttons, so neither needs controls down here.
        if (isConfirming || (!scanState.isBusy && liveCamera)) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = controlsBottomPadding, top = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isConfirming) {
                    Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                        IconButton(onClick = onRetakePhoto,
                            modifier = Modifier.size(52.dp).border(2.dp, Color.White, CircleShape)) {
                            Icon(Icons.Default.Close, contentDescription = "Retake", tint = Color.White,
                                modifier = Modifier.size(26.dp))
                        }
                        IconButton(onClick = onConfirmPhoto,
                            modifier = Modifier.size(52.dp).border(2.dp, Color.White, CircleShape)) {
                            Icon(Icons.Default.Check, contentDescription = "Use photo", tint = Color.White,
                                modifier = Modifier.size(26.dp))
                        }
                    }
                } else {
                    // Errors keep a compact card so they stay readable without the old full-width bar.
                    errorMessage?.let {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(it, color = Color.White, style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = onRetryCamera) { Text("Retry camera", color = Color.White) }
                                TextButton(onClick = onEnterManually) { Text("Enter manually", color = Color.White) }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onGallery,
                            modifier = Modifier.size(56.dp)
                                .background(Color.White, RoundedCornerShape(12.dp))
                                .border(2.dp, Color.Black.copy(alpha = 0.25f), RoundedCornerShape(12.dp))) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = "Choose label",
                                tint = Color.Black)
                        }
                        Spacer(Modifier.weight(1f))
                        // A disabled shutter must LOOK disabled: the explicit black tint ignores
                        // IconButton's content dimming, so dim the whole button while not ready.
                        val shutterEnabled = cameraReady && cameraError == null
                        IconButton(onClick = onShutter, enabled = shutterEnabled,
                            modifier = Modifier.size(60.dp)
                                .alpha(if (shutterEnabled) 1f else 0.4f)
                                .background(Color.White, CircleShape)
                                .border(2.dp, Color.Black.copy(alpha = 0.25f), CircleShape)) {
                            Icon(Icons.Default.Camera, contentDescription = "Take photo", tint = Color.Black,
                                modifier = Modifier.size(28.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        Spacer(Modifier.size(56.dp))
                    }
                }
            }
        }
    }
}

/** User-facing names for the scan pipeline stages shown in the recognition-time popup. */
private fun scanStageLabel(stage: com.yourapp.wine.diagnostics.ScanStage): String = when (stage) {
    com.yourapp.wine.diagnostics.ScanStage.CAPTURE -> "Photo capture"
    com.yourapp.wine.diagnostics.ScanStage.IMPORT -> "Photo import"
    com.yourapp.wine.diagnostics.ScanStage.INITIALIZE -> "Reader setup"
    com.yourapp.wine.diagnostics.ScanStage.WAIT_FOR_SLOT -> "Waiting for scanner"
    com.yourapp.wine.diagnostics.ScanStage.NATIVE_LOAD -> "Native load"
    com.yourapp.wine.diagnostics.ScanStage.DECODE -> "Photo decode"
    com.yourapp.wine.diagnostics.ScanStage.QUALITY -> "Photo quality check"
    com.yourapp.wine.diagnostics.ScanStage.LOCALIZE -> "Label localization"
    com.yourapp.wine.diagnostics.ScanStage.WARP -> "Label straightening"
    com.yourapp.wine.diagnostics.ScanStage.OCR -> "Text reading (OCR)"
    com.yourapp.wine.diagnostics.ScanStage.GLINER -> "Label understanding (GLiNER)"
    com.yourapp.wine.diagnostics.ScanStage.FILL -> "Filling in details"
    com.yourapp.wine.diagnostics.ScanStage.KB_OPEN -> "Knowledge base load"
    com.yourapp.wine.diagnostics.ScanStage.GAZETTEER_OPEN -> "Producer gazetteer load"
    com.yourapp.wine.diagnostics.ScanStage.BASE_FILL -> "Base field fill"
    com.yourapp.wine.diagnostics.ScanStage.EVIDENCE -> "Evidence & spatial analysis"
    com.yourapp.wine.diagnostics.ScanStage.FIELD_DECISIONS -> "GLiNER field decisions"
    com.yourapp.wine.diagnostics.ScanStage.EVIDENCE_SETUP -> "Evidence setup (indexes)"
    com.yourapp.wine.diagnostics.ScanStage.PRODUCER_LOOKUPS -> "Producer/wine lookups (in evidence)"
    com.yourapp.wine.diagnostics.ScanStage.EVIDENCE_EXTRACT -> "Evidence extraction (in evidence)"
    com.yourapp.wine.diagnostics.ScanStage.EVIDENCE_HYBRID -> "Evidence hybrid merge (in evidence)"
    com.yourapp.wine.diagnostics.ScanStage.SPATIAL_TAIL -> "Spatial phrases & tail (in evidence)"
    com.yourapp.wine.diagnostics.ScanStage.PRODUCER_REPAIR -> "Producer repair (in evidence)"
    com.yourapp.wine.diagnostics.ScanStage.WARM_SESSION -> "Reader pickup"
    com.yourapp.wine.diagnostics.ScanStage.FIELD_ADAPTER -> "Field mapping"
}

/**
 * OCR lines the scan did not use for any field, offered as one-tap
 * additions to the wine name. A line counts as used when a field value
 * contains it, it contains a field value, or most of its words appear
 * in the field values. Letter-less, very short and paragraph-length
 * lines are not name fragments and are never offered.
 */
internal fun unassignedOcrLines(tokens: List<TokenRecord>, fieldValues: Collection<String>): List<String> {
    val fieldNorms = fieldValues.map { TextNorm.normalize(it) }.filter { it.isNotEmpty() }
    val usedWords = fieldNorms.flatMap { it.split(' ') }.filter { it.isNotEmpty() }.toSet()
    val seen = mutableSetOf<String>()
    return tokens.map { it.textRaw.trim().replace(Regex("\\s+"), " ") }
        .filter { it.length in 3..40 && it.any { c -> c.isLetter() } }
        .filter { line ->
            val norm = TextNorm.normalize(line)
            if (norm.isEmpty() || !seen.add(norm)) return@filter false
            if (fieldNorms.any { it.contains(norm) || norm.contains(it) }) return@filter false
            val words = norm.split(' ').filter { it.isNotEmpty() }
            words.isEmpty() || words.count { it in usedWords }.toFloat() / words.size < 0.6f
        }
}

/**
 * One-tap alternatives offered after a scanned field is cleared: the
 * values the pipeline detected but ranked below the cleared suggestion.
 * Tapping one fills the field with it.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ScanAlternativeChips(values: List<String>, onPick: (String) -> Unit) {
    if (values.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Also detected — tap to use",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            values.forEach { value ->
                InputChip(
                    selected = false,
                    onClick = { onPick(value) },
                    label = { Text(value, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp)) }
                )
            }
        }
    }
}

/** Chips for [unassignedOcrLines]; capped at two lines' worth, each tap consumes its chip. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun UnassignedLineChips(lines: List<String>, onPick: (String) -> Unit) {
    if (lines.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Also seen on the label — tap to add to the wine name",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            maxLines = 2,
            modifier = Modifier.fillMaxWidth()
        ) {
            lines.forEach { line ->
                InputChip(
                    selected = false,
                    onClick = { onPick(line) },
                    label = { Text(line, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp)) }
                )
            }
        }
    }
}
