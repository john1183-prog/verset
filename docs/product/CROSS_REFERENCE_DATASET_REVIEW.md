# KJV cross-reference dataset review

**Decision:** Approved for implementation as an optional, user-initiated resource pack. The payload is not bundled in the APK. Once installed, its graph data is stored locally and works offline.

## Source and licence

- **Publisher/source:** CrossReferences.org, [bible-cross-references](https://github.com/CrossReferences-org/bible-cross-references).
- **Pinned revision:** `1235f5c20924b122b67569a0bc767dba301d4e8c`.
- **Data file:** `tsv/crossreferences_kjv.tsv`.
- **Underlying reference tradition:** Treasury of Scripture Knowledge (TSK)-derived, source-curated phrase-level associations.
- **Licence:** [Creative Commons Attribution 4.0 International](https://creativecommons.org/licenses/by/4.0/).
- **Attribution:** CrossReferences.org, Bible Cross-References dataset, derived from the Treasury of Scripture Knowledge (TSK). Licensed under CC BY 4.0. Adapted by VerseWeb.
- **Notice bundled with the app:** `app/src/main/assets/licenses/CROSSREFERENCES_CC_BY_4.0.txt`.
- **Pinned payload:** 4,867,940 bytes; SHA-256 `a967a8de779d80ce40dcc78d99119711c0eed994affce27fda58a189b8e28b16`; upstream Git blob SHA-1 `821cf715b0b6391d81ba7122ebbf06a091d8da38`.

The CC BY 4.0 grant applies to the cross-reference dataset and its licensed contributions. It does not settle rights in the underlying Authorized Version text. Those rights remain separate and territory-dependent. VerseWeb imports the cross-reference TSV and its 66-book abbreviation map only. It does not import the upstream repository's Bible text files or its other translation datasets.

## Empirical validation against the bundled KJV

The pinned source was checked against VerseWeb's bundled KJV corpus: 66 books, 1,189 chapters and 31,102 verses.

| Measure | Verified result |
|---|---:|
| Raw source rows | 63,677 |
| Unique source phrase rows | 63,676 |
| Unique source verses | 29,056 |
| Unique target reference groups | 75,565 |
| Directed edges after deduplication | 305,891 |
| Expanded target verse references | 595,046 |
| Graph nodes | 139,241 |
| Missing source verses | 0 |
| Invalid target verses | 0 |
| Exact duplicate source rows removed | 1 |
| Duplicate target groups removed within rows | 28 |

Phrase-anchor matching was evaluated using contiguous normalized word-token sequences, not substring matching:

- 62,306 source rows matched at least one contiguous token sequence.
- 1,371 source rows did not match a contiguous token sequence in the bundled KJV.
- 2,476 source rows had more than one occurrence of their phrase within the source verse.

These figures are data-quality diagnostics, not a claim that every association is semantically correct. The app does not assign inferred character offsets or highlight phrase labels automatically. Phrase labels remain source labels, including when they do not match the local KJV wording or occur more than once.

## Transformation and application behaviour

- Each source row becomes a `phrase_anchor` node tied to a stable KJV passage anchor.
- Each distinct target reference group becomes a `passage_reference` node.
- A directed `cross_reference` edge connects the phrase node to each target node.
- Exact duplicate source rows and duplicate target groups within a source row are removed.
- Target ranges retain their complete display label. Navigation opens at the first verse in the range; VerseWeb does not silently collapse the displayed reference to that first verse.
- The original source-to-target direction is preserved. VerseWeb does not infer reciprocal edges.
- Each edge points to a pack-level provenance record. The source node stores the upstream TSV line number, allowing the UI to open the exact source record.
- The UI exposes relationship type and direction, source, release revision, derivation method, limitations, attribution, licence and source-record link.
- No AI-generated Scripture relationships, interpretations or semantic claims are added.

## Integrity and installation controls

The manifest is bundled in the signed app and pins the immutable upstream commit, raw payload URL, byte length, SHA-256, Git blob SHA-1, licence, compatibility requirements and transformation counts. The downloader accepts only the pinned HTTPS raw-content host and verifies both hashes before database writes.

Installation is explicit and optional. The 4.9 MB payload is downloaded only when the user selects **Install offline pack**. The payload is not retained after installation; the imported graph remains in the local database.

The importer:

1. Requires the complete bundled KJV canon and all 31,102 passage anchors.
2. Validates every source and target reference against those anchors.
3. Writes to an inactive resource release in bounded batches.
4. Checks source-row, node, edge, deduplication and provenance counts.
5. Checks cross-release edge consistency and runs `PRAGMA foreign_key_check`.
6. Activates the release only after all checks pass.

A process interruption leaves an inactive staging release. A retry removes that incomplete release and rebuilds it. A previously active release remains active until a replacement passes validation. Personal study records are stored separately from resource-owned graph rows.

CI checks out the exact upstream revision, verifies the manifest and payload hashes, validates every source and target against the local KJV, and runs an emulator import test that checks graph counts, provenance, a known Genesis 1:1 reference, and foreign-key integrity. The emulator test also records import duration and database page usage. Physical-device performance remains unverified.

## Known limitations and release gates

- The source's curation is not a guarantee of scholarly consensus or an authoritative interpretation.
- Phrase labels are not guaranteed to match a unique text span in the installed KJV. No automatic phrase highlighting is permitted from these labels alone.
- Target ranges open at their first verse. Full range navigation and range-aware visual presentation can be added later without changing the stored source label.
- The pack is KJV-specific. It must not be silently reused for another translation or versification scheme.
- The source repository does not provide a separate publisher signature for this payload. The current trust model is limited to the manifest shipped in the signed app, the immutable source commit and both payload hashes. Arbitrary user-supplied or remote packs require a separate signature-verification design.
- Physical performance, battery use, storage impact and thermal behaviour on the Tecno Spark 30C remain unverified release gates.
- The Authorized Version rights review remains separate from this dataset's CC BY 4.0 licence review.

This resource is therefore suitable as an optional, transparently attributed KJV study aid, not as a source of automatic interpretation or a substitute for Scripture text.
