# VerseWeb graph query diagnostics — 2026-12-16

## Scope

This report records measurements from GitHub Actions workflow run **#229** (run ID `49731239249`), commit `fc5ef80a6d6ea299bcf5f45664da958fdf390452`, branch `redesign/database-v2`.

The run completed successfully:
- Debug APK build and pinned-source verification passed.
- Android emulator instrumentation tests passed: 31 tests, 0 failures, 0 errors, 0 skipped.
- The diagnostic changes are test-only. No production schema, query, or application behavior was changed by this run.

All performance figures below are **CI Android emulator observations**, not measurements from a physical Android phone. They must not be presented as expected timings for the Tecno Spark 30C or any other handset.

## Installed graph and database

The pinned cross-reference fixture installed and verified:
- 139,241 graph nodes.
- 305,891 relationship edges.
- 4,867,940 bytes of verified source payload.
- Import duration: 88,386 ms.
- Peak sampled Java heap: 50,638,048 bytes (about 48.3 MiB).
- Peak sampled process PSS: 286,103 KiB (about 279.4 MiB).
- SQLite database: 66,080 pages × 4,096 bytes = 270,663,680 bytes (about 258.1 MiB).

The previous successful CI run recorded a 67.0-second import and a 270.7 MB database. The import-time difference demonstrates emulator-run variability; it is not evidence of a regression by itself.

## Explore query plan

SQLite reported this plan for the current Explore query:

```text
SEARCH edge USING INDEX index_relationship_edges_relationshipType (relationshipType=?)
SEARCH source USING INDEX sqlite_autoindex_resource_nodes_1 (nodeKey=?)
SEARCH resourceRelease USING INDEX sqlite_autoindex_resource_releases_1 (releaseId=?)
SEARCH target USING INDEX sqlite_autoindex_resource_nodes_1 (nodeKey=?)
SEARCH sourceAnchor USING INTEGER PRIMARY KEY (rowid=?)
SEARCH targetAnchor USING INTEGER PRIMARY KEY (rowid=?)
SEARCH provenance USING INDEX sqlite_autoindex_provenance_records_1 (provenanceRecordId=?)
SEARCH provenanceSource USING INDEX sqlite_autoindex_provenance_sources_1 (sourceId=?)
USE TEMP B-TREE FOR ORDER BY
```

The relationship-type index is used to locate candidate edges, and the joins use indexed key lookups. However, SQLite still builds a temporary B-tree for the requested ordering. The current order includes numeric casts of text chapter/verse labels plus source and target keys, so the existing passage-anchor index does not directly satisfy the complete order.

Measured page timings (51 rows returned, including the look-ahead row):
- OFFSET 0: 1,320 ms.
- OFFSET 75,000: 3,403 ms.
- OFFSET 150,000: 4,644 ms.

These measurements support investigating both the sort and deep-offset pagination. They do not, on their own, prove which single change will be fastest.

## SQLite object storage

The Android SQLite `dbstat` virtual table was available. Largest reported objects:

| Object | Bytes | Approx. MiB |
|---|---:|---:|
| `relationship_edges` | 81,485,824 | 77.71 |
| `index_relationship_edges_targetNodeKey` | 23,556,096 | 22.46 |
| `resource_nodes` | 22,441,984 | 21.40 |
| `index_relationship_edges_provenanceRecordId` | 21,229,568 | 20.25 |
| `sqlite_autoindex_relationship_edges_1` | 21,078,016 | 20.10 |
| `index_relationship_edges_sourceNodeKey` | 21,032,960 | 20.06 |
| `index_resource_nodes_resourceReleaseId_sourceKey` | 10,424,320 | 9.94 |
| `sqlite_autoindex_resource_nodes_1` | 10,280,960 | 9.80 |
| `text_units` | 10,223,616 | 9.75 |
| `index_relationship_edges_relationshipType` | 8,388,608 | 8.00 |
| `index_resource_nodes_resourceReleaseId` | 7,995,392 | 7.63 |

The edge table and its indexes are a major part of the installed database. This is not grounds for deleting indexes: source, target, provenance, and primary-key indexes also serve relationship lookup and foreign-key/cascade integrity. Any removal or replacement needs a complete DAO and foreign-key workload audit, followed by storage and latency measurements.

## Integrity verification cost

The persisted graph plus provenance verification took **61,032 ms** on this emulator during the test. The test also confirmed that changing a graph label or provenance limitation causes verification to fail, and restoring the original values returns the pack to the verified state.

This is a substantial background I/O/CPU cost. Do not remove or weaken the content-integrity check merely to improve startup. Any optimization must preserve detection of modified graph and provenance content, including recovery behavior.

## Next experiments (not yet production changes)

1. Compare the current OFFSET query with keyset pagination using a fully unique, stable cursor. First prove the ordering tuple is unique for the installed dataset; include a deterministic final tie-breaker if it is not.
2. Experiment with an ordering strategy/index that avoids or reduces the temporary B-tree. Test expression-index and join-order alternatives against the real fixture; measure first-page and deep-page latency, database growth, and memory.
3. Audit every relationship-edge index against all DAO queries and foreign-key cascade paths before considering any schema change.
4. Design a cached or incremental integrity-attestation strategy only if it can still detect offline modification and reliably recover. Keep the existing full verification until equivalence is demonstrated by adversarial tests.
5. Repeat measurements on a physical low-memory Android device before making claims about end-user performance.

**Current decision:** retain the production query, schema, and full integrity verification unchanged until these experiments establish a correct and measurable improvement.


## Keyset pagination experiment — workflow #233

The follow-up experiment ran on commit `5a12dedd9dc19f0f09c47054262f9940484a8bfa` (workflow run ID `49773030507`) on the same CI Android emulator configuration. The build, pinned-source verification, and all 31 instrumentation tests passed (0 failures, 0 errors, 0 skipped).

The test compared the current deep OFFSET page with an equivalent keyset page at the same logical position. The keyset cursor uses the ordered tuple of source book, numeric chapter, numeric verse, source key, target key, and `relationshipId` as the final unique tie-breaker.

Observed results for 51 rows per page, including the look-ahead row:

- The original five-run OFFSET measurements were `[3221, 3215, 3194, 3215, 3194]` ms; median **3,215 ms**.
- The five keyset measurements were `[918, 911, 918, 907, 918]` ms; median **918 ms**.
- The keyset median was about **71.5% lower** (about **3.5× faster**) in this single emulator run.
- All five paired result comparisons returned exactly the same ordered relationship IDs.
- The dataset had **0 duplicate groups** under the old five-column ordering tuple. The extra `relationshipId` remains valuable as a deterministic uniqueness guarantee for future data.

This is a strong signal to continue investigating keyset pagination, but it is still one CI emulator run. It is not a physical-device result or a guarantee of user-perceived improvement. Cache state, emulator scheduling, and the query plan can affect timings. In particular, the earlier OFFSET query plan showed a temporary B-tree for ORDER BY; the experiment has not yet established that keyset pagination removes that sort or reduces its memory cost.

**Decision:** keep the production DAO and schema unchanged for now. Next, capture and compare `EXPLAIN QUERY PLAN` for both first-page and deep-page keyset queries, then test multiple cursor boundaries (including ties and end-of-results) and compare first-page latency. Only then consider adding a cursor-based production DAO/API. Preserve the existing OFFSET path until the replacement is proven equivalent and safe for callers.


## Keyset cursor validation — workflow #236

The expanded validation ran on commit `d2b13a215ae9b1790c5d33b6ffa6756e9ba15ea4` (workflow run ID `49787914920`) on the Android API 35 x86_64 emulator. The workflow completed successfully: APK build and pinned-source verification passed, and the instrumented test report records **31 tests, 0 failures, 0 errors, and 0 skipped**. The cross-reference installation, provenance assertions, cursor equivalence checks, and end-of-results assertion all ran inside the long-running cross-reference instrumentation test.

### Deep-page comparison

For 51-row pages at the logical deep-page boundary, the paired five-run measurements were:

- OFFSET: `[5334, 5301, 5214, 5135, 5149]` ms; median **5,214 ms**.
- Keyset: `[1464, 1437, 1412, 1401, 1400]` ms; median **1,412 ms**.
- Keyset median was about **72.9% lower** (about **3.69× faster**) in this single CI emulator run.
- All five measured ordered relationship-ID comparisons passed.
- Additional cursor boundaries at offsets 0, 49, 75,000, and 150,050 were compared against the corresponding OFFSET page when present; the final-row cursor was asserted to return an empty page.
- The five-column order had **0 duplicate groups** in this fixture. `relationshipId` remains the final cursor tie-breaker to make the cursor uniquely deterministic.

The import took 110,257 ms; sampled peak Java heap was 47,918,304 bytes (about 45.7 MiB), sampled peak process PSS was 292,368 KiB (about 285.5 MiB), and the SQLite database remained 270,663,680 bytes (66,080 × 4,096-byte pages). These are emulator-only observations and show substantial run-to-run variability from earlier runs.

### Query-plan finding and decision

Both the deep OFFSET and deep keyset queries still report `USE TEMP B-TREE FOR ORDER BY`. The keyset predicate reduces the measured deep-page work in this fixture, but it **does not eliminate the sort**. Therefore the current evidence supports keyset pagination as a promising deep-page optimization, not as a complete ordering/index optimization.

**Decision remains unchanged:** do not replace the production DAO/API or schema yet. The next experiment should focus on whether a schema/query ordering strategy can reduce the temporary sort while preserving exact stable ordering and provenance joins. Any proposed production keyset API must also preserve existing caller behavior, first-page latency, and deterministic ordering. The current OFFSET path remains the production path until those checks pass. All timing figures are CI emulator measurements, not physical-device guarantees.


## Repeated keyset validation and anchor-first join-order experiment — workflow #240

This run tested commit `631513701fd732cd09b7ee537362e6a4e25c9f45` (workflow run ID `49815550032`). APK build, pinned-source verification, and Android emulator instrumentation all passed. The instrumented report records **31 tests, 0 failures, 0 errors, and 0 skipped**.

The cross-reference fixture contained 139,241 nodes and 305,891 edges. Import took 110,431 ms; sampled peak Java heap was 47,983,824 bytes (about 45.8 MiB); sampled peak process PSS was 290,298 KiB (about 283.5 MiB); SQLite occupied 66,080 × 4,096 bytes = 270,663,680 bytes (about 258.1 MiB). These remain emulator-only observations.

### Paired pagination timings

For the 51-row deep page at offset 150,000:

- OFFSET raw timings: `[5408, 5351, 5325, 5360, 5372]` ms; median **5,360 ms**.
- Keyset raw timings: `[1523, 1453, 1444, 1450, 1442]` ms; median **1,450 ms**.
- Keyset was about **3.70× faster** in this paired emulator run.
- All five ordered identity comparisons passed.
- The old five-column ordering tuple again had **0 duplicate groups** in this fixture.

The result is consistent with the earlier #236 run, but still does not establish physical-device performance or remove the ordering sort.

### Anchor-first forced-index diagnostic

A test-only variant forced SQLite to begin at `passage_anchors`, using the existing `passageAnchorId` and `sourceNodeKey` indexes. It returned exactly the same 51 relationship IDs in exactly the same order as the stable OFFSET query. This establishes result equivalence for the tested deep page.

Its plan was:

```text
SCAN sourceAnchor USING COVERING INDEX index_passage_anchors_editionId_bookOrder_chapterLabel_startVerseLabel
SEARCH source USING INDEX index_resource_nodes_passageAnchorId (passageAnchorId=?)
SEARCH resourceRelease USING INDEX sqlite_autoindex_resource_releases_1 (releaseId=?)
SEARCH edge USING INDEX index_relationship_edges_sourceNodeKey (sourceNodeKey=?)
SEARCH target USING INDEX sqlite_autoindex_resource_nodes_1 (nodeKey=?)
SEARCH provenance USING INDEX sqlite_autoindex_provenance_records_1 (provenanceRecordId=?)
SEARCH provenanceSource USING INDEX sqlite_autoindex_provenance_sources_1 (sourceId=?)
SEARCH targetAnchor USING INTEGER PRIMARY KEY (rowid=?)
USE TEMP B-TREE FOR ORDER BY
```

The forced anchor-first query took **6,034 ms** for that one deep-page execution. It still requires a temporary B-tree and was slower than both the measured OFFSET median and keyset median in this run. A single diagnostic execution is not a full statistical comparison, but it provides no evidence of benefit.

**Decision:** reject the forced anchor-first join-order approach. Do not use `CROSS JOIN`/forced-index ordering in production. Keep production OFFSET query, DAO, and schema unchanged. Continue investigating a correctly indexed ordering strategy only if a future experiment can demonstrate exact identity equivalence, remove or materially reduce the sort, and improve both first-page and deep-page performance without unacceptable database growth.
