# Original-language resource source audit

**Status:** source candidate reviewed; no lexical pack is approved for installation yet.  
**Review date:** 2026-12-15  
**Candidate source:** [STEPBible Data](https://github.com/STEPBible/STEPBible-Data)  
**Pinned revision reviewed:** `5de0a47f35f0fc13dfe1430d104e5db8a4285f9c` (2026-11-02)  
**Published data licence:** CC BY 4.0, subject to the dataset-specific notices below.

This audit records what the repository actually supplies and, just as importantly, what it does not establish. It is not approval to import every file in the upstream repository.

## Candidate datasets

The following byte sizes and Git blob IDs were read from the upstream Git tree at the pinned commit. They are source identities, not SHA-256 payload checksums.

| Dataset | Upstream file | Bytes | Git blob |
|---|---|---:|---|
| Greek brief lexicon (TBESG) | `Lexicons/TBESG - Translators Brief lexicon of Extended Strongs for Greek - STEPBible.org CC BY.txt` | 4,736,983 | `d61029c1f7aaaa629d272aa4bc2ba14678ede0de` |
| Greek morphology codes (TEGMC) | `Morphology codes/TEGMC - Translators Expansion of Greek Morphhology Codes - STEPBible.org CC BY.txt` | 467,126 | `bd97fa1a9815fb2e75082c3e2b39b7ee6b8c0f78` |
| Hebrew morphology codes (TEHMC) | `Morphology codes/TEHMC - Translators Expansion of Hebrew Morphology Codes - STEPBible.org CC BY.txt` | 394,651 | `12ef4a8ff1763f9f67256d0b7212f9078d70e8e1` |
| Hebrew brief lexicon (TBESH) | `Lexicons/TBESH - Translators Brief lexicon of Extended Strongs for Hebrew - STEPBible.org CC BY.txt` | 3,288,115 | `df4dabb25973ed2df6fbdae0345b8cb446711e2f` |

The three candidate Greek/morphology files total 5,598,760 bytes before packaging. This is a plausible optional download, not something to bundle in the base APK without measuring compressed size, install time, database growth and query latency on low-memory devices.

## Rights and attribution findings

The upstream README identifies the repository's data as CC BY 4.0 and asks projects to credit **STEP Bible**, link to STEPBible.org, and record changes. Preserve the upstream attribution and licence notice in any derived resource pack and record every transformation.

**TBESH is excluded from implementation pending rights clarification.** Its own file header says the brief lexicon's `Meaning` field is based on the Abridged BDB by Online Bible / Larry Pierce and explicitly says permission should be obtained from Online Bible before those definitions are used in a project. The repository-wide CC BY statement does not remove this file-specific third-party warning. Do not import or display that `Meaning` field unless permission and scope are documented. Do not assume that the `Gloss` field and the `Meaning` field have the same provenance.

TBESG's file header describes the brief definitions as based on Abbott-Smith, with some entries supplied from Middle Liddell or STEPBible scholars. The file itself carries the STEPBible CC BY 4.0 attribution instructions. Before release, preserve its complete notice, record this mixed editorial provenance, and inspect any embedded third-party notices or restrictions during the full source review. Do not silently re-label every individual definition as original VerseWeb scholarship.

Source documents:
- [STEPBible Data README and licence summary](https://github.com/STEPBible/STEPBible-Data/blob/5de0a47f35f0fc13dfe1430d104e5db8a4285f9c/README.md)
- [TBESH source file and its dataset-specific warning](https://github.com/STEPBible/STEPBible-Data/blob/5de0a47f35f0fc13dfe1430d104e5db8a4285f9c/Lexicons/TBESH%20-%20Translators%20Brief%20lexicon%20of%20Extended%20Strongs%20for%20Hebrew%20-%20STEPBible.org%20CC%20BY.txt)
- [TBESG source file and field descriptions](https://github.com/STEPBible/STEPBible-Data/blob/5de0a47f35f0fc13dfe1430d104e5db8a4285f9c/Lexicons/TBESG%20-%20Translators%20Brief%20lexicon%20of%20Extended%20Strongs%20for%20Greek%20-%20STEPBible.org%20CC%20BY.txt)

## What the data can and cannot support

### Greek lexicon

TBESG exposes extended, disambiguated and unified Strong-number fields, Greek headwords, transliteration, a compact morphology label, a gloss and a longer definition field. The source describes its number system as backward-compatible with original Strong numbers while also containing additional identifiers for variants and other Greek material.

That supports a separately searchable Greek lexical reference keyed by the source's identifiers and headwords. It does **not** prove that an arbitrary English word printed in the KJV maps to one particular Greek entry.

### Hebrew lexicon

TBESH has analogous identifier and headword fields, but its definition field has the rights warning above. Do not include its definitions by default. A separate future rights review may assess whether specific independently licensed fields can be used, but no such approval is implied here.

### Tagged original-language texts

The upstream repository also publishes TAHOT Hebrew and TAGNT Greek tagged-text datasets. At the pinned tree, the four TAHOT files total 70,209,073 bytes and the two TAGNT files total 30,127,331 bytes. The README describes TAHOT as based on the Leningrad Codex / Westminster / Open Scriptures work, with Hebrew morphology and semantic tags. TAGNT contains Greek text from a range of Greek editions, including NA27/28, TR, SBLGNT and others, with edition/variant tags.

These are substantial optional resources, not small dictionaries. Their token-level tags describe the source Hebrew or Greek text. They are not a word-by-word alignment from the English KJV to Hebrew or Greek. Verse-level reference overlap is not a licence to infer which KJV surface word translates which original-language token.

### Morphology code references

TEHMC and TEGMC explain the source's morphology code systems. They are reference tables for interpreting tags that actually occur in compatible tagged-text data. They do not generate morphology for a KJV English surface word and must not be used to infer a parsing where no tagged source token exists.

## Product and data-integrity rules

1. Keep surface-word inspection in the KJV reader explicitly separate from original-language lexical lookup until a vetted, edition-specific alignment source exists.
2. Never infer a Hebrew/Greek lemma, Strong number, morphology, sense or lexical definition from an English surface word alone.
3. If a future resource exposes Greek/Hebrew tokens, preserve the source edition, versification, token locator, tag scheme, source revision and provenance with each record.
4. A verse-level match is not a word-level alignment. Never use same-numbered verse positions as a substitute.
5. Keep lexical resources optional, offline after installation, independently versioned and removable without affecting Scripture or personal study records.
6. Do not bundle the tagged Hebrew/Greek corpora in the base APK. Measure compressed download size, installed database size, install duration, peak memory and indexed lookup latency on target hardware first.
7. Preserve the source files' attribution notices. Store the exact upstream commit, source file paths, Git blob IDs, SHA-256 payload hashes, transformation version, row counts and validation results in a resource manifest.
8. Do not use AI to create missing lexical entries, word alignments, morphology, meanings or relationship claims.

## Required gates before implementation

- Complete rights review for every selected field, especially TBESH and any inherited lexicon material.
- Fetch the exact pinned source files and calculate SHA-256 hashes from the downloaded bytes; Git blob IDs are not substitutes for SHA-256.
- Build a parser against real source records, including BOM, tabs, Unicode normalization, line endings, HTML markup, empty fields and extended identifiers.
- Add deterministic fixture tests for valid rows, duplicate identifiers, malformed rows, missing fields, and round-trip preservation of original text.
- Reconcile entry counts and identifier uniqueness against the pinned source; document every excluded row and transformation.
- Decide how a lexical resource is represented in the Room schema. The current database is version 2; adding persistent lexical tables requires an explicit schema-version change and migration, not an unversioned entity addition.
- Benchmark the optional pack on a low-memory Android device before making it part of the normal installation path.

**Current decision:** retain surface-word bookmarks as passage-scoped KJV study targets. Do not yet connect them to Hebrew/Greek lexicon entries. TBESG plus the morphology code references are a promising separate Greek lexical-resource candidate; Hebrew definitions remain blocked pending rights clarification and a complete field-level review.
