# Smart Screenshot Organizer

An Android app that scans screenshots and organizes them locally. ML Kit text
recognition and image labeling run on device; the app does not upload images.
Images are grouped into Receipts, Chats, Social Media, Maps, Tickets/QR Codes,
Code, Memes and Other using keyword rules. Search covers recognized text and
labels. Exact content hashes identify duplicate files.

The app asks for image access before scanning. Use **Scan** to refresh, **Move
albums** to move images into `Pictures/Screenshots/<Category>`, and the cleanup
buttons to review duplicates or images older than the configured number of
days. Android asks for approval before modifying images owned by another app.
Auto-organize schedules periodic scans and observes changes while the app
process is running. Auto-move requests approval while the app is open; Android
does not allow background jobs to display storage consent dialogs. On Android
10, approval may be requested separately for each image. Cleanup keeps the
newest copy of each exact duplicate and requires confirmation.

## Build

Install JDK 17 and Android SDK platform 34, then run:

```sh
cd smart-screenshot-organizer
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`. On GitHub, open the
repository's **Actions** tab, select a successful **Android build** run, and
download the **smart-screenshot-organizer-debug** artifact.
