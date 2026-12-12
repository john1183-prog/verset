# Verset Design Readiness Review

**Status:** Design review complete; implementation not authorized  
**Recorded:** 2026-12-12  
**Branch:** `docs/workspace-ux-spec-v1`  
**Application baseline:** `main` at `47e3625709feb51ba87d03c729b50fd3baf676b1`

This review checks the current product, UX, identity, resource, personal-data, migration, and implementation documents for consistency and identifies what must happen before implementation. It is a documentation review, not evidence that the app builds, runs, migrates, or meets performance targets.

## 1. Repository state verified

At review time:

- Design branch exists: `docs/workspace-ux-spec-v1`.
- It is 10 commits ahead of `main` and 0 commits behind.
- The merge base and `main` baseline are `47e3625709feb51ba87d03c729b50fd3baf676b1`.
- The branch comparison reports exactly ten added files, all under `docs/product/`.
- No Kotlin, Gradle, Room schema, application asset, or runtime source file appears in the branch comparison.
- No merge, pull request, or change to `main` is part of this work.

These are repository comparison facts, not a local working-tree status report.

## 2. Documentation set

| Document | Responsibility | Review |
|---|---|---|
| `WORKSPACE_UX_SPEC.md` | Product goals, workspace, reader, Explore, search, Library, My Study, accessibility | Core direction is coherent |
| `EXISTING_FEATURE_MAPPING.md` | Existing feature inventory and preservation mapping | Required baseline reference |
| `SCREEN_FLOWS_AND_STATES.md` | Navigation, user flows, recovery and state transitions | Supports the workspace contract |
| `SCREEN_LAYOUT_SPEC.md` | Layout and interaction details | Consistent with phone-first/list-first direction |
| `PASSAGE_IDENTITY_AND_PROVENANCE.md` | Passage, edition, alignment, relationship and provenance identity | Correctly separates identity from display reference |
| `RESOURCE_PACK_SPEC.md` | Resource metadata, verification, installation and lifecycle | Trust and integrity are correctly distinguished |
| `PERSONAL_DATA_SESSION_BACKUP_SYNC.md` | Sessions, annotations, backup and optional sync | Preserves legacy semantics and isolates new records |
| `MIGRATION_AND_VERIFICATION_PLAN.md` | Room migration, tests, profiling, rollback and release gates | Strong data-preservation contract |
| `IMPLEMENTATION_PLAN.md` | Phased delivery order and exit criteria | Suitable as a proposed sequence |
| `OPEN_DECISIONS_AND_RISKS.md` | Owner decisions, empirical questions and risk register | Correctly blocks unsafe assumptions |

## 3. Cross-document consistency findings

The following agreements are consistent across the reviewed documents:

- Existing Android/Kotlin/Compose/Room application is upgraded, not replaced.
- KJV remains the only currently verified bundled Bible resource.
- Existing KJV numeric verse IDs remain legacy identifiers and require an explicit identity bridge.
- No verse-number equality is accepted as cross-translation alignment.
- Reading and installed-resource study remain offline-first.
- Explore is list-first; graph is optional and uses the same relationship records.
- Relationships require source/release/provenance and supporting evidence.
- AI-generated Scripture relationships, lexical claims, and interpretations are prohibited.
- Personal data is independent of removable resource packs.
- Migration must preserve legacy tags, notes, timestamps, IDs, snapshots and sync metadata.
- Destructive Room migration fallback is prohibited.
- Optional sync does not expand until versioning, tombstones, conflict handling and compatibility are demonstrated.
- Graph rendering and search-index changes require empirical comparison, not assumptions.
- Backup encryption and resource/source rights remain explicit gates.

The later session-restoration decision is represented as a choice between Continue and Start fresh. This supersedes the earlier shorthand label “Resume”; it does not mean automatic restoration without user choice.

## 4. Required corrections before implementation

These are documentation and planning clarifications, not reasons to redesign the product.

### 4.1 Separate design completion from Phase 0 completion

The design documents are sufficiently developed to prepare an implementation review. Phase 0 in the implementation plan is still outstanding. In particular, no real v3 database fixture, reproducible baseline build, or target-device benchmark has been demonstrated in this work.

Do not mark Phase 0 complete based on the static repository audit.

### 4.2 Freeze the migration input before schema design

The reported Room version 3 is a source-audit observation. Before any schema change, capture a real database created by the baseline app and verify its schema, representative data, SQLite version and checksum. Entity declarations alone are not a substitute for the actual database fixture.

### 4.3 Treat current KJV provenance as unresolved

The README's upstream repository reference is not an immutable source revision. Preserve the current bundled asset unchanged until the exact source revision, data transformation and applicable licensing/attribution terms are verified. Do not retroactively label the current asset with a specific edition or release without evidence.

### 4.4 Keep backup policy outside implementation discretion

Portable encryption affects recovery and privacy. Do not implement a user-facing portable backup format until the product owner has selected the recovery model after reviewing passphrase-based encryption, explicit plaintext export, and device-bound encryption. Internal test fixtures are not a user backup feature.

### 4.5 Define sync compatibility from observed payloads

Before modifying Firestore serialization or sync behaviour, capture actual document paths, field names, null/absence semantics and worker behaviour from the existing implementation. The proposed tombstone and versioning model must be tested against old-client/new-client combinations. Until then, retain the existing sync scope.

### 4.6 Make performance targets evidence-derived

The current documents correctly avoid fabricated numeric budgets. Phase 0 must capture baseline measurements first. Then propose numeric budgets with device, OS, build, dataset, cache state, repetitions and percentile definitions. The Tecno Spark 30C-class device is a required target, not the only test environment.

## 5. Implementation readiness

**Design direction:** sufficiently specified for a bounded implementation proposal.

**Implementation readiness:** not yet established.

The following prerequisites remain open:

- Reproducible baseline build and toolchain record.
- Real Room v3 database/schema snapshot and sanitized fixture.
- Protected repository-rule inspection, without modifying those rules.
- Baseline regression cases for current reader, search, KJV import, tags, notes, history, exports and sync.
- Baseline measurements on representative low-memory Android hardware.
- Exact KJV resource provenance/licensing review before changing its metadata or redistribution claims.

The first implementation proposal should be limited to the verification foundation and baseline-preservation work. It should not combine a schema redesign, workspace navigation rewrite, new resource catalogue, graph engine, and backup/sync changes into one large first delivery.

## 6. Recommended execution sequence after approval

1. **Phase 0 evidence capture:** reproduce baseline, capture v3 fixture, inventory behaviour and collect measurements.
2. **Phase 1 verification foundation:** add regression tests and schema export; keep production schema and runtime behaviour unchanged.
3. **Phase 2 passage identity:** implement the KJV identity bridge only after the fixture and source/identity contract are validated.
4. **Session and workspace shell:** migrate navigation while preserving access to all current features.
5. **Reader and search:** add continuous reading and global search with correctness/performance comparison.
6. **My Study preservation:** reorganize legacy records before introducing new record types.
7. **Resource and relationship data:** only after source, license, provenance and trust review.
8. **Optional graph:** only after the relationship list is complete and rendering is benchmarked.
9. **Backup/sync evolution and release hardening:** only after privacy, compatibility and recovery decisions are approved.

Each phase remains independently reviewable and must pass its documented exit criteria before dependent work proceeds.

## 7. Explicit boundary

This review does not authorize:

- Kotlin, Compose, Gradle, dependency or application asset changes;
- Room entity/schema/migration changes;
- Firestore payload or sync changes;
- backup/restore implementation;
- new Bible translations or reference datasets;
- graph renderer implementation;
- merging or pushing to `main`.

The next safe action is to prepare the Phase 0 evidence-capture checklist and verify repository baseline artefacts. Implementation remains blocked until the product owner explicitly approves a scoped implementation plan.
