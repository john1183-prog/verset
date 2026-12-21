# Verset Database Architecture v2

**Status:** Implemented architecture baseline on `main`; ongoing verification and extension  
**Original design date:** 2026-12-13  
**Promoted from:** `redesign/database-v2`  
**Verified implementation head:** `fb7a9e191e3211a1803e1549d5116a5a6f412311`  
**Promotion merge:** `48d7a52dd8cc45fa544ff964c000d0df1d6fb632`

This replaces the current Room v3 data model. It is a clean-start redesign, not an in-place extension of the old schema. The user has explicitly accepted losing existing local notes, tags, and history. No v3-to-v2 personal-data migration is required.

## 1. Why the existing model is being retired

The current schema has five tables: `verses`, `books`, `tags`, `verse_tag_entries`, and `reading_history`.

The important structural problems are:

- A KJV verse row is treated as the universal unit of Scripture identity.
- The numeric verse ID encodes book/chapter/verse and is therefore tied to one numbering model.
- `VerseTagEntry` combines a tag assignment, a personal note, copied Scripture text, reference metadata, and Firestore sync state.
- A note cannot exist independently of a tag assignment, and one note cannot naturally annotate several targets.
- Scripture content, resource provenance, and mutable personal data have no domain boundary.
- Search performs leading-wildcard `LIKE` queries. Typo correction loads all verse texts and builds a vocabulary in memory.
- Reading history stores one mutable row per book, not a useful history of study activity.
- Firestore sync serializes the local Room entity directly, uses local numeric IDs, and has no deletion tombstone protocol. It is not a safe wire contract for the next schema.

Adding more columns to those tables would preserve the wrong ownership and identity model.

## 2. Database strategy

Retain **Kotlin + Room + SQLite**. Replace the schema and repository contracts.

Use one local relational database initially, with two clearly separated domains:

1. **Resource/content domain:** immutable, versioned Scripture and study datasets, their references, and their provenance.
2. **Personal/workspace domain:** notes, tags, bookmarks, highlights, collections, reading positions, sessions, and user-created relationships.

The domains share a database file for simple Room transactions and indexed joins, but personal records do not use resource-row primary keys as their durable identity. Resource release activation/removal must never cascade into personal notes.

A separate SQLite file per resource pack remains a measured future option, not an assumption. Split storage only if install/update size, query latency, memory, or removal benchmarks justify the extra query and lifecycle complexity.

## 3. Identity rules

### 3.1 Resource and edition identity

- `resource_id` identifies a logical dataset and remains stable across releases.
- `release_id` identifies one immutable version of that dataset.
- `edition_id` identifies a Bible edition independently of its release.
- Each edition declares its own `reference_scheme_id` and canon profile.
- A version update creates a new release. It does not overwrite old rows in place.

The current bundled KJV should receive an app-defined resource and release identity based on the exact asset bytes. Do not assign an unverified publisher edition, source revision, or versification authority.

### 3.2 Book identity

A book has a stable internal `book_key`; its display name, aliases, and order do not define its identity.

Book order belongs to a canon profile. The existing 66-book order becomes one explicit profile, not a global assumption.

### 3.3 Passage identity

A passage anchor is an address within an edition and an explicitly declared reference scheme.

Its stable key is derived from structured fields:

- edition ID;
- reference scheme ID;
- book key;
- chapter label;
- start verse/segment label;
- optional end label and sub-verse segment.

Do not use the old numeric formula as a global identifier. Do not equate two editions merely because their displayed verse numbers match.

### 3.4 Text identity

A text unit is content supplied by a particular resource release and attached to a passage anchor. Its identity is namespaced by resource release.

A passage anchor can outlive a resource release; a text unit cannot. This allows saved study references to remain intelligible when a pack is updated or removed.

Verse is the initial display/search unit. The schema must not prevent later support for paragraph, heading, poetry-line, or other source-defined units.

## 4. Logical schema

Names below describe logical tables and constraints. Kotlin entity names may use project conventions.

### Resource and Scripture tables

| Table | Responsibility | Important constraints |
|---|---|---|
| `resource` | Logical dataset identity, type, publisher/source, license and attribution metadata | Stable unique `resource_id` |
| `resource_release` | Immutable release metadata, source revision, package/schema version, checksum, install/verification state | Unique `release_id`; unique resource + version |
| `bible_edition` | Bible edition identity, language, abbreviation, publisher and declared reference scheme | Unique `edition_id`; belongs to a resource |
| `reference_scheme` | Explicit versification/reference-label system | Stable unique scheme ID |
| `book` | Stable canonical book identity | Unique `book_key` |
| `book_alias` | Search/display aliases for a book | Alias is not an identity |
| `canon_profile` | Named/versioned collection of books | Unique profile ID |
| `canon_profile_book` | Ordered membership of a book in a canon profile | Unique profile + book; unique position within profile |
| `passage_anchor` | Stable edition/reference address independent of a text release | Unique structured address within edition + scheme |
| `text_unit` | Release-specific text and display ordering | FK to release and passage anchor; unique source/unit key within release |

### Search tables

| Table | Responsibility |
|---|---|
| `text_unit_fts` | Room-managed external-content FTS4 index over searchable text |
| `surface_term` | Distinct normalized surface words and observed frequencies for bounded typo suggestions |

Search must be token-based, parameterized, paginated, and scoped to installed/active resources. FTS4 is the initial candidate because Room supports its external-content mode and maintains the synchronization triggers. Search correctness and query plans still require tests on the minimum supported Android API and the target device. Do not claim a speedup until benchmarked.

Remove the current all-verse-text vocabulary load. Typo correction should query a bounded indexed candidate set from `surface_term`, then apply edit distance only to those candidates. It must never scan every verse string into memory.

### Provenance and relationship tables

| Table | Responsibility |
|---|---|
| `provenance_source` | Publisher/project identity and source URL |
| `provenance_record` | Exact source release, record locator, provenance class and derivation details |
| `resource_node` | Namespaced passage/topic/person/place/event node exposed by a resource |
| `relationship_edge` | Typed directed or symmetric relation between two resource nodes |
| `relationship_evidence` | Supporting source records/passages for a relationship |
| `passage_alignment_group` | One explicit alignment operation/group |
| `passage_alignment_member` | Multiple source/target passage members, supporting split and merge alignments |

Relationship types remain distinct: cross-reference, parallel passage, quotation, allusion, shared topic, shared lemma, shared entity, and deterministic alignment. Every edge requires a source release, source record, provenance class, and derivation metadata where applicable. No user-facing edge may be algorithmically inferred or AI-generated.

Lexical occurrence/alignment tables should be introduced with the first approved lexical dataset, not populated with invented or guessed mappings. The logical identity contract must support translation-specific word occurrences and one-to-many alignment, but absence of a source means absence of lexical claims.

### Personal/workspace tables

| Table | Responsibility | Important constraints |
|---|---|---|
| `study_target` | Stable local target locator and display snapshot for passage/word/topic/entity/relationship targets | Unique stable `target_key`; not FK-cascaded by resource removal |
| `study_note` | Independent user-authored note | UUID identity; multiple notes per target allowed |
| `note_target` | Many-to-many note-to-target links | Unique note + target |
| `tag` | User-defined label, normalized name, color and timestamps | Unique normalized name |
| `tag_assignment` | Many-to-many target/tag classification | Unique target + tag; contains no note body |
| `bookmark` | Saved target and optional user label | Stable target FK |
| `highlight` | Selected text, anchor offsets/selection metadata, color/style and source snapshot | Anchored to a stable study target |
| `collection` | User-created named collection | UUID identity |
| `collection_item` | Ordered collection membership | Unique collection + target; explicit order |
| `reading_event` | Bounded reading/study history events | Indexed by timestamp and target |
| `reading_position` | Last known position per active edition/session | One row per declared scope |
| `study_session` | Named/saved or active study session | Session state is not the same thing as history |
| `session_target` | Ordered passages/resources included in a session | Unique session + target + role/order rules |
| `personal_relationship` | Explicit user-created connection between study targets | No inferred edges |

A `study_target` stores a stable locator and a minimal display/reference snapshot. It must not depend on a text-unit row ID. If its source pack is removed, it remains as an unresolved but intelligible personal reference. A future resource installation can resolve it again.

Notes, tags, bookmarks, and highlights are separate entities. Tagging a passage does not create a note. Deleting a tag assignment does not delete its note. A note can be linked to multiple targets. User-created relationships are stored separately from source-authored resource relationships.

## 5. Key integrity and lifecycle rules

- Foreign keys are enabled and indexed on child columns.
- Resource release rows are immutable after verification.
- New resource release content is staged and validated before activation.
- The active release pointer changes only after the release is complete and queryable.
- Removing a release deletes only release-owned content and indexes.
- No resource deletion cascades into `study_target`, notes, bookmarks, highlights, tags, collections, or sessions.
- All personal entities use stable UUIDs in addition to any local integer row IDs needed for SQLite joins.
- Personal record deletion uses tombstones when sync is introduced.
- Resource-provided provenance is mandatory for resource relationships.
- Missing alignments remain unavailable; no same-numbered-verse fallback is allowed.

## 6. Search behaviour

Replace `LIKE '%word%'` with FTS-backed token search.

Initial behaviour:
- Multiple unquoted terms use AND semantics.
- Quoted input searches a phrase.
- Reference parsing remains a separate route and is not sent to FTS.
- Book/resource filters are applied in SQL.
- Results use deterministic order and bounded pagination.
- Total count is computed separately only when the UI needs it.
- Typo suggestions are advisory and never silently alter the query.
- UI identifies which installed resources were searched.

A fixed KJV search corpus must cover punctuation, apostrophes, case, common words, short words, multi-term AND, exact phrases, partial tokens, and reference-like input. Search semantics may change from substring matching; document and test the new behaviour rather than silently presenting it as equivalent.

## 7. Bootstrap and clean-start policy

Use a new database filename and a new Room schema starting at version 1. Do not use `fallbackToDestructiveMigration()`.

- Do not run the v3 migrations.
- Do not import v3 personal records.
- Do not use the legacy `bible_loaded` preference as the authority for the new database.
- KJV installation state is derived from a committed resource-release record and verified content count/checksum.
- Stream the bundled JSON asset; do not parse the complete 6.2 MB file into a `JSONArray`.
- Insert resource metadata, books, passage anchors, text units, FTS and term indexes as one consistent installation transaction or through an explicit staged/activation process.
- An interrupted install must leave no release marked active.
- Keep the old database file untouched during initial v2 verification. Cleanup is a separate housekeeping decision, not part of bootstrap.

The acceptance of data loss means there is no legacy personal-data migration. It does not mean that first launch may expose a half-imported Bible or that the new database may silently discard new user records.

## 8. Legacy sync policy

Disable the existing Firestore auto-sync, foreground sync, and old entity serialization for the v2 database.

Reasons:
- local numeric IDs are not cross-device identities;
- tags and entries are serialized as Room entities;
- remote entries are not independently versioned;
- deletions have no tombstone contract;
- timestamp-only conflict resolution is insufficient for the redesigned records.

Do not pull old Firestore documents into the new schema. Reintroduce sync only with a versioned DTO protocol using stable UUIDs, explicit tombstones, account ownership, deterministic conflict rules, retry/idempotency tests, and old-client compatibility policy. Reading and study creation must remain offline without sign-in.

## 9. Verification gates

### Schema and integrity
- Fresh database opens with foreign keys enabled.
- All declared unique constraints and indexes are present.
- No resource release can be active before successful validation.
- Deleting a resource release leaves all personal records intact.
- Stable passage keys are deterministic and do not depend on row insertion order.
- Same-numbered references in different editions remain distinct.
- Split/merged alignments can be represented without false one-to-one mappings.
- Every relationship resolves to known endpoints and provenance.

### KJV bootstrap
- Book count and order match the bundled asset.
- Imported text-unit count equals the source record count.
- No duplicate native reference within the KJV release.
- First/last records and a representative sample match source bytes/text.
- Repeated installation is idempotent.
- Process interruption cannot mark an incomplete release active.
- Peak memory and elapsed import time are measured on a budget device.

### Search
- Fixed-corpus correctness tests pass.
- FTS triggers keep the index synchronized for insert/update/delete.
- Query plan uses the FTS index.
- Search is paginated and does not load the full corpus.
- Latency, memory and index size are measured on Android API 24 and the current Android 14 target device where available.

### Personal data
- A note can attach to multiple targets.
- A target can have multiple notes.
- Tags remain independent from notes.
- Removing a tag assignment does not delete the note.
- Collection ordering is stable.
- Session restore does not depend on reading-history rows.
- Resource removal does not erase personal data.

### Release
- Debug APK compiles.
- Unit and Room instrumented tests run in CI.
- Physical-device regression follows once installation is available.
- No performance claim is made until actual measurements exist.

## 10. Explicit non-goals for the first implementation

- No additional Bible translation until its exact dataset license, source revision and attribution are reviewed.
- No fabricated word alignment, lexical mappings, cross-references or topic/entity links.
- No AI-generated relationships or interpretation.
- No Firebase sync migration in the same change as the database redesign.
- No separate database file per pack until benchmarking justifies it.
- No graph renderer work as part of the database layer.

## 11. Implementation order

1. Implement v2 entities, Room database, schema export and integrity constraints.
2. Implement streaming KJV resource installation and FTS indexing.
3. Implement repository adapters for the current reader/tag UI.
4. Normalize notes, tags, bookmarks, history and sessions behind repository APIs.
5. Disable legacy sync paths and remove misleading backup claims until the new protocol exists.
6. Add schema/search/installation/personal-data tests and wire them into CI.
7. Build and inspect the APK; then run on-device tests when device installation is available.

This architecture supersedes the v3-preservation assumption in earlier design documents. It is now the active implementation on `main`. This document remains the architectural contract; listed future capabilities and verification requirements must not be mistaken for already implemented or empirically measured features.
