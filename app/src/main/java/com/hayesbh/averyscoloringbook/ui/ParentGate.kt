package com.hayesbh.averyscoloringbook.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random
import kotlinx.coroutines.withTimeoutOrNull

internal const val PARENT_HOLD_DURATION_MS = 3_000L

internal data class ParentChallenge(
    val first: Int,
    val second: Int,
) {
    init {
        require(first in 10..99)
        require(second in 10..99)
        require(first != second)
    }

    val largerNumber: Int = maxOf(first, second)

    fun accepts(answer: Int): Boolean = answer == largerNumber
}

internal fun createParentChallenge(random: Random = Random.Default): ParentChallenge {
    val first = random.nextInt(from = 10, until = 100)
    var second = random.nextInt(from = 10, until = 100)
    while (second == first) {
        second = random.nextInt(from = 10, until = 100)
    }
    return ParentChallenge(first, second)
}

@Composable
internal fun ParentHoldButton(
    modifier: Modifier = Modifier,
    label: String = "Parent",
    onHoldComplete: () -> Unit,
) {
    var holding by remember { mutableStateOf(false) }
    val currentOnHoldComplete by rememberUpdatedState(onHoldComplete)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.primary,
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 1.dp,
        modifier = modifier
            .heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "Hold $label for three seconds"
                onLongClick(label = "Open parent check") {
                    currentOnHoldComplete()
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    holding = true
                    val heldLongEnough = withTimeoutOrNull(PARENT_HOLD_DURATION_MS) {
                        waitForUpOrCancellation()
                        false
                    } ?: true
                    holding = false
                    if (heldLongEnough) {
                        currentOnHoldComplete()
                        waitForUpOrCancellation()
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (holding) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 3.dp,
                    )
                    Box(Modifier.width(8.dp))
                }
                Text(
                    text = if (holding) "Keep holding…" else "Hold $label",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
internal fun ParentChallengeDialog(
    onDismiss: () -> Unit,
    onPassed: () -> Unit,
) {
    var challenge by remember { mutableStateOf(createParentChallenge()) }
    var showWrongAnswer by remember { mutableStateOf(false) }

    fun checkAnswer(answer: Int) {
        if (challenge.accepts(answer)) {
            onPassed()
        } else {
            showWrongAnswer = true
            challenge = createParentChallenge()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Parent check") },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(
                    text = "Which number is bigger?",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (showWrongAnswer) {
                    Text(
                        text = "Not quite. Try this one.",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { checkAnswer(challenge.first) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 64.dp),
                ) {
                    Text(challenge.first.toString(), fontSize = 24.sp)
                }
                Box(Modifier.width(12.dp))
                OutlinedButton(
                    onClick = { checkAnswer(challenge.second) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 64.dp),
                ) {
                    Text(challenge.second.toString(), fontSize = 24.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
