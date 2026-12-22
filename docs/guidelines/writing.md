# Writing

How we write the docs and the code comments. We use ASD-STE100 Simplified Technical English (STE): its writing rules, not its full dictionary. The rules make the text easy to read for a reader who is not a native speaker of English, and for a translation tool.

## Where it applies

- `CLAUDE.md`, `plan.md` and all of `docs/guidelines/`.
- New text in `docs/decisions.md`. Old entries stay as they are, because they are a record.
- Code comments and KDoc that you write or change.

It does not apply to the text in the app (`strings.xml`). [words.md](words.md) and [messages.md](messages.md) control that text. It also does not apply to dated records: `docs/comparison.md` and `docs/code-review-*.md`.

## Words

**One word has one meaning.** Use a word only with one meaning and as one part of speech. "Part" is a PDF that I play from (see [words.md](words.md)). Do not also use "part" for "some of".

**Technical names and technical verbs are permitted.** These are:

- the terms in [words.md](words.md): ensemble, part, piece, setlist, mark
- the names in the code: `ViewModel`, `PdfRenderService`, Room
- the names of Android parts and tools: Gradle, R8, detekt.

An established term that ends in -ing is a technical name too, for example "supporting text", "error handling" or "part learning". Write a code name in backticks.

**Use a simple word.** Write "use", not "utilise" or "make use of". Write "start", not "initiate". Write "because", not "due to the fact that".

**Do not use phrasal verbs** when a single verb has the same meaning. Write "remove", not "take out". Write "find", not "find out".

**Do not use -ing forms**, except in a technical name. Write "When you save the mark", not "When saving the mark".

**Do not make noun clusters of more than three words.** Write "the speed of the page turn in the reader", not "reader page turn speed".

## Sentences

**Write short sentences.** An instruction has a maximum of 20 words. A description has a maximum of 25 words.

**One instruction in each sentence.** Two actions that occur at the same time can be in one sentence.

**Use the active voice.** Write "The Syncer downloads the part", not "The part is downloaded". Use the passive only when you do not know who or what does the action.

**Use simple verb tenses:** the present, the simple past and the future. Write "The test fails", not "The test will have failed".

**Use the imperative for an instruction.** Write "Run `scripts/ci-local.sh` before you push", not "You should run it".

**Keep the articles.** Write "the", "a" and "an" where they apply. Do not remove words to make the text shorter.

**Use a vertical list** for three or more items, or for steps in a sequence. Use numbers for steps.

## Paragraphs

**One topic in each paragraph.** A paragraph has a maximum of six sentences.

**Start with the most important information.** A rule starts with the rule, then gives the reason.

**Use a full stop, not a chain of colons and semicolons.** This is our rule, not an STE rule. Two short sentences are easier to read than one long sentence with clauses.

## Code comments

A comment says why, from the musician's side, as in `CLAUDE.md`. The rules above apply to it too.

```kotlin
/** The suggested parts are all ticked. I untick the parts that are not mine. */
```

A comment is in British English ("colour"), as the docs are. A name in the code that the comment refers to keeps its American spelling ([code.md](code.md)): "the colour of [VoltiColor]".

## Not yet following this

Nothing known.
