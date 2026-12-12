# Verset Resource Pack and Data-Pack Lifecycle Specification

**Status:** Proposed contract; design only  
**Version:** 1.0  
**Recorded:** 2026-12-12  
**Branch:** `docs/workspace-ux-spec-v1`  
**Depends on:** `PASSAGE_IDENTITY_AND_PROVENANCE.md`

This document defines how Bible editions, lexical resources, cross-reference collections, topical indexes, and other study datasets are packaged, installed, verified, updated, and removed. It does not select a download provider, choose a final on-disk payload format, or implement a resource manager.

## 1. Product requirements

- Core installed Scripture reading remains available offline.
- Resource packs are optional and independently versioned.
- A missing or failed optional pack never blocks the reader or personal notes.
- Every pack exposes its source, release, license, attribution, coverage, and limitations.
- A resource's installed state is distinct from its online availability.
- Resource updates must not silently alter user notes, bookmarks, saved sessions, or relationship annotations.
- Package integrity and publisher authenticity are separate checks.
- Installation and activation are recoverable after process death or low storage.
- Resource removal affects only that resource and data that is explicitly owned by it; it never cascades into personal study records.
- Resource access must not require an account unless a future product decision explicitly introduces that requirement.

## 2. Resource categories

Initial categories:

1. **Bible edition:** Scripture text and its edition/reference metadata.
2. **Lexicon/dictionary:** language-specific lexical entries and definitions.
3. **Word alignment:** translation-specific links from text occurrences to lexical entries.
4. **Cross-reference collection:** source-authored passage associations.
5. **Topical index:** named topics and their indexed passages.
6. **Entity index:** people, places, events, and source-backed passage associations.
7. **Formatting/metadata pack:** book aliases, headings, versification definitions, or display metadata.

Do not assume that installing one category automatically provides another. For example, installing a Bible translation does not imply original-language alignment is available.

## 3. Resource identity and versioning

Every resource has:

- Stable `resource_id`.
- Human-readable name.
- Resource type.
- Publisher/source organization.
- Canonical source URL.
- License identifier and URL.
- Required attribution text.
- Language/locale where relevant.
- Declared reference scheme and canon profile where relevant.
- Coverage and limitations.
- A sequence of immutable releases.

Every release has:

- Stable `release_id`.
- Human-readable version.
- Source revision/tag or immutable archive reference.
- Retrieval/build timestamp.
- Package format version.
- Data schema version.
- Minimum/maximum supported app or data schema versions where needed.
- Payload file inventory.
- Byte sizes and SHA-256 hashes.
- Signature metadata where publisher-signed releases are supported.
- Release notes and known corrections.

Never overwrite a release in place. A correction creates a new release. Keep resource identity stable across releases; keep release identity immutable.

## 4. Manifest contract

The manifest is the machine-readable authority for a package. A human-readable resource detail screen should be generated from the same verified metadata.

Conceptual JSON shape (illustrative only; not a final serialized schema):

```json
{
  "manifest_schema": 1,
  "resource_id": "org.example.resource",
  "release_id": "2026.1",
  "resource_type": "cross_reference",
  "name": "Example reference collection",
  "publisher": "Example publisher",
  "source": {
    "url": "https://example.invalid/source",
    "revision": "immutable-source-revision",
    "retrieved_at": "2026-12-12T00:00:00Z"
  },
  "license": {
    "id": "CC-BY-4.0",
    "url": "https://creativecommons.org/licenses/by/4.0/",
    "attribution": "Required attribution text"
  },
  "compatibility": {
    "data_schema": 1,
    "minimum_app_version": "0.1.0"
  },
  "coverage": {
    "books": ["GEN", "EXO"],
    "reference_scheme": "source-defined-scheme",
    "language": "en"
  },
  "limitations": [],
  "payloads": [
    {
      "path": "data/resource.sqlite",
      "format": "sqlite",
      "size_bytes": 123456,
      "sha256": "hex-encoded-digest"
    }
  ],
  "signature": {
    "algorithm": "publisher-defined",
    "key_id": "publisher-key-id",
    "value": "detached-signature"
  }
}
```

The example is not a real resource, source, URL, checksum, or signature. Do not ship placeholder values as a valid manifest.

Manifest validation must reject:
- missing identity/version/source/license fields;
- path traversal or absolute payload paths;
- duplicate payload paths;
- unsupported schema/format versions;
- payload size/hash mismatches;
- unsupported reference schemes;
- unresolved book identifiers;
- invalid coverage declarations;
- malformed or untrusted signatures when signatures are required.

Do not trust a manifest merely because it is inside the downloaded archive. The manifest itself must be obtained from a trusted catalog or verified through a trusted publisher signature.

## 5. Resource states

User-visible states:

| State | Meaning |
|---|---|
| Available | Known resource can be downloaded |
| Online-only | Resource is known but not installed for offline use |
| Queued | Download is waiting |
| Downloading | Payload transfer in progress |
| Paused | User paused or transfer was interrupted |
| Verifying | Manifest, signatures, hashes, and payload structure are checked |
| Installing | Validated resource is being staged/activated |
| Installed | A verified release is active locally |
| Update available | A newer compatible release exists |
| Failed | Download/verification/installation failed |
| Incompatible | Resource cannot be used by this app/data schema |
| Removal pending | User confirmed removal; cleanup is underway |

"Installed" means locally available and verified, not necessarily that every record in the resource is semantically correct. Source quality and editorial provenance are separate metadata.

## 6. Lifecycle

### 6.1 Discovery

The Library may learn about resources from:
- resources bundled with the app;
- a user-selected local package;
- an optional remote catalog.

The remote catalog is an optional discovery/update mechanism, not a runtime dependency for installed content. Cache catalog metadata for offline display. Clearly distinguish an expired catalog from installed resource availability.

### 6.2 Download

- Download into an app-private staging directory.
- Never write directly over the active release.
- Support interruption and resume only when the source server/protocol supports it safely.
- Validate expected size and available storage before transfer.
- Preserve partial-download state only when it can be resumed safely.
- Do not request broad storage permission merely to install internal app resources.
- Provide explicit cancellation.

### 6.3 Verification

Before installation:
1. Parse and validate the manifest.
2. Verify the manifest's trust/signature policy.
3. Verify every payload size and SHA-256 checksum.
4. Validate payload format/schema.
5. Validate referenced book keys, reference schemes, and endpoint integrity.
6. Check duplicate/invalid records and declared coverage.
7. Check license and attribution metadata are present.
8. Record validation outcome and release identity.

A matching SHA-256 digest proves payload equality with the manifest. It does not prove who authored the manifest or that the source text is authentic. A signature helps establish publisher identity only when the public key is distributed and managed through a trusted process.

### 6.4 Installation and activation

- Install into a release-specific staging location.
- Keep the currently active release untouched during validation.
- Activate only after all checks pass.
- Use an atomic active-release pointer/registry update where possible.
- Keep the previous working release until the new release has opened and passed a minimal read/query validation.
- Recover safely if the process dies between staging and activation.
- Do not expose half-installed records to search or Explore.

### 6.5 Update

- Show old and new version identifiers.
- Summarize material changes and coverage changes.
- Preserve the old release until the new release is verified and activated.
- Keep user notes and saved references attached to stable identities, not mutable row numbers.
- If an update changes a reference scheme or unit mapping, require explicit migration data and report unmapped records.
- Provide rollback to the previous compatible release if activation or subsequent validation fails.

### 6.6 Removal

Before removal, explain exactly which resource will become unavailable offline.

- Remove only the selected resource release and its resource-owned indexes/cache.
- Preserve notes, bookmarks, highlights, tags, collections, sessions, and user-created annotations.
- Preserve references as unresolved resource links where appropriate.
- If another installed resource depends on it, explain the dependency and block or coordinate removal safely.
- Never silently delete a user's personal data because its source pack was removed.

## 7. On-disk format decision

Do not lock the final payload format before benchmarking representative resources on constrained Android hardware.

Candidates to measure:
- compact source-native TSV/JSON plus indexed import;
- prebuilt SQLite database with explicit schema/indexes;
- a compressed archive containing a manifest and one or more payloads.

Evaluation criteria:
- download size;
- installed size;
- first install time;
- peak memory;
- random passage lookup latency;
- search latency;
- graph-neighbourhood lookup latency;
- update delta size;
- ability to verify and install atomically;
- implementation complexity and failure recovery.

Initial design default:
- use a versioned archive/container with a manifest;
- prefer pre-indexed SQLite payloads for larger query-heavy datasets if measurements show lower total cost;
- keep small metadata resources in compact text formats when simpler;
- avoid forcing every resource through one format.

The existing KJV Room data path remains unchanged until its replacement or coexistence strategy is measured and explicitly planned.

## 8. Storage and low-resource behaviour

- Display download and installed sizes separately.
- Check free space before starting installation.
- Reserve space for staging plus the currently active release.
- Avoid loading entire resource files into memory.
- Stream checksums and parsing where practical.
- Release temporary buffers promptly.
- Keep only bounded, evictable caches.
- Do not run continuous background indexing while the user is reading.
- Schedule optional maintenance only under explicit constraints and use WorkManager only when the work genuinely needs deferred execution.
- If storage is insufficient, preserve the active release and explain how much space is needed.

## 9. Offline behaviour

- Installed resources remain usable with no network.
- Catalog failure does not affect installed resources.
- A missing pack produces a precise unavailable state.
- Never display an online-only resource as if it were searchable offline.
- Search reports which installed resource scopes were actually searched.
- Relationship lists and graphs only show records from installed, verified packs.
- No background network fetch is required to open a previously installed passage.

## 10. Security and privacy

- Store packages in app-private storage by default.
- Treat downloaded data and manifests as untrusted input until validated.
- Reject path traversal, malformed records, excessive sizes, unsupported compression, and parser resource-exhaustion patterns.
- Use bounded archive expansion limits to prevent decompression bombs.
- Do not execute code from a resource pack.
- Do not grant data packs access to personal notes or sync credentials.
- Do not upload reading history or personal study data as a side effect of resource discovery/download.
- Log technical failure codes without logging private note content.

## 11. Data-pack acceptance tests

- [ ] Valid package installs and becomes available offline.
- [ ] Invalid manifest is rejected.
- [ ] Unknown/untrusted signature is rejected when signature is required.
- [ ] Payload hash mismatch is rejected.
- [ ] Payload size mismatch is rejected.
- [ ] Path traversal archive entry is rejected.
- [ ] Unsupported schema is reported as incompatible.
- [ ] Invalid book/reference endpoint is rejected.
- [ ] Duplicate records are detected according to resource-specific rules.
- [ ] Low-storage install leaves active release untouched.
- [ ] Interrupted download can resume safely or restarts cleanly.
- [ ] Process death during install does not expose partial data.
- [ ] Failed update leaves previous release active.
- [ ] Rollback restores previous release.
- [ ] Removal does not delete personal study records.
- [ ] Offline search uses installed resources only.
- [ ] Catalog/network failure does not block installed resource access.
- [ ] Large resource install/query is benchmarked for peak memory and latency.

## 12. Status and next step

This is a resource lifecycle and package contract only. No catalog provider, dataset, archive format, database layout, dependency, or application behaviour is selected for implementation by this document.

Next:
1. Define local study/session state, backup, restore, and sync compatibility.
2. Define Room migration and test strategy against the existing v3 schema and legacy Firestore payload.
3. Consolidate all contracts into an implementation plan and ask for approval before application changes.
