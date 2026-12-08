# Voice Document Reader

An Android app that opens **PDF, DOC, DOCX, RTF and TXT** documents and reads them aloud with the
device's text-to-speech voices. Documents are processed entirely on the device and are never uploaded.

## Features

| Area | What's implemented |
|---|---|
| Documents | System file picker (Storage Access Framework), "Open with" / "Share to" from other apps, format detection by file signature (not just extension), large-file support with page-by-page PDF extraction, on-device text cache for instant reopening |
| Formats | PDF (PdfBox-Android), DOCX (streaming XML parser), legacy Word 97-2003 DOC (built-in OLE2/piece-table reader), RTF, TXT/HTML |
| Errors | Password-protected PDFs prompt for the password; corrupted, empty, scanned-only, encrypted Word and inaccessible files show clear messages |
| Voice | Play / pause / resume / stop, resume from last position, read from any paragraph, read a single paragraph, auto-continue to next page, sentence highlighting plus a word cursor (or whole-paragraph highlighting), language and voice selection, male/female filter where the engine reports it, offline voices listed first |
| Controls | Speed 0.5x–2.0x, pitch, previous/next page, previous/next paragraph, repeat paragraph, sleep timer (minutes or end of page) |
| Background | Foreground `mediaPlayback` service, MediaSession (lock screen, headset buttons), notification controls, pauses when headphones are unplugged, handles audio focus |
| Library | Recent documents, search, filters, sorting, reading progress, remove from library |
| Bookmarks | Per-paragraph bookmarks, a global bookmarks screen, and a per-document sheet |
| Extras | Offline extractive summary (page or document), offline question answering (finds the best-matching passages), on-device translation (ML Kit), export extracted text to `.txt` |
| UI | Material 3, light/dark/system theme, optional dynamic color, blue/purple brand, adjustable text size, layouts limited to a readable width on tablets, animated splash |

## Architecture

MVVM with a small manual DI container (`AppContainer`). No DI framework is needed, which keeps the build light.

```
app/src/main/java/com/example/pdfreader/
├── VoiceReaderApp.kt          Application + AppContainer
├── MainActivity.kt            Splash API, edge-to-edge, VIEW/SEND intents
├── parser/                    Format detection, PDF/DOCX/DOC/RTF parsers, segmentation, text cache
├── data/db/                   Room: documents + bookmarks
├── data/settings/             DataStore preferences
├── data/repo/                 DocumentRepository (import, load, positions, bookmarks, export)
├── tts/                       TtsEngine (TextToSpeech wrapper) + ReadingPlayer (playback state machine)
├── service/                   PlaybackService (foreground service, MediaSession, notification)
├── tools/                     Summarizer, DocumentQA (BM25), TranslationService (ML Kit)
└── ui/                        Compose screens: splash, home, library, reader, player, settings, bookmarks
```

**How playback works:** `ReadingPlayer` speaks one sentence at a time and keeps exactly one sentence
queued ahead in the TTS engine, so there are no gaps between sentences and highlighting stays in sync. Each
utterance ID carries a generation counter, so callbacks from stopped speech are ignored. The reading
position is saved to Room whenever the paragraph changes and on pause or stop.

**Large documents:** PDFs are extracted in batches of pages that appear as soon as they're ready, so you can
start listening right away. If playback reaches a page that isn't ready yet, it waits for it. The extracted
text is cached in private storage and checked against the file's size and modification date.

## Build

Requirements: Android Studio (AGP 9.2), JDK 17+, Android SDK 36.

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease      # minified; signed with the debug key for convenience
./gradlew testDebugUnitTest    # parser, segmentation, summary and Q&A tests
```

Before publishing:
- change `applicationId` (Google Play does not accept `com.example.*`), and
- replace the debug signing config in `app/build.gradle.kts` with your own release key.

## Permissions

| Permission | Why |
|---|---|
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Keep reading aloud in the background |
| `POST_NOTIFICATIONS` | Show playback controls (requested the first time you press play) |
| `INTERNET` | Only for the optional translation feature, to download a language model once |

No storage permission is requested; files are opened through the system picker. Backups are disabled
and app data is excluded from cloud backup and device transfer.

## Privacy

- Document text never leaves the device. Parsing, summaries, Q&A and translation all run locally.
- Some TTS engines offer "network" voices. These are marked with a cloud icon and listed after offline voices.
- Translation downloads a language model (~30 MB per language) once. The text itself is translated on the device.

## Known limitations

- **Scanned PDFs** (images only) have no text layer. The app detects this and explains it; OCR is not included.
- **Password-protected Word files** (DOC/DOCX) can't be decrypted. The app says so; password-protected PDFs work.
- **DOC page breaks**: manual page breaks (Ctrl+Enter) are used, but "page break before" paragraph formatting isn't. Such
  documents are split into pages automatically (~3000 characters per page). DOCX and PDF keep their real pages.
- **Word 6/95** `.doc` files are not supported (Word 97 or newer is).
- **Male/female voices**: Android has no standard gender attribute. The filter appears only when the
  engine's voice names reveal it (for example Samsung's engine); otherwise voices are numbered with a preview button.
- **Summary and Q&A** are extractive: they select sentences and passages from the document rather than generating new text.
  This keeps them offline and private. An online LLM option could be added later as an opt-in.
