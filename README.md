# PocketGemma

An Android app that runs Google's Gemma 3 1B language model entirely on the phone, using [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM), Kotlin and Jetpack Compose.

The app does not request the `INTERNET` permission, so it cannot make network calls and prompts stay on the device. It works in airplane mode.

## What it does

| Mode | Input |
| --- | --- |
| Summarize | Any text, returned as three bullet points |
| Translate | Any text, into Spanish, German or Dutch |
| Rewrite | Any text, in a professional, casual or concise tone |
| Chat | A free prompt, or one of four presets |

The answer streams in as it is generated and is rendered as Markdown. The status line shows the speed in tokens per second. A running answer can be stopped at any time.

On my test phone it reaches up to 10 tokens per second on the CPU.

## Run it

You need:

- an ARM64 Android phone with Android 7.0 or later and USB debugging on
- Android Studio, or JDK 17 or later with the Android SDK
- a free Hugging Face account

**1. Download the model (584 MB)**

The model is not in this repository. Google distributes it under the [Gemma Terms of Use](https://ai.google.dev/gemma/terms).

Sign in to Hugging Face, accept the terms on the [model page](https://huggingface.co/litert-community/Gemma3-1B-IT), and download `gemma3-1b-it-int4.litertlm`. You can also use the Hugging Face CLI:

```sh
hf auth login
hf download litert-community/Gemma3-1B-IT gemma3-1b-it-int4.litertlm --local-dir .
```

**2. Copy it to the phone**

```sh
adb push gemma3-1b-it-int4.litertlm /data/local/tmp/
```

The app reads the model from this path.

**3. Build and install**

```sh
git clone https://github.com/sarantist/PocketGemma.git
cd PocketGemma
./gradlew installDebug
```

Or open the folder in Android Studio and press Run. The status changes from "Loading model…" to "Ready" when the model is loaded, usually after 5 to 10 seconds.

## How it works

| File | Role |
| --- | --- |
| [`ChatViewModel.kt`](app/src/main/java/com/example/pocketgemma/ChatViewModel.kt) | Loads the model, builds the prompts, streams and cancels generation |
| [`ChatScreen.kt`](app/src/main/java/com/example/pocketgemma/ChatScreen.kt) | The Compose UI, drawn from a single `StateFlow` |
| [`MainActivity.kt`](app/src/main/java/com/example/pocketgemma/MainActivity.kt) | Hosts the UI, edge to edge |

**Stopping a generation takes two steps.** Cancelling the Kotlin coroutine does not stop the native inference loop. The app first calls `cancelProcess()` on the LiteRT-LM conversation, then cancels the coroutine and waits for it to finish. If either step is skipped, the next request can fail because the previous session is still open.

**The native conversation is always closed.** `close()` runs in a `finally` block under `NonCancellable`, so it also runs when the user presses Stop.

**Speed is measured from the moment the request is sent.** It counts streamed chunks, which are roughly one token each, and includes the time spent reading the prompt. Long inputs therefore show a lower number.

**The model runs on the CPU.** On my test phone (Mali-G615 MC2 GPU) the CPU backend was more stable than the GPU for this model.

## Limitations

- Each message starts a new conversation, so Chat does not remember earlier messages.
- The model path is fixed, and the model has to be copied with `adb`. A released app would download it to its own storage.
- It needs a real phone. On the Android emulator the app crashed while loading the model, because the emulated CPU lacks instructions the runtime uses.

## Built with

Kotlin 2.3, Jetpack Compose with Material 3, LiteRT-LM 0.11.0 and [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer). Developed with Claude Code.
