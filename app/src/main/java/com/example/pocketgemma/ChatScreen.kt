package com.example.pocketgemma

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.mikepenz.markdown.m3.Markdown
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

private val CHAT_PRESETS = listOf(
    "Tell me a joke",
    "Haiku about Android",
    "Explain DNS to a 5-year-old",
    "Pros and cons of Kotlin vs Java",
)

private val SUMMARIZE_SAMPLE =
    "In 1969, three astronauts left Earth on a rocket the size of a 36-story building, " +
        "carrying less computing power than a modern washing machine. Their mission was to " +
        "land two of them on the Moon and bring all three home alive. The trip took four " +
        "days each way. On July 20th, Neil Armstrong and Buzz Aldrin touched down in a " +
        "fragile aluminum lander while Michael Collins orbited overhead, alone, for the " +
        "next twenty-one hours. Armstrong stepped onto the surface and spoke the now-famous " +
        "line about a small step. The astronauts spent about two and a half hours outside " +
        "the lander, collecting roughly 22 kilograms of rocks, planting a flag, and leaving " +
        "behind a plaque that read \"We came in peace for all mankind.\" They returned to " +
        "Earth four days later and splashed down in the Pacific, where they were placed in " +
        "quarantine for three weeks in case they had brought back lunar microbes."

private val TRANSLATE_SAMPLE =
    "Thank you for your message. Your order left our warehouse yesterday and should arrive " +
        "by Friday. We apologize for the delay."

private val REWRITE_SAMPLE =
    "I wanted to follow up on the report we discussed last week. I've gone through the " +
        "first draft and I think the structure is mostly in good shape, but a few sections " +
        "could use more detail, particularly the part about the budget. Could you take " +
        "another look when you have time and let me know what you think? No rush, but it " +
        "would be helpful to have your feedback before the end of the month."

// Top-level UI. Reads ChatUiState from the ViewModel; calls back into it
// for user actions. All four tabs share the same StatusBar and ResponseArea.
@Composable
fun ChatScreen(viewModel: ChatViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            // safeDrawing includes system bars + IME insets, so this padding
            // automatically shrinks when the keyboard opens.
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        TabRow(selectedTabIndex = state.selectedTab.ordinal) {
            Tab.entries.forEach { tab ->
                Tab(
                    selected = state.selectedTab == tab,
                    onClick = { viewModel.selectTab(tab) },
                    text = { Text(tab.label) },
                    enabled = !state.isGenerating,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusBar(state)

            when (state.selectedTab) {
                Tab.Chat -> ChatPane(state, onSend = viewModel::send, onStop = viewModel::stop)
                Tab.Summarize -> ToolPane(
                    state = state,
                    actionLabel = "Summarize",
                    sampleText = SUMMARIZE_SAMPLE,
                    onSend = { text, _ -> viewModel.send(text) },
                    onStop = viewModel::stop,
                )
                Tab.Translate -> ToolPane(
                    state = state,
                    actionLabel = "Translate",
                    sampleText = TRANSLATE_SAMPLE,
                    options = TRANSLATE_LANGUAGES,
                    onSend = { text, modifier -> viewModel.send(text, modifier) },
                    onStop = viewModel::stop,
                )
                Tab.Rewrite -> ToolPane(
                    state = state,
                    actionLabel = "Rewrite",
                    sampleText = REWRITE_SAMPLE,
                    options = REWRITE_TONES,
                    onSend = { text, modifier -> viewModel.send(text, modifier) },
                    onStop = viewModel::stop,
                )
            }
        }
    }
}

// Chat tab: preset prompt chips up top, response area in the middle (weighted
// so it absorbs vertical space changes from the keyboard), and a single-line
// input row at the bottom with Send/Stop swap.
@Composable
private fun ColumnScope.ChatPane(
    state: ChatUiState,
    onSend: (String, String?) -> Unit,
    onStop: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val ready = state.status == ChatUiState.Status.Ready && !state.isGenerating

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CHAT_PRESETS.take(2).forEach { preset ->
            AssistChip(
                onClick = { onSend(preset, null) },
                label = { Text(preset) },
                enabled = ready,
            )
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CHAT_PRESETS.drop(2).forEach { preset ->
            AssistChip(
                onClick = { onSend(preset, null) },
                label = { Text(preset) },
                enabled = ready,
            )
        }
    }

    ResponseArea(state = state, modifier = Modifier.weight(1f))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text("Ask anything…") },
            enabled = ready,
        )
        // Same slot in the layout: Send turns into Stop while generating.
        if (state.isGenerating) {
            Button(onClick = onStop) { Text("Stop") }
        } else {
            Button(
                onClick = {
                    if (input.isNotBlank()) {
                        onSend(input, null)
                        input = ""
                    }
                },
                enabled = ready,
            ) { Text("Send") }
        }
    }
}

// Renders the streaming response. Uses the Markdown composable so Gemma's
// **bold**, lists, and code blocks display properly instead of as raw text.
@Composable
private fun ColumnScope.ResponseArea(state: ChatUiState, modifier: Modifier) {
    val scroll = rememberScrollState()
    if (state.response.isEmpty()) {
        Text(
            text = "Response will appear here.",
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(8.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
    } else {
        Markdown(
            content = state.response,
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(8.dp),
        )
    }
}

// Shared layout for Summarize / Translate / Rewrite. Input field on top,
// optional chips for language or tone, action button, response area below.
@Composable
private fun ColumnScope.ToolPane(
    state: ChatUiState,
    actionLabel: String,
    sampleText: String,
    options: List<String> = emptyList(),
    onSend: (String, String?) -> Unit = { _, _ -> },
    onStop: () -> Unit = {},
) {
    var input by rememberSaveable { mutableStateOf(sampleText) }
    var selected by rememberSaveable { mutableStateOf(options.firstOrNull()) }
    val ready = state.status == ChatUiState.Status.Ready && !state.isGenerating

    OutlinedTextField(
        value = input,
        onValueChange = { input = it },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp),
        placeholder = { Text("Paste text here…") },
        enabled = ready,
        maxLines = 8,
    )

    if (options.isNotEmpty()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = selected == option,
                    onClick = { selected = option },
                    label = { Text(option) },
                    enabled = ready,
                )
            }
        }
    }

    if (state.isGenerating) {
        Button(
            onClick = onStop,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Stop") }
    } else {
        Button(
            onClick = { onSend(input, selected) },
            enabled = ready && input.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(actionLabel) }
    }

    ResponseArea(state = state, modifier = Modifier.weight(1f))
}

// "Loading model…" / "Ready" / "Generating…" / "Error", plus live tok/s.
@Composable
private fun StatusBar(state: ChatUiState) {
    val label = when (state.status) {
        ChatUiState.Status.Loading -> "Loading model…"
        ChatUiState.Status.Error -> "Error"
        ChatUiState.Status.Ready -> if (state.isGenerating) "Generating…" else "Ready"
    }
    val tps = if (state.tokensPerSec > 0) "  ·  %.1f tok/s".format(state.tokensPerSec) else ""
    Text(text = label + tps, style = MaterialTheme.typography.titleMedium)
}
