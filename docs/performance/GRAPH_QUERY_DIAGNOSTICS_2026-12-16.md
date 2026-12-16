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
