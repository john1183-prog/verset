> **Decision update, 2026-12-13:** The product owner approved replacing the v3 database with a clean-start v2 database and accepted loss of old v3 local records. No v3-to-v2 data migration, v3 migration fixture, or old-data preservation gate is required for this redesign. Any conflicting v3 migration instructions below are superseded for this project. Fresh v2 schema integrity, resource rollback, personal-data correctness, backup/restore, search, performance, offline and release checks remain applicable. See [DECISIONS_2026-12-13.md](DECISIONS_2026-12-13.md) and the [v2 database architecture](https://github.com/john1183-prog/verset/blob/redesign/database-v2/docs/product/DATABASE_ARCHITECTURE_V2.md).

# Verset Migration and Verification Plan

**Status:** Proposed engineering contract; design only  
**Version:** 1.0  
**Recorded:** 2026-12-12  
**Target branch:** `docs/workspace-ux-spec-v1`  
**Application baseline:** `main` at `47e3625709feb51ba87d03c729b50fd3baf676b1`  
**Current Room schema reported by source audit:** version 3

This plan defines how future implementation must preserve the existing app and user data while introducing the new workspace, passage identity, resource packs, and personal-study capabilities. It does not authorize application code, dependency, schema, or runtime changes.

## 1. Safety principles

1. Never use destructive database fallback (`fallbackToDestructiveMigration`) for a production database containing user data.
2. Never assume a migration is safe because it compiles.
3. Preserve existing tags, tag entries, notes, reading history, IDs, timestamps, sync identifiers, dirty flags, and copied Scripture snapshots.
4. Preserve existing KJV verse IDs as legacy KJV identifiers. Do not reuse them as universal identities.
5. Every schema migration must be deterministic, transactional where supported, restart-safe, and tested against a real version-3 database fixture.
6. Keep the previous release able to read data wherever downgrade compatibility is claimed. If downgrade is not safe, define and test the recovery path before release.
7. No resource download, backup restore, or sync operation may leave partially installed or silently lost user data.
8. Record measured results, device/build details, test inputs, and failures. Do not convert estimates into performance claims.

## 2. Baseline capture before any schema work

Before editing Room entities or database version:

- Capture the exact v3 Room schema from a database created by the baseline app. Do not reconstruct it from entity declarations alone.
- Record table names, columns, affinities, nullability, defaults, primary keys, indices, foreign keys, and SQLite user version.
- Capture representative rows from every user-owned table, including empty/null values and non-default timestamps.
- Include examples of duplicate tag assignments, long notes, special characters, deleted/dirty sync states, remote document IDs, and reading-history entries.
- Preserve a sanitized fixture generated from the actual v3 database. Remove credentials and private user content; synthetic values may replace content only when schema shape and edge cases remain equivalent.
- Record the baseline app commit, Android/SQLite version, Room version, and fixture checksum.
- Export Room schemas to version control for every future schema version. The current repository audit did not find tracked schema exports.

**Gate:** No schema design is considered migration-ready until a reproducible v3 fixture and schema snapshot exist.

## 3. Migration strategy

### 3.1 Additive-first evolution

Prefer additive, nullable or safely defaulted changes before destructive restructuring. A staged migration is easier to validate and recover than a single large conversion.

Potential sequence, subject to schema inspection:

1. Establish schema export and migration tests without changing production data shape.
2. Add namespaced passage/edition/resource metadata required by the new model.
3. Add explicit mappings from each legacy KJV verse ID to its new KJV text-unit/reference identity.
4. Add new personal-record tables only after their identity and compatibility rules are approved.
5. Migrate legacy records using deterministic mappings and preserve origin links.
6. Introduce new query paths while retaining compatibility reads.
7. Remove legacy structures only in a later release, after telemetry-free local validation and a documented compatibility window demonstrate they are no longer needed.

Do not assume each conceptual entity needs its own Room table. Normalize where it improves integrity, queryability, update semantics, or provenance. Avoid table proliferation without a measured reason.

### 3.2 Legacy KJV identity bridge

For every existing KJV verse row, create a deterministic mapping:

- legacy numeric verse ID;
- canonical book key;
- KJV edition/resource release identity;
- native reference scheme;
- chapter and verse labels;
- new text-unit identity.

Validate both directions where uniqueness is expected. Detect collisions, missing verses, duplicate references, unexpected book ordering, and malformed references.

Do not derive mappings from display text. Do not use cross-translation verse-number equality as a substitute for a mapping dataset.

### 3.3 Tags and notes

The existing tag-entry shape is semantically important. Preserve:

- tag IDs and names;
- tag-entry IDs and foreign-key relationships;
- legacy verse IDs;
- copied reference and Scripture text snapshots;
- note text, including empty and null distinctions;
- created/updated timestamps;
- Firestore document/remote identifiers;
- sync status, dirty flags, and any fields used by the current worker.

If a new generic note model is introduced, migrate only when a deterministic one-to-one relationship can be maintained. Retain a legacy-origin reference. Do not silently merge duplicate notes or reinterpret tag-specific notes as general notes.

### 3.4 Sync compatibility

Before changing serialized Firestore documents:

- Document the exact current document path and serialized field names.
- Test old-client/new-client and new-client/old-client behaviour.
- Add explicit payload/schema versions.
- Define deletion tombstones and conflict detection before syncing new record types.
- Preserve unknown fields when practical; never erase fields merely because the new client does not understand them.
- Do not rely on wall-clock timestamps alone to resolve concurrent edits.
- Keep sync optional and never make it a prerequisite for local reading or study.

If compatibility cannot be guaranteed, ship a deliberate sync pause/upgrade path with export and recovery instructions rather than silently corrupting remote data.

## 4. Room migration implementation choices

Evaluate the actual migration shape before choosing:

- **Manual SQL migration:** explicit and reviewable for identity conversion and data validation; more code to maintain.
- **Room auto-migration:** useful for mechanically safe schema changes; insufficient by itself for semantic data conversion and legacy identity mapping.
- **Hybrid:** auto-migration for simple additive structural changes and manual migration for semantic transformations.

The likely default is hybrid, but confirm against the captured v3 schema and generated SQL. Do not choose based on convenience alone.

Every migration test must:
- create/open a v3 database fixture;
- insert representative legacy records;
- run the migration to the target version;
- verify schema, row counts, values, relationships, IDs, indices, and foreign keys;
- verify all user-owned fields and sync metadata are unchanged or deterministically mapped;
- reopen the database to prove persistence;
- simulate migration failure and verify the original database remains recoverable;
- test a fresh install separately from an upgraded install.

No destructive fallback is permitted for a production user database.

## 5. Search and indexing verification

The static audit observed leading-wildcard SQLite LIKE search and an in-memory vocabulary for typo correction. This is a candidate optimization, not proof that the current search is unusable.

Build a fixed correctness corpus covering:
- exact references and aliases;
- single and multiple terms;
- phrase search;
- punctuation and Unicode normalization;
- case handling;
- common KJV spelling/word forms;
- no-result and typo cases;
- result ordering and stable pagination.

Compare at least:
- existing LIKE implementation;
- SQLite FTS5, if supported by the actual Android SQLite/runtime matrix;
- a bounded token index only if FTS5 is unavailable or demonstrably unsuitable.

Measure cold and warm query latency, index size, database size, insertion/update cost, memory, and result correctness. Verify FTS tokenizer behaviour for punctuation, apostrophes, hyphenation, and Bible-specific text. Do not claim FTS5 is universally available or faster on every supported device.

Typo correction must remain a bounded fallback. Avoid loading the entire Scripture corpus into an unbounded in-memory vocabulary on every search. Candidate approaches include precomputed token tables, bounded caches, and indexed candidate generation; choose through profiling.

**Gate:** Search replacement must match or improve the fixed correctness corpus and show a measurable user-facing benefit without unacceptable storage or memory cost.

## 6. KJV import and resource installation

The current import is transactional and marks completion only after success. Preserve this all-or-nothing integrity property.

Benchmark on low-memory Android hardware:
- first launch before import;
- import duration;
- peak Java/native memory where observable;
- database growth;
- cold start after import;
- interrupted import/retry;
- insufficient storage;
- malformed or checksum-mismatched resource;
- app process death during installation.

Compare streaming/line-oriented parsing, bounded batches within a controlled transaction, and the existing JSON-array approach. Do not assume smaller batches are safer if they weaken atomicity. If a staged install is needed, install into an isolated temporary database/file and activate only after verification.

Resource-pack installation must verify manifest, archive paths, size limits, checksums, supported format version, and required metadata before activation. A failed update must leave the previously installed release usable.

## 7. Graph and rendering verification

The relationship list is the primary experience. Graph rendering is optional and must represent the same underlying data.

Initial candidate:
- bounded graph neighbourhood query;
- deterministic 2D layout;
- Compose-native drawing/Canvas for the first measurable prototype;
- render only when data, viewport, or interaction state changes;
- no idle animation loop;
- list fallback for every graph operation.

Benchmark before considering OpenGL ES or another renderer. A lower-level renderer adds lifecycle, surface, accessibility, and device-compatibility costs. Adopt it only if repeatable profiling shows Compose drawing cannot meet the agreed interaction budget on supported hardware.

Test node counts and edge density with realistic and stress datasets. Record frame-time distributions, dropped frames, CPU/GPU use where measurable, memory, touch latency, pan/zoom responsiveness, and battery/thermal behaviour. Do not optimize for an arbitrary maximum node count without realistic relationship data.

## 8. Test strategy

Build confidence in layers:

### Unit tests
- reference parsing and normalization;
- canonical identity and versification mapping;
- relationship classification and provenance validation;
- deterministic search normalization/ranking;
- session checkpoint validation;
- backup manifest and path validation;
- conflict detection and merge rules;
- resource manifest/version compatibility.

### Room and repository tests
- v3 migration fixture;
- fresh-install schema creation;
- DAO query correctness;
- transaction rollback;
- tag/note preservation;
- KJV identity bridge;
- search result equivalence;
- resource activation and rollback.

### Instrumentation/UI tests
- launch with no session;
- Continue / Start fresh;
- reader chapter and continuous modes;
- global search from every destination;
- list-first Explore and graph fallback;
- inspector expand/collapse;
- offline operation;
- process recreation and session restoration;
- TalkBack labels/actions and large font scale;
- theme recreation;
- low-storage and recoverable error states.

### Sync and backup tests
- offline edits followed by sync;
- duplicate/retry delivery;
- simultaneous edits;
- deletion tombstones;
- old/new payload versions;
- interrupted backup export;
- malformed archive rejection;
- merge restore with duplicate and conflicting records;
- restore rollback;
- missing resource pack with retained reference snapshots.

### CI
The current audit observed a debug APK build workflow but no verified test suite. CI should progressively run formatting/static checks, unit tests, Room migration tests, and debug build. Instrumentation tests may run on a suitable emulator/device matrix. Keep CI reproducible and avoid adding heavyweight services for tests that can use local SQLite and fakes.

## 9. Performance and reliability budgets

Do not invent final numeric budgets before measuring a baseline. First record p50/p95 and worst-case observations on:
- the user's Tecno Spark 30C class of Android device;
- one representative low-memory Android device/API level near the minimum supported level;
- one mid-range reference device;
- emulator results only as supplementary evidence.

Measure:
- cold start and warm start;
- first KJV availability and import;
- chapter open and continuous scroll;
- reference lookup;
- global search for exact, phrase, and multi-term queries;
- Explore list load and bounded expansion;
- graph first render, pan, zoom, and selection;
- inspector open/close;
- memory after repeated navigation;
- idle battery behaviour and screen-on policy;
- thermal state during sustained use;
- offline operation and recovery after process death.

Record build variant, commit, device model, Android version, battery state, thermal state, dataset size, cache state, test repetitions, and raw results. Set numeric budgets only after baseline capture and agree them before implementation gates. A 60 fps target is appropriate on capable devices but must not be represented as a universal guarantee.

## 10. Release and rollback gates

A feature is not release-ready until:

- migration passes on fresh and real v3-derived fixtures;
- all legacy user data is preserved;
- backup/export recovery path is tested;
- sync compatibility is demonstrated or sync is safely gated;
- core reader/search/study works in airplane mode;
- resource update failure leaves the prior release intact;
- accessibility and small-screen checks pass;
- performance results meet agreed budgets on the device matrix;
- no critical crash, data-loss, or provenance defect remains.

Rollback must be defined per layer:
- UI/navigation: restore previous route implementation without touching data.
- Search/index: retain the prior query path until new index correctness is established.
- Resource pack: reactivate previous verified release.
- Database: use forward repair or verified backup restore; do not assume downgrading Room schema is safe.
- Sync: pause new writes or use versioned compatibility; do not delete remote data to recover.

**No implementation begins until the consolidated implementation plan and its approval gates are reviewed.**
