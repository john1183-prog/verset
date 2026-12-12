# Verset Passage Identity and Provenance Architecture

**Status:** Proposed data contract; design only  
**Version:** 1.0  
**Recorded:** 2026-12-12  
**Branch:** `docs/workspace-ux-spec-v1`  
**Baseline repository commit:** `47e3625709feb51ba87d03c729b50fd3baf676b1`

This document defines the conceptual data identities required for multiple Bible editions, versification differences, word-level study, and traceable Scripture relationships. It does not implement or migrate the Room database.

## 1. Non-negotiable requirements

- Never treat a verse number as a globally universal identifier.
- Never silently equate two references that belong to different versification systems.
- Preserve the existing KJV verse IDs and all existing personal data during migration.
- Distinguish a Bible translation/edition from its source dataset and its specific release.
- Distinguish reference identity from text identity.
- Distinguish source-authored relationships from deterministic transformations and unsupported inference.
- Every displayed relationship must be traceable to a source record, resource release, and derivation method.
- Missing alignment or lexical data must remain explicitly unavailable.
- No AI-generated Scripture relationships, lexical claims, or interpretive claims.
- Do not ship a resource until its source, license, attribution, version, and package integrity requirements have been reviewed.

## 2. Current repository facts

The audited `main` branch currently contains:

- A single bundled KJV dataset in `kjv_books.json` and `kjv_verses.json`.
- A `Verse` Room entity with `bookIndex`, display book name, chapter, verse number, text, and a numeric ID calculated as `bookIndex * 1,000,000 + chapter * 1,000 + verse`.
- A `BookMeta` table whose order represents the current 66-book dataset.
- `VerseTagEntry` rows containing the legacy verse ID, copied reference/text fields, tag ID, and a note.
- Firestore sync that serializes the existing `VerseTagEntry` shape and uses its legacy ID and copied text.
- A search implementation using SQL `LIKE` clauses and a lazily built in-memory vocabulary for typo correction.
- No tracked Room schema export directory and no tracked unit/instrumentation test source tree in the inspected repository tree.
- No explicit translation/edition record, versification identifier, cross-translation alignment table, resource manifest, or relationship/provenance model.

The current README identifies aruljohn/Bible-kjv as the KJV JSON source but does not pin the exact upstream commit or release. The repository has no root application license file. The current dataset should therefore be identified as the exact bundled resource currently present, not assigned an unverified historical edition label.

## 3. Identity model: four separate concepts

### 3.1 Canonical book identity

Create a stable internal book key independent of display names, translation spellings, or order. A standard identifier such as OSIS book codes can be stored as an external mapping, but the internal key must remain stable if display labels change.

Examples of display aliases may include:
- Genesis / Gen
- Psalms / Psalm / Ps
- 1 John / I John / 1Jn

Aliases are lookup metadata, not identities.

Book order belongs to a canon/profile or edition configuration, not to the global book identity. The current 66-book order must not silently be treated as universal for all future resources.

### 3.2 Reference identity

A reference is an address in an explicitly named reference/versification system.

Conceptual fields:

- `reference_scheme_id`
- `book_key`
- `chapter_label`
- `start_verse_label`
- `end_verse_label` (optional)
- optional sub-verse/segment label where the source defines one

Reference labels should be stored in a form that can preserve source labels; do not assume every verse label is a simple integer.

A reference identity is not a claim that every Bible edition has the same verse boundaries. It is an address interpreted under a declared scheme.

### 3.3 Text identity

A text unit belongs to a specific Bible edition/resource release and has its own native reference address.

Conceptual fields:

- `text_unit_id`
- `edition_id`
- `resource_release_id`
- `reference_scheme_id`
- `book_key`
- native chapter and verse/segment labels
- text content
- source ordering/sequence
- optional paragraph/poetry formatting metadata

The same reference address in two editions is not the same text record. Text identity must include the edition/resource namespace.

For the initial model, verse is the primary display/search unit. The schema should not prevent later support for paragraph headings, section headings, poetry line breaks, or other explicitly sourced text segments.

### 3.4 Alignment identity

Cross-translation navigation requires an explicit mapping between source and target reference units.

A mapping must support:
- one-to-one exact alignment;
- one-to-many split alignment;
- many-to-one merged alignment;
- partial/overlapping alignment where the source data explicitly supports it;
- unavailable alignment.

Rows belonging to one many-to-many mapping should share a stable alignment-group identifier. Store the source, target, mapping classification, source release, and derivation/provenance.

Do not manufacture a one-to-one mapping by matching verse numbers. If a mapping is unavailable or ambiguous, preserve the current passage and explain that exact alignment is unavailable.

## 4. Proposed conceptual entities

These are logical contracts, not a demand to create one Room table per noun. Normalize only where it materially improves integrity, querying, updates, or provenance.

### 4.1 Book and canon metadata

**Book**
- Stable internal `book_key`.
- External standard identifiers/aliases.
- Display-name translations if later supported.

**CanonProfile**
- Stable profile ID and version.
- Ordered list of included books.
- Source and description.

This keeps book identity separate from the order or collection used by a particular Bible resource.

### 4.2 Bible edition and resource release

**BibleEdition**
- `edition_id`
- display name and abbreviation
- language identifier
- translation/edition identity as stated by its publisher/source
- publisher/source organization
- canon profile
- native reference scheme
- license identifier and license URL
- required attribution
- copyright/territorial notes where supplied by the rights holder

**ResourceRelease**
- `resource_release_id`
- parent edition/resource ID
- exact release/version
- upstream source URL and immutable source revision/tag
- retrieval date
- package format version
- source data version
- SHA-256 package checksum
- signature metadata when signed releases are supported
- changelog/release notes
- coverage and known limitations

A resource release is immutable after verification. A correction or update creates a new release.

### 4.3 Reference and text units

**ReferenceAnchor**
- scheme ID
- book key
- chapter and verse/segment labels
- optional span end
- normalized lookup key derived from the structured fields

**TextUnit**
- edition ID and resource release ID
- native reference anchor
- stable source/unit identifier
- text content
- display sequence
- optional formatting/paragraph metadata

Use database-generated primary keys or stable namespaced keys. Do not reuse the current integer KJV verse ID as a universal ID.

### 4.4 Passage alignment

**PassageAlignment**
- alignment group ID
- source text unit/reference
- target text unit/reference
- alignment classification
- source resource release
- method/derivation
- optional source locator and explanatory note

A group can contain multiple rows. The group expresses the mapping relationship; it does not assert that all aligned text is semantically identical.

### 4.5 Word occurrences and lexical resources

**WordOccurrence**
- text unit ID
- tokenization profile/version
- token ordinal
- character offsets into the exact stored text representation
- surface form
- punctuation/normalization metadata as needed

**LexicalEntry**
- namespaced lemma/entry ID
- language
- lexicon resource release
- source identifier (for example, a source-specific Strong's identifier where applicable)
- headword/transliteration/gloss fields exactly as licensed and supplied

**OccurrenceAlignment**
- word occurrence ID
- lexical entry ID
- alignment source and release
- alignment method
- one-to-many/many-to-one support where the source defines it

Do not infer a Greek/Hebrew lemma solely from an English surface word. English translation word alignment is translation-specific and may be missing, split, or ambiguous. A shared Strong's identifier is not, by itself, proof that two English words have identical meaning or theological significance.

## 5. Relationship and provenance contract

### 5.1 Relationship endpoint

Every relationship endpoint must resolve to an explicit reference anchor or a supported text/word/topic/entity record. It must not be a bare integer verse number.

### 5.2 Relationship record

Required conceptual fields:

- stable relationship ID;
- source endpoint;
- target endpoint;
- relationship type;
- directionality/symmetry as defined by the source;
- source resource ID and exact release/version;
- source record identifier or locator;
- derivation method;
- evidence/supporting references;
- any source-defined weight/vote count, with its meaning and scale;
- limitations or missing-data notes.

Do not invent confidence, strength, rank, or theological importance values. If a source supplies a vote count, display it as a vote count, not as confidence.

### 5.3 Initial relationship taxonomy

Keep relationship types distinct:

- `cross_reference`: source dataset explicitly associates two passages as references.
- `parallel_passage`: source identifies parallel accounts or passages.
- `quotation`: source identifies a quotation relationship.
- `allusion`: source identifies an allusion relationship.
- `shared_topic`: two passages are associated through a named/indexed topic.
- `shared_lemma`: a lexical dataset maps occurrences to the same source-defined lemma.
- `shared_entity`: both passages refer to the same indexed person/place/entity.
- `derived_alignment`: a deterministic mapping generated from explicit alignment records.

These labels describe the source record or deterministic derivation, not an assistant-generated interpretation. Do not collapse all of them into a generic “related verse” internally, even if the UI groups them for readability.

### 5.4 Provenance classes

Every relationship must be assigned one of these provenance classes:

1. **Source-authored:** the relationship is explicitly present in the cited dataset. “Source-authored” does not automatically mean peer-reviewed or authoritative; identify the actual source and its editorial process.
2. **Deterministically derived:** generated by a documented, reproducible transformation of identified source records. Record the algorithm/version and all input resource releases.
3. **Algorithmically inferred:** inferred from statistical or heuristic analysis. Not enabled for user-facing Scripture relationship claims in the initial product.
4. **AI-generated:** prohibited for Scripture relationships, lexical claims, and interpretive claims.

### 5.5 User-facing provenance

The relationship inspector must make available:
- relationship type;
- source/publisher;
- dataset name and version;
- source record or locator;
- provenance class;
- derivation method/version, if derived;
- supporting passage(s);
- source-defined evidence/weight, if present;
- limitations and alignment caveats.

A source can be imperfect. The UI must describe its provenance accurately rather than silently promoting every source association to an authoritative cross-reference.

## 6. Existing KJV identity and migration compatibility

### 6.1 Legacy ID preservation

Keep the existing ID formula and current values as legacy KJV identifiers during the migration. Do not reinterpret the numeric field or assign it to other translations.

Create an explicit legacy mapping from each existing KJV verse ID to the new KJV text-unit identity/reference anchor. Verify mapping coverage and uniqueness before migrating user data.

### 6.2 Saved verse/tag/note preservation

Existing `VerseTagEntry` rows include:
- legacy verse ID;
- book/chapter/verse labels;
- a copied verse-text snapshot;
- tag ID;
- note;
- timestamps and Firestore bookkeeping.

Migration must:
1. Preserve the original row and tag relationship.
2. Resolve its legacy KJV ID through the explicit mapping.
3. Attach it to the exact KJV edition/resource identity.
4. Preserve the copied text as a historical snapshot where needed.
5. Preserve note content, timestamps, tag IDs, remote IDs, and sync-dirty state.
6. Record unresolved rows for recovery; never discard them silently.

A note attached to an existing KJV verse must not be silently reattached to a different translation's same-numbered verse.

### 6.3 Firestore compatibility

The current Firestore sync serializes the existing entry model, including legacy verse ID and copied text. A future local schema migration must not silently change that wire shape.

Before changing sync:
- define an explicit sync payload version;
- retain legacy fields or provide a tested adapter;
- test pull/push across old and new app versions;
- define how unknown fields and deleted records are handled;
- test duplicate and conflict handling.

The current implementation uses timestamp-based last-write-wins and does not show a deletion-tombstone contract. Do not assume it can safely synchronize new multi-translation records or destructive changes without a separate sync design.

## 7. Source and license findings

### 7.1 Existing KJV dataset

The application README names [aruljohn/Bible-kjv](https://github.com/aruljohn/Bible-kjv) as the source of the bundled JSON. The upstream repository exposes an MIT license and names Arul John with a 2019 copyright notice: [upstream LICENSE](https://github.com/aruljohn/Bible-kjv/blob/master/LICENSE).

The current Verset README does not pin the upstream commit/release used to create the consolidated assets, and the bundled JSON does not carry per-record source metadata. The KJV text's public-domain status and the structured dataset's license are separate questions. Preserve the upstream dataset attribution and MIT notice; verify the exact source revision and applicable territorial rights before making broader legal claims.

### 7.2 STEPBible

The public [STEPBible-Data repository](https://github.com/STEPBible/STEPBible-Data) describes its data as CC BY 4.0 and requires attribution to STEP Bible. The repository also notes that data may be based on other licensed sources. Therefore, audit the exact dataset/file and its provenance notes before inclusion; do not infer that every file or embedded third-party component has identical rights solely from the repository-level summary.

### 7.3 OpenBible cross-references

OpenBible.info is a candidate source, not an approved dependency. Before inclusion, verify the official dataset terms, source record semantics, attribution requirements, release/version, and whether vote counts or community submissions are represented. Do not treat a popularity/vote count as scholarly confidence.

### 7.4 Resource approval gate

No translation, lexicon, cross-reference, topical index, or entity dataset is approved for bundling by this document. Each candidate needs a source-specific record containing:
- exact source and release;
- license text/version and attribution;
- copyright/territorial notes;
- redistribution/modification permissions;
- dataset coverage and limitations;
- schema and reference system;
- provenance/derivation semantics;
- verification owner/date.

If the license or rights status is ambiguous, exclude it from the distributable pack until resolved.

## 8. Resource package integrity

A future data-pack manifest should include:

- manifest schema version;
- resource ID and release ID;
- resource type;
- publisher/source and immutable source locator;
- license ID, URL, and attribution text;
- supported app/data schema versions;
- language, canon profile, and reference scheme where relevant;
- coverage and limitations;
- payload file names, sizes, and SHA-256 hashes;
- signature and trusted key identifier when publisher-signed manifests are available.

SHA-256 verifies that payload bytes match the manifest. It does not prove who published the manifest or whether the text is authentic. A digital signature can establish that a manifest was signed by a trusted key, but only if key distribution and rotation are managed safely.

Install/update flow should stage files, verify manifest and payload, validate schema and references, then atomically activate the new release. Keep the previous working release until activation succeeds. Interrupted installation must not damage the active resource or personal study data.

## 9. Required integrity invariants

- Every text unit references one known edition and resource release.
- Every reference uses a known reference scheme and book key.
- No duplicate native reference exists within the same edition/release unless the source explicitly defines segment distinctions.
- Every alignment endpoint exists.
- Alignment groups support declared cardinality and do not silently imply equivalence.
- Every relationship endpoint resolves.
- Every relationship references a known source release and provenance class.
- Every deterministic derivation records its algorithm/version and input releases.
- No user-facing relationship exists without provenance.
- Existing KJV legacy IDs map uniquely to the correct KJV text units.
- Existing tags, notes, snapshots, sync metadata, and timestamps survive migration.
- Missing data is represented explicitly, not filled with fabricated defaults.

## 10. Next work

1. Define the resource-pack lifecycle and manifest in a separate contract.
2. Define local session, personal-study, backup, and sync compatibility.
3. Define Room migration stages and a test matrix against the current v3 database.
4. Audit candidate source datasets individually before selecting the first non-KJV resource.
5. Produce a consolidated implementation plan for approval.

No Kotlin source, Room schema, Gradle dependency, bundled asset, or runtime behaviour is changed by this document.
