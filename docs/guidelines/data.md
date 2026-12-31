# Data and storage

This document tells what Volti keeps on the tablet, and how Volti keeps it through upgrades. I can download or import most of it again. I cannot do that for my marks. The database is the only copy of my marks, apart from a backup file that I made myself ('Backups', below). A change that loses my marks is the worst bug that Volti can have. It is worse than a crash.

## Where what lives

**Room (`volti.db`)** holds all that I made or decided:

- ensembles
- which files are mine
- my names for files, in one line and in their pieces (title, composer, arranger, instrument)
- marks (strokes, symbols, and jumps)
- where I corrected the borders between lines (`line_borders`)
- setlists, with their pieces: my parts, and the names of pieces from a shared setlist that I have no part for (`setlist_entry.name_*`, no ensemble, a file id `title:<uuid>` that no file has)
- which version I last saw.

**DataStore (`settings`)** holds only settings and small preferences:

- switches, for example `Crop margins` and `Half-page turns`
- the parts that show line by line (`lines_view_scores`)
- the words that I told part learning to forget
- the pen colour that I picked last (`pen_color`)
- the format of the names that Rename suggests (`name_format`)
- the edge of the screen where the toolbar for marks is (`toolbar_place`), and its tools in my order, each shown or hidden (`toolbar_tools`)
- the pen colours and the symbols that the toolbar shows, in my order (`pen_colors`, `stamps`)
- where a tap on the score turns the page: the halves, only at the edges, or no tap (`tap_turns`)
- downloads only on Wi-Fi (`wifi_only`)
- the time and the battery at the top of the reader (`time_and_battery`)
- what Rename learned from my names for scans: the lines it leaves out (`name_stamps`) and my corrections (`name_corrections`)
- the folder that Volti read in place before imports (`folder_uri`, until Volti imports it).

DataStore does not store what part learning learned. Volti trains it again from my decisions in Room. Do not put data in DataStore that must change together with a Room row. Volti cannot write the two in one transaction.

**The PDF store** (`PdfStore` in `LocalCopy.kt`) holds the PDFs, one file for each version. The name of each file is its md5. When the same PDF is in two ensembles, the store keeps it one time. Volti never edits a PDF in place. A new version is a new file.

All three are in internal storage. Backup and device transfer do not include them (`data_extraction_rules.xml`).

**The diagnostic log (`volti.log`)** is in Volti's folder in `Android/data` (`getExternalFilesDir`), not in internal storage, so that `adb pull /sdcard/Android/data/<application id>/files/volti.log` gets it from every build, also one that is not debuggable. No other app can read that folder. It holds Volti's warnings and errors and the trace of annotating, two files of at most 512 KB. A `content://` URI (from the folder, with the names of my folders and files) goes in only as a hash. It is never in a backup, and nothing sends it anywhere. The rules of [messages.md](messages.md) apply: no names, accounts or tokens.

**A shared setlist** is in the cache (`cache/shared/`), only the last one that I shared, so the app that I shared it with can read it. It has the names of the setlist and its pieces, and nothing else. A `FileProvider` gives only that folder, and only to the app of that share.

**Everything works in aeroplane mode.** I need no network to do these things:

- read
- turn pages
- mark
- use setlists
- import
- make backups.

Drive only adds to this. A sync brings new parts and versions. A sync that fails or that stops before it is complete removes nothing. Nothing waits for the network before Volti shows what is already here.

## Marks belong to the file, not the version

**A mark is keyed by `scoreKey`.** For an ensemble's file, the key is `file:<file id>`, so a new version in Drive keeps my marks. For a local file, the key is `local:<md5>`, so a rename keeps them. Use `fileKey()` and `localKey()`. Never build the string by hand.

**Positions are in page units, and pages are 0-based in storage.** The log and the UI count from 1 ([messages.md](messages.md)).

**Marks outlive the ensemble.** When I remove an ensemble, Volti deletes its rows. The marks and my names on its parts from Drive stay, so they come back when I add the same folder again. They are small, so nothing removes them.

The places of its parts in setlists also stay. They wait, and Volti shows them as gone. When I add the same folder again, a sync of it takes them back (`relinkPieces`, by Drive file id).

Its imported parts cannot come back. So their marks, names, and places in setlists go with the ensemble (`removeEnsemble`). Its setlists stay. The remove dialogue tells all of this.

When I delete an imported file, it is different. There is no folder to add again. So `deleteImported` removes its marks, its name, and its places in setlists in one transaction.

**Stored names are frozen.** Volti stores a symbol by its `Symbol` name, and a colour as its ARGB value. If you rename an enum entry, every stamp of it is lost. Add a new entry and keep the old one, or write a migration. When Volti draws, it skips a name that the app does not know. It never deletes that name.

**A text is a symbol named `Text`** (`TEXT_MARK`), with its text in the `text` column. An older Volti skips the name. A text without its text is no backup.

**A stroke that is not opaque is a highlight.** The highlighter stores its colour, `HIGHLIGHT`, half transparent. Every pen colour is opaque. Volti draws a stroke whose alpha is not 0xFF with the highlighter's brush, under the music. So a pen colour must stay opaque: a half-transparent pen colour would draw as a highlight, also from old backups.

**A jump is one row with both ends** (`annotation_jump`). Volti writes the row only when I place the target, so Volti never keeps a jump that is half set. A jump goes with its score like the other marks (`removeScore`, `moveScore`). Volti does not store which jumps I took in this play-through. That belongs to the reader. The reader keeps it across process death, only in its saved state.

**Where the line of a half turn falls is one row per page and the page above it** (`annotation_half_turn`). The row gives how far down the bottom page the line is, from zero to one of the whole height of that page. It is not a position on the screen. So the line stays between the same systems after a rotation or a crop. The row uses both pages because, when I come from a page with a jump, the page above can be different in each 'play-through'.

The row goes with its score like the marks. When Volti moves it onto a score that has its own row for those pages, the row of that score stays.

**Corrected lines are one row per page and version of the file** (`line_borders`). Unlike a mark, a border holds only for the version with its md5: the lines of a new scan lie elsewhere. The row goes with its score like the marks.

**Strokes are `androidx.ink`'s own bytes.** That format belongs to the library. So a bump of `ink` in the version catalogue is a data change, not only a dependency update. The repository keeps strokes that the current version saved as test fixtures, and an instrumented test decodes them. Merge an `ink` bump only when that test passes.

## Changing the schema

**Never destructive.** Do not use `fallbackToDestructiveMigration` in any form. Also do not use `OnDowngrade`. A schema that Room cannot migrate is a crash, and I can fix it in the next build. I cannot fix a wiped database.

**A version is final once a build with it has run anywhere**, a test emulator included. If you change the schema again, it is a new version. Never edit the last version. A database from an earlier form of a version fails Room's check at start ("Room cannot verify the data integrity"). The only way past this check is to clear the app's data. (This occurred with version 10 on the emulator, 2026-11-27.)

**One version per schema change.** For each change, use one of these:

- an `AutoMigration` where Room can find the steps itself
- an `AutoMigrationSpec` where data must move too (`DriveKeysToFileKeys` is the pattern)
- a handwritten `Migration`, only when neither of the two works.

**New columns have a default** (`@ColumnInfo(defaultValue = …)`) that means "as before": `mine = 0`, `imported = 0`. Existing rows must have the same meaning after the migration as before it.

**Schemas are in git** (`app/schemas`), every version. Write and test a migration against the exported schema, never against a guess.

**Every new version gets a migration test** in `EnsembleFileDaoTest` (or in the DAO test that it concerns). The test does these steps:

1. Create the database at the previous version with `MigrationTestHelper`.
2. Insert the rows that matter (marks, names, `mine`).
3. Migrate to the latest version.
4. Assert that the rows are still there and have the same meaning.

The test from version 1 to the latest version stays and grows.

**Only forward.** Volti never opens a database from a newer version. If you install an older build over a newer one, the app crashes at start. The only way back is to uninstall, and that deletes my marks. Do not do it on the tablet that I play from.

## Writing

**What belongs together is written together.** The result of a sync replaces the rows of an ensemble in one transaction (`EnsembleFileDao.replace`). When I delete a file, Volti removes everything that points to it in one transaction (`deleteImported`). A half-written state is never visible. This is also true after the system kills the process halfway.

**Saved when made** ([quality.md](quality.md), Lifecycle). A stroke goes to Room when the pen lifts, not when the reader closes. Volti writes marks through `MarkWrites`:

- one at a time
- in the order that I made them, so a mark and its undo never land in the wrong order
- in a scope that outlives the reader, so the write-action does not stop if I leave the reader immediately after the pen lifts.

**No disk on the main thread.** Call Room and DataStore from `suspend` functions or `Flow`s. Run file work on `Dispatchers.IO`.

## The PDF store

**What lands in the store passed `copyChecked`.** This check makes sure of these things:

- The file is at most `MAX_PDF_BYTES`.
- The file starts like a PDF.
- For a download, the file has the md5 that Drive gave.

Volti writes the file to a temporary file, and then renames it into place. So a half-written PDF never has the name of a version.

**Downloads and imports are written in `files/drive-incoming`, outside the store (`files/drive`).** So a clean-up cannot remove one in the middle of a copy. Also, nothing holds `storeLock` while Volti reads another app or Google Drive. So when I open a file, it never waits for the transfer of another file.

Then `keep` renames the copy into the store under `storeLock`. It does this in the same step as the row that needs the copy (`downloaded`, and `opened` when Volti opens the file at that time). So no clean-up can come between them. At start, Volti deletes leftovers that are older than `INCOMING_KEPT_MS`.

**Clean-up keeps what a row needs.** `keepOnly(versionsInUse())` deletes every version that no row points to (`localMd5`, `seenMd5` or `previousMd5`). It runs under `storeLock`, after a sync or a removal. Downloads are outside its reach, in `files/drive-incoming`. A download that stops removes its own copy. A copy that is left after the process ended goes after a day (`clearIncoming`). When a new column points to a version, add the column to `versionsInUse`. If you do not, the next sync deletes its PDF.

**Space.** A download needs its size plus `KEEP_FREE_BYTES` of free space, so Volti never fills the tablet. When there is not enough space, Volti gives a `Rejection.NoSpace` and shows it to the musician. It is not a crash.

## Backups

**A `.volti` file is a zip** with these files:

- `backup.json` (`BackupContent`, with `format`).
- `strokes.bin`. This holds the strokes as records, not as Base64 in the JSON. Years of marks in Base64 would be too large to read back.
- `pdfs/<md5>.pdf` for each PDF that Drive cannot give again. These are the PDFs of imported parts, and the PDFs of parts that are gone from Drive and that I kept.

The backup does not include the other PDFs from Drive. A sync brings them back. `backup/Backups.kt` writes and reads the file.

**A new column, table, or setting that I made goes into the backup too.** Add it to `BackupContent`, `snapshot()` and `merge()`, with a test in `BackupsTest`. Give a default to a field that the old format does not have. If an older Volti cannot read a change, increase `BACKUP_FORMAT`. An older Volti then refuses the file. It does not read half of the file.

**A restore merges, and the backup wins.** Volti finds the match for each item in this way:

- An ensemble is the one with the same Drive folder. For an ensemble with only imported parts, it is the one that holds those parts. If there is none, it is the one with the same name. Volti never puts two ensembles onto one.
- Volti never puts an imported part in a second ensemble. If I then delete that copy, its marks go with it.
- A part is the one with the same ensemble and file id.
- A mark is the one with the same id.
- A setlist is the one with the same name and the same time made. Its pieces that still wait for a removed ensemble stay.

What I decided (mine, names, colour) comes from the backup. What the tablet has (downloads, versions) stays. Volti does all of this in one transaction, under the lock of the store. So a clean-up cannot remove a restored PDF before its row is in.

**A backup file is untrusted input**, like a PDF. Volti does these things with it:

- It reads the file within limits: 16 MB for the JSON, 512 kB for a stroke, and 10,000 zip entries.
- It checks every field before it writes anything (`check()`: each `md5` looks like one, and texts stay short).
- It sends every PDF in the file through `copyChecked`, and makes sure that the md5 of the PDF matches its name.
- It writes nothing by a name from the zip.

## Not yet following this

- The strokes of a restored backup are `androidx.ink`'s own bytes. Volti decodes them in the process of the app when it draws the part. It does not decode them in an isolated process, as it does with PDFs. A file that someone made to break the decoder of ink could crash Volti. Only a file that I chose to restore can bring these strokes in.
