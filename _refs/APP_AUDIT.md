# APP AUDIT — Full autonomous app-experience review

*Date: 2026-12-07 · Branch: `arena/4d720123-wine-manager-android` @ `126ad51` · Auditor: Arena agent (principal-architect pass, as commissioned)*

**Method (autonomous, no owner input required):** complete code-side review of the app module
(273 Kotlin files; every screen under `ui/screens/`, shared components, ViewModels, repository,
Room schema/migrations, navigation in `MainActivity.kt`), all 60+ Python contract/logic suites
executed, and the owner's device screenshots from this session (Dec 5–7, dark mode, 184-bottle
cellar) used as ground truth for rendered behaviour. No device/emulator run was available to the
auditor; items that can only be confirmed on device are marked *(device-confirm)*.
Already-tracked work is referenced (W-xxx/Bug-xxx in `BACKLOG.md`) rather than re-logged.

**Severity:** `S1` breaks or blocks a task · `S2` recurring friction / wrong-looking output ·
`S3` polish / consistency · `S4` latent risk (architecture, tests, performance).

---

## Executive summary

The app is functionally deep and, in its newest code, carefully built: draft autosave in Add Wine,
unsaved-changes prompts in the editors, restore confirmations that say "replaces all current data.
This cannot be undone.", aggregated undo for cellar +/−, and a genuinely sophisticated label-scanner.
The weaknesses are concentrated in three places:

1. **One overloaded shared component.** `WineCard` carries identity text flow, vintage fitting,
   rating ombre, drinking-window scale, photo, expansion, racks and price — nearly every device
   defect of the last two days (launch crash, vintage squeezing, rating drift, text underlap) came
   from this one file's layout interactions. It needs decomposition and visual regression tests.
2. **Copy-paste divergence between sibling screens.** Cellar / Notes / Rankings each re-implement
   Filter & Sort; Wine Edit re-implemented geography fields differently from Add Wine (which is
   how the Region/Appellation fields silently vanished); price entry and price formatting differ
   per screen. Fixes land in one screen and not its siblings.
3. **No visual safety net.** The test estate is string-matching over source files. It repeatedly
   broke during this session's card work while real layout bugs shipped to device. There are no
   Compose preview/screenshot tests and 7 suites fail against current sources.

**Top 10 first actions** (detail in the sections below): V-1, U-1, U-2 pattern sweep, C-1, P-2,
T-1, V-3, D-1, A-1, AR-1.

---

## 1. Visual / layout (device-grounded where noted)

### V-1 `S2` — The + FAB overlaps card content at the bottom of every list *(device-confirmed)*
`MainActivity.kt:522-553` mounts a single end-position FAB over all tabs, while the lists pad
their bottoms by only 16dp (`CellarScreen.kt:511`, `RankingsScreen.kt:78`,
`TastingNotesScreen.kt:225` — all `PaddingValues(16.dp)`). Owner screenshots (Dec 6–7) show the
FAB covering the last visible card's rating box / caret on Bottles. Any card scrolled to the end
of the list can have its rating or caret under the FAB. **Fix:** bottom content padding of
~88dp on FAB-bearing lists (or a bottom inset consumed from the scaffold), keeping 16dp elsewhere.

### V-2 `S3` — Floating search/filter discs pass over cards *(device-confirmed)*
The floating stats/filter controls (`FloatingSearchFilterControls.kt`, Cellar) render above the
list; in owner screenshots the filter disc covers the top card's rack icon area while scrolled.
This reads as collision rather than intentional layering because the discs are near-opaque.
**Fix:** add a scrim/alpha treatment or accept-and-document; at minimum ensure the first card at
rest is never under a disc.

### V-3 `S2` — `WineCard` is a single point of visual failure *(device-confirmed, repeatedly)*
`ui/components/WineCard.kt` (~420 lines) simultaneously implements: flowing producer/name/vintage
text with runtime text measurement, measured rail reserve, rating ombre, drinking-window scale,
photo, expansion, metadata/price line. This session alone produced five device-visible defects
from its layout interactions (intrinsic-measurement launch crash `7b16ca0`, vintage squeezed to a
vertical sliver `b403592`, vintage right-anchoring `f81ee20`, producer-line flow `17bea07`,
geography underlapping the rating `126ad51`). Each was individually reasonable; the composition
is not. **Fix:** decompose into `WineIdentityText`, `RatingRail`, `CountingLine` sub-composables
with `@Preview` coverage per state (short/long/no name, NV, range rating, no price), and adopt
screenshot tests before further card changes. Until then, treat any card edit as high-risk.

### V-4 `S3` — Drinking-window scale is not user-explanatory
Already tracked as **W-069** (deferred by owner). Not re-litigated here; noted because it is the
largest known card-level UX gap.

### V-5 `S3` — Theme leaks: hardcoded colours and a leftover default palette
98 `Color(0x…)` literals under `ui/`; the burgundy `0xFF722F37` is re-typed 35 times instead of
referenced from the theme, rating colours in `WineCard.kt` (`ratingColor`) and the three segment
colours in `DrinkingWindowScale` are raw values, and `ui/theme/Theme.kt` still carries the stock
Material `Pink80`/`Pink40` as *tertiary* in both schemes — any future tertiary use will appear
stock-purple in a wine-red app. Typography customises only 3 of the Material styles, so most
text hierarchy comes from defaults, not from the "Strict Design System" the theme file claims.
**Fix:** promote brand/semantic colours to `Color.kt` tokens, delete the stock tertiary, and
decide the type scale deliberately.

### V-6 `S3` — History cards are a different visual family
`HistoryWineCard.kt` uses 8dp corners, 2dp elevation, no wine-type stripe and a different
information order, while every other list uses `WineCard` (12dp, 1dp, stripe, rating box). Moving
between History and Cellar feels like a different app section rather than a different *view of the
same wines*. **Fix:** re-skin `HistoryWineCard` onto the shared card shell (date can stay as the
metadata/date line) or consciously document the difference.

---

## 2. UX / task flow

### U-1 `S1/S2` — Price entry fights the user *(code-confirmed)*
Price fields in Add Wine (`AddWineScreen.kt:675`), Wine Edit (`WineEditScreen.kt:429,436`) and
the Filter & Sort sheets use `KeyboardType.Number`, which on several IMEs offers **no decimal
key** — while prices are decimal (`$19.99`) everywhere in the owner's data. The tasting-note
editor already uses `KeyboardType.Decimal` (`TastingNoteEditorScreen.kt:659`), proving both the
need and the inconsistency. Worse, Add Wine's price field does not sanitise input
(`onValueChange = { price = it }`), so a stray character makes `toDoubleOrNull()` fail at save
and the price is *silently* dropped. **Fix:** `KeyboardType.Decimal` everywhere a price is
entered; filter to digits + one dot at input; never let a typed price vanish silently.

### U-2 `S2` — Conditional-rendering guards silently delete form fields *(one instance fixed)*
The Wine Edit Region/Appellation fields were wrapped in `if (available…isNotEmpty())` and
vanished for wines without gazetteer coverage — fixed this branch (`ab06436`) by making them
always-rendered editable fields like Add Wine. The *pattern* remains a hazard: form fields whose
existence depends on lookup data (13 `readOnly = true` fields remain across `ui/`). **Fix:**
sweep every editor for render-guards on input fields; inputs may disable, they must not disappear.

### U-3 `S3` — Settings is a 745-line everything-drawer
`ProfileScreen.kt` serves both the Profile tab (HOME) and the Settings route (SETTINGS section
param, `MainActivity.kt:726-750`), and mixes: Pareto entry, reviewers, default sort, count
display, backup, JSON import/export, Reset Database, designation phrases, scan timer, database
lookup, app info — plus, in DEBUG builds, the device photo audit and GLiNER lane lab
(`ProfileScreen.kt:362+`, `BuildConfig.DEBUG`-gated). Grouping is by accretion, not by user
 intent ("Backup & Restore" also appears as its own route). **Fix:** split into Profile (stats/
entries) and Settings (grouped: Cellar display · Scanning · Data · About), keep labs behind the
existing "Developer options" heading even in debug.

### U-4 `S3` — Navigation is stringly-typed and hand-encoded
Routes are raw strings with manual `Uri.encode` at call sites (`MainActivity.kt:686-831`,
`note_editor/create?definitionId=…&vintage=…&eventId=…`). A typo or encoding slip fails at runtime,
not compile time, and argument lists are growing (5 params on one route). **Fix:** adopt
type-safe navigation (kotlinx-serialization routes) incrementally, starting with `note_editor`.

### U-5 `S3` — Two "back" languages
Tab switches slide (240ms), everything else fades, sub-screens pop — deliberate per the comments
in `MainActivity.kt:640-680`, and the swipe system works; but sub-screen transitions inside a tab
(e.g. Cellar → Edit → back) fade while the tab itself slides, which some users will feel as
inconsistent. *(device-confirm; low priority — record only.)*

### U-6 `S4` — Destructive/irreversible coverage is good but uneven
Strengths to keep: restore is confirmed with explicit wording; cellar consume/add has aggregated
UNDO; wine delete (long-press selection) is confirmed. Audit the remaining destructive paths for
the same standard: rack deletion, note deletion in the editor, Reset Database
(`ProfileScreen.kt:347`), and JSON import overwrite (Profile import → repository). Each should
be: confirm *or* undo, never neither. *(Verify per path during fix work.)*

---

## 3. Accessibility

### A-1 `S2` — Icon-only controls rely on glyph recognition
64 `IconButton`s and 33 `contentDescription = null` icons under `ui/`. Decorative glyphs are
fine at null, but interactive ones (search expand, filter, stats, rack actions) must all carry
descriptions — this needs a systematic pass, not spot checks, because the shared components
(`FloatingSearchFilterControls`, card rail) are where they concentrate. TalkBack order on the
card (identity → rail → counting line) should also be verified once on device.

### A-2 `S3` — Rating meaning is colour-first
The rating box does carry a semantics description ("Rating 88-94" / "Not rated") — good — but
its *visual* meaning is colour alone (ombré ranges, grey NR), and the drinking-window position
dot has no text equivalent at all (ties into W-069). Colour-blind users get numbers, which
mostly covers rating; the window needs the W-069 redesign to be equitable.

### A-3 `S3` — Small muted text in dark mode
Secondary card text is `bodySmall`/11sp `labelSmall` in `onSurfaceVariant` (theme
`SecondaryText`); on the dark surface this is the lowest-contrast text in the app and it carries
real data (geography, dates). *(device-confirm against WCAG AA 4.5:1 for the grey on
DarkSurface.)*

---

## 4. Cross-screen consistency

### C-1 `S2` — Filter & Sort is implemented three times
`CellarFilterState.kt` (25 lines), `TastingNotesFilterState.kt` (11), `RankingsFilterState.kt`
(11) plus three separate sheet UIs (RangeSlider appears 5× across the three screens) with
separate sort enums and comparators. Behaviour *will* drift — e.g. one screen's price range or
window filter silently differing from another's — and every fix must be made (and tested) three
times. **Fix:** one shared `FilterSortSheet` driven by a capability set (which controls a screen
shows), one comparator library.

### C-2 `S3` — Same data, different formatting per screen
Price formatting exists as `formatCardPrice` (private, `WineCard.kt`), `formatPrice`
(`ParetoScreen.kt:962`, with its own k-abbreviation rules), Rankings' `priceStr`, and inline
`$…` interpolations. Vintage display has `displayVintage` plus card-level `(---)` handling.
**Fix:** one `ui/format` (or `data/format`) module: price, vintage, geography (the US-state
abbreviation added this session lives in `WineCard` only — History/Notes detail surfaces that
print geography elsewhere won't abbreviate).

### C-3 `S3` — Search exists everywhere, behaves per-screen
Fragment search (W-067) is shared at the matcher level — good — but its *presentation* differs:
expanding field + floating discs (Cellar), plain fields elsewhere, and relevance-vs-user-sort
rules decided per screen (`CellarScreen.kt:420` vs `TastingNotesScreen.kt:158`). Users moving
between tabs must relearn result ordering. **Fix:** document one search contract (relevance
while querying, user sort otherwise) and apply uniformly.

---

## 5. Data correctness (save boundaries)

### D-1 `S2` — Trimming/validation lives at the ViewModel, not the repository
This branch added trim-on-save to `WineViewModel`/`TastingNoteViewModel` (task 39 item 2), but
any other writer — JSON import (Profile), backup restore, future callers — can still write
`"Kirkland Signature "` into the same tables, and definition de-duplication keys off those
strings. **Fix:** normalise in `WineRepository` (the single choke point all writers pass
through) and keep the ViewModel trims as belt-and-braces.

### D-2 `S4` — Schema is at version 22 with hand-written migrations from v10
`WineDatabase.kt:288` (`version = 22`) with bespoke `Migration` objects (10→11 definition merge,
13→14 vintage repair…). Each future migration is a data-loss opportunity for a single-device
dataset with no cloud copy. **Fix:** migration tests with real v10-era fixture DBs before the
next schema change; verify (grep could not confirm) that no `fallbackToDestructiveMigration`
is configured anywhere — if it is, that is an `S1`.

### D-3 `S3` — Silent numeric coercion at saves
Pattern repeats: `quantity.toIntOrNull() ?: 1`, `price.toDoubleOrNull()` (→ null). The user is
never told their input was reinterpreted. Acceptable for quantity (clamped stepper), risky for
price (see U-1). **Fix:** validate-and-surface in the form, coerce only as a last resort.

---

## 6. Performance (hot paths)

### P-1 `S4` — Per-card text measurement on every composition
`WineCard` measures identity text, vintage and rating-box width with `TextMeasurer` on each
composition (deliberately unremembered, for lazy-item recycling) — with 184 bottles, scrolling
recomposes these constantly. Probably fine (measurer caches paragraphs internally), but it is
unmeasured on device. *(device-confirm: scroll the full cellar with the GPU profiler / look for
jank; if hot, cache by (text, style, width) in a small LRU.)*

### P-2 `S2` — The US-state abbreviator compiles 51 regexes per geography line, per composition
`abbreviateUsStates` (`WineCard.kt`) does `US_STATE_CODES.entries.sortedByDescending { … }`
**and** builds a `Regex` for every state on **every call** — i.e. 51 sorts+regex compilations
for every card, every recomposition, to replace at most one state name. This is the audit's
clearest pure-performance defect. **Fix:** hoist a precompiled, pre-sorted list of
`(Regex, code)` to a top-level `val`; it becomes ~free.

### P-3 `S3` — Whole-list recomposition triggers
Filter/search state changes recompute `filteredInventory` via `remember(...)` (good), but
sorting comparators call into per-wine maps built from tasting history
(`CellarScreen.kt:335-429`); with large histories this is the next place to profile after P-2.

---

## 7. Architecture

### AR-1 `S3` — God files concentrate risk
`CellarScreen.kt` 1511 lines, `AddWineScreen.kt` 1321, `MainActivity.kt` 1114,
`TastingNoteEditorScreen.kt` 1102, `ParetoScreen.kt` 970. This session's regressions clustered
exactly in the largest files. `MainActivity` additionally hosts business behaviour (bottle-notice
aggregation, tab state) and the mutable global `InnerPagerSwipeGate` object
(`MainActivity.kt:400`) — shared mutable state that screens poke at, which is fragile under
navigation churn and untestable in isolation. **Fix:** extract per-feature packages
(`feature/cellar`, `feature/addwine`…), move notice aggregation into the ViewModel, and replace
the swipe gate with hoisted state passed down (or a `CompositionLocal`).

### AR-2 `S3` — Scanner pipeline is the exception that proves the rule
The label pipeline (session → scanner → GLiNER workflow → fill/choice policies) is well layered
with pure-Kotlin policies and real tests — the rest of the app should borrow its discipline
(policy objects + JVM tests) for filter/sort and formatting (C-1/C-2).

---

## 8. Testing

### T-1 `S2` — String-matching contract tests are brittle; 7 suites fail on current sources
Running every suite today: `test_cellar_racks_ui`, `test_evidence_selection`,
`test_global_back_navigation`, `test_resolver_policy`, `test_tab_top_and_search_labels`,
`test_vintage_recovery`, `test_wine_app_labels_corpus` fail (all pre-existing relative to this
branch's recent work). During this session alone, legitimate refactors broke
`test_card_layout` five times while device-visible bugs shipped *through* green suites — the
tests assert source text, not behaviour. **Fix:** (a) triage the 7 failures — fix or delete with
prejudice; a red suite that everyone ignores is worse than none; (b) add Compose UI/screenshot
tests for `WineCard` states (V-3) and JVM tests for shared policies as they are extracted (C-1).

### T-2 `S4` — No CI (already tracked as W-056)
Every build is a manual on-device Gradle run; compile errors (e.g. the `roundToPx` failure this
session) are discovered by the owner. W-056 remains the highest-leverage infrastructure item.

---

## Strengths to protect (do not "fix")

- Restore/import confirmations with plain-language consequences (`BackupRestoreScreen.kt:495`).
- Aggregated, undoable cellar +/− notice (one popup per batch, UNDO reverses the batch).
- Add Wine draft autosave + scan-result backup acknowledgement; unsaved-changes prompts across
  editors; speculative scan with honest timing (never trades accuracy for speed — owner rule).
- Fragment search with relevance ranking while typing (W-067); US-state abbreviation and
  flowing card typography are display-only — stored data stays canonical.

## Suggested sequencing

1. **Quick wins (hours):** U-1 (Decimal keyboards + price sanitising), P-2 (precompiled regexes),
   V-1 (FAB bottom padding), D-1 (repository-level trim).
2. **Near term (days):** C-1 shared Filter & Sort, C-2 format module, T-1 suite triage,
   U-2 guard sweep.
3. **Structural (planned work):** V-3 card decomposition + screenshot tests, AR-1 feature
   packages, U-4 type-safe navigation, W-069 drinking window (already logged).

*End of audit. Findings reference commit `126ad51`; line numbers will drift as fixes land.*
