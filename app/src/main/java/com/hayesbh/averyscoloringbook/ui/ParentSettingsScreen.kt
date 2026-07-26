package com.hayesbh.averyscoloringbook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayesbh.averyscoloringbook.data.settings.AppSettings
import com.hayesbh.averyscoloringbook.data.settings.DefaultDrawingEffect
import com.hayesbh.averyscoloringbook.data.settings.DefaultDrawingTool

@Composable
internal fun ParentSettingsScreen(
    settings: AppSettings,
    onStrictModeChanged: (Boolean) -> Unit,
    onSoundEnabledChanged: (Boolean) -> Unit,
    onImmersiveModeChanged: (Boolean) -> Unit,
    onDefaultToolChanged: (DefaultDrawingTool) -> Unit,
    onDefaultEffectChanged: (DefaultDrawingEffect) -> Unit,
    currentDrawingTitle: String?,
    transferInProgress: Boolean,
    transferMessage: String?,
    transferMessageIsError: Boolean,
    onExportCurrentDrawing: () -> Unit,
    onSaveBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onBack: () -> Unit,
) {
    var strictMode by remember(settings.strictMode) { mutableStateOf(settings.strictMode) }
    var soundEnabled by remember(settings.soundEnabled) {
        mutableStateOf(settings.soundEnabled)
    }
    var immersiveMode by remember(settings.immersiveMode) {
        mutableStateOf(settings.immersiveMode)
    }
    var defaultTool by remember(settings.defaultTool) { mutableStateOf(settings.defaultTool) }
    var defaultEffect by remember(settings.defaultEffect) {
        mutableStateOf(settings.defaultEffect)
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
                    .padding(horizontal = 20.dp, vertical = 12.dp),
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
                    Text("← Back", fontSize = 18.sp)
                }
                Text(
                    text = "Parent settings",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 20.dp),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    text = "Coloring behavior",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                SettingsSwitchRow(
                    title = "Stay within the lines",
                    description = "Clips brush and eraser strokes to the selected shape.",
                    checked = strictMode,
                    onCheckedChange = { enabled ->
                        strictMode = enabled
                        onStrictModeChanged(enabled)
                    },
                )
                SettingsSwitchRow(
                    title = "Drawing sounds",
                    description = "Uses a gentle system click after a drawing gesture.",
                    checked = soundEnabled,
                    onCheckedChange = { enabled ->
                        soundEnabled = enabled
                        onSoundEnabledChanged(enabled)
                    },
                )
                SettingsSwitchRow(
                    title = "Immersive full screen",
                    description = "Hides the tablet's status and navigation bars while coloring.",
                    checked = immersiveMode,
                    onCheckedChange = { enabled ->
                        immersiveMode = enabled
                        onImmersiveModeChanged(enabled)
                    },
                )

                SettingsSectionDivider()
                Text(
                    text = "Default tool",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                ChoiceRow(
                    choices = listOf(
                        DefaultDrawingTool.BRUSH to "Brush",
                        DefaultDrawingTool.FILL to "Fill",
                        DefaultDrawingTool.ERASER to "Eraser",
                    ),
                    selected = defaultTool,
                    onSelected = { tool ->
                        defaultTool = tool
                        onDefaultToolChanged(tool)
                    },
                )

                Text(
                    text = "Default style",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                ChoiceRow(
                    choices = listOf(
                        DefaultDrawingEffect.SOLID to "Solid",
                        DefaultDrawingEffect.LINEAR_GRADIENT to "Linear",
                        DefaultDrawingEffect.RADIAL_GRADIENT to "Radial",
                        DefaultDrawingEffect.SPARKLE to "Sparkles",
                    ),
                    selected = defaultEffect,
                    onSelected = { effect ->
                        defaultEffect = effect
                        onDefaultEffectChanged(effect)
                    },
                )

                SettingsSectionDivider()
                Text(
                    text = "Files and backup",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (currentDrawingTitle != null) {
                    Button(
                        onClick = onExportCurrentDrawing,
                        enabled = !transferInProgress,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp),
                    ) {
                        Text(
                            text = "Export $currentDrawingTitle as PNG",
                            fontSize = 18.sp,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = onSaveBackup,
                        enabled = !transferInProgress,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 64.dp),
                    ) {
                        Text("Save backup", fontSize = 18.sp)
                    }
                    OutlinedButton(
                        onClick = onRestoreBackup,
                        enabled = !transferInProgress,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 64.dp),
                    ) {
                        Text("Restore backup", fontSize = 18.sp)
                    }
                }
                if (transferInProgress) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Working… Keep the app open.",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                } else if (transferMessage != null) {
                    Surface(
                        color = if (transferMessageIsError) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        },
                        contentColor = if (transferMessageIsError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        },
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Text(
                            text = transferMessage,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Text(
                    text = "Backups include saved drawing progress and parent settings. " +
                        "A restore keeps drawings that are newer on this tablet.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                SettingsSectionDivider()
                Text(
                    text = "The Parent control and page clearing require a three-second hold " +
                        "and a number check. This is an accidental-tap barrier, not a password.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 92.dp)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}

@Composable
private fun <T> ChoiceRow(
    choices: List<Pair<T, String>>,
    selected: T,
    onSelected: (T) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        choices.forEach { (value, label) ->
            if (value == selected) {
                Button(
                    onClick = { onSelected(value) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 64.dp),
                ) {
                    Text(label, fontSize = 18.sp)
                }
            } else {
                OutlinedButton(
                    onClick = { onSelected(value) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 64.dp),
                ) {
                    Text(label, fontSize = 18.sp)
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionDivider() {
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}
