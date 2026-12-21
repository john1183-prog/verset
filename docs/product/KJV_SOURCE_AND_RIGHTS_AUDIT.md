# KJV Source and Rights Audit

**Status:** Exact source lineage and text match verified; territorial distribution clearance remains a release gate.  
**Recorded:** 2026-12-13  
**Applies to:** `app/src/main/assets/kjv_books.json` and `app/src/main/assets/kjv_verses.json`

This records empirical repository evidence. It is not a legal opinion or a declaration that the Authorized Version is cleared for distribution in every territory.

## 1. Pinned source and license

The original Verset README named [aruljohn/Bible-kjv](https://github.com/aruljohn/Bible-kjv) as the source.

The source snapshot used for attribution is pinned to commit:

`a9aa4e55afbb3e095f57e4b14cd1f22c5ee8d7c9`

This commit contains the repository's root MIT `LICENSE`. The 66 per-book JSON files have the same Git blob IDs at this commit as at the earlier data-format commit `c7931d0ce6be39f039d50da59f1df909066a969c`. The 66 data files therefore did not change between the snapshot used for the content comparison and the commit that includes the MIT notice.

The pinned source contains:
- `Books.json`, the ordered 66-book name list.
- 66 per-book JSON files, each containing chapter and verse objects.
- A root MIT license, copyright (c) 2019 Arul John.

The exact source-file Git blob IDs and tree SHA are recorded in [`KJV_SOURCE_MANIFEST.json`](KJV_SOURCE_MANIFEST.json). A copy of the upstream MIT notice is packaged at `app/src/main/assets/licenses/ARULJOHN_BIBLE_KJV_MIT.txt`.

## 2. Full-corpus comparison

The local flattened assets were compared against all 66 upstream book files, not sampled.

The comparison used the ordered book index, chapter number and verse number as the record key, then compared the verse text using exact, case-sensitive string equality. No punctuation, whitespace, spelling or Unicode normalization was applied.

| Check | Result |
|---|---:|
| Upstream books | 66 |
| Local books | 66 |
| Upstream verse records | 31,102 |
| Local verse records | 31,102 |
| Missing local records | 0 |
| Extra local records | 0 |
| Duplicate source identities | 0 |
| Duplicate local identities | 0 |
| Text differences | 0 |
| Book order differences | 0 |

The source book list and local book order also match. All 31,102 verse texts compared exactly.

This establishes that the bundled content matches the pinned upstream dataset snapshot. It does **not** establish that every territory permits every distribution of the underlying Authorized Version text.

## 3. Reproducibility

The verification is reproducible with the dependency-free script:

`tools/verify_kjv_assets.py`

It accepts an upstream checkout and the local Android assets directory. It checks book order, book/chapter metadata, chapter and verse numbering, duplicate keys, missing/extra records and exact verse-text equality.

The Android CI build job checks out the pinned upstream commit and runs the verifier before building the APK. Unit tests cover exact match, text-difference detection and duplicate-identity detection.

The app remains offline at runtime. The upstream checkout is only a CI verification input; Bible reading does not depend on the upstream repository or an internet connection.

## 4. What the MIT notice covers

The upstream repository publishes an MIT license and requires its copyright and permission notice to accompany copies or substantial portions of the licensed repository material. The notice is retained in the app assets.

The resource metadata identifies MIT as the licence of the structured upstream dataset. This must not be presented as proof that the underlying biblical text has unrestricted global distribution rights. Dataset licensing and rights in the Authorized Version text are distinct questions.

## 5. Territory-specific rights warning

The UK treatment of the Authorized (King James) Version is distinct from ordinary public-domain assumptions. Cambridge University Press states that rights in the Authorized Version are vested in the Crown and administered in the UK by Cambridge as the Crown's patentee under Royal Letters Patent.

The UK National Archives' *Centenary of Statutory Crown Copyright* timeline states that the King James Bible is protected by royal prerogative **in the UK only** and that the text is out of copyright elsewhere in the world. GOV.UK separately confirms that the Crown licenses the right to print, publish and distribute the King James Bible in the UK under letters patent.

For Nigeria, the Copyright Act 2022:
- Section 8 addresses copyright protection by reference to international agreements.
- Section 19(1)(a) sets the usual term for literary works at 70 years after the end of the year in which the author dies.

Read together with the National Archives' territorial statement, these primary sources support treating the underlying 1611 Authorized Version text as public domain in Nigeria, while retaining a conservative release gate for legal review of the exact bundled edition and dataset provenance. This is a documented research conclusion, not a legal opinion. The MIT licence applies to the upstream structured dataset and does not itself grant rights in the underlying biblical text.

Primary references:
- [UK National Archives: Centenary of Statutory Crown Copyright](https://cdn.nationalarchives.gov.uk/documents/centenary-crown-copyright-timeline.pdf), section on the Book of Common Prayer and King James Bible.
- [Nigeria Copyright Act 2022, official gazette](https://www.copyright.gov.ng/CopyrightAct/CopyrightAct2023FinalPublication1.pdf), sections 8 and 19.
- [Cambridge University Press KJV copyright notice](https://assets.cambridge.org/97805211/63347/copyright/9780521163347_copyright_info.pdf).
- [GOV.UK: Copyright notice, duration of copyright term](https://www.gov.uk/government/publications/copyright-notice-duration-of-copyright-term/copyright-notice-duration-of-copyright-term).

This conclusion must not be generalized to the UK. Other intended distribution markets still require jurisdiction-specific review.

## 6. Production release requirements

Before production distribution:
1. Record the actual supported countries/territories.
2. Obtain appropriate rights advice for each market where the Authorized Version's text rights may differ.
3. Obtain any permissions required for UK distribution, or exclude the UK from distribution until that question is resolved.
4. In the Library UI, distinguish the upstream dataset's MIT notice from the Bible edition's territory-specific rights status.
5. Do not display a global "public domain" or "rights cleared" claim.

The source and text matching work is complete. Territorial distribution clearance remains open.
