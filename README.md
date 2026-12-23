# SaveBox

One place for everything you save from Instagram, TikTok, Facebook, LinkedIn, YouTube, X, your screenshots and your gallery. SaveBox tags each save automatically, lets you filter it many ways, and makes sure saves don't pile up forever.

> Personal build (v0.1). Android first, written in Kotlin Multiplatform so iOS can be added later. Everything is stored on the device; there is no account and no server.

## What works in v0.1

| Area | Feature |
| --- | --- |
| **Capture** | **Share → SaveBox** from any app (links, text, one or many images) |
| | A confirmation sheet floats over the app you shared from and closes itself after 2.5 s; you can change the type or intent or add a note |
| | Quick add (+): paste a link or write a note |
| | Import screenshots, photos or videos with the system photo picker |
| | Text in images is read **on the device** (ML Kit OCR) and becomes searchable |
| | Sharing the same link twice reuses the existing save instead of duplicating it |
| | **Video previews:** TikTok via oEmbed; YouTube thumbnails straight from the video ID (instant, no network); Instagram reels and posts via the public embed page when the post page is behind a login; Open Graph for everything else |
| | Preview images are **downloaded and cached on the device**, so they keep working after TikTok and Instagram CDN links expire, and offline |
| | Shared or imported **video files**: a frame about 1 s in becomes the preview (the video itself isn't copied) |
| | Play badge on video previews; tapping the big preview opens the original post |
| | **Refresh preview** and **Add / change cover image** on every link save, for posts whose preview is blocked (screenshot the post and set it as the cover) |
| **Organise** | Automatic type (Recipe, Place, Product, Job, Tutorial, …), intent (To watch / read / buy / try / visit / apply …) and topic tags, with an offline keyword tagger |
| | Library: full-text search (captions, OCR text, notes, tags) plus combined filters for status, source, type, intent and topic, and sorting by newest, oldest or expiring soon |
| | Edit the type, intent, topics and note on any save; your edits are never overwritten by auto-tagging |
| **Finish** | Inbox for new saves: swipe right for done, left to archive |
| | Weekly review: the 10 oldest untouched saves, one at a time (done, keep or archive), with a reminder notification every Sunday at 11 AM |
| | Reminders on any save: tonight, tomorrow, Saturday, or next Monday |
| | Auto-archive of saves untouched for 90 days (configurable: 30, 60, 90, 180 days or never); "Keep forever" saves are exempt |
| | Closure-rate stats in Settings |
| **Notes** (v0.2) | Notes tab: write, edit, search, pin to top, copy, delete |
| | **Protected notes** for passwords and credentials: encrypted with AES-256-GCM using a key kept in the Android Keystore (hardware-backed where the phone has it). The key never leaves the Keystore, can't be exported and is never backed up; it works only for 60 s after you unlock with fingerprint, face or your screen-lock PIN |
| | Protected notes are stored only as ciphertext (title included), never previewed in the list, re-lock as soon as you leave the app, block screenshots and the recent-apps preview while open, start hidden (Show/Hide), and copy as *sensitive* so Android 13+ hides them in the clipboard preview |
| **Encrypted media** (v0.3) | Add photos and videos to any protected note (up to 20 at a time). Copies are encrypted with Tink streaming AEAD (AES-256-GCM-HKDF, 1 MB segments), so large videos never need to fit in memory; that media key is itself encrypted by the Keystore key and opened only while the vault is unlocked |
| | Thumbnails are encrypted too and decrypted only into memory; photos open in-app; videos are decrypted to a private temporary file that is deleted when you close the video, when the vault locks, and on next start after a crash |
| | Originals are never modified: delete them from your gallery yourself if they shouldn't stay visible. A note with encrypted media can't be switched back to unprotected |
| | Limits: protected notes need a screen lock; removing or resetting the screen lock makes Android delete the key, and they are lost; they don't move to a new phone (backups contain only ciphertext). Keep a second copy of anything you can't afford to lose |

## Project layout

```
shared/        Kotlin Multiplatform module: all logic + Compose Multiplatform UI
  commonMain/
    model/       Save, SourceApp, SaveType, SaveIntent, SaveStatus
    data/        SaveRepository (SQLDelight, local-first)
    capture/     CaptureService, link parsing, LinkMetadataFetcher (Ktor)
    tagging/     Tagger interface + RuleBasedTagger
    ui/          App shell, screens, filters, share sheet
    sqldelight/  Database schema and queries
  commonTest/       Tagger, links, Open Graph, filter tests
  androidUnitTest/  Repository + capture tests (in-memory SQLite)
androidApp/    Android app: MainActivity, ShareActivity, ML Kit OCR, WorkManager jobs, notifications
```

**Stack:** Kotlin 2.1, Compose Multiplatform 1.8, Material 3, SQLDelight 2, Ktor 3, Coil 3, ML Kit text recognition, WorkManager.

## Build and run

Requirements: JDK 17+ and the Android SDK (platform 35).

```bash
./gradlew :androidApp:installDebug       # install on a connected phone
./gradlew :shared:testDebugUnitTest      # run the unit tests
./gradlew :androidApp:assembleDebug      # APK in androidApp/build/outputs/apk/debug/
```

Or open the folder in Android Studio and run the `androidApp` configuration.

Then, in Instagram, TikTok or LinkedIn, tap **Share → SaveBox**. On first launch, allow notifications so the weekly review and reminders can reach you.

## Next steps

- Automatic suggestions for new screenshots (MediaStore observer)
- LLM tagger behind the existing `Tagger` interface, for better types and topics
- Smart actions: recipe → shopping list, place → map, event → calendar
- Smart Boxes (saved filters) and manual Boxes
- Backup and export (JSON), plus import from Instagram and TikTok data exports
- iOS target (Share Extension + PhotoKit + Apple Vision OCR)
