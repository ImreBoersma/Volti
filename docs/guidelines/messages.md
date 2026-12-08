# Error and warning messages

The reader is a musician at a stand. Often the musician is in a rehearsal, with an instrument in their hands. The musician gives a message only one glance. The message must say what is wrong with *their music*. It must also say if they must do something.

## The shape of a message

**What happened, in their terms.** Use their words: parts, PDFs, pages, folders, ensembles and Google Drive. Never use URIs, ids, exceptions, "API", "token" or "sync job".

**Then, only if it helps: what still works, or the one thing to do.** Do not give advice that they cannot act on.

| Good                                                                                       | Why                                                                                                                 |
|--------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| `This PDF is password-protected.`                                                          | The cause is the file. The musician cannot do anything about it in Volti.                                           |
| `This Google account can't see that folder. Is it shared with you?`                        | It gives the probable cause as a question, because we cannot be sure.                                               |
| `This part takes too long to open. If other parts stay blank too, close and reopen Volti.` | It gives the one action that helps, and when that action applies.                                                   |
| `Couldn't reach Google Drive. Synced 4 min ago.`                                           | It says what failed. Then it says how recent the copy on the device is, because the parts on the device still work. |
| `Up to date. 1 part couldn't be downloaded; it is tried again next time`                   | A warning starts with what worked. Then it says what did not work, and then what occurs next.                       |

## Wording

**Can't vs couldn't.** Use `Can't` for a state that is true now (`Can't open this part.`, `Can't read this folder.`). Use `Couldn't` for one attempt that failed and that can possibly work the next time (`Couldn't reach Google Drive.`).

**Point at the thing on the screen.** Write `This part`, `this folder` or `that folder`. `that folder` is the folder that the musician just typed in. Do not write its name, because the name is already visible.

**Say the device with `device()`.** Never write a literal "tablet" or "phone" in the code. Write one string for each device, and pick it with `device().pick(…)`:

- `Not on this tablet`
- `Not on this phone`
- `Not on this device`

**Google Drive** in full when it stands alone. Use `Drive` only as a modifier before a noun: `a Drive folder`, `the shared Drive folder`.

**Validation tells them what to do.** It gives one problem at a time, in the imperative: `Give the ensemble a name.`, `Say what you play in it.` Do not write `Name is required`.

**Never:**

- `Error`, `Failed` or `Invalid`
- `Oops`, `Sorry` or `Something went wrong`
- `please`
- exclamation marks
- blame (`You entered…`)

Use an HTTP status only as a last resort, when nothing else is known. Put it in brackets at the end: `Google Drive answered with an error (503). Try again later.`

**Numbers** are digits. Write thousands in the format of the language (`5,000` in English, `5.000` in Dutch). Write the singular and the plural in full. Do not write `PDF(s)`.

## Punctuation

A sentence ends with a full stop. A label does not end with a full stop. These are labels:

- chips
- buttons
- the status of a row
- the sync status line, when it is a fragment (`Up to date`, `Not synced yet`, `Removed from Google Drive`)

Text for work in progress ends with one `…` character, not with three dots: `Checking Google Drive…`.

## Where it appears

A message appears in the place of the problem. It stays until the problem is gone.

There is one exception, on stage. A setlist shows a line about a piece that it skipped. This line clears at the next page turn, because I continue to play. If the line stays, it covers the music for the rest of the piece.

- A page that cannot render shows its message in the place of the page.
- A folder that Volti cannot read shows its message instead of the list.
- A sync problem goes in the status line of that ensemble, with `Try again` or `Sign in to Google Drive` next to it.

Do not use toasts or snackbars. They disappear while the hands of the player are busy. Also, on stage an element that moves attracts the eye.

Show a confirmation dialogue only before an action that deletes. The dialogue says what Volti deletes and what it keeps: `Its parts and which of them are yours are deleted from this tablet. The folder in Google Drive stays as it is.`

In the reader, use `LocalReaderColors.current.message` so that the text follows the page colours.

## Where the text is written

The layer that knows what went wrong returns a type. The UI changes that type into words. The pattern is `ReaderState.Problem` and its `when` in `ReaderScreen`. These also follow the pattern:

- `DriveProblem` and `syncProblemText` / `fileProblemText` in `SyncStatus.kt`
- `Rejection` for imports

Thus the words stay in one layer, and tests can assert on the problem, not on a sentence.

The words are in `strings.xml`. The `when` picks the string, and `stringResource` reads it. Outside composition, `Resources` reads it. These rules apply to each language. [words.md](words.md) tells how to write text for translation.

## Logs and exceptions

These are for the developer, not the musician.

- Use `Diagnostics.w("Can't <verb> <what>", e)` for all expected failures, for example an untrusted PDF, a folder that is gone, or no network. Pass the exception if there is one. A timeout or a renderer that is gone has no exception. Then the log says what occurred.
- Use `Diagnostics.e` for a bug: a state that the code thought was not possible.
- Both go to logcat and to `volti.log` on the device, which stays after logcat forgets (see [data.md](data.md)). `Diagnostics.trace` adds a step to the file only, for a bug that we cannot reproduce here (#5).
- Use `Log.i` / `Log.d` for timing and counts. Put the log behind `BuildConfig.DEBUG` if it runs for each page or each frame in a release build.
- You can log URIs, file ids and page numbers. Page numbers are 1-based, as the musician counts. Never put account names, email addresses or OAuth tokens in a log.
- The message of a thrown exception has no full stop: `IOException("Can't start the PDF renderer")`. Never show this message to the user as it is.

## Not yet following this

- On a full device, when Volti cannot save a setting, a name, a setlist or my parts, it only logs the problem. The screen shows the item as it was, and does not say why (`Writes`, since 2026-12-04). For marks and a new ensemble, the screen does say it.
