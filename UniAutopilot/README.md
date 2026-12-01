# Uni Autopilot (v1)

> "Tells me exactly what to do today, detects what I am neglecting, creates revision sessions from my weak topics,
> and keeps me informed about my university commitments."

Kotlin · Jetpack Compose · Material 3 · MVVM · Room · Hilt · Coroutines/Flow · Navigation Compose · WorkManager ·
ML Kit on-device OCR. **No AI API, no cloud, no accounts. Everything is stored locally (offline-first).**

## Build status (read this first)

This source tree was written in an environment with **no Android SDK, no Gradle and no access to Google/Maven
servers**, so it has **never been compiled or run** and **no APK exists yet**. `releases/UniAutopilot-v1.apk` is *not*
included. Expect to fix a few compile errors on first build. The pure-Kotlin logic (planning engine, parsers, reports)
has a unit-test suite in `app/src/test`; those tests were also not executed yet.

## Open in Android Studio
1. Install Android Studio (Koala 2024.1 or newer) with JDK 17 (bundled) and Android SDK 34.
2. **File ▸ Open…** and choose this folder. Let Gradle sync (it downloads Gradle 8.7 from
   `gradle/wrapper/gradle-wrapper.properties`).
3. Optional, to get `./gradlew`: run `gradle wrapper --gradle-version 8.7` once from the project root.

## Build the APK
```
./gradlew testDebugUnitTest      # run the unit tests
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
mkdir -p releases && cp app/build/outputs/apk/debug/app-debug.apk releases/UniAutopilot-v1.apk
```
Until you add a signing key (below) the release build is signed with the debug key and is **not a production build**.

Android Studio: **Build ▸ Build Bundle(s)/APK(s) ▸ Build APK(s)**.

## Install the APK
Copy `releases/UniAutopilot-v1.apk` to the phone, open it and allow "install unknown apps", or with USB debugging:
`adb install -r releases/UniAutopilot-v1.apk`. Minimum Android 8.0 (API 26).

## The three screens
* **Home** – Today's Mission: *Do this now* (exact action, module, duration, deadline, priority, reason; Start /
  Complete / Skip / Snooze / +15 min / Edit duration / Rebuild), *Next*, *After that*, *Leave for later*,
  **What am I neglecting?** (with "Add to today's plan"), today's timetable, upcoming deadlines, progress summary and
  the Sunday damage report card. "I have less time today" rebuilds the plan around the new time.
* **Add / Import** – timetable screenshots, `.ics`, pasted/shared emails, module pages, quick-add forms
  (task, personal task, study goal, module, topic, assessment, exam, announcement), module detail with weak topics,
  notification settings.
* **Focus** – animated circular timer, pause/resume, +15, finish, abandon, mark complete, session notes,
  completion prompt, session recording, next recommendation.

## Planning engine (`domain/PlanEngine.kt`)
`score = deadlineUrgency + overdueBonus + academicImpact + neglect + dependencyBonus + targetGradeImportance +
weakTopicBonus − durationPenalty − skipPenalty` (+ a large bonus for tasks you pinned from the neglect list).
All weights live in `PlanWeights`. Blocked tasks (unfinished dependency), snoozed tasks and tasks skipped today are
excluded. Large tasks are cut into ≤45-minute blocks, 5-minute breaks are reserved between actions and
`work + breaks` never exceeds your available time. Actions are slotted into free gaps between fixed classes.
The plan is a pure function of the database, so it recomputes instantly after complete / skip / snooze / duration /
available-time changes (Room `Flow` + a one-minute ticker).

Skip reasons are acted on: *No time* (retry later), *Too difficult* (duration halved), *Waiting for information*
(snoozed 2 days), *Not important anymore* (priority lowered), *Need help* (creates an "ask for help" task).

## Timetable screenshot OCR
Choose one or more screenshots (or share an image to the app) ▸ rotate/crop ▸ on-device ML Kit text recognition ▸
rows are rebuilt by position ▸ `TimetableParser` extracts day, start/end, module code (e.g. `COM1031`), name, room,
class type and weeks. Results open in an **editable confirmation sheet**: uncertain/missing fields are highlighted,
duplicates are flagged, entries can be edited/deleted/added, and *nothing is saved until you confirm*. Confirmed
entries become fixed commitments the plan will not overlap. You can replace the old timetable. `.ics` import uses the
same confirmation sheet. Best results come from list-style timetables ("Monday 09:00–11:00 COM1031 …"); dense grid
layouts will need manual correction.

## Email and module imports
Paste an email, or use Android **Share ▸ Uni Autopilot**. `EmailParser` finds title, sender, module code, required
action, deadline (understands "Friday at 5pm", "tomorrow 14:00", "12 Dec", ISO dates), type, links and whether a reply
is required, then shows a review sheet before creating a task. Module pages: save a URL and pasted text per module,
and optionally extract tasks/dates from pasted text. The app never logs in to university sites and never asks for
passwords.

## Notifications
WorkManager runs `ReminderWorker` about every 15 minutes: upcoming classes, first action of the day, study sessions,
deadlines within 24 h, overdue tasks (daily), imported emails waiting >24 h. Each is de-duplicated and capped at
three per day; each type can be toggled in Add ▸ Notification settings. `WeeklyReportWorker` is scheduled for Sunday
18:00, creates the damage report, posts a notification and re-schedules itself. Android 13+ asks for notification
permission on first launch.

## Adding Gmail / Microsoft 365 / university integrations later
Everything funnels through `EmailParser` → review sheet → `UniRepository.saveEmail(...)`. Add an importer class that
fetches messages with the official API (Gmail API / Microsoft Graph, OAuth 2.0 via AppAuth or the platform
`CredentialManager`), then feed the text to `EmailParser.parse`. Do the same for module-page/LMS APIs, producing
`ImportedAnnouncement`/`Assessment` rows. Keep tokens in `EncryptedSharedPreferences`; never store passwords.

## Signing
Create a keystore (`keytool -genkey -v -keystore uni.jks -alias uni -keyalg RSA -keysize 2048 -validity 10000`) and add
a `signingConfigs { create("release") { ... } }` block in `app/build.gradle.kts`, then set
`signingConfig = signingConfigs.getByName("release")` in `buildTypes.release`. Read passwords from
`~/.gradle/gradle.properties`, never commit them.

## Known limitations
* Never compiled or run (see top). Treat as a complete first draft.
* The focus timer does not survive the app process being killed; it posts a notification when it finishes.
* Dark theme only. Grid-style timetable screenshots need manual correction. No cloud sync or backup export.
* Demo data is seeded on first launch (modules, tasks, timetable, email, report); there is no "reset" button yet.
* The `Notification` icon is a system placeholder; the app icon is a simple vector.
* Plan weights are not exposed in the UI (edit `PlanWeights`).

## Build the APK on GitHub (no local setup)
Push this folder to a GitHub repo, open **Actions ▸ Build APK ▸ Run workflow**, then download the
`UniAutopilot-v1-debug-apk` artifact from the finished run. It is a debug-signed build.
