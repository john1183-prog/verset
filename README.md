# VerseWeb

VerseWeb is an offline-first Android Bible reading and personal study app built with Kotlin, Jetpack Compose, Room and SQLite.

The database-v2 redesign is now the implementation on `main`. The former implementation is preserved on `legacy/pre-redesign`. VerseWeb works without an account or network connection for Bible reading and personal study. It does not generate Scripture relationships or interpretations with AI.

## Current capabilities

- Read the bundled KJV offline and navigate by book, chapter and verse.
- Search Scripture locally with SQLite FTS4, multi-term matching, phrase search and bounded typo suggestions.
- Enter direct references; chapter bounds and installed chapter verse existence are checked before navigation.
- Create personal notes, tags, bookmarks, highlights, collections and study sessions.
- Restore reading position and browse reading history.
- Export personal study records as versioned JSON; export saved material as PDFs and share verse image cards.
- Use the home-screen verse widget.
- Browse source-backed KJV cross-references after explicitly installing the optional resource pack.
- Adjust reading typography and light/dark/system theme.

The database separates versioned Scripture/resource content from personal study records. Resource-owned data can be removed without deleting personal notes and study material. The old Firestore sync protocol is disabled; cloud sync is not currently offered.

## Scripture and resource provenance

The bundled KJV dataset is pinned to [aruljohn/Bible-kjv](https://github.com/aruljohn/Bible-kjv) commit `a9aa4e55afbb3e095f57e4b14cd1f22c5ee8d7c9`. CI checks all 66 source book files against the local assets, including book/chapter/verse identities and exact text. The upstream repository's MIT notice is included in the app. This confirms dataset lineage and fidelity; it does not establish unrestricted worldwide rights in the underlying Authorized Version text.

The optional KJV cross-reference pack is pinned to CrossReferences.org commit `1235f5c20924b122b67569a0bc767dba301d4e8c`. Its source attribution, CC BY 4.0 notice, data-quality limits and import controls are documented in [the dataset review](docs/product/CROSS_REFERENCE_DATASET_REVIEW.md). The approximately 4.9 MB compressed pack is downloaded only after an explicit user action. CI emulator measurements showed an installed SQLite footprint of about 258 MiB; actual storage varies by device. Once installed, the graph is available offline.

No additional translation, lexical alignment, Strong's dataset or AI-generated relationship data is currently approved for distribution. Surface-word search is not presented as Hebrew/Greek lemma or morphology data.

## Personal study backup

Settings provides a versioned JSON export/import for user-authored study records, including notes, bookmarks, highlights, tags, collections, reading history and study sessions. Scripture text and verified resource packs are excluded. Restore validates the backup and replaces personal records transactionally; a failed restore must leave existing records intact.

Backup files are **unencrypted JSON** and may contain private notes and study activity. Store them somewhere protected. The current format is capped at 20 MB. It is a local portability/recovery mechanism, not cloud sync.

## Build and test

Requirements: JDK 17 and Android SDK Platform 36.

Build the debug APK:

```bash
gradle assembleDebug
```

Run instrumented tests on a connected Android device or emulator:

```bash
gradle connectedDebugAndroidTest
```

The latest verified CI run is [#370](https://github.com/john1183-prog/verset/actions/runs/50779605810), on redesign commit `fb7a9e191e3211a1803e1549d5116a5a6f412311`, whose tree was promoted to `main`. Its focused emulator report contains 55 tests with zero failures, errors or skips. CI also verified the pinned KJV and cross-reference sources, built debug and release variants, and checked APK 16 KB page alignment.

CI emulator success does not replace physical-device testing. Startup latency, sustained memory use, battery impact and performance on low-end Android phones still need measurements on real hardware. No sub-millisecond startup claim is made.

## Release limitations

- The KJV source-fidelity check is complete, but territorial distribution clearance remains a release gate. The rights audit documents the Nigeria research conclusion and the distinct UK restrictions; do not claim global clearance. See [KJV source and rights audit](docs/product/KJV_SOURCE_AND_RIGHTS_AUDIT.md).
- Physical-device installation, upgrade, accessibility and performance checks remain outstanding.
- The current CI release AAB is a build-validation artifact. A public release must be produced through the tag-triggered signing workflow with the required release secrets.
- Cloud sync and additional Bible/lexical datasets are not currently supported.

## Architecture and project status

See [Database Architecture v2](docs/product/DATABASE_ARCHITECTURE_V2.md) for identity, schema, provenance, integrity and lifecycle rules. The implementation deliberately keeps resource-provided relationships distinct from user-created relationships and does not infer Scripture connections.

The Room schema is version 2. The new database uses a clean-start filename and does not migrate personal records from the old v3 database. This was an intentional redesign decision. The previous code remains recoverable on `legacy/pre-redesign`.

The project licence has not yet been specified.
