package com.hayesbh.averyscoloringbook.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.provider.OpenableColumns
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.hayesbh.averyscoloringbook.data.AssetCatalogRepository
import com.hayesbh.averyscoloringbook.data.progress.BackupArchive
import com.hayesbh.averyscoloringbook.data.progress.FileProgressRepository
import com.hayesbh.averyscoloringbook.data.progress.DrawingProgressState
import com.hayesbh.averyscoloringbook.data.progress.DrawingProgressSummary
import com.hayesbh.averyscoloringbook.data.progress.RecoveredArtworkSession
import com.hayesbh.averyscoloringbook.data.settings.AppSettings
import com.hayesbh.averyscoloringbook.data.settings.DefaultDrawingEffect
import com.hayesbh.averyscoloringbook.data.settings.DefaultDrawingTool
import com.hayesbh.averyscoloringbook.data.settings.SettingsRepository
import com.hayesbh.averyscoloringbook.engine.DrawingSurfaceView
import com.hayesbh.averyscoloringbook.engine.DrawingEffect
import com.hayesbh.averyscoloringbook.engine.DrawingTool
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingCatalog
import com.hayesbh.averyscoloringbook.model.DrawingCatalogEntry
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PaletteColor(
    val name: String,
    val value: Int,
)

private val Palette = listOf(
    PaletteColor("Red", 0xFFFF4D5A.toInt()),
    PaletteColor("Orange", 0xFFFF8A3D.toInt()),
    PaletteColor("Yellow", 0xFFFFD447.toInt()),
    PaletteColor("Lime", 0xFFA6D94A.toInt()),
    PaletteColor("Green", 0xFF44C767.toInt()),
    PaletteColor("Teal", 0xFF21B7A8.toInt()),
    PaletteColor("Blue", 0xFF3C8DFF.toInt()),
    PaletteColor("Purple", 0xFF9B5DE5.toInt()),
    PaletteColor("Pink", 0xFFFF78B5.toInt()),
    PaletteColor("Brown", 0xFF9A6545.toInt()),
    PaletteColor("Black", 0xFF29242F.toInt()),
    PaletteColor("White", 0xFFFFFFFF.toInt()),
)

private enum class SaveIndicator {
    SAVED,
    SAVING,
    REPAIRED,
    ERROR,
}

private enum class ParentAction {
    OPEN_SETTINGS,
    CLEAR_CURRENT_DRAWING,
}

private data class TransferNotice(
    val message: String,
    val isError: Boolean,
)

private val ActiveProgressStates = setOf(
    DrawingProgressState.IN_PROGRESS,
    DrawingProgressState.COMPLETE,
)

@Composable
fun AverysColoringBookApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val applicationContext = context.applicationContext
    val progressRepository = remember(applicationContext) {
        FileProgressRepository.from(applicationContext)
    }
    val summariesFlow = remember(progressRepository) {
        progressRepository.observeSummaries()
    }
    val summaries by summariesFlow.collectAsState(initial = emptyMap())
    val settingsRepository = remember(applicationContext) {
        SettingsRepository.from(applicationContext)
    }
    val settings by settingsRepository.settings.collectAsState(initial = AppSettings())
    val coroutineScope = rememberCoroutineScope()
    var optimisticStrictMode by remember { mutableStateOf<Boolean?>(null) }
    val effectiveStrictMode = optimisticStrictMode ?: settings.strictMode
    val effectiveSettings = settings.copy(strictMode = effectiveStrictMode)
    val activity = remember(context) { context.findActivity() }
    val catalogRepository = remember(applicationContext) {
        AssetCatalogRepository(applicationContext.assets)
    }
    val catalogResult = remember(catalogRepository) {
        runCatching {
            catalogRepository.load()
        }
    }
    val catalog = catalogResult.getOrNull()

    if (catalog == null) {
        CatalogLoadError(catalogResult.exceptionOrNull())
        return
    }

    val catalogDrawingIds = remember(catalog.entries) {
        catalog.entries.mapTo(linkedSetOf(), DrawingCatalogEntry::id)
    }
    DisposableEffect(catalogDrawingIds, catalogRepository, progressRepository) {
        progressRepository.reconcileCatalogAsync(
            drawingIds = catalogDrawingIds,
            loadDefinition = catalogRepository::loadDrawing,
        )
        onDispose {}
    }
    LaunchedEffect(settings.strictMode) {
        if (optimisticStrictMode == settings.strictMode) {
            optimisticStrictMode = null
        }
    }
    LaunchedEffect(activity, settings.immersiveMode) {
        activity?.applyImmersiveMode(settings.immersiveMode)
    }

    var selectedDrawingId by rememberSaveable { mutableStateOf<String?>(null) }
    var showParentSettings by rememberSaveable { mutableStateOf(false) }
    var pendingParentAction by remember { mutableStateOf<ParentAction?>(null) }
    var clearAuthorizationDrawingId by remember { mutableStateOf<String?>(null) }
    var transferInProgress by remember { mutableStateOf(false) }
    var transferNotice by remember { mutableStateOf<TransferNotice?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var pendingRestoreName by remember { mutableStateOf<String?>(null) }
    var drawingLoadAttempt by remember { mutableIntStateOf(0) }
    var selectedDrawingResult by remember {
        mutableStateOf<Result<DrawingDefinition>?>(null)
    }
    val selectedEntry = selectedDrawingId?.let(catalog::entry)
    LaunchedEffect(
        selectedDrawingId,
        drawingLoadAttempt,
        catalogRepository,
    ) {
        val drawingId = selectedDrawingId
        selectedDrawingResult = if (drawingId == null) {
            null
        } else {
            catalogRepository.cachedDrawing(drawingId)
                ?.let { Result.success(it) }
                ?: withContext(Dispatchers.IO) {
                    runCatching { catalogRepository.loadDrawing(drawingId) }
                }
        }
    }
    val selectedDrawing = selectedDrawingResult
        ?.getOrNull()
        ?.takeIf { it.id == selectedDrawingId }

    val pngExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        val drawing = selectedDrawing
        if (uri != null && drawing != null) {
            transferInProgress = true
            transferNotice = null
            progressRepository.exportPngAsync(
                definition = drawing,
                openOutput = {
                    checkNotNull(
                        context.contentResolver.openOutputStream(uri, "w"),
                    ) {
                        "The selected file cannot be opened"
                    }
                },
            ) { result ->
                transferInProgress = false
                transferNotice = result.fold(
                    onSuccess = { exported ->
                        TransferNotice(
                            message = "Saved ${drawing.title} as a " +
                                "${exported.widthPx} × ${exported.heightPx} PNG.",
                            isError = false,
                        )
                    },
                    onFailure = {
                        TransferNotice(
                            message = "The picture could not be exported.",
                            isError = true,
                        )
                    },
                )
            }
        }
    }
    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(BackupArchive.MIME_TYPE),
    ) { uri ->
        if (uri != null) {
            transferInProgress = true
            transferNotice = null
            progressRepository.exportBackupAsync(
                knownDrawingIds = catalogDrawingIds,
                loadDefinition = catalogRepository::loadDrawing,
                settings = effectiveSettings,
                appVersion = context.applicationVersionName(),
                openOutput = {
                    checkNotNull(
                        context.contentResolver.openOutputStream(uri, "w"),
                    ) {
                        "The selected file cannot be opened"
                    }
                },
            ) { result ->
                transferInProgress = false
                transferNotice = result.fold(
                    onSuccess = { exported ->
                        TransferNotice(
                            message = "Backup saved with " +
                                "${exported.drawingCount} drawing" +
                                if (exported.drawingCount == 1) "." else "s.",
                            isError = false,
                        )
                    },
                    onFailure = {
                        TransferNotice(
                            message = "The backup could not be saved.",
                            isError = true,
                        )
                    },
                )
            }
        }
    }
    val backupImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingRestoreUri = uri
            pendingRestoreName = context.documentDisplayName(uri)
        }
    }

    BackHandler(enabled = showParentSettings || selectedDrawingId != null) {
        if (showParentSettings) {
            showParentSettings = false
        } else {
            selectedDrawingId = null
        }
    }

    val updateStrictMode: (Boolean) -> Unit = { enabled ->
        optimisticStrictMode = enabled
        coroutineScope.launch {
            runCatching {
                settingsRepository.setStrictMode(enabled)
            }.onFailure {
                optimisticStrictMode = null
            }
        }
    }

    if (showParentSettings) {
        ParentSettingsScreen(
            settings = effectiveSettings,
            onStrictModeChanged = updateStrictMode,
            onSoundEnabledChanged = { enabled ->
                coroutineScope.launch {
                    settingsRepository.setSoundEnabled(enabled)
                }
            },
            onImmersiveModeChanged = { enabled ->
                coroutineScope.launch {
                    settingsRepository.setImmersiveMode(enabled)
                }
            },
            onDefaultToolChanged = { tool ->
                coroutineScope.launch {
                    settingsRepository.setDefaultTool(tool)
                }
            },
            onDefaultEffectChanged = { effect ->
                coroutineScope.launch {
                    settingsRepository.setDefaultEffect(effect)
                }
            },
            currentDrawingTitle = selectedEntry?.title,
            transferInProgress = transferInProgress,
            transferMessage = transferNotice?.message,
            transferMessageIsError = transferNotice?.isError == true,
            onExportCurrentDrawing = {
                selectedDrawing?.let { drawing ->
                    pngExportLauncher.launch(
                        "${drawing.title.toSafeFileName()}.png",
                    )
                }
            },
            onSaveBackup = {
                backupExportLauncher.launch(
                    "averys-coloring-book-${LocalDate.now()}." +
                        BackupArchive.FILE_EXTENSION,
                )
            },
            onRestoreBackup = {
                backupImportLauncher.launch(
                    arrayOf(
                        BackupArchive.MIME_TYPE,
                        "application/octet-stream",
                    ),
                )
            },
            onBack = { showParentSettings = false },
        )
    } else if (selectedDrawingId == null) {
        CatalogScreen(
            catalog = catalog,
            catalogRepository = catalogRepository,
            summaries = summaries,
            progressRepository = progressRepository,
            onDrawingSelected = { selectedDrawingId = it.id },
            onParentRequested = {
                pendingParentAction = ParentAction.OPEN_SETTINGS
            },
        )
    } else if (selectedDrawing != null) {
        DrawingScreen(
            drawing = selectedDrawing,
            progressRepository = progressRepository,
            settings = effectiveSettings,
            clearAuthorized = clearAuthorizationDrawingId == selectedDrawing.id,
            onClearAuthorizationConsumed = {
                if (clearAuthorizationDrawingId == selectedDrawing.id) {
                    clearAuthorizationDrawingId = null
                }
            },
            onParentRequested = {
                pendingParentAction = ParentAction.OPEN_SETTINGS
            },
            onClearRequested = {
                pendingParentAction = ParentAction.CLEAR_CURRENT_DRAWING
            },
            onBack = { selectedDrawingId = null },
        )
    } else {
        DrawingLoadScreen(
            title = selectedEntry?.title ?: "Drawing",
            error = selectedDrawingResult?.exceptionOrNull(),
            onRetry = { drawingLoadAttempt += 1 },
            onBack = { selectedDrawingId = null },
        )
    }

    if (pendingParentAction != null) {
        ParentChallengeDialog(
            onDismiss = { pendingParentAction = null },
            onPassed = {
                when (pendingParentAction) {
                    ParentAction.OPEN_SETTINGS -> showParentSettings = true
                    ParentAction.CLEAR_CURRENT_DRAWING -> {
                        clearAuthorizationDrawingId = selectedDrawingId
                    }
                    null -> Unit
                }
                pendingParentAction = null
            },
        )
    }

    val restoreUri = pendingRestoreUri
    if (restoreUri != null) {
        val backupName = pendingRestoreName ?: "selected backup"
        AlertDialog(
            onDismissRequest = {
                pendingRestoreUri = null
                pendingRestoreName = null
            },
            title = { Text("Restore $backupName?") },
            text = {
                Text(
                    "Newer saved drawings on this tablet will be kept. " +
                        "Parent settings will be replaced by the backup.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestoreUri = null
                        pendingRestoreName = null
                        transferInProgress = true
                        transferNotice = null
                        progressRepository.importBackupAsync(
                            knownDrawingIds = catalogDrawingIds,
                            loadDefinition = catalogRepository::loadDrawing,
                            openInput = {
                                checkNotNull(
                                    context.contentResolver.openInputStream(
                                        restoreUri,
                                    ),
                                ) {
                                    "The selected backup cannot be opened"
                                }
                            },
                        ) { result ->
                            result.fold(
                                onSuccess = { imported ->
                                    optimisticStrictMode =
                                        imported.settings.strictMode
                                    coroutineScope.launch {
                                        val settingsResult = runCatching {
                                            settingsRepository.replaceAll(
                                                imported.settings,
                                            )
                                        }
                                        if (settingsResult.isFailure) {
                                            optimisticStrictMode = null
                                        }
                                        transferInProgress = false
                                        transferNotice = TransferNotice(
                                            message = if (settingsResult.isSuccess) {
                                                "Restored " +
                                                    "${imported.restoredDrawingCount} " +
                                                    "drawing" +
                                                    if (
                                                        imported.restoredDrawingCount == 1
                                                    ) {
                                                        "."
                                                    } else {
                                                        "s."
                                                    } +
                                                    if (
                                                        imported.skippedDrawingCount > 0
                                                    ) {
                                                        " Kept " +
                                                            "${imported.skippedDrawingCount} " +
                                                            "newer drawing" +
                                                            if (
                                                                imported.skippedDrawingCount == 1
                                                            ) {
                                                                "."
                                                            } else {
                                                                "s."
                                                            }
                                                    } else {
                                                        ""
                                                    }
                                            } else {
                                                "Drawings were restored, but parent " +
                                                    "settings could not be restored."
                                            },
                                            isError = settingsResult.isFailure,
                                        )
                                    }
                                },
                                onFailure = {
                                    transferInProgress = false
                                    transferNotice = TransferNotice(
                                        message = "The backup could not be fully restored.",
                                        isError = true,
                                    )
                                },
                            )
                        }
                    },
                ) {
                    Text("Restore backup")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingRestoreUri = null
                        pendingRestoreName = null
                    },
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun CatalogLoadError(error: Throwable?) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "The drawing catalog could not be opened.",
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(Modifier.height(12.dp))
            Text(error?.message.orEmpty())
        }
    }
}

@Composable
private fun CatalogScreen(
    catalog: DrawingCatalog,
    catalogRepository: AssetCatalogRepository,
    summaries: Map<String, DrawingProgressSummary>,
    progressRepository: FileProgressRepository,
    onDrawingSelected: (DrawingCatalogEntry) -> Unit,
    onParentRequested: () -> Unit,
) {
    val categories = remember(catalog.entries) {
        listOf("All") + catalog.entries.map(DrawingCatalogEntry::category).distinct()
    }
    var selectedCategory by rememberSaveable { mutableStateOf("All") }
    val catalogOrder = remember(catalog.entries) {
        catalog.entries.mapIndexed { index, entry -> entry.id to index }.toMap()
    }
    val visibleEntries = remember(
        catalog.entries,
        selectedCategory,
        summaries,
        catalogOrder,
    ) {
        val filtered = if (selectedCategory == "All") {
            catalog.entries
        } else {
            catalog.entries.filter { it.category == selectedCategory }
        }
        filtered.sortedWith(
            compareByDescending<DrawingCatalogEntry> { entry ->
                summaries[entry.id]?.state in ActiveProgressStates
            }.thenByDescending { entry ->
                summaries[entry.id]?.updatedAtEpochMs ?: 0L
            }.thenBy { entry ->
                catalogOrder[entry.id] ?: Int.MAX_VALUE
            },
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 28.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Avery's Coloring Book",
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Pick a picture to color",
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                        fontSize = 18.sp,
                    )
                }
                ParentHoldButton(onHoldComplete = onParentRequested)
            }

            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(categories, key = { it }) { category ->
                    CategoryButton(
                        label = category,
                        selected = category == selectedCategory,
                        onClick = { selectedCategory = category },
                    )
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 240.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(visibleEntries, key = DrawingCatalogEntry::id) { entry ->
                    DrawingCatalogCard(
                        entry = entry,
                        catalogRepository = catalogRepository,
                        summary = summaries[entry.id],
                        progressRepository = progressRepository,
                        onClick = { onDrawingSelected(entry) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = Modifier.heightIn(min = 64.dp),
        ) {
            Text(label, fontSize = 18.sp)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.heightIn(min = 64.dp),
        ) {
            Text(label, fontSize = 18.sp)
        }
    }
}

@Composable
private fun DrawingCatalogCard(
    entry: DrawingCatalogEntry,
    catalogRepository: AssetCatalogRepository,
    summary: DrawingProgressSummary?,
    progressRepository: FileProgressRepository,
    onClick: () -> Unit,
) {
    var drawingResult by remember(entry.id, catalogRepository) {
        mutableStateOf(
            catalogRepository.cachedDrawing(entry.id)
                ?.let { Result.success(it) },
        )
    }
    LaunchedEffect(entry.id, catalogRepository) {
        if (drawingResult == null) {
            drawingResult = withContext(Dispatchers.IO) {
                runCatching { catalogRepository.loadDrawing(entry.id) }
            }
        }
    }

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(276.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        val drawing = drawingResult?.getOrNull()
        if (drawing != null) {
            SavedDrawingPreview(
                drawing = drawing,
                summary = summary,
                progressRepository = progressRepository,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(12.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (drawingResult == null) {
                    CircularProgressIndicator(modifier = Modifier.size(36.dp))
                } else {
                    Text(
                        text = "Preview unavailable",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = entry.category,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            ProgressBadge(summary)
        }
    }
}

@Composable
private fun SavedDrawingPreview(
    drawing: DrawingDefinition,
    summary: DrawingProgressSummary?,
    progressRepository: FileProgressRepository,
    modifier: Modifier = Modifier,
) {
    val relativePath = summary?.previewRelativePath
    var savedPreview by remember(relativePath, summary?.updatedAtEpochMs) {
        mutableStateOf<android.graphics.Bitmap?>(null)
    }

    DisposableEffect(
        relativePath,
        summary?.updatedAtEpochMs,
        progressRepository,
    ) {
        var acceptResult = true
        if (relativePath != null) {
            progressRepository.loadPreviewAsync(relativePath) { result ->
                if (acceptResult) {
                    savedPreview = result.getOrNull()
                }
            }
        }
        onDispose {
            acceptResult = false
        }
    }

    val preview = savedPreview
    if (preview == null) {
        DrawingPreview(
            drawing = drawing,
            modifier = modifier,
        )
    } else {
        Image(
            bitmap = preview.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
    }
}

@Composable
private fun ProgressBadge(summary: DrawingProgressSummary?) {
    val state = summary?.state ?: DrawingProgressState.UNTOUCHED
    val label = when (state) {
        DrawingProgressState.UNTOUCHED -> "New"
        DrawingProgressState.IN_PROGRESS -> "${summary?.completionPercent ?: 0}%"
        DrawingProgressState.COMPLETE -> "★ Done"
    }
    val containerColor = when (state) {
        DrawingProgressState.UNTOUCHED -> MaterialTheme.colorScheme.surfaceVariant
        DrawingProgressState.IN_PROGRESS -> MaterialTheme.colorScheme.secondary
        DrawingProgressState.COMPLETE -> MaterialTheme.colorScheme.tertiary
    }
    val contentColor = when (state) {
        DrawingProgressState.UNTOUCHED -> MaterialTheme.colorScheme.onSurface
        DrawingProgressState.IN_PROGRESS -> MaterialTheme.colorScheme.onSecondary
        DrawingProgressState.COMPLETE -> MaterialTheme.colorScheme.onTertiary
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(18.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun DrawingPreview(
    drawing: DrawingDefinition,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { context ->
            DrawingSurfaceView(context).apply {
                isInteractive = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setDrawing(drawing)
            }
        },
        update = { view -> view.setDrawing(drawing) },
        modifier = modifier,
    )
}

@Composable
private fun DrawingScreen(
    drawing: DrawingDefinition,
    progressRepository: FileProgressRepository,
    settings: AppSettings,
    clearAuthorized: Boolean,
    onClearAuthorizationConsumed: () -> Unit,
    onParentRequested: () -> Unit,
    onClearRequested: () -> Unit,
    onBack: () -> Unit,
) {
    var recoveredSession by remember(drawing.id) {
        mutableStateOf<RecoveredArtworkSession?>(null)
    }
    var loadError by remember(drawing.id) { mutableStateOf<Throwable?>(null) }
    var loadAttempt by remember(drawing.id) { mutableIntStateOf(0) }

    DisposableEffect(drawing.id, loadAttempt, progressRepository) {
        var acceptResult = true
        recoveredSession = null
        loadError = null
        progressRepository.loadAsync(
            definition = drawing,
        ) { result ->
            if (acceptResult) {
                recoveredSession = result.getOrNull()
                loadError = result.exceptionOrNull()
            } else {
                result.getOrNull()?.checkpointBitmap?.recycle()
            }
        }
        onDispose {
            acceptResult = false
        }
    }

    val recovered = recoveredSession
    if (recovered == null) {
        DrawingLoadScreen(
            title = drawing.title,
            error = loadError,
            onBack = onBack,
            onRetry = { loadAttempt += 1 },
        )
        return
    }

    DrawingWorkspace(
        drawing = drawing,
        initialSession = recovered.session,
        initialCheckpointBitmap = recovered.checkpointBitmap,
        wasRepaired = recovered.wasRepaired,
        progressRepository = progressRepository,
        settings = settings,
        clearAuthorized = clearAuthorized,
        onClearAuthorizationConsumed = onClearAuthorizationConsumed,
        onParentRequested = onParentRequested,
        onClearRequested = onClearRequested,
        onBack = onBack,
    )
}

@Composable
private fun DrawingLoadScreen(
    title: String,
    error: Throwable?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column {
            Surface(color = MaterialTheme.colorScheme.primary) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onBack,
                        modifier = Modifier.heightIn(min = 56.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Text("← Pictures", fontSize = 18.sp)
                    }
                    Spacer(Modifier.width(20.dp))
                    Text(
                        text = title,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (error == null) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("Opening your picture…", fontSize = 20.sp)
                } else {
                    Text(
                        text = "This picture's saved progress could not be opened.",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(error.message.orEmpty())
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onRetry,
                        modifier = Modifier.heightIn(min = 64.dp),
                    ) {
                        Text("Try again", fontSize = 18.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawingWorkspace(
    drawing: DrawingDefinition,
    initialSession: ArtworkSession,
    initialCheckpointBitmap: android.graphics.Bitmap?,
    wasRepaired: Boolean,
    progressRepository: FileProgressRepository,
    settings: AppSettings,
    clearAuthorized: Boolean,
    onClearAuthorizationConsumed: () -> Unit,
    onParentRequested: () -> Unit,
    onClearRequested: () -> Unit,
    onBack: () -> Unit,
) {
    var selectedTool by rememberSaveable(drawing.id, settings.defaultTool) {
        mutableStateOf(settings.defaultTool.toDrawingTool())
    }
    var selectedColor by rememberSaveable(drawing.id) { mutableIntStateOf(Palette.first().value) }
    var selectedWidth by rememberSaveable(drawing.id) {
        mutableFloatStateOf(DrawingSurfaceView.MEDIUM_BRUSH_WIDTH)
    }
    var selectedEffect by rememberSaveable(drawing.id, settings.defaultEffect) {
        mutableStateOf(settings.defaultEffect.toDrawingEffect())
    }
    var showClearConfirmation by remember { mutableStateOf(false) }
    var canUndo by remember(drawing.id) { mutableStateOf(initialSession.canUndo) }
    var canRedo by remember(drawing.id) { mutableStateOf(initialSession.canRedo) }
    var latestRevision by remember(drawing.id) {
        mutableLongStateOf(initialSession.revision)
    }
    var saveIndicator by remember(drawing.id) {
        mutableStateOf(
            if (wasRepaired) SaveIndicator.REPAIRED else SaveIndicator.SAVED,
        )
    }
    val surfaceHolder = remember(drawing.id) { arrayOfNulls<DrawingSurfaceView>(1) }
    DisposableEffect(drawing.id, initialCheckpointBitmap) {
        onDispose {
            surfaceHolder[0]?.releaseCheckpointBitmap()
                ?: initialCheckpointBitmap
                    ?.takeUnless { it.isRecycled }
                    ?.recycle()
        }
    }
    LaunchedEffect(clearAuthorized) {
        if (clearAuthorized) {
            showClearConfirmation = true
            onClearAuthorizationConsumed()
        }
    }

    if (showClearConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearConfirmation = false },
            title = { Text("Start ${drawing.title} over?") },
            text = { Text("All color on ${drawing.title} will be cleared.") },
            confirmButton = {
                Button(
                    onClick = {
                        surfaceHolder[0]?.clearArtwork()
                        showClearConfirmation = false
                    },
                ) {
                    Text("Clear picture")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmation = false }) {
                    Text("Keep coloring")
                }
            },
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 4.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onBack,
                        modifier = Modifier.heightIn(min = 56.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Text("← Pictures", fontSize = 18.sp)
                    }
                    Spacer(Modifier.width(20.dp))
                    Text(
                        text = drawing.title,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = when (saveIndicator) {
                            SaveIndicator.SAVED -> "Saved"
                            SaveIndicator.SAVING -> "Saving…"
                            SaveIndicator.REPAIRED -> "Progress repaired"
                            SaveIndicator.ERROR -> "Save problem"
                        },
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 16.sp,
                    )
                    Spacer(Modifier.width(12.dp))
                    ParentHoldButton(onHoldComplete = onParentRequested)
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { surfaceHolder[0]?.undo() },
                        enabled = canUndo,
                        modifier = Modifier.heightIn(min = 56.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Text("Undo", fontSize = 17.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { surfaceHolder[0]?.redo() },
                        enabled = canRedo,
                        modifier = Modifier.heightIn(min = 56.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Text("Redo", fontSize = 17.sp)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxSize()) {
                ToolPanel(
                    selectedTool = selectedTool,
                    onToolSelected = { selectedTool = it },
                    selectedColor = selectedColor,
                    onColorSelected = { selectedColor = it },
                    selectedWidth = selectedWidth,
                    onWidthSelected = { selectedWidth = it },
                    selectedEffect = selectedEffect,
                    onEffectSelected = { selectedEffect = it },
                    onClearHoldComplete = onClearRequested,
                )

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(14.dp),
                    shape = RoundedCornerShape(20.dp),
                    shadowElevation = 6.dp,
                ) {
                    AndroidView(
                        factory = { context ->
                            DrawingSurfaceView(context).also { view ->
                                surfaceHolder[0] = view
                                view.onHistoryAvailabilityChanged = { undo, redo ->
                                    canUndo = undo
                                    canRedo = redo
                                }
                                view.onSessionChanged = { session, mutation ->
                                    latestRevision = session.revision
                                    saveIndicator = SaveIndicator.SAVING
                                    progressRepository.saveAsync(
                                        definition = drawing,
                                        session = session,
                                        mutation = mutation,
                                    ) { result ->
                                        if (result.isFailure) {
                                            saveIndicator = SaveIndicator.ERROR
                                        } else if (result.getOrNull() == latestRevision) {
                                            saveIndicator = SaveIndicator.SAVED
                                        }
                                    }
                                }
                                view.setDrawing(drawing)
                                view.restoreSession(
                                    initialSession,
                                    initialCheckpointBitmap,
                                )
                            }
                        },
                        update = { view ->
                            view.setDrawing(drawing)
                            view.selectedTool = selectedTool
                            view.selectedColor = selectedColor
                            view.selectedBrushWidth = selectedWidth
                            view.selectedEffect = selectedEffect
                            view.strictMode = settings.strictMode
                            view.isSoundEffectsEnabled = settings.soundEnabled
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolPanel(
    selectedTool: DrawingTool,
    onToolSelected: (DrawingTool) -> Unit,
    selectedColor: Int,
    onColorSelected: (Int) -> Unit,
    selectedWidth: Float,
    onWidthSelected: (Float) -> Unit,
    selectedEffect: DrawingEffect,
    onEffectSelected: (DrawingEffect) -> Unit,
    onClearHoldComplete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(224.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ToolLabel("Tool")
        ToolChoiceButton(
            label = "Brush",
            selected = selectedTool == DrawingTool.BRUSH,
            onClick = { onToolSelected(DrawingTool.BRUSH) },
        )
        ToolChoiceButton(
            label = "Fill",
            selected = selectedTool == DrawingTool.FILL,
            onClick = { onToolSelected(DrawingTool.FILL) },
        )
        ToolChoiceButton(
            label = "Eraser",
            selected = selectedTool == DrawingTool.ERASER,
            onClick = { onToolSelected(DrawingTool.ERASER) },
        )

        ToolLabel("Color")
        Palette.chunked(2).forEach { rowColors ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                rowColors.forEach { color ->
                    ColorButton(
                        color = color,
                        selected = selectedColor == color.value,
                        onClick = { onColorSelected(color.value) },
                    )
                }
            }
        }

        ToolLabel("Style")
        ToolChoiceButton(
            label = "Solid",
            selected = selectedEffect == DrawingEffect.SOLID,
            onClick = { onEffectSelected(DrawingEffect.SOLID) },
        )
        ToolChoiceButton(
            label = "Linear",
            selected = selectedEffect == DrawingEffect.LINEAR_GRADIENT,
            onClick = { onEffectSelected(DrawingEffect.LINEAR_GRADIENT) },
        )
        ToolChoiceButton(
            label = "Radial",
            selected = selectedEffect == DrawingEffect.RADIAL_GRADIENT,
            onClick = { onEffectSelected(DrawingEffect.RADIAL_GRADIENT) },
        )
        ToolChoiceButton(
            label = "Sparkles",
            selected = selectedEffect == DrawingEffect.SPARKLE,
            onClick = { onEffectSelected(DrawingEffect.SPARKLE) },
        )

        ToolLabel("Brush / eraser size")
        BrushWidthButton(
            label = "Thin",
            width = DrawingSurfaceView.THIN_BRUSH_WIDTH,
            selectedWidth = selectedWidth,
            onWidthSelected = onWidthSelected,
        )
        BrushWidthButton(
            label = "Medium",
            width = DrawingSurfaceView.MEDIUM_BRUSH_WIDTH,
            selectedWidth = selectedWidth,
            onWidthSelected = onWidthSelected,
        )
        BrushWidthButton(
            label = "Thick",
            width = DrawingSurfaceView.THICK_BRUSH_WIDTH,
            selectedWidth = selectedWidth,
            onWidthSelected = onWidthSelected,
        )

        ParentHoldButton(
            label = "to clear",
            onHoldComplete = onClearHoldComplete,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp),
        )
    }
}

@Composable
private fun ToolLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun ToolChoiceButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp),
        ) {
            Text(label, fontSize = 19.sp)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp),
        ) {
            Text(label, fontSize = 19.sp)
        }
    }
}

@Composable
private fun ColorButton(
    color: PaletteColor,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val composeColor = Color(color.value)
    val borderColor = when {
        selected -> MaterialTheme.colorScheme.primary
        color.value == 0xFFFFFFFF.toInt() -> MaterialTheme.colorScheme.outline
        else -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .size(70.dp)
            .semantics { contentDescription = color.name }
            .clip(CircleShape)
            .background(composeColor)
            .border(width = 5.dp, color = borderColor, shape = CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            val checkColor = if (ColorUtils.calculateLuminance(color.value) > 0.5) {
                Color.Black
            } else {
                Color.White
            }
            Text(
                text = "✓",
                color = checkColor,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun BrushWidthButton(
    label: String,
    width: Float,
    selectedWidth: Float,
    onWidthSelected: (Float) -> Unit,
) {
    val selected = width == selectedWidth
    val onClick = { onWidthSelected(width) }
    if (selected) {
        Button(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp),
        ) {
            Text(label, fontSize = 17.sp)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp),
        ) {
            Text(label, fontSize = 17.sp)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Activity.applyImmersiveMode(enabled: Boolean) {
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (enabled) {
        controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
    }
}

private fun DefaultDrawingTool.toDrawingTool(): DrawingTool = when (this) {
    DefaultDrawingTool.BRUSH -> DrawingTool.BRUSH
    DefaultDrawingTool.FILL -> DrawingTool.FILL
    DefaultDrawingTool.ERASER -> DrawingTool.ERASER
}

private fun DefaultDrawingEffect.toDrawingEffect(): DrawingEffect = when (this) {
    DefaultDrawingEffect.SOLID -> DrawingEffect.SOLID
    DefaultDrawingEffect.LINEAR_GRADIENT -> DrawingEffect.LINEAR_GRADIENT
    DefaultDrawingEffect.SPARKLE -> DrawingEffect.SPARKLE
    DefaultDrawingEffect.RADIAL_GRADIENT -> DrawingEffect.RADIAL_GRADIENT
}

private fun Context.documentDisplayName(uri: Uri): String =
    runCatching {
        contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getString(0)
            } else {
                null
            }
        }
    }.getOrNull()
        ?.takeIf(String::isNotBlank)
        ?.take(100)
        ?: "selected backup"

private fun Context.applicationVersionName(): String =
    runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName
    }.getOrNull()
        ?.takeIf(String::isNotBlank)
        ?: "unknown"

private fun String.toSafeFileName(): String {
    val safe = lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(80)
    return safe.ifBlank { "coloring-page" }
}
