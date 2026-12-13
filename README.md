# Verbatim

A minimal, offline audiobook player for Android. It plays M4B and MP3 audiobooks from folders on your device. There's no streaming, no accounts and no ads.

## Features

- **Library:** pick one or more folders. Each `.m4b` file is one book, and each folder of `.mp3` files is one book (ordered by disc, track number, then filename). Title, author and cover art come from the tags. The library rescans on app start and on demand.
- **Chapters:** M4B chapters come from QuickTime text tracks or Nero `chpl` atoms. MP3 books use ID3 `CHAP` frames when present, otherwise one chapter per file.
- **Playback:** background playback, media notification and lock screen controls with ±15 s buttons (±1 min in the overflow where the system shows it), headset and Bluetooth buttons, audio focus, and pause when headphones are unplugged.
- **Per book:** resume position (saved every 5 s and on pause) and playback speed (0.5×–3.0×, pitch preserved).
- **Player screen:** big cover art with a matching accent color, a book or chapter seek bar, ±15 s / ±1 min skips, next and previous chapter, a chapter list, speed, and a sleep timer (presets or end of chapter).

## Requirements

- JDK 17 or newer
- Android SDK platform `android-37.2` (the Compose and Coil versions used need API 37.1 or later) and build-tools 37. Android Studio installs these for you.

## Build and run

```sh
# Point Gradle at your SDK once, if Android Studio hasn't created local.properties:
echo "sdk.dir=$HOME/Android/Sdk" > local.properties

./gradlew assembleDebug          # APK in app/build/outputs/apk/debug/
./gradlew installDebug           # install on a connected device or emulator
./gradlew testDebugUnitTest      # run the chapter-parser and timeline unit tests
```

Or open the folder in Android Studio and press Run.

### Signed release build

Release APKs are signed when `local.properties` points at a signing properties file kept outside the repo:

```properties
# local.properties
releaseSigning=/path/to/verbatim-release.properties
```

```properties
# verbatim-release.properties
storeFile=/path/to/verbatim-release.jks
storePassword=...
keyAlias=verbatim
keyPassword=...
```

Then run `./gradlew assembleRelease`. The APK is written to `app/build/outputs/apk/release/`. Without the signing file, release builds come out unsigned and debug builds are unaffected.

## Project layout

```
app/src/main/java/app/verbatim/
├── chapters/   MP4 (QuickTime and chpl) and ID3 CHAP chapter parsers, pure Kotlin
├── data/db/    Room: books, files, chapters, progress
├── data/scan/  SAF folder walking, tag reading, cover cache, LibraryScanner
├── data/settings/  DataStore preferences
├── playback/   PlaybackService (Media3), PlayerConnection (MediaController), SleepTimer, BookTimeline
└── ui/         Compose screens: library, player, sheets, theme
```

A book plays as a playlist of its files. Positions and chapters are stored as book-global milliseconds, and `BookTimeline` maps them to a file and an offset within it.
