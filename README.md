# VerseWeb

VerseWeb is an offline-first Android Bible reading and personal study app. The current implementation uses Kotlin, Jetpack Compose, Room and SQLite.

The active database redesign is being developed on the isolated branch `redesign/database-v2`. It is not merged into `main`.

## Current app capabilities

- Read the bundled KJV offline.
- Navigate by book, chapter and verse, including direct reference lookup.
- Search Scripture with SQLite FTS4, multi-term matching and quoted-phrase search.
- Receive bounded typo suggestions from an indexed local vocabulary.
- Classify passages with personal tags and attach notes.
- Review reading history.
- Share verses as image cards and export saved material as PDFs.
- Use the home-screen verse widget.
- Inspect printed surface words and search their Scripture occurrences; save a passage-scoped surface-word bookmark to the Library. No Hebrew/Greek lemma, morphology, Strong's number or lexical definition is claimed without an approved lexical resource.
- Explore source-backed KJV cross-references after explicitly installing the optional resource pack.
- Adjust reading typography and light/dark/system theme.

The reader remains usable without an account or network connection. The database redesign does not introduce AI-generated Scripture links or interpretations.

## Database v2

The redesign replaces the old Room v3 model with a clean-start database named `verset-v2.db`. Its current Room schema is version 2; the initial v1 schema was extended by a tested v1→v2 migration that adds a nullable persisted-content digest to resource releases.

The new model separates two domains:

1. Immutable, versioned Bible/resource content, passage identity, search indexes, provenance and resource-authored relationships.
2. Mutable personal study records such as notes, tags, bookmarks, highlights, collections, reading positions and sessions.

Passage identity is scoped by edition and reference scheme. The old numeric KJV verse ID is retained only as a temporary reader/UI key; it is not a universal Scripture identifier.

The KJV installer streams the bundled verse JSON in batches, validates the complete input and checksum, and activates a release only after the transaction succeeds. FTS search and the typo dictionary are stored locally. Resource-owned data is designed to be removable without cascading into personal study records.

The v2 schema includes tables for provenance-backed relationships, alignments, bookmarks, highlights, collections and study sessions. The optional KJV cross-reference pack now has a pinned source manifest, integrity-checked importer, provenance-aware Reader sheet and emulator import test. Translation alignment, lexical resources and several other resource modules remain future work. The presence of a table is not evidence that a user-facing feature is complete.

### Clean-start behaviour

The v2 database does not import personal rows from the old v3 database. This is an intentional product decision for this redesign. The old database filename is not reused, and Room destructive-migration fallback is not enabled.

Do not treat this experimental branch as a release build. It still needs latest-revision CI, broader regression checks and physical-device testing.

### Sync and backup

The old Firestore sync protocol is disabled. It serialized local Room entities, relied on local numeric IDs and did not provide a safe deletion-tombstone contract. Cloud sync must not be re-enabled until a versioned DTO protocol, stable cross-device IDs, conflict rules and deletion handling are implemented and tested.

There is currently no new in-app full-database backup/restore workflow. Android device backup behaviour depends on the OS and device configuration; it is not a substitute for a tested VerseWeb export/restore format.

## Build and test

Requirements: JDK 17 and an Android SDK with API 35.

Build the debug APK:

```bash
gradle assembleDebug
```

Run the Android instrumented tests on a connected device or emulator:

```bash
gradle connectedDebugAndroidTest
```

GitHub Actions runs both APK assembly and Android emulator database tests on the redesign branch. Passing CI does not replace testing on a budget physical phone.

## KJV dataset provenance

The bundled dataset is pinned to [aruljohn/Bible-kjv](https://github.com/aruljohn/Bible-kjv) commit `a9aa4e55afbb3e095f57e4b14cd1f22c5ee8d7c9`. The source manifest records the upstream book index, per-book file blob hashes and MIT licence-file hash. CI checks out that exact commit and compares the local asset against all 66 source book files, including verse identities and exact text. The source-fidelity check is reproducible; it is not a territorial copyright opinion.

The upstream repository includes an MIT licence for its dataset contributions. That does not establish unrestricted worldwide distribution rights in the underlying Authorized Version text. Those rights remain territory-dependent and must be reviewed before release in each intended distribution market.

The optional KJV cross-reference pack is source-reviewed and pinned to CrossReferences.org commit `1235f5c20924b122b67569a0bc767dba301d4e8c`. Its CC BY 4.0 attribution, validation counts, phrase-anchor limitations and installation integrity controls are documented in [the dataset review](docs/product/CROSS_REFERENCE_DATASET_REVIEW.md). The 4.9 MB compressed payload is downloaded only after an explicit user action. In CI emulator measurements, the installed SQLite database occupied about 258.1 MiB; actual storage use varies by device and SQLite build. After installation, graph data works offline. No other translation, lexical alignment or Strong's dataset is approved for distribution yet.

## Optional KJV cross-reference pack

The cross-reference payload is not bundled in the APK. Explore offers an explicit one-time download of approximately 4.9 MB and discloses the installed-storage estimate before installation. CI emulator measurements showed about 258.1 MiB of SQLite storage; actual size varies by device. The installer verifies the pinned payload's SHA-256 and Git blob SHA-1, validates all source and target references against the bundled KJV, writes an inactive release in batches, and activates it only after count and foreign-key checks pass. The installed graph is available offline. Reading and personal study do not require the pack or a network connection.

The resource is TSK-derived and source-curated by CrossReferences.org. VerseWeb preserves its directed source-to-target associations and does not generate reciprocal links or interpretations. Phrase labels are not guaranteed to be unique exact text spans; they are shown as source labels, not automatic highlights. See the [full source and data-quality review](docs/product/CROSS_REFERENCE_DATASET_REVIEW.md).

## Project layout

```
app/src/main/java/com/johndev/verset/
├── data/         Room entities, DAOs, database and resource installer
├── repository/   Local data access and UI projections
├── export/       Image-card and PDF exports
├── sync/         Inert legacy worker retained to cancel old scheduled work
└── ui/
    ├── screens/
    ├── navigation/
    └── theme/
```

## Project status

The v2 database architecture and workspace implementation are under active verification. Current CI evidence is recorded in GitHub Actions for the branch.

Explore retains the tagged Verse of the Day and Recently Read chapters alongside the canon browser. The Verse of the Day is selected only from the user's tagged passages; history presents the latest visited chapter per book and can be cleared independently. The Reader can tag passages, create passage-linked notes, apply color-coded full-verse highlights, and save passages to bookmarks, collections and study sessions using stable passage keys. Saved highlight ranges render in the Reader and can be managed in the Library. The Reader supports both chapter-based and continuous whole-book reading, preserves the visible passage when switching modes, and saves/restores the selected mode and reading position independently for ordinary reading and active study sessions; the current reading pointer does not add every viewed verse to the curated session passage list. Transient position targets are reclaimed only after checking that no note, tag, bookmark, highlight, collection, history entry, session list, workspace inspector or personal relationship still references them. Collection creation with its first passage is transactional, and duplicate collection additions are reported as unchanged. The Library exposes bookmarks, highlights, collections and the established tag browser, including tag editing/merging and export tools. My Study exposes session passage lists, passage references on linked notes and note editing. Old numeric verse values are derived only for temporary compatibility projections; stable passage keys remain the persistent identity.

These additions do not yet constitute a release-ready app. Startup/import correctness, resource lifecycle, search semantics, reader/library regression coverage, backup/restore, memory use, battery use and performance on low-end Android devices remain release gates. Physical-device testing is still outstanding.

## Licence

The project licence has not yet been specified.

## Personal study backup

Settings provides a versioned JSON export/import for user-authored study records. It includes notes, bookmarks, highlights, tags, collections, reading history and study sessions; Scripture text and verified resource packs are excluded. Restore replaces the existing personal-study dataset in a single SQLite transaction and rejects unsupported schemas or invalid references. A failed restore must leave the previous local records intact.

Backup files are **unencrypted JSON**. They can contain private notes and study activity, so store them in a location protected by the device or storage provider. The current format is capped at 20 MB; it is a portability and recovery mechanism, not encrypted cloud sync.
