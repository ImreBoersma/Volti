# Android design

This document gives the parts of Google's [Android design guidance](https://developer.android.com/design) and [adaptive app quality tiers](https://developer.android.com/docs/quality-guidelines/adaptive-app-quality) that apply to Volti. It also says how Volti follows them. These subjects are not in the document on purpose, because Volti has none of them:

- widgets
- notifications
- camera
- media playback
- picture-in-picture
- Wear
- TV
- XR

There is no reference device. Volti works on every Android device from API 34 (`minSdk`) up. It works on a tablet or a phone, in full screen or in split screen. Volti is made for a tablet on a stand, but nothing may depend on a tablet.

## Windows and layout

**Any size, any orientation.** Do not use `android:screenOrientation` or `resizeableActivity="false"`. The app fills its window in portrait mode, landscape mode, split screen and freeform mode. The system never letterboxes the app. (Adaptive Tier 3, `Config_Changes`.)

**One pane, with two exceptions.** The reader needs the whole window, and the other screens show one list. The maximum width below controls wide windows. The exception is an ensemble. The expanded window width class is 840 dp and wider, for example the tablet in landscape. In that class, the setlists of the ensemble get a narrow pane beside its scores. In a narrower window, the setlists are at the top of the list of scores. The reader shows two pages side by side in a window that is wider than high and at least 480 dp high (the medium height class), unless I turned it off. A phone on its side stays at one page. The second exception is Settings: a list of sections, and the page of the section I open. In the expanded class the list (320 dp) is beside the page, and Reading is open at first. In a narrower window the page takes the window, and Back goes to the list, as in the settings of Android.

The width class of the window decides if there is a second pane. The device never decides it. To get the width class, compare the size from `LocalWindowInfo` against 840 dp, the expanded breakpoint. If the project adds that library, use `currentWindowAdaptiveInfo().windowSizeClass`. Use `device()` only for wording. A tablet in split screen has a compact window.

**Nothing stretches to full width on a wide window.** Text fields, buttons, dialogues and settings rows are in a column with a maximum width of 600 dp. Use `Modifier.widthIn(max = MaxContentWidth)` before `fillMaxSize()`. At body size, this also keeps a line of text below approximately 75 characters, which is Google's limit for a line that you read (`Line_Length`, 45 to 75). There are two exceptions. The score uses all the space that there is, and a search field is as wide as the full-width list that it filters. (Tier 2, `UI_Secondary_Elements`.)

**State survives every configuration change.** A configuration change is a rotation, a fold, a resize, split screen, or a combination of these. In the reader, keep this state:

- the score
- the page
- the half-page position
- the annotation tool.

In the other screens, keep this state:

- the typed text
- the open folder
- the search query
- the scroll position.

Use `rememberSaveable` or the ViewModel for anything that the musician did. Never use plain `remember` for it. (Tier 3, `Config_Changes`, `Config_Combinations`.)

**Same features in every orientation and window size.** A window in portrait or landscape, folded or unfolded, shows the same actions. Only the layout changes. (Core quality, `Display_State_Parity`.)

**Keep working when not focused.** In split screen, a sync continues to show its progress while the other app has focus. (Tier 3, `Multi-Resume`.)

## System bars

**Edge to edge everywhere.** `MainActivity` sets this one time, with `enableEdgeToEdge`. Backgrounds and the page surround draw under the bars. Use the `Scaffold` padding or `WindowInsets.safeDrawing` to inset text and controls. Never put critical UI inside a display cutout.

**Hide the bars only in the reader.** Use immersive mode only when the benefit is more than screen space. On a stand, a stray tap near the edge must not leave the score. `StageMode` hides the bars and keeps the screen on. A swipe from the edge shows the bars for a short time. The library, home and settings always show the bars and let the screen sleep.

**No tap or drag targets inside the system gesture insets** (`WindowInsets.systemGestures`). The system has priority there. A control at the very edge of the screen becomes a Back gesture. In the reader, the first edge swipe only shows the bars. A second edge swipe goes Back.

The one exception is annotation mode. In annotation mode, a stroke that starts at the edge must draw, and must not leave the score. In annotation mode, `Modifier.systemGestureExclusion()` removes the area where I draw from the system gestures. Done and Back leave annotation mode instead.

## Back

**Back goes one level, always.** A `BackHandler` handles only state inside a screen. For example, it does one of these actions:

- It goes up one folder.
- It clears the search.
- It leaves annotation mode.

A `BackHandler` never asks "are you sure?", and it never blocks Back.

**Predictive back stays on.** The target SDK enables it by default. Use the system animations. Do not use custom back transitions, because they use battery for no benefit.

## Touch, keyboard, pedal, and stylus

**Every touch target is at least 48 × 48 dp.** This also applies when the visible shape is smaller. Material components do this automatically. A custom `clickable` needs `Modifier.minimumInteractiveComponentSize()` or an explicit size. (Tier 2, `Touch_Targets`.)

**A page turn works without touch.** Bluetooth page-turn pedals are keyboards. They send `PageDown` / `PageUp` or the arrow keys. The reader turns forward on `PageDown`, `→`, `↓` and `Space`, and back on `PageUp`, `←` and `↑`. One press is one turn, and a key that is held down does not skip pages. This is the one keyboard flow that is important on a stand. (Tier 2, `Keyboard_Navigation`.)

**`Esc` does what Back does.** It does these actions:

- It closes a dialogue.
- It clears the search.
- It leaves annotation mode.

`MainActivity.onKeyDown` sends each Esc that no other handler used to the back dispatcher. As a result, every `BackHandler` applies to Esc too. (Tier 2, `Keyboard_Exit`.)

**Text fields work with an external keyboard.** They change between the external keyboard and the on-screen keyboard without a restart. `Enter` submits a form with one field, or it moves to the next field. (Tier 3, `Keyboard_Input`.)

**Stylus input is touch input.** It works by default. In annotation mode, the stylus and the finger both draw (see milestone 4 in `docs/decisions.md`). Stylus handwriting into text fields works on Android 14 without code. Do not disable it.

**Mouse and trackpad**: click, scroll and select must work. Material components give hover states. A custom 'clickable' gets a hover state through the indication of `clickable`. Do not add right-click menus, because Volti has no context menus.

The reader is the exception for scroll. Its pages turn by pedal, key or tap. A scroll wheel, or a palm that rests on a trackpad, can turn pages in the middle of a piece. That is worse than no scroll at all (decided 2026-12-02).

## Accessibility

**Text in `sp`.** Never use `dp` or pixels for text, so that the system font size applies. Body text has a minimum size of 12 sp. Test with the largest font size. Make sure that no text is cut off and that labels wrap.

**Contrast at least 4.5:1** for text, and **3:1** for these items against their background:

- large text (18 sp, or 14 sp bold)
- icons
- outlines
- controls.

`readerColorsOn` already selects ink or cream by contrast. Check new colours in `ui/theme` against the two schemes.

**No work only for TalkBack** (decided 2026-12-21). A blind musician does not read a score from a screen. Do not add custom accessibility actions, spoken positions or other routes that only a screen reader uses, and do not check new screens with TalkBack. The low-vision musician is the one to design for: text size, contrast, touch targets and the white on black of the reader.

**Every control has a label.** Icons and custom drawings get a `contentDescription` or an `onClickLabel`. The tests find controls by it, and the toolbar shows it on a long press. Decorative images get `contentDescription = null`. Show a selection with a semantic (`selected`, `Role.RadioButton`), not only with a thicker border.

**No action only by gesture.** Every gesture has another route, for a keyboard and a switch. The reader gives the next page and the previous page as accessibility actions (`customActions`), in addition to the tap halves. Each item that a swipe removes also has a button.

**Colour is never the only signal.** A pen colour has a name. "new" and "changed" are words, not only a colour.

Check new screens with the Accessibility Scanner on the emulator.

## Settings

**Only what isn't decided better elsewhere.** Do not add a theme setting or a font size setting. The app follows the dark theme and the font scale of the system. Put frequent choices next to the item that they change, not in Settings. Examples are the annotation pens in the reader and "Your parts" in the ensemble.

**Switch for on/off.** For a choice of one from several, use radio buttons in a dialogue or a subscreen. Never use a radio button for a yes/no choice.

**Labels are short and start with the important word.** Examples are `Crop margins` and `Half-page turns`. Do not use generic verbs (`Set`, `Change`, `Manage`, `Use`). Do not use negatives (`Don't…`, `Never…`). Add supporting text only when the label alone does not explain the setting. The supporting text then says what occurs, not what the setting is.

**Defaults are the ones most musicians want and the cheapest on battery.** The name of the screen is `Settings`, never `Options` or `Preferences`.

**Text speaks to the musician as "you".** Google's guide asks for this. Examples are `Your parts` and `What you play`. Never use "I", "me" or "my" in the interface. Do not mix the two forms on one screen.

## Colour and motion

**Volti's own colour scheme.** The colours come from the app icon. There is a light version and a dark version, and the app follows the system. Every screen works in the two versions. (Core quality, `Theme_Support`.) Volti does not use dynamic colour, because the colours of the reader are related to paper and ink, not to the wallpaper.

**No decorative motion.** A page turn is instant. A page that does not change uses no CPU (see Priorities in `plan.md`). The transitions of the system (predictive back, dialogues) are permitted.

## Not yet following this

- The reader draws its corner buttons (Back, Annotate) at 40%, the ring and the icon too. On paper, their contrast is less than 3:1, and they are on top of the notes. The musician asked for faint buttons that are always there, not buttons that hide after 3 seconds (2026-12-03).
- Zoom for annotation is only a gesture with two fingers. With a keyboard or a switch, it is not possible to enlarge the page. We removed the Zoom in and Whole page buttons on 2026-12-03, because the musician asked for it. The buttons used toolbar space on top of the music for an action that two fingers can do.
- To add or move a border between two lines of music needs touch or a pen. With a keyboard or a switch, it is only possible to remove one and to find the lines again.

Still to check by hand:

- a pedal
- the edge stroke on a device with three-button navigation. The test skips on that device.
