# Guideline review: what is left

From the review of the code against `docs/guidelines/` (2026-12-01). Everything that could be done in code is done; what stays open needs another repository, a device, or an emulator this Mac doesn't run by default.

## Outside this repository

- **`ImreBoersma/projects`, `add-to-board.yml`**: runs `actions/checkout@v7` and `oven-sh/setup-bun@v2` by tag, with the board token in scope. Pin both by commit SHA. `board.yml` here pins the workflow and its script to `9fea613`; move both SHAs together when updating (Renovate doesn't: the shared preset leaves `ImreBoersma/projects` alone).

## On the tablet and the phone

From `docs/bugs/triage.md` and the review; none of these can be checked on the emulator.

- **Triage 1, marks only show after Done**: write with the S Pen and a finger, with a screen recording and `adb logcat`.
- **Triage 2, ink's live layer crashed the renderer on CI's x86_64 emulator**: write many short strokes quickly, and leave the reader right after one, ten times. If either crashes, try `InProgressStrokesView.useHighLatencyRenderHelper = true`, which may fix 1 too.
- **From `android.md` and `ux-laws.md`**:
  - **Pedal:** one press is one turn, also after annotating with the pen, a long-press tooltip, Back from the previous version, and a setlist moving on.
  - **Edge swipes, with gesture navigation on:** in the reader the first edge swipe only shows the bars, the second goes Back. While annotating, edge strokes along the full page height.
  - **Esc:** it closes dialogues and menus, clears the search, and leaves annotating.
  - **TalkBack:** the page number, the toolbar labels, the setlist's Move up/down, the corner buttons once hidden, and the lists' Check Google Drive now action.
  - **Font scale 2.0, on a phone and in Dutch:** the setlist header, `PartRow`, the toolbar, and the change notice.
  - **Speed:** time from tapping a part to its first page (release build, crop margins on, a long score); a score left open for two hours.
- **Changed on 2026-12-02, worth a look in use:**
  - Screens change at once, without the crossfade; a double tap on Back goes back one screen.
  - The colours: `Your part` filled with ink (cream on dark), `New` blue, `Changed` ochre, red only for errors.
  - Opening a slow score says `Opening…`; the part-changed notice goes at the first page turn.
  - A colour per ensemble, chosen in Settings: a letter on it in the library, a small square before each part in Your parts. In dark too?
  - Ochre is a pen colour now: on a cream scan, can it be told from black and orange?
  - Higher contrast: buttons outlined in ink, disabled ones solid, chips with a check, white fields, lists on cards. Readable in rehearsal light, and in dark?
  - Every icon is a Material Symbol: the reader's corner buttons and toolbar at weight 600, readable at arm's length in rehearsal light?

## On the Android 17 emulator

- **Triage 3, a symbol placed with a finger lands sideways on the Pixel Tablet emulator (Android 17)**: log the finger's last move and lift positions there; it passes on the API 34 emulator.
