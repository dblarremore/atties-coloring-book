package com.hayesbh.averyscoloringbook.ui

import android.view.View
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.Switch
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
import com.hayesbh.averyscoloringbook.data.AssetCatalogRepository
import com.hayesbh.averyscoloringbook.data.progress.FileProgressRepository
import com.hayesbh.averyscoloringbook.data.progress.DrawingProgressState
import com.hayesbh.averyscoloringbook.data.progress.DrawingProgressSummary
import com.hayesbh.averyscoloringbook.data.progress.RecoveredArtworkSession
import com.hayesbh.averyscoloringbook.data.settings.AppSettings
import com.hayesbh.averyscoloringbook.data.settings.SettingsRepository
import com.hayesbh.averyscoloringbook.engine.DrawingSurfaceView
import com.hayesbh.averyscoloringbook.engine.DrawingEffect
import com.hayesbh.averyscoloringbook.engine.DrawingTool
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingCatalog
import com.hayesbh.averyscoloringbook.model.DrawingCatalogEntry
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import kotlinx.coroutines.launch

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
    val catalogResult = remember(context.applicationContext) {
        runCatching {
            AssetCatalogRepository(context.applicationContext.assets).load()
        }
    }
    val catalog = catalogResult.getOrNull()

    if (catalog == null) {
        CatalogLoadError(catalogResult.exceptionOrNull())
        return
    }

    DisposableEffect(catalog, progressRepository) {
        progressRepository.reconcileCatalogAsync(catalog.drawingsById.values)
        onDispose {}
    }
    LaunchedEffect(settings.strictMode) {
        if (optimisticStrictMode == settings.strictMode) {
            optimisticStrictMode = null
        }
    }

    var selectedDrawingId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedDrawing = selectedDrawingId?.let(catalog.drawingsById::get)

    BackHandler(enabled = selectedDrawing != null) {
        selectedDrawingId = null
    }

    if (selectedDrawing == null) {
        CatalogScreen(
            catalog = catalog,
            summaries = summaries,
            progressRepository = progressRepository,
            onDrawingSelected = { selectedDrawingId = it.id },
        )
    } else {
        DrawingScreen(
            drawing = selectedDrawing,
            progressRepository = progressRepository,
            strictMode = effectiveStrictMode,
            onStrictModeChanged = { enabled ->
                optimisticStrictMode = enabled
                coroutineScope.launch {
                    runCatching {
                        settingsRepository.setStrictMode(enabled)
                    }.onFailure {
                        optimisticStrictMode = null
                    }
                }
            },
            onBack = { selectedDrawingId = null },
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
    summaries: Map<String, DrawingProgressSummary>,
    progressRepository: FileProgressRepository,
    onDrawingSelected: (DrawingCatalogEntry) -> Unit,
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 28.dp, vertical = 20.dp),
            ) {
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
                    val drawing = requireNotNull(catalog.drawingsById[entry.id])
                    DrawingCatalogCard(
                        entry = entry,
                        drawing = drawing,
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
    drawing: DrawingDefinition,
    summary: DrawingProgressSummary?,
    progressRepository: FileProgressRepository,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(276.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        SavedDrawingPreview(
            drawing = drawing,
            summary = summary,
            progressRepository = progressRepository,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(12.dp),
        )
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
    strictMode: Boolean,
    onStrictModeChanged: (Boolean) -> Unit,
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
        strictMode = strictMode,
        onStrictModeChanged = onStrictModeChanged,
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
    strictMode: Boolean,
    onStrictModeChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var selectedTool by rememberSaveable(drawing.id) { mutableStateOf(DrawingTool.BRUSH) }
    var selectedColor by rememberSaveable(drawing.id) { mutableIntStateOf(Palette.first().value) }
    var selectedWidth by rememberSaveable(drawing.id) {
        mutableFloatStateOf(DrawingSurfaceView.MEDIUM_BRUSH_WIDTH)
    }
    var selectedEffect by rememberSaveable(drawing.id) {
        mutableStateOf(DrawingEffect.SOLID)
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

    if (showClearConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearConfirmation = false },
            title = { Text("Start this picture over?") },
            text = { Text("All color on this picture will be cleared.") },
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
                    strictMode = strictMode,
                    onStrictModeChanged = onStrictModeChanged,
                    onClear = { showClearConfirmation = true },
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
                            view.strictMode = strictMode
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
    strictMode: Boolean,
    onStrictModeChanged: (Boolean) -> Unit,
    onClear: () -> Unit,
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
            label = "Gradient",
            selected = selectedEffect == DrawingEffect.LINEAR_GRADIENT,
            onClick = { onEffectSelected(DrawingEffect.LINEAR_GRADIENT) },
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.widthIn(max = 140.dp)) {
                Text("Stay in lines", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    "New strokes and erasing",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = strictMode,
                onCheckedChange = onStrictModeChanged,
            )
        }

        OutlinedButton(
            onClick = onClear,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp),
        ) {
            Text("Clear", fontSize = 18.sp)
        }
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
