<div align="center">

<a href="README.md">Русский</a> · <b>English</b>

# PureFiles

**An offline file manager for Android**<br>
No ads, accounts or Internet permission

[![Android 11+](https://img.shields.io/badge/Android-11%2B-A6E87A?style=flat-square&labelColor=212121)](https://github.com/oospja/PureFiles/releases/latest)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1.21-BFA1FF?style=flat-square&labelColor=212121)
![Jetpack Compose](https://img.shields.io/badge/Jetpack-Compose-82B1FF?style=flat-square&labelColor=212121)

**[Download APK · v1.0.8 · 2.89 MiB](https://github.com/oospja/PureFiles/releases/download/v1.0.8/PureFiles-1.0.8.apk)**　·　[Releases](https://github.com/oospja/PureFiles/releases)　·　[Report a bug](https://github.com/oospja/PureFiles/issues/new)

</div>

| Home | Files and folders | Appearance |
|:---:|:---:|:---:|
| <img src="docs/screenshots/home.png" width="270" alt="Home"> | <img src="docs/screenshots/files.png" width="270" alt="Files and folders"> | <img src="docs/screenshots/appearance.png" width="270" alt="Appearance"> |

## New in 1.0.8

- Search now covers all accessible storage by default, even when started inside a folder.
- Turn on “Only this folder and its subfolders” to narrow the results. Closing search resets the scope and filters.
- Local results show their parent paths. Open matches while the search is still running.

## What you can do

- **Jump to a folder.** Open a shortcut on Home, pin a folder to Favorites or return to a recent document. Back takes you to the screen you came from.
- **Find files.** Match part of a name, include subfolders or limit results to files or folders. In an open local directory, PureFiles can show matches from memory while it checks the disk.
- **Manage a selection.** Long-press an item to select multiple files. Copy, move, rename, create ZIP archives or restore items from Trash.
- **Preview documents.** View JPEG, PNG, WebP, UTF-8 text, PDFs and ZIP contents. Choose another app for other formats.
- **Make it yours.** Switch between AMOLED, light, dark and system themes. Adjust accent colors, icon size and list density.

## Install and update

1. Download the [signed APK](https://github.com/oospja/PureFiles/releases/download/v1.0.8/PureFiles-1.0.8.apk) on Android 11 or later.
2. Open the file. If Android asks you to allow installs from this source, you can turn the permission off again after installation.
3. Open **PureFiles**. Choose a folder through the system picker for read-only access. Grant all-files access to manage shared storage.

Install future releases over the existing release. The **dev** and **perf** test builds use a different signing key.

> [!WARNING]
> Restore any files you need from PureFiles Trash before uninstalling or clearing app data. Uninstalling removes Trash, preferences and favorites. This also applies when switching from a test build.

## Permissions and limits

PureFiles runs locally. The APK has no `INTERNET` permission. The system folder picker (SAF) provides read-only access. The special `MANAGE_EXTERNAL_STORAGE` permission enables file operations in shared storage. Other apps’ protected directories remain inaccessible.

Keep the app open during long operations. Text previews support up to 1 MiB. Encrypted ZIP archives are unsupported. The first launch can take longer while Android applies the bundled profile.

## Verify the APK

**SHA-256 · PureFiles-1.0.8.apk**

```text
ffef084a23554a5f3bc395000a71e781c4c2cae13e6d3287b26a8e8d3d83e8f5
```

## Build from source

JDK 17 · Android SDK 36 · Build Tools 36.0.0 · Gradle Wrapper 8.11.1

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
```

On Windows use `gradlew.bat`. Run instrumentation tests on a dedicated emulator with `connectedDebugAndroidTest`. The `assembleRelease` task builds an unsigned APK. The production signing key is private.

No public source code license has been granted yet.
