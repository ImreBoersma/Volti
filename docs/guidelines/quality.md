# App quality

This document gives the technical parts and the privacy parts of Google's [app quality guidelines](https://developer.android.com/quality) and the [core app quality checklist](https://developer.android.com/docs/quality-guidelines/core-app-quality) that apply to Volti. [android.md](android.md) has the design parts and the interaction parts. The checklist IDs are in brackets.

These subjects are not in the document, because Volti has none of them:

- notifications
- audio
- video
- WebViews
- sign-in with passwords
- payments
- ads
- Play Store listing assets.

## Lifecycle

**The score is where I left it.** These actions all return to the same score, page and half-page position:

- I lock the tablet.
- I let the tablet sleep.
- I go to another app.
- I return from Recents.

Annotation mode also stays on or off. Volti reloads only what it must reload. (`App_Switcher`, `Sleep_Resume`, `Lock_Resume`)

**Nothing the musician made is lost when the musician leaves.** Volti saves each thing at the time that the musician makes it. It does not wait until the screen closes. Examples are a stroke, a stamp, an ensemble and a setting. Back never discards work, so it never needs to ask. (`State_Preservation`)

## Performance

**The budgets are in `plan.md`.** They are stricter than Google's budgets. A cold start to the library takes less than one second (Google permits two seconds before a progress indicator). A page turn shows a bitmap that is already rendered. Measure on a release build on a real device. `ReportDrawnWhen` in `HomeScreen` marks "fully drawn". (`App_Startup_Time`)

**60 fps where anything moves.** This applies when a list scrolls and when I draw ink. A page turn is not an animation. (`Rendering_Performance`)

**No disk or network on the main thread.** Debug builds run with `StrictMode` thread and VM policies that log violations (`MainActivity.onCreate`). A new violation is a bug. One violation is known and is outside Volti's code. `androidx.ink` loads its native library on the main thread the first time that the annotation layer shows (approximately 13 ms). (`StrictMode_Compliance`, `Stability_ANR`)

**A crash in the PDF parser is not a crash of the app.** The crash stays in the isolated `:pdf` process and becomes a `Problem`. (`Stability_ANR`)

## Platform and dependencies

**`targetSdk` and `compileSdk` on the latest stable API.** Renovate keeps the dependencies current. Do not use non-SDK interfaces. Do not use reflection into the framework. (`Target_SDK_Version`, `Compile_SDK_Version`, `SDK_Maintenance`, `Non_SDK_Interfaces`)

**Nothing debug-only in a release build.** Test helpers such as `ui-test-manifest` are `debugImplementation` or `minifiedImplementation`, never `implementation`. (`Production_Build_Quality`)

**No background work, so Doze and App Standby need nothing.** Sync runs only while the app is open. (`Power_Management`, `Background_Service_Optimization`)

## Privacy and security

**The permission list stays as it is: `INTERNET` and `ACCESS_NETWORK_STATE`, nothing else.** `ACCESS_NETWORK_STATE` is only to know if the network costs data, for downloads only on Wi-Fi (#122). Files come through the system folder picker. Drive access comes through Google's authorisation flow. A new permission needs a decision in `docs/decisions.md` first. (`Minimize_Permissions`, `Runtime_Permissions`)

**Every component sets `android:exported` explicitly.** Only `MainActivity` is exported. (`Component_Export`)

**HTTPS only.** A network security configuration declares this (`res/xml/network_security_config.xml`). The configuration does not permit cleartext traffic, and it trusts only the certificate authorities of the system. (`Network_Security_Traffic`, `Network_Security_Configuration`)

**App data stays in internal storage.** The one exception is the diagnostic log, in Volti's own folder in `Android/data`, so that adb can pull it (see [data.md](data.md)). Logs contain no account names, email addresses or tokens (see [messages.md](messages.md)). (`Sensitive_Data_Storage`, `Sensitive_Data_Logging`)

**No code loaded from outside the APK, no custom cryptography.** (`App_Bundles`, `Cryptographic_Algorithms`)

### Input from other apps and Drive

PDFs are untrusted. All that comes with them is also untrusted:

- the files that another app sends through Open with and Share
- the contents of a picked folder
- every Drive response.

**Copy first, then read the copy.** Volti copies a shared or picked PDF into `files/drive-incoming` under a random name before anything opens it. Volti parses only the copy. The grant of the other app can end, and its file can change. (`PdfStore.receive`)

**One gate for every PDF that comes in.** Downloads, shares and folder imports all go through `copyChecked`. It does these checks:

- The file is a maximum of `MAX_PDF_BYTES` (200 MB).
- The first 1024 bytes contain `%PDF-`.
- The file has the md5 that Drive gave, when there is one.
- `KEEP_FREE_BYTES` (100 MB) stays free on the tablet, in addition to the reserve that Android keeps itself. The copy stops where it would leave less free space, because the size of a share is not known before the copy.

The name and the MIME type that the sender claims have no effect. A new way to bring files in uses the same gate, not a check of its own.

**Limits on how much, not only how big.** One share takes a maximum of `MAX_SHARED` (50) files. A Drive walk stops at `DRIVE_WALK_LIMIT` (5000) and says that it stopped. A new list from outside gets a limit too.

**A name is text to show, never a path.** Display names and the names of Drive files and folders stay in the database. Files on the tablet have an md5 or a UUID as their name. Do not join anything from outside into a `File` path, a Drive query or a URL before you make it safe. Check it (ids: `parseFolderLink`, `walkDriveFolder`) or encode it (`URLEncoder`).

**A name can be anything.** It can be long or empty, and it can have line breaks or right-to-left characters. In a list row, a name gets one or two lines and an ellipsis. A name does not go into a log (see [messages.md](messages.md)).

**Another app can fail in any way.** The `query` and `openInputStream` of a provider can return null, throw or stall. Catch the error for each file. Volti does not import that file, but it imports the other files and tells me which file failed (`Rejection`). Volti never crashes. A Drive response that does not parse becomes a `DriveProblem`, not a crash.

**An intent filter is a door.** A new action, MIME type or exported component needs a decision in `docs/decisions.md`. Intents from outside only import files. They never delete, change settings or start a sync.

**Volti shares only a setlist, and only its names** (#136). Share writes `cache/shared/<setlist name>.volti`, with the names of the setlist and its pieces. `SharedFileProvider` is not exported. It gives only that folder, and only to the app that I picked, with a read grant for that share. The next share deletes the file. No PDF, no file name and no mark leaves Volti this way.

**A shared setlist comes in through the same door as a PDF** (#137). Open with and Share also take `application/json` and `application/octet-stream`. Volti reads at most 64 kB of the start of each file: JSON opens as a setlist to check, from a copy in the cache (`opened/`) that Volti deletes when I make the setlist. One share opens at most 3 setlists. Anything else goes to the import, which refuses a file that is not a PDF. `readSharedSetlist` refuses a file without its kind, of a newer format, too large or with too many pieces, and cleans each name. Nothing changes until I tap Make setlist.

### Backup: a deliberate exception

Google asks apps to keep data across backups and device transfers (`App_Data_Backup`). Volti does not do this. `data_extraction_rules.xml` excludes everything from cloud backup and from device-to-device transfer. I can download or import the scores again.

The data that exists nowhere else goes into a `.volti` file that I save myself, from `Backup` in Settings (milestone 13). This data is:

- the marks
- my parts
- the names
- the setlists.

This backup is not automatic, it sends nothing anywhere, and it needs no permission. When I restore a `.volti` file, Volti merges it into the data on the tablet. See [data.md](data.md), Backups.

## Not yet following this

- The app does not show the licences of what it ships: ONNX Runtime (MIT) and the PaddleOCR models (Apache-2.0, see [ocr-models.md](../ocr-models.md)). Apache-2.0 and MIT ask for their notice with each copy. Do this before anyone but me installs Volti (milestone 20).
