# Shelf Copilot (Gemini Live Voice Assistant + Draggable Document Shelf)

**Project Location:** `/home/mathavan/.gemini/antigravity/scratch/GemGlasses`  
**Latest Debug APK:** `/home/mathavan/.gemini/antigravity/scratch/gemini-live-shelf.apk`  
**Preserved v1 (API-Key) Backup APK:** `/home/mathavan/.gemini/antigravity/scratch/gemini-live-shelf-v1-apikey.apk`

---

## 🎯 Purpose
**Shelf Copilot** is an open, extensible Android Voice AI Assistant powered by Google's **Gemini Live WebSocket API (`BidiGenerateContent`)**. Unlike the closed consumer Gemini app—which does not allow third-party `.apk` tools or overlays—Shelf Copilot gives you full control over:

1. **Real-Time Voice + Screen Sharing Over Any App:**
   - A collapsible, draggable round Gemini bubble (`TYPE_APPLICATION_OVERLAY`) floats on the edge of your screen so you can stay inside Gmail, WhatsApp, or Chrome without blocking your keyboard or chat input bar.
   - Supports **Earpiece vs. Loudspeaker** toggling, **hardware Acoustic Echo Cancellation**, fast voice **barge-in** (stops speaking when you talk), and live **MediaProjection** screen sharing (~0.66 FPS JPEG frames).
2. **Floating Multi-File Draggable Shelf (Extensions):**
   - Ask Gemini by voice (or tap **Pick Files** in the bubble/Extensions tab) to find PDFs, images, screenshots, or documents from **local device storage**, **Android's Google Drive / File Picker**, or optional **Drive OAuth**.
   - Mounted files appear as sleek frosted chips: **single-tap** to open in your default viewer, **long-press** to natively drag-and-drop (`DRAG_FLAG_GLOBAL | DRAG_FLAG_GLOBAL_URI_READ`) into WhatsApp, Gmail, or Files.
3. **Separate Local Chat Threads:**
   - Conversations are persisted on-device in `chats.json`, allowing you to create `+ New Chat`, switch threads, or delete individual chats.

---

## 📁 Key Project Structure

| Area | File | Responsibility |
| :--- | :--- | :--- |
| **Voice WebSocket** | `gemini/LiveSession.kt` | Full-duplex `BidiGenerateContent` socket (16 kHz mic PCM up, 24 kHz audio + transcripts + tool calls down). |
| **Model Config** | `gemini/Models.kt` | Single source of truth for `GEMINI_LIVE_MODEL` (`gemini-3.1-flash-live-preview`). |
| **Audio Pipeline** | `audio/MicStreamer.kt`, `SpeakerSink.kt`, `BluetoothAudioRouter.kt` | Hardware AEC/NS capture, low-latency 125ms interruptible playback queue, Earpiece/Speaker routing. |
| **Screen Share** | `shelf/ScreenCaptureService.kt`, `ScreenSharePermissionActivity.kt` | `MediaProjection` foreground service streaming scaled screen frames over the active session. |
| **Floating Bubble** | `shelf/AssistantOverlayManager.kt` | Draggable round Gemini orb with expandable Speaker, Screen Share, File Picker, and Stop vector controls. |
| **Document Shelf** | `shelf/ShelfOverlayManager.kt`, `ShelfFileProvider.kt`, `LocalFileIndexer.kt` | Multi-file chip tray, tap-to-open, cross-app drag-and-drop `ContentProvider`, local storage indexer. |
| **Drive & Picker** | `shelf/PickFilesActivity.kt`, `GoogleDriveClient.kt`, `auth/GoogleAuthManager.kt` | Zero-setup `ACTION_OPEN_DOCUMENT` picker + optional Google Drive OAuth (`drive.readonly`). |
| **Extensions UI** | `ui/ExtensionsScreen.kt`, `di/ToolsModule.kt`, `gemini/ToolRegistry.kt` | Enable/disable voice extensions (`Switch`) and launch Shelf tools. |
| **Chats & Settings** | `ui/TranscriptScreen.kt`, `state/ConversationStore.kt`, `ui/SettingsScreen.kt` | Multi-chat history, API key onboarding (**Get Free Key** / **Paste**), language & Girl/Boy voices. |

---

## 🧩 How to Add a New Extension (Tool)

1. Create a Kotlin class implementing `AgentTool` in `app/src/main/java/com/lpecom/gemglasses/tools/`:
   - Define `name`, `declaration` (`FunctionDeclaration`), and `suspend fun execute(args: JsonObject): JsonObject`.
2. Bind it into Dagger-Hilt inside `di/ToolsModule.kt`:
   ```kotlin
   @Binds
   @IntoSet
   abstract fun myNewTool(tool: MyNewTool): AgentTool
   ```
3. Add an `ExtensionSpec` entry in `ui/ExtensionsScreen.kt` so users can toggle it on/off.

---

## 🛠️ Build & Install Commands

```bash
export JAVA_HOME=/home/mathavan/Downloads/intellij/idea-2025.3.3/idea-IU-253.31033.145/jbr
export ANDROID_HOME=/home/mathavan/android-sdk
cd /home/mathavan/.gemini/antigravity/scratch/GemGlasses

./gradlew assembleDebug --no-daemon --max-workers=1 -Pgemglasses.useRealGlasses=false
/home/mathavan/android-sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Git Branches & Tags
* `main` / tag `v1-apikey-working` / branch `backup/v1-apikey-working`: Preserved API-key-only v1 snapshot.
* `feat/google-oauth`: Active branch with Easy Key onboarding, zero-setup Drive/File picker, Extensions tab, and optional Drive OAuth.
