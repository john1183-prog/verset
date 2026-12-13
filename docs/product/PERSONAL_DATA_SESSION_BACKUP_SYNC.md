> **Clean-start decision, 2026-12-13:** Existing v3 local notes, tags, entries and reading history do not need to be migrated into v2. The product owner explicitly accepted that loss for this redesign. The contracts below apply to records created in v2 and to future explicit import/restore features. This does not authorize silently discarding new v2 personal data. Backup/restore remains a production-readiness requirement.

# Verset Personal Data, Session, Backup, and Sync Contract

**Status:** Proposed data contract; design only  
**Version:** 1.0  
**Recorded:** 2026-12-12  
**Branch:** `docs/workspace-ux-spec-v1`  
**Depends on:** `WORKSPACE_UX_SPEC.md`, `SCREEN_FLOWS_AND_STATES.md`, and `PASSAGE_IDENTITY_AND_PROVENANCE.md`

This document defines how Verset preserves a user's reading context and personal study data. It does not change Room entities, SharedPreferences, Firestore payloads, backup behaviour, or application code.

## 1. Requirements

- Personal study data is local-first and fully usable offline.
- A user account is not required to read, search installed resources, or create notes.
- Reading history, active session, saved sessions, and personal annotations are distinct concepts.
- Starting a fresh session must not erase the previous session or personal study records.
- A session is a navigation/context checkpoint, not a copy of Scripture text.
- Personal records must survive resource-pack removal and resource updates.
- Backups must be versioned, verifiable, and recoverable.
- Restore must never silently overwrite current user data.
- Optional sync must not become a prerequisite for local use.
- Existing Firestore records and local tags/notes must remain recoverable during any future migration.

## 2. Existing personal-data model

The audited repository currently stores:

- User-defined tags in `tags`.
- One `VerseTagEntry` per tagged verse/tag combination, with copied verse text, reference fields, note, timestamps, and sync bookkeeping.
- Reading history as one row per book, storing the last viewed chapter and timestamp.
- Reader preferences and last book/chapter in SharedPreferences.
- Optional Firebase/Firestore sync for tags and entries.
- PDF/image exports of selected saved content.

Important limitations:

- There is no independent general-purpose note entity; the current note is attached to a verse/tag entry.
- There is no first-class bookmark, highlight, collection, or saved-session model in the inspected Room schema.
- Current reading history is not a complete reading session and cannot restore graph filters, scroll position, translation, or inspector context.
- PDF exports are not a complete database backup.
- Current Firestore sync uses a timestamp-based last-write-wins approach and has no demonstrated deletion-tombstone protocol.
- Android manifest currently allows OS backup; exact backup inclusion/exclusion behaviour has not been validated on device.

These are baseline facts, not reasons to discard working features.

## 3. Active session contract

An active session represents the last coherent workspace state.

Conceptual fields:

- stable session ID;
- session schema version;
- last active destination;
- workspace mode (reading, exploring, or inspection context);
- current reference anchor;
- selected Bible edition/resource release;
- reader mode (chapter or continuous);
- reading scroll anchor (reference plus intra-content offset where needed);
- Explore selected passage/object;
- active relationship filters;
- list/graph presentation mode;
- optional graph viewport and stable node-layout state;
- optional inspector object identity and expansion state;
- last checkpoint timestamp;
- restoration status/validation metadata.

Do not persist every pixel movement or every scroll frame. Persist meaningful transitions and debounced checkpoints, with lifecycle checkpoints on pause/stop where safe.

Avoid storing large transient rendering caches in the session. Graph layout cache is disposable; passage identity and filters are meaningful state.

### 3.1 Resume choice

When a valid previous session exists, show:
- passage/resource summary;
- previous activity (Read/Explore);
- Continue previous session;
- Start fresh.

Continue restores the last valid state.

Start fresh creates a new active session at the configured default reading position. It does not delete the previous session or any personal data. The previous session may remain in a bounded recent-session history.

### 3.2 Session recovery

- Validate the session schema version before restoration.
- Validate that the referenced resource and passage are installed/resolvable.
- If the selected resource is missing, preserve the reference and offer an available alternative without silently changing the underlying saved reference.
- If graph state is invalid, restore the passage and fall back to the relationship list.
- If inspector state is invalid, restore the parent destination without the inspector.
- If the scroll anchor is missing, restore the nearest valid passage in the same reference scheme only when the mapping is deterministic; otherwise return to the last known valid reference and explain.
- Never let an invalid session block the app from opening the reader.

## 4. Personal record identity

Personal records need stable identities independent of a pack's database row IDs.

### 4.1 Note

Conceptual fields:
- stable note ID;
- optional title;
- body;
- anchor type;
- anchor identity (reference, text unit, word occurrence, topic, entity, or relationship);
- passage/reference snapshot for human-readable recovery;
- optional source/resource identity;
- created/updated timestamps;
- local revision/version metadata;
- deleted/tombstone state if sync is enabled.

Notes are independent records. Do not force every future note into the current verse/tag entry shape.

### 4.2 Legacy tag notes

Existing `VerseTagEntry.note` values must be preserved.

Migration should:
- retain the original tag and entry IDs where possible;
- map the legacy verse ID to the exact KJV text unit/reference;
- preserve copied verse text as a historical snapshot;
- retain created/updated timestamps and Firestore fields;
- create or link a new note record only through a deterministic one-to-one migration;
- retain a migration-origin link to the legacy entry;
- detect duplicate/conflicting migrated records rather than silently merging their text.

Do not automatically convert a tag note into a general note if doing so would change its meaning or display location. A tag-specific note can remain tag-specific.

### 4.3 Bookmark

A bookmark identifies a passage/reference or text unit. It should include stable identity, optional label, created time, and optional collection membership. Removing a Bible pack must not delete the bookmark.

### 4.4 Highlight

A highlight identifies a passage/text span and stores style metadata separately from theme colours. It must preserve its anchor even if the original pack is unavailable. If a future edition mapping is ambiguous, show the original reference and an unresolved/mapping-unavailable state.

### 4.5 Tags and collections

- Tags remain user-owned classifications.
- Collections group references and personal records.
- Deleting a collection does not delete its referenced notes/bookmarks/highlights.
- Deleting a tag follows an explicit UI confirmation and must explain whether associated tag entries/notes are also removed.
- Do not infer a relationship between two records merely because they share a tag.

## 5. Reading history versus saved sessions

Keep these separate:

**Reading history**
- chronological record of passages visited;
- useful for recent navigation;
- can be cleared independently;
- does not imply that a full session can be restored.

**Active session**
- most recent coherent workspace context;
- used by the launch resume prompt;
- updated through checkpoints.

**Saved session**
- explicitly retained study context that the user can revisit;
- may include a passage, Explore filters, and selected relationship;
- deleting a saved session does not delete personal notes or reading history.

Do not grow an unbounded history table. Define a retention policy and make clearing history independent of personal study data.

## 6. Backup format contract

A backup is a portable archive containing a manifest and user-owned records.

Manifest metadata should include:
- backup format/schema version;
- app version;
- creation timestamp;
- source device/app instance identifier where privacy-safe;
- included data scopes;
- reference identity schema version;
- resource IDs/releases required to resolve references;
- file inventory, byte sizes, and SHA-256 checksums;
- encryption metadata if encryption is enabled.

Default backup scope:
- tags;
- tag entries and legacy note content;
- general notes;
- bookmarks;
- highlights;
- collections and memberships;
- saved sessions;
- optional reading history;
- selected user preferences that are portable.

Do not include bundled Scripture text or third-party data packs by default. Their licenses may prohibit redistribution or require separate packaging/attribution. A backup may include resource references and version requirements without copying the resource itself.

### 6.1 Backup integrity

- Verify the manifest and all file hashes before restore.
- Reject malformed, unsupported, truncated, or path-traversal archives.
- Limit archive expansion and record counts to protect against resource exhaustion.
- Validate references and IDs before inserting records.
- Preserve the original backup file; restore must not mutate it.
- A checksum proves file integrity relative to the manifest, not publisher authenticity.

### 6.2 Encryption decision

Personal notes may contain private information. A portable encrypted backup is desirable, but portable encryption requires a recovery secret that is not tied solely to one device's Android Keystore.

Do not silently choose a passphrase policy or export plaintext without a clear warning. The first implementation plan must compare:
- passphrase-based portable encryption;
- unencrypted export with explicit warning;
- device-bound encrypted backup (not independently restorable on another device).

The user-facing security/complexity trade-off requires product-owner review before backup implementation.

## 7. Restore behaviour

Initial safe default: **merge restore**, not replace.

Restore flow:
1. Select a backup.
2. Verify archive, manifest, hashes, and supported format.
3. Show backup date, source app version, and record counts.
4. Show required/missing resource versions.
5. Preview potential duplicate/conflicting records.
6. Import into a staging transaction.
7. Validate record relationships and reference anchors.
8. Commit only when the transaction is valid.
9. Report imported, skipped, conflicted, and unresolved counts.

Rules:
- Stable record IDs detect exact duplicates.
- Do not overwrite a newer local note silently.
- Preserve both versions when content conflicts; expose a conflict record for user resolution.
- Missing Bible/resource packs do not invalidate personal data; retain reference snapshots.
- On failure, rollback the transaction and preserve the current database.
- Do not implement destructive replace-restore in the first release without a separate explicit product decision and verified pre-restore backup.

## 8. Optional sync contract

Local-first operation remains authoritative for immediate use.

Before expanding sync beyond the existing legacy model, define:
- explicit sync schema version;
- stable record IDs independent of local Room row IDs;
- per-record revision identity;
- deletion tombstones;
- conflict detection and resolution;
- old-client/new-client compatibility;
- account data export/deletion semantics;
- retry and partial-failure behaviour.

Do not rely only on local wall-clock timestamps for conflict correctness. Device clocks can drift. At minimum, detect concurrent revisions and preserve both versions rather than silently losing a note.

### 8.1 Legacy Firestore compatibility

Current Firestore entries use the existing `VerseTagEntry` shape and last-write-wins timestamp comparison.

A future migration must:
- keep legacy fields readable;
- version new payloads;
- preserve remote IDs and dirty flags;
- define how deletions propagate;
- test a new client syncing with an older client;
- avoid changing document identity without an explicit migration;
- avoid treating a new translation's verse ID as the old KJV integer ID.

Do not assume that a local Room migration automatically migrates Firestore documents.

### 8.2 Privacy defaults

- Do not sync reading history, sessions, or general notes unless the user explicitly enables the relevant scope.
- Explain what data is synchronized.
- Sync remains optional.
- Do not upload study data as a side effect of installing a resource pack.
- Do not log note contents in diagnostics.

## 9. Android platform backup

The current manifest declares `android:allowBackup="true"`. Before release changes:
- inspect Android Auto Backup rules for SharedPreferences and database files;
- determine whether personal notes and sync metadata are included;
- exclude credentials/secrets and non-portable state as appropriate;
- test restore onto a second device and after app reinstall;
- avoid presenting Android Auto Backup as a substitute for an explicit, user-controlled portable backup.

## 10. Personal-data acceptance tests

- [ ] Continue restores a valid reading session.
- [ ] Continue restores an Explore session and falls back safely if graph state is invalid.
- [ ] Start fresh does not erase the previous session.
- [ ] Session schema upgrades preserve a usable reading position.
- [ ] Missing resource does not erase or rewrite a saved reference.
- [ ] Existing tags and tag-specific notes survive migration exactly.
- [ ] Legacy KJV IDs map uniquely to KJV text units.
- [ ] Note edits survive process death and offline operation.
- [ ] Bookmark/highlight anchors survive resource removal.
- [ ] Collection deletion does not delete contained records.
- [ ] Backup contains selected user data and excludes unlicensed Scripture packs by default.
- [ ] Corrupt backup is rejected before database mutation.
- [ ] Restore preview shows conflicts and missing resources.
- [ ] Merge restore preserves newer local records.
- [ ] Restore failure rolls back without losing current data.
- [ ] Concurrent sync edits do not silently discard note content.
- [ ] Deletions propagate only after a tombstone design is implemented.
- [ ] Old/new sync payload compatibility is tested.
- [ ] Android Auto Backup inclusion/exclusion is verified on device.

## 11. Status and next step

This document is a personal-data contract only. It does not authorize schema changes, backup encryption choices, Firestore payload changes, sync expansion, or application implementation.

Next:
1. Define the Room migration sequence and test plan from schema v3.
2. Consolidate UX, identity, provenance, resource, and personal-data contracts.
3. Create a measurable verification/benchmark plan.
4. Present the implementation plan and explicit approval gates before changing application code.
