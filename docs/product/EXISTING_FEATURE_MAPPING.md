# Verset Existing Feature-to-UX Mapping

**Status:** Read-only source inspection; no runtime validation  
**Recorded:** 2026-12-12  
**Repository:** `john1183-prog/verset`  
**Inspected branch:** `main`  
**Inspected commit:** `47e3625709feb51ba87d03c729b50fd3baf676b1`  
**Related design specification:** [WORKSPACE_UX_SPEC.md](WORKSPACE_UX_SPEC.md)

This document maps the agreed workspace UX against the existing source tree. It is an inspection record, not an implementation plan or claim that features have been tested at runtime.

## 1. Executive summary

Verset already has a useful offline KJV reader, reference navigation, search, verse tagging, notes attached to tagged verses, reading history, export, and optional cloud synchronization.

The main gap is not a missing foundation. It is that the existing application is organized around Home / Read / My Verses / Settings, while the agreed product is an interconnected Explore / Read / Library / My Study workspace.

The safest direction is to preserve the working KJV, reader, search, tags/notes, history, exports, and offline storage, then evolve the navigation and domain model incrementally.

## 2. Current source inventory relevant to UX

| Existing source | Observed responsibility |
|---|---|
| `MainActivity.kt` | App entry, onboarding gate, theme state, repositories |
| `VersetApp.kt` | Room initialization and asynchronous KJV loading |
| `ui/navigation/NavGraph.kt` | Four current bottom tabs and destination wiring |
| `ui/screens/HomeScreen.kt` | Verse of the Day from saved verses and Recently Read |
| `ui/screens/ReaderScreen.kt` | KJV chapter reader, chapter navigation, verse actions, selection/export, reader-local search |
| `ui/screens/SearchPanel.kt` | Book → chapter → verse navigation and KJV text-search result presentation |
| `ui/screens/MyVersesScreen.kt` | Tag-first and All Verses browsing, tag management, note editing, exports |
| `ui/screens/SettingsScreen.kt` | Reader font scale, system/manual theme, sharing preferences, sync setup |
| `ui/screens/OnboardingScreen.kt` | First-use onboarding |
| `data/Verse.kt` | KJV verse, book metadata, reading-history entities and numeric verse ID helper |
| `data/Tag.kt` | Tags and verse-tag entries, with note text and sync metadata |
| `data/Daos.kt` | Room queries, chapter flows, history, tags, raw text search |
| `data/AppDatabase.kt` | Room schema version 3 and migrations 1→2 and 2→3 |
| `data/Prefs.kt` | SharedPreferences for font, theme, last book/chapter, onboarding, sync and load flags |
| `data/BibleLoader.kt` | Bundled JSON KJV import into Room in a transaction |
| `repository/BibleRepository.kt` | KJV lookup, search, tag/note operations, reading history |
| `repository/SyncRepository.kt`, `sync/SyncWorker.kt` | Optional Firestore synchronization |
| `export/ImageCardExporter.kt`, `export/PdfExporter.kt` | Verse image and PDF export |

The recursive source-tree inspection showed the two bundled Bible assets:
- `kjv_books.json` (4,024 bytes)
- `kjv_verses.json` (6,206,443 bytes)

The inspected tree did not contain `app/src/test`, `app/src/androidTest`, or committed Room schema export files. This is a source-tree observation, not proof that no tests exist elsewhere or that CI has never run tests.

## 3. Feature mapping

Status meanings:
- **Reuse:** a working foundation appears to exist and should be preserved.
- **Adapt:** existing functionality can support the new UX but needs behaviour or presentation changes.
- **Gap:** no corresponding implementation was found in the inspected source tree.
- **Verify:** static source inspection is insufficient; runtime/device validation is required.

| Agreed UX capability | Current evidence | Status | Recommended treatment |
|---|---|---|---|
| Offline KJV reading | Bundled KJV assets, Room, BibleLoader, ReaderScreen | Reuse / Verify | Preserve; benchmark import, startup and chapter reads |
| Chapter navigation | ReaderScreen previous/next and BookChapterPicker | Reuse | Keep; make it part of the unified reader |
| Resume last passage | Prefs stores last book and chapter | Adapt | Add explicit Continue / Start fresh choice; distinguish session from history |
| Restore reader scroll position | Reader uses LazyListState; no durable scroll checkpoint identified in inspected Prefs | Gap / Verify | Specify passage/offset persistence and process-death recovery |
| Chapter reading mode | Existing one-chapter LazyColumn and previous/next controls | Reuse | Retain as initial reader mode |
| Continuous reading | Reader currently loads one chapter flow at a time | Gap | Design boundary handling and lazy cross-chapter loading |
| Verse selection/actions | Long-press menu, multi-verse selection, tag/share/image actions | Adapt | Preserve useful actions; redesign selection so tap/long-press behaviour is clear and accessible |
| Word/phrase inspection | No lexical/phrase inspector found | Gap | Requires source-backed lexical datasets and selection UX |
| Explore destination | No Explore screen or relationship model found | Gap | New product capability; list-first and provenance-aware |
| Relationship list | No graph/relationship DAO or UI found | Gap | Requires verified relationship data model and list presentation |
| Graph visualization | No graph renderer/model found | Gap | Optional later presentation; bounded neighbourhood and list fallback |
| Contextual bottom-sheet inspector | BookChapterPicker uses ModalBottomSheet; verse action menu uses AlertDialog | Adapt | Reuse Compose patterns, but create a shared object-aware inspector |
| Global search | SearchPanel is opened from ReaderScreen; search is reader-local | Adapt | Extract into globally reachable full-screen search |
| Reference lookup | SearchPanel book/chapter/verse hierarchy and parser | Reuse / Adapt | Preserve parser and navigation; route results into shared workspace |
| KJV text search | Repository and DAO raw search | Reuse / Optimize | Preserve correctness while benchmark-indexing alternatives |
| Search across translations | Only KJV Verse entity/asset found | Gap | Translation-aware data model and explicit versification mapping required |
| Topics / people / places | No supporting resource model found | Gap | Add only with verified, licensed datasets and provenance |
| Library destination | No Library screen or resource registry found | Gap | New resource catalogue and installed-data management |
| My Study destination | MyVersesScreen has tags, notes and saved verses | Adapt | Preserve; expand information architecture gradually |
| Notes | Note field exists on VerseTagEntry; editable in MyVersesScreen | Reuse / Adapt | Preserve existing notes; later support additional attachment types |
| Bookmarks/highlights | Tagged/saved verses exist; separate bookmark/highlight models not found | Partial / Gap | Do not duplicate existing semantics; define migration/compatibility before adding |
| Collections | No separate collection model found | Gap | Defer until core study organization is specified |
| Reading history | HomeScreen shows Recently Read; Room history table | Reuse / Adapt | Preserve; integrate into My Study and restoration |
| Verse of the Day | HomeScreen derives it from saved/tagged verses | Reuse / Adapt | Preserve as optional home/resume content, not a mandatory new destination |
| Theme modes | Follow system and manual dark/light switches in Settings | Reuse | Keep; improve naming and consistency |
| Reader typography | Font scale preference and reader style helper | Reuse / Adapt | Preserve; test Android font scaling and accessibility |
| Data pack management | Only bundled KJV import identified | Gap | Design install/update/verification lifecycle |
| Backup and restore | PDF exports exist; no complete personal-data backup/restore flow found | Gap | Specify versioned, restorable data export separately from PDF |
| Optional cloud sync | Firebase Auth/Firestore repository and worker | Reuse / Verify | Keep optional; test conflict/recovery and never gate offline study |
| Low-battery idle behaviour | MainActivity sets FLAG_KEEP_SCREEN_ON globally | Verify / Risk | Investigate intent; default should not keep the whole app awake unnecessarily |
| Automated tests | No test source folders or Room schema snapshots in inspected recursive tree | Gap / Verify | Add test strategy before schema/engine changes |
| Accessibility | Compose semantics and screen-reader coverage not audited | Verify | Perform TalkBack, font-scale, contrast and touch-target review |

## 4. Important implementation observations

### Navigation mismatch

Current bottom tabs in `NavGraph.kt`:
- Home
- Read
- My Verses
- Settings

The agreed destinations are:
- Explore
- Read
- Library
- My Study

This is a meaningful information-architecture change. It should not be implemented as a blind label/icon rename. Existing Home content (Verse of the Day and Recently Read) and Settings controls need intentional new locations.

**Recommendation:** make settings reachable from a global overflow/profile/settings action rather than keeping Settings as a primary destination. Retain Verse of the Day and Recently Read as useful contextual/home content without forcing them to remain a separate destination.

### Search placement

`ReaderScreen.kt` owns the search state and displays `SearchPanel.kt`. The panel combines:
- Book browsing.
- Chapter selection.
- Verse selection.
- Reference parsing.
- KJV text-search results.

This is a strong reusable feature. The work is to separate search state and entry points from ReaderScreen so it can be launched globally while retaining a route back to the originating context.

### Existing saved-verse model

`VerseTagEntry` links a KJV verse to a user tag and contains a note. This is valuable existing personal data and must be preserved.

Do not immediately replace it with a generic notes/bookmarks schema. First map current tag and note semantics, Firestore synchronization identifiers, and migration requirements. Add new attachment types only with a backward-compatible strategy.

### Existing passage identity limitation

`Verse.id` is derived from `bookIndex * 1,000,000 + chapter * 1,000 + verse`. The entity comment identifies this as a stable KJV key for sync. It should remain compatible with existing KJV data and personal entries, but it is not sufficient as the universal identity across translations and differing versifications.

Introduce canonical passage identity separately from translation-specific verse records, with explicit mapping records.

### Search performance

`SearchQueryBuilder` builds `text LIKE ?` clauses with leading and trailing wildcards. `BibleRepository.vocabulary()` loads all verse text and builds an in-memory set for typo correction.

Do not replace this blindly. Benchmark exact/reference/phrase/token search, result relevance, index size, memory, and latency. Evaluate FTS5 or another local index empirically. Keep typo correction a conservative fallback.

### Startup and KJV import

`VersetApp` initializes Room and launches `BibleLoader.loadIfNeeded` on IO. The loader parses bundled JSON arrays and inserts verse batches inside a Room transaction. It marks the load complete only after transaction success.

Preserve the all-or-nothing data integrity property. Measure peak memory and first-launch duration on low-memory hardware before changing parsing/import strategy.

### Screen-on flag

`MainActivity.onCreate` calls `window.addFlags(FLAG_KEEP_SCREEN_ON)`. The new product requirements emphasize battery efficiency. Determine whether this is intentional for a reading session or an accidental global policy. Do not retain a global keep-screen-on policy without a clear user-facing need.

### Theme

`Prefs` already stores `followSystemTheme` and `darkMode`; `SettingsScreen` exposes a follow-system switch and manual dark-mode switch. This aligns with the agreed initial theme modes. Preserve and test theme state across recreation.

## 5. Recommended preservation map

Preserve as first-class existing assets:
1. Bundled KJV content and book metadata.
2. Room database and explicit migrations.
3. Reader chapter rendering and chapter navigation.
4. Reference parser and book/chapter/verse picker.
5. KJV text-search behaviour pending measured replacement.
6. Tags, verse-tag entries, and existing notes.
7. Reading history.
8. Image-card and PDF export.
9. Theme and reader font preferences.
10. Optional cloud sync, without making it a core dependency.

Reposition or adapt:
1. Home's Verse of the Day and Recently Read.
2. Reader-local SearchPanel.
3. My Verses tag browsing and note editing.
4. Settings navigation and display controls.
5. Verse selection and action menu.

New capabilities requiring separate design and architecture:
1. Session restoration choice and durable study-session model.
2. Continuous reader mode.
3. Global search shell.
4. Explore relationship list and graph view.
5. Relationship provenance and dataset registry.
6. Shared contextual inspector.
7. Library/resource manager and data-pack lifecycle.
8. Translation-aware passage identity and versification mappings.
9. Word/phrase alignment and inspection.
10. Backup/restore for personal study data.
11. Automated tests and accessibility/performance verification.

## 6. Risks and sequencing dependencies

1. **Personal data compatibility:** tags, notes, and Firestore sync depend on current verse IDs. Any canonical identity work needs explicit mapping and migration tests.
2. **Search extraction:** moving search out of ReaderScreen must preserve reference parsing and current KJV results before adding broader resource search.
3. **Session semantics:** current last book/chapter preferences and per-book reading history are not a full session model. Define ownership and checkpoint semantics before implementing restoration.
4. **Translation support:** do not add a translation selector UI before translation datasets, licensing, versification, and passage mapping are ready.
5. **Relationship integrity:** Explore must not ship with invented sample relationships presented as real data.
6. **Graph cost:** list-first is the default; graph is optional and must be profiled before broad loading.
7. **Battery:** investigate the global keep-screen-on flag and background work before adding any new persistent processing.
8. **First-launch import:** KJV loading and Room startup must remain reliable on constrained memory.
9. **Backup semantics:** PDF export is not a recoverable database backup. Design a separate versioned backup format.
10. **Test coverage:** schema, repository, parser, search, session restoration, and data-pack integrity need tests before broad structural change.

## 7. Next recommended phase

**Phase: screen-by-screen UX validation and existing behaviour preservation.**

Suggested order:
1. Map every current user-visible action and data flow, especially tags/notes, reader search, and history.
2. Produce screen specifications and transition diagrams for the four agreed destinations.
3. Define session state and passage identity contracts without implementing them.
4. Define source/provenance requirements for the first Explore dataset.
5. Define search acceptance tests and benchmark plan.
6. Define backup/restore behaviour and migration safety.
7. Review the complete design and implementation plan before authorizing code changes.

No user decision is currently blocking this read-only mapping. Routine layout and interaction details can follow the autonomous defaults in `WORKSPACE_UX_SPEC.md`. Escalate only material scope, data-loss, licensing, authenticity, privacy, or irreversible decisions.
