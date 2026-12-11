# UX laws

This file gives the [Laws of UX](https://lawsofux.com/) that change a decision in Volti. Each law becomes a rule here. The laws explain *why* the rules in [android.md](android.md) and [messages.md](messages.md) are as they are. They also decide the cases that those files do not include.

The setting decides most of them. The musician:

- is at a stand
- reads music
- has their hands on an instrument
- looks at the screen one glance at a time
- sometimes plays in front of an audience

## The reader is sacred

**Flow.** When a score is open, nothing interrupts it. These do not occur:

- dialogues
- prompts
- sync messages
- a screen timeout

All that can wait, waits until the musician leaves the reader.

**Selective attention.** The eye is on the notes. All other things on the screen compete with the notes. Controls over the score hide when they are not in use, or they are faint (the corner buttons, at 40%). They use the ink colour of the reader, not an accent colour.

**Peak-end rule.** The peak is the concert, and the end is the last page. A glitch there has more effect than all the polish in other places. Test these:

- the last page-turn
- the half-page-turn into the last page
- a score that stays open for two hours

**Pareto principle.** Most of the use is two actions: open a score and turn a page. These two actions get the speed budget and the tests first.

## Speed

**Doherty threshold (400 ms).** An action that takes longer than 400 ms shows that it is in progress: `Checking Google Drive…`, `Downloading…`. A page turn is much faster than 400 ms (see the budget in `plan.md`), and it shows nothing.

## Targets and reach

**Fitts's law.** The page turn is the largest target: half of the screen. Put the controls that the musician uses during the music where a hand can reach them without a look. An example is the annotation toolbar at the bottom edge, or at the left or right edge if the musician chooses it in Settings. Put the controls that the musician seldom uses in the corners. There, they are easy to reach on purpose and difficult to hit by accident. A control is never smaller than 48 dp.

## Choices and memory

**Hick's law, choice overload.** Show few options at a time. Show a few named pen colours, not a colour picker. Show them only while the musician chooses one. Do the same for the symbols. Add a setting only for a thing that Volti cannot decide for the musician.

**Miller's law, working memory, cognitive load.** Never make the musician remember something from a different screen. Show the state where it is important:

- which ensemble
- which part is mine
- how recent the sync is

Each screen has one main task.

**Chunking.** Put the items of a long list in groups. Folders come first, then files in natural order (`Part 2` before `Part 10`). Settings are in sections. A message is one or two short sentences.

**Tesler's law.** The complexity that nobody can remove goes into the app, not to the musician. Volti calculates these:

- the margins to crop
- which parts are probably mine
- which files changed

The musician confirms, and does not configure.

**Serial position effect.** In a row of controls, people remember the first and the last control best. Put the control that the musician uses most first. Put the way out (`Done`, `Not now`) last. Dialogues are the exception. They keep the order of Material, with `Cancel` before the confirm-button, as all other apps on the tablet do (Jakob's law).

## Familiarity

**Jakob's law.** Volti works like the apps that musicians already know:

- Tap the right side for the next page, as in e-readers and other score readers.
- Back is the standard Android Back.
- Material components have their usual behaviour.

**Mental model.** Use the model of the musician, not the model of the system. An ensemble is "the band's shared folder". A file is "a part". "Your parts" are the ones that you play. Storage, sync and identifiers are never visible (see [messages.md](messages.md)).

**Paradox of the active user.** Nobody reads a manual or an introduction. Do not add onboarding screens. The label of each control says what the control does. If a setting needs more, it says so in one line of supporting text.

**Postel's law.** Accept what people give, in all reasonable forms. The Drive field accepts a full link or only a folder id. Search ignores capital letters and accents. The output always has the same form.

## Grouping and emphasis

**Proximity, common region, similarity, uniform connectedness.** Things that belong together are together. The pen colours, the rubber and undo are in one panel with one border. The stamps are in a different panel. Elements that do the same thing have the same shape. All pen colours are the same circle.

**Law of Prägnanz.** A drawn glyph has the simplest shape that the musician can recognise. An arrow is three lines, and a pencil is two lines.

**Von Restorff effect.** One thing on each screen stands out, and only if it is important. Use red only for errors, never for decoration. A thing that is on (`Your part`) is a chip filled with ink (cream on the dark theme). A thing that is new about a part has its own colours from the palette of the icon. These colours are outlined, not filled (2026-12-02):

- blue for `New`
- ochre (yellow on ink) for `Changed`

If everything has emphasis, nothing has emphasis.

**Zeigarnik effect.** Things that are not finished stay visible. A score that changed after I last opened it shows `Changed` until I open it.

## A warning

**Aesthetic-usability effect.** A screen that looks good hides problems in a review. Do not judge a change on a screenshot on a laptop. Judge it on the tablet, in these conditions:

- on a stand
- at arm's length
- in the light of a rehearsal

## Not used

These laws describe people or how people think in general. They do not change a decision in Volti:

- Cognitive bias
- Occam's razor
- Parkinson's law
- the goal-gradient effect

Occam's razor is already in `CLAUDE.md` as "no speculative code".

## Not yet following this

Nothing known.
