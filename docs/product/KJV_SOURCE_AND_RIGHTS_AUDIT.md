# KJV Source and Rights Audit

**Status:** Evidence recorded; bundled-content lineage and territorial clearance remain unresolved.  
**Recorded:** 2026-12-13  
**Applies to:** `app/src/main/assets/kjv_books.json` and `app/src/main/assets/kjv_verses.json`

This note records repository evidence. It is not a legal opinion or a declaration that the bundled text is cleared for every territory.

## Current application evidence

The original Verset README named [aruljohn/Bible-kjv](https://github.com/aruljohn/Bible-kjv) as the KJV source. The v2 loader preserves that attribution but correctly leaves the exact source revision and licence for the bundled bytes unverified.

The current application assets are transformed files:
- `kjv_books.json` contains indexed book metadata.
- `kjv_verses.json` is a flattened array of records containing book index, book name, chapter, verse and text.

The upstream repository README describes 66 books stored as separate per-book JSON files and a separate book-name array. The upstream per-book format is nested by chapter and verse. This establishes a plausible source relationship, not exact lineage. A matching sample verse is not a complete corpus comparison.

The runtime SHA-256 manifest identifies the exact packaged bytes and detects later changes. It does not prove which source revision produced those bytes.

## Upstream repository findings

The upstream repository's GitHub metadata identifies its licence as MIT, and its root [LICENSE](https://github.com/aruljohn/Bible-kjv/blob/a9aa4e55afbb3e095f57e4b14cd1f22c5ee8d7c9/LICENSE) contains the MIT grant and the notice requirement:

- Copyright holder: Arul John.
- Copyright notice year: 2019.
- Licence: MIT.
- Copies or substantial portions must include the copyright and permission notice.

Relevant repository history:
- `c7931d0ce6be39f039d50da59f1df909066a969c` records the change to the per-verse `text` field.
- `a9aa4e55afbb3e095f57e4b14cd1f22c5ee8d7c9` adds the root MIT licence.

These are useful upstream reference points. Neither is asserted to be the exact revision used to produce Verset's flattened assets. The application does not currently record a reproducible transform script, source-file hashes, or a pinned source revision for those assets.

Because that chain is incomplete, do not set the packaged Bible resource's `licenseId` to MIT or claim that the biblical text itself is licensed under MIT yet. The MIT notice applies to the upstream repository's licensed material; it does not, by itself, settle every right in an underlying Bible text or every territory in which that text is distributed.

## Territorial rights warning

The UK treatment of the Authorized (King James) Version is distinct from ordinary public-domain assumptions. Cambridge University Press states that rights in the Authorized Version are vested in the Crown and administered in the UK by Cambridge as the Crown's patentee under Royal Letters Patent. Its published rights notice says permission is required for uses outside the stated limited exceptions.

The UK government's copyright notice also states that the right to print, publish and distribute the King James Bible is licensed by the Crown to publishers under letters patent.

Primary references:
- [Cambridge University Press KJV copyright notice](https://assets.cambridge.org/97805211/63347/copyright/9780521163347_copyright_info.pdf)
- [GOV.UK: Copyright notice, duration of copyright term](https://www.gov.uk/government/publications/copyright-notice-duration-of-copyright-term/copyright-notice-duration-of-copyright-term)

This is a UK-specific release concern. Do not generalize it to all countries, and do not infer that another territory is automatically cleared. Distribution markets must be reviewed separately.

## Required work before production distribution

1. Reconstruct the transformation from a pinned upstream commit, or identify the actual source used to create the local assets.
2. Compare all 66 books and every verse against the pinned source, reporting missing, extra, duplicate and text-different records. Keep structural completeness checks separate from textual identity checks.
3. Preserve the relevant upstream MIT notice if the bundled structured dataset is confirmed to be derived from that repository.
4. Decide the app's supported distribution territories. Obtain appropriate rights advice and permissions for UK distribution where required, or make a deliberate distribution/source choice before release.
5. Only then populate user-facing licence and attribution metadata. The Library must distinguish the source dataset's licence, the text edition, and any territory-specific permission requirement.

Until these steps are complete:
- Keep source revision metadata unclaimed.
- Keep the packaged resource's licence unclaimed rather than guessing.
- Do not describe the KJV corpus as globally rights-cleared.
- Continue to run corpus integrity tests, while clearly stating that they prove structure and completeness rather than textual authenticity or distribution rights.
