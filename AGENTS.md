# AGENTS.md

## Project Overview

Alpha Thinker is an edge-LLM powered project planning app with iterative
question-and-answer synthesis. It helps users plan projects through
structured analysis of their project ideas.

See [README.md](README.md) [PRD.md](docs/PRD.md) and [ENG-DESIGN.md](docs/ENG-DESIGN.md) for
architecture details and the full design specification.

## Validating changes

Confirm code and test changes with `./gradlew :shared:desktopTest`. Always prefer
this test target over other platform-specific targets.

Phase-color palettes (in `PhaseTheme.kt`) can be validated without a build via
`tools/palette.py`: `verify` checks every palette against the same WCAG AA and
surface-distance rules as `PhaseThemeTest`, while `check` and `darken` help
shape new colors before editing the source (run `tools/palette.py` for usage).

## Code Style (Kotlin / Compose)

The Kotlin codebase follows these formatting conventions:

- **Indentation:** Two spaces. No tabs.
- **Imports:**
    - Use `tools/sort_all_imports.py` to apply these rules in bulk instead of visiting each file
      individually.
    - No wildcard (`*`) imports — always import explicitly.
    - Grouped and alphabetically sorted, with a blank line only between
      the package declaration and the imports and the imports and code below.
- **Trailing commas:** Include trailing commas in multi-line parameter
  lists, function calls, and data class properties (e.g. `val questions:
  List<QuestionEntity>,`).
- **Line wrapping:** Break and indent continuation lines to align with
  the opening expression (see the SQL migration chaining in
  `AppDatabase.kt`).
- **Newlines:** End files with a trailing newline.
- **Function style:** Prefer expression functions when the function is short
  and its result is clear.
- **Deprecations:** Don't suppress deprecation warnings casually. Migrate to the
  recommended replacement when one is readily available. Use a narrow
  `@Suppress("DEPRECATION")` only when there is no practical alternative (for
  example, an old-API branch required for a supported `minSdk`).
- **Reuse types:** Avoid introducing a new class when an existing class is an
  obvious close match; reuse or extend the existing type when appropriate.
- **One type per file:** Don't pack unrelated declarations into a file named
  after one of them — a file holding five DAOs is called `SettingsDao.kt`
  from the reader's point of view. Split them (see `database/ProjectDao.kt`,
  `QuestionDao.kt`, `AnswerDao.kt`, `RoundDao.kt`, `SettingsDao.kt`).
- **Expect/actual files:** Name platform actual files with the source-set suffix
  (e.g. `Foo.android.kt`, `Foo.ios.kt`, `Foo.desktop.kt`, `Foo.wasmJs.kt`) and
  keep the common expect in `Foo.kt`, so the expect/actual mapping is explicit.

When in doubt, match the surrounding code styles.

## Design System (Material Theme)

All UI is driven by a single shared Material 3 theme in
`shared/src/commonMain/.../ui/theme/`. `AlphaThinkerTheme` wraps
`MaterialTheme` with light + dark `ColorScheme`s (generated from the app
seed color via material-color-utilities), `Typography`, `Shapes`, a
`Dimens` object for the spacing/icon-size scale, and an `ExtendedColors`
composition local for colors that don't map to a standard Material role (e.g. swipe-action
backgrounds).

Rules:

- Never hardcode colors, text styles, font sizes, shapes, or spacing /
  padding values in UI code. Pull them from `MaterialTheme.colorScheme`,
  `MaterialTheme.typography`, `MaterialTheme.shapes`, `LocalExtendedColors`,
  or `Dimens` instead.
- If the UI needs a value the theme doesn't provide, add it to the theme —
  as a named `ExtendedColors` role, a `Dimens` constant, or a `Typography` /
  `Shapes` slot — and reference it. Don't inline literals.
- Keep the theme's palette and scale cohesive: the rest of the app should
  only ever read the theme, never redefine it.

## Roadmap

IMPLEMENTATION-PLAN.md contains the project roadmap. If you mark a row
completed and with to add a note, you may add no more than two sentences
of summary text to it. Unless directed by the user, do not rewrite the
original statement.