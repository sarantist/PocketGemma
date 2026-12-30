package com.example.pocketgemma

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The model file is pushed here once with `adb push` (see README).
// /data/local/tmp is world-readable on a debug device, so we don't need
// storage permissions or a FileProvider just to demo the model.
private const val MODEL_PATH = "/data/local/tmp/gemma3-1b-it-int4.litertlm"

enum class Tab(val label: String) {
    Summarize("Summarize"),
    Translate("Translate"),
    Rewrite("Rewrite"),
    Chat("Chat"),
}

val TRANSLATE_LANGUAGES = listOf("Spanish", "German", "Dutch")
val REWRITE_TONES = listOf("Professional", "Casual", "Concise")

data class ChatUiState(
    val status: Status = Status.Loading,
    val response: String = "",
    val tokensPerSec: Double = 0.0,
    val isGenerating: Boolean = false,
    val selectedTab: Tab = Tab.Summarize,
) {
    enum class Status { Loading, Ready, Error }
}

// Holds all model lifecycle, prompt construction, streaming, and cancellation.
// The Composables in ChatScreen.kt are read-only views over this state.
class ChatViewModel : ViewModel() {

    // Single source of truth for the UI. Compose observes this StateFlow.
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var engine: Engine? = null
    private var generateJob: Job? = null
    // The live Conversation, kept so stop() can interrupt at the native layer.
    private var activeConversation: Conversation? = null

    init {
        // Load the model the moment the ViewModel is created. The Engine
        // constructor + initialize() mmaps the 584 MB file and warms up
        // the native runtime, which takes 5–10s — so it has to run on
        // Dispatchers.IO, otherwise the main thread would ANR.
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val e = Engine(EngineConfig(modelPath = MODEL_PATH))
                    e.initialize()
                    engine = e
                }
                _state.update { it.copy(status = ChatUiState.Status.Ready) }
            }.onFailure {
                _state.update { s ->
                    s.copy(status = ChatUiState.Status.Error, response = "Init failed: ${it.message}")
                }
            }
        }
    }

    fun selectTab(tab: Tab) {
        if (_state.value.isGenerating) return
        _state.update { it.copy(selectedTab = tab, response = "", tokensPerSec = 0.0) }
    }

    // Stopping needs to happen at TWO layers:
    //   1. cancelProcess() interrupts the native C++ inference loop — without
    //      this, the model keeps generating tokens even after the coroutine dies.
    //   2. cancelAndJoin() ends the Kotlin coroutine and waits for cleanup
    //      (convo.close()) to fully complete before returning.
    // Skipping either one causes "a session already exists" on the next send.
    fun stop() {
        runCatching { activeConversation?.cancelProcess() }
        viewModelScope.launch {
            generateJob?.cancelAndJoin()
            generateJob = null
            _state.update { it.copy(isGenerating = false) }
        }
    }

    fun send(input: String, modifier: String? = null) {
        if (input.isBlank()) return
        val eng = engine ?: return
        // Wrap the raw user input with a tab-specific instruction.
        val prompt = buildPrompt(_state.value.selectedTab, input.trim(), modifier)
        val previous = generateJob
        generateJob = viewModelScope.launch {
            // Before starting, make sure any previous generation is FULLY done.
            // cancelProcess() interrupts native side; cancelAndJoin() waits for
            // the coroutine (including its finally block) to finish.
            runCatching { activeConversation?.cancelProcess() }
            previous?.cancelAndJoin()
            _state.update { it.copy(response = "", tokensPerSec = 0.0, isGenerating = true) }
            val start = System.nanoTime()
            var tokens = 0
            runCatching {
                withContext(Dispatchers.IO) {
                    // Fresh Conversation per send = no chat memory. Deliberate
                    // for this demo: simpler, and Gemma 3 1B doesn't track
                    // multi-turn coherence well anyway.
                    val convo = eng.createConversation().also { activeConversation = it }
                    try {
                        // sendMessageAsync returns a Flow that emits one chunk
                        // per generated token. We update UI state on each chunk
                        // so the response streams in live.
                        convo.sendMessageAsync(prompt).collect { chunk ->
                            tokens += 1
                            val elapsedSec = (System.nanoTime() - start) / 1_000_000_000.0
                            val tps = if (elapsedSec > 0) tokens / elapsedSec else 0.0
                            _state.update { s ->
                                s.copy(response = s.response + chunk, tokensPerSec = tps)
                            }
                        }
                    } finally {
                        // NonCancellable ensures close() actually runs even when
                        // the coroutine was cancelled (e.g. user hit Stop).
                        // Without it, the native handle would leak.
                        withContext(NonCancellable) {
                            runCatching { convo.close() }
                            if (activeConversation === convo) activeConversation = null
                        }
                    }
                }
            }.onFailure {
                // Stop ends the stream with a CancellationException. That is not an
                // error, so keep the partial answer as it is.
                if (it !is CancellationException) {
                    _state.update { s -> s.copy(response = s.response + "\n[error: ${it.message}]") }
                }
            }
            _state.update { it.copy(isGenerating = false) }
        }
    }

    // The prompts. No system message, no chat template — just instruction
    // text concatenated with the user input. Chat passes input through verbatim.
    private fun buildPrompt(tab: Tab, input: String, modifier: String?): String = when (tab) {
        Tab.Summarize ->
            "Summarize the following text in 3 concise bullet points. Be direct.\n\n$input"
        Tab.Translate ->
            "Translate the following text into ${modifier ?: "Spanish"}. " +
                "Reply ONLY with the ${modifier ?: "Spanish"} translation. " +
                "Do not repeat the original text. Do not add explanations.\n\n$input"
        Tab.Rewrite ->
            "Rewrite the following text in a ${(modifier ?: "professional").lowercase()} tone. " +
                "Output only the rewritten text.\n\n$input"
        Tab.Chat -> input
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { engine?.close() }
    }
}
