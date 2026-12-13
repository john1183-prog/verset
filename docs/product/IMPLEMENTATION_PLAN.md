> **Current implementation decision:** The product owner approved a clean-start Room v2 redesign and accepted loss of old v3 local data. V3 migration fixtures and old-record migration are not delivery gates. New v2 data still requires integrity, offline persistence and tested backup/restore. Implementation is isolated on [redesign/database-v2](https://github.com/john1183-prog/verset/tree/redesign/database-v2); no merge into main is authorized.

# Verset Consolidated Implementation Plan

**Status:** Implementation underway on isolated branch `redesign/database-v2`; workspace UI migration pending  
**Version:** 1.1  
**Recorded:** 2026-12-12, updated 2026-12-13  
**Design branch:** `docs/workspace-ux-spec-v1`  
**Application baseline:** `main` at `47e3625709feb51ba87d03c729b50fd3baf676b1`

This document consolidates the product, UX, data, resource, personal-data, migration, and verification contracts into an ordered delivery plan. It is intended for review and approval before any application code, dependencies, database schema, or runtime behaviour are changed.

## 1. Delivery principles

- Upgrade the existing Kotlin/Compose/Room app. Do not rewrite it.
- Preserve offline KJV reading and existing personal data throughout the work.
- Deliver a usable reader and study workspace before advanced graph or lexical features.
- Keep the app useful when optional resource packs, network access, sync, or graph rendering are unavailable.
- Do not expose a Scripture relationship unless its source and provenance are traceable.
- No AI-generated Scripture relationships, lexical claims, or interpretive claims.
- Prefer small, reversible changes with tests and measured benefit.
- Do not add dependencies or low-level rendering technology without evidence.
- Every phase has an exit gate. A failed gate blocks dependent phases.

## 2. Dependency order

```text
Repository baseline + v3 database fixture
                 |
                 v
       Test and verification foundation
                 |
                 v
      Passage identity + KJV bridge
                 |
       +---------+----------+
       |                    |
       v                    v
  Session model       Resource manifest
       |                    |
       v                    v
  Workspace shell     Verified KJV/resource
       |               registration and packs
       v                    |
 Reader + global search     |
       |                    |
       +---------+----------+
                 |
                 v
       My Study preservation
                 |
                 v
       Relationship data model
                 |
                 v
      Explore list + inspector
                 |
                 v
       Optional graph renderer
                 |
                 v
      Backup/restore and sync evolution
```

This is a dependency map, not a mandate to run every stream serially. Work may proceed in parallel only where contracts and test fixtures are stable.

## 3. Phase 0: Baseline and evidence capture

**Purpose:** establish exactly what exists before changing it.

The reproducible task list, safety boundaries, suggested commands, fixture requirements, regression inventory, performance capture and exit gate are specified in `PHASE_0_EVIDENCE_CAPTURE.md`. Use that checklist as the execution record for this phase.

Work:
- Confirm branch/commit and inspect protected repository rules.
- Reproduce the baseline debug build and record toolchain.
- Capture Room v3 schema from a real baseline-created database.
- Create sanitized v3 fixture with representative tags, notes, history, and sync metadata.
- Inventory current routes, preferences, reader interactions, search behaviour, and import lifecycle.
- Add a repeatable manual/device test checklist.
- Capture baseline startup, import, search, chapter reading, memory, and idle-screen behaviour.

Exit criteria:
- Reproducible baseline build.
- Versioned schema snapshot and v3 fixture.
- Baseline behaviour documented with observed facts separated from assumptions.
- No app behaviour changed.

Rollback: none required; this phase is read-only apart from tests/fixtures/docs.

## 4. Phase 1: Verification foundation

**Purpose:** make future changes falsifiable.

Work:
- Establish unit and instrumentation test source sets.
- Add tests for reference parsing, current search, KJV loading, and repository operations.
- Add Room schema export to version control.
- Add migration test infrastructure using the v3 fixture.
- Extend CI to run unit tests and build; add migration tests when stable.
- Define performance measurement procedure and device matrix.

Exit criteria:
- Tests run locally and in CI.
- Existing behaviour has regression coverage for critical paths.
- A failing migration test blocks CI.
- No production schema or user-facing behaviour changed.

Rollback: test/CI changes can be reverted independently without affecting app data.

## 5. Phase 2: Passage identity foundation

**Purpose:** introduce translation-aware identity without breaking KJV.

Work:
- Define stable book keys, reference schemes, Bible edition/release identities, text-unit identities, and mapping contracts.
- Add deterministic legacy KJV ID mapping.
- Validate full KJV coverage and uniqueness.
- Preserve old APIs/fields temporarily where needed.
- Add explicit source/release/license metadata for the existing bundled KJV only after the exact upstream revision and applicable data/license terms are verified.
- Do not add another translation or lexical dataset in this phase.

Exit criteria:
- Every legacy KJV verse resolves to exactly one expected new identity.
- Existing tag entries and notes still resolve.
- No verse-number-only cross-edition mapping.
- Migration tests pass against v3 fixture.
- KJV reader/search results remain equivalent.

Rollback: retain legacy identity reads and a versioned forward repair path. Do not drop legacy IDs.

## 6. Phase 3: Session and workspace shell

**Purpose:** implement the agreed navigation and restore model while retaining current feature access.

Work:
- Introduce Explore / Read / Library / My Study bottom destinations.
- Move Settings to a global settings action, not a primary tab.
- Move useful Home content such as Recently Read and Verse of the Day into appropriate contextual surfaces.
- Add global full-screen search entry from every destination.
- Implement Continue previous session / Start fresh choice.
- Define stable back-stack and workspace-context behaviour.
- Preserve theme and reader typography preferences.
- Remove global keep-screen-on behaviour only after confirming intent and adding any narrowly scoped reader setting required by the product.

Exit criteria:
- No existing reader, saved-verse, tag, note, history, export, or settings function becomes inaccessible.
- Navigation/back behaviour passes documented flows.
- Process recreation restores the last valid session or safely falls back.
- Start fresh does not delete personal data.
- Small-screen and accessibility checks pass.

Rollback: feature-flag or revert the shell/navigation layer while preserving database state.

## 7. Phase 4: Reader and search

**Purpose:** make the reader the stable core of the connected workspace.

Work:
- Preserve chapter reading mode and current KJV text.
- Add continuous reading using bounded/lazy chapter loading.
- Add translation selector infrastructure, but show only installed and verified editions.
- Extract global search from reader-local ownership.
- Preserve reference lookup and current search semantics.
- Benchmark LIKE against FTS5 or another candidate using the fixed corpus.
- Add search pagination and bounded typo correction only if correctness and performance tests justify it.
- Preserve origin context when opening a search result.

Exit criteria:
- Chapter and continuous modes work offline.
- Search works from every destination and returns stable, correct results.
- Search performance and memory are measured on target devices.
- Translation switching uses explicit mapping or reports unavailable mapping.
- No unsupported translation appears as selectable.

Rollback: retain the old reader/search route and query implementation until new behaviour passes acceptance.

## 8. Phase 5: My Study and personal-data integrity

**Purpose:** improve organization without losing legacy semantics.

Work:
- Reorganize existing tags, saved verses, and tag-specific notes into My Study.
- Add bookmarks/highlights/general notes only after identity and migration rules are finalized.
- Add saved sessions and collections after core records are stable.
- Define history retention and clearing behaviour.
- Implement versioned backup/export only after the encryption decision is approved.
- Implement merge restore with staging, validation, conflict preservation, and rollback.
- Keep sync scope unchanged until versioning, tombstones, conflict handling, and old-client compatibility are proven.

Exit criteria:
- Legacy records remain intact and discoverable.
- New personal records survive process death and offline use.
- Backup validates and restores on a clean test install.
- Conflicts do not silently overwrite user content.
- Sync cannot delete or corrupt records through incompatible payloads.

Rollback: new record types can be hidden while retaining stored records. Never perform destructive restore as a rollback shortcut.

## 9. Phase 6: Resource library and packs

**Purpose:** manage optional Bible editions and reference datasets safely.

Work:
- Implement resource catalogue and installed-resource inventory.
- Define manifest validation, integrity checks, version compatibility, install staging, activation, update, rollback, and removal.
- Ensure user records survive resource removal through stable references and text snapshots.
- Verify each candidate dataset's publisher/source, immutable revision, license, attribution, coverage, and provenance before inclusion.
- Start with the existing KJV as a registered local resource.
- Add additional translations, dictionaries, lexical datasets, or topical indexes only after individual review.

Exit criteria:
- Invalid, truncated, unsupported, or tampered packages are rejected.
- Failed update leaves the previous release active.
- Offline reader remains functional.
- Storage and installation memory use meet measured budgets.
- No unverified source/license is bundled or advertised.

Rollback: deactivate the new pack and reactivate the previous verified release.

## 10. Phase 7: Relationship engine and Explore

**Purpose:** introduce traceable Scripture connections before visual graph complexity.

Work:
- Define relationship taxonomy and source/provenance schema.
- Add source-authored cross-reference datasets only after licensing and coverage review.
- Add deterministic lexical relationships only when verified lemma/word alignment data exists.
- Distinguish direct cross-reference, quotation, allusion, parallel passage, shared topic, shared entity, and shared lemma.
- Build bounded relationship queries and a list-first Explore UI.
- Build the expandable inspector with source, version, derivation, and supporting evidence.
- Provide clear empty/unavailable states when no verified relationship data exists.

Exit criteria:
- Every displayed edge has complete provenance.
- Relationship classes are not conflated.
- Shared lemma is not presented as shared meaning.
- No AI-generated or unsupported inferred claims appear.
- List view remains complete and usable without graph rendering.

Rollback: disable the relationship resource or Explore relationship surface without affecting Bible reading.

## 11. Phase 8: Optional graph visualization

**Purpose:** visualize the same relationship data, not invent a second interpretation layer.

Work:
- Prototype bounded deterministic 2D rendering using Compose drawing.
- Keep stable node positions where possible.
- Add pan, zoom, selection, explicit neighbourhood expansion, filters, and list fallback.
- Render on demand and avoid continuous idle animation.
- Profile before considering OpenGL ES or another renderer.

Exit criteria:
- Graph and list show the same relationships.
- Graph interaction meets agreed frame-time/touch-latency budgets on target devices.
- Memory, battery, and thermal behaviour remain acceptable.
- TalkBack and list alternatives provide equivalent access.
- If graph performance is inadequate, ship list-first without graph rather than compromising core usability.

Rollback: hide graph mode; list-based Explore remains fully functional.

## 12. Phase 9: Release hardening

Work:
- Complete regression, migration, backup, sync, resource, offline, accessibility, and device-matrix tests.
- Verify Android backup inclusion/exclusion and restore behaviour.
- Verify permissions, network failure, low storage, corrupt resources, process death, and interrupted operations.
- Review data provenance and attribution in the actual UI.
- Review performance results and unresolved defects.
- Prepare release notes, recovery instructions, and rollback procedure.

Exit criteria:
- No unresolved critical data-loss, security, Scripture accuracy, or provenance defects.
- All release gates in `MIGRATION_AND_VERIFICATION_PLAN.md` pass.
- Device-specific performance claims match recorded measurements.
- User data recovery path is demonstrated.

## 13. Decisions that block specific phases

| Decision | Blocks | Safe interim default |
|---|---|---|
| Exact KJV source revision and dataset rights | KJV resource metadata redistribution claims | Keep current bundled asset unchanged; do not claim unverified provenance |
| First additional Bible edition and license | Multi-translation release | KJV only |
| First cross-reference dataset and license | Relationship content release | Empty relationship state; no fabricated edges |
| Lexical/word-alignment dataset and rights | Word-level lexical connections | Show only text selection/inspection supported by installed verified data |
| Portable backup encryption policy | User-facing backup release | Do not export private notes silently in plaintext |
| Expanded sync scope and conflict model | Sync of new record types | Existing sync scope only; no new synchronized record types |
| Resource signing/trust model | Public downloadable pack catalogue | Local bundled resources only; no untrusted remote install |
| Destructive replace-restore | Replace restore | Merge restore only |

Routine implementation details not listed here may be resolved by the engineering owner when they do not change product scope, privacy, licensing, data-loss risk, or user-visible semantics.

## 14. Explicit approval boundary

The current work authorizes documentation and design preparation only.

Before implementation, present:
- this phased plan;
- the migration/verification contract;
- the exact v3 schema and fixture plan;
- the first implementation phase scope;
- expected files and dependencies to change;
- measurable acceptance tests;
- rollback strategy;
- any material decisions requiring product-owner input.

No Kotlin/Compose source, Gradle dependencies, Room schema, runtime behaviour, remote data, or production sync behaviour may be changed until the product owner explicitly approves implementation.

No merge or push to `main` is implied by approval to continue documentation.
