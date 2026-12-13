# Verset Open Decisions and Risk Register

**Status:** Living review register; design and implementation tracking  
**Recorded:** 2026-12-12, updated 2026-12-13  
**Branch:** `docs/workspace-ux-spec-v1`

This register separates decisions already made from matters that require evidence or product-owner approval. An unresolved item is not permission to invent a source, alter data semantics, or ship a placeholder as verified content.

## 1. Decisions already established

| Area | Current decision |
|---|---|
| Product | Upgrade the existing offline-first Android app |
| Core stack | Kotlin, Compose, Material 3, Room retained provisionally |
| Main navigation | Explore / Read / Library / My Study |
| Search | Global full-screen action from every destination |
| Launch | Continue previous session / Start fresh |
| Reader | Chapter and continuous modes |
| Explore | List first, optional graph |
| Inspector | Expandable bottom sheet |
| Theme | System / Light / Dark |
| Scripture relationships | Human-curated or transparent deterministic sources only |
| AI | No AI-generated Scripture relationship or interpretive claims |
| Offline | Reading and installed-resource study remain offline |
| Migration | Clean-start v2 database; loss of old v3 local records explicitly accepted |
| Sync | Optional; no expansion until versioning, tombstones, and conflict rules are proven |
| Graph | Bounded, on-demand, deterministic 2D first; lower-level renderer only if measured necessary |

The database reset is no longer an open decision. The product owner approved a clean-start v2 database and accepted loss of old v3 local records on 2026-12-13. See [DECISIONS_2026-12-13.md](DECISIONS_2026-12-13.md).

## 2. Decisions requiring product-owner approval

### 2.1 Portable backup encryption

**Why it matters:** personal notes may be private. Device-bound Android Keystore encryption does not automatically produce a portable backup that can be restored on another device.

Options to evaluate:
- Passphrase-based portable encryption, with recovery responsibility clearly explained.
- Plain export with an explicit privacy warning and user action.
- Device-bound encrypted backup, clearly labelled as device-specific.

**Safe interim:** do not silently export private content in plaintext or claim a portable encrypted backup exists.

### 2.2 First additional Bible edition

**Why it matters:** translation text rights, publisher terms, source revision, territorial restrictions, and redistribution permissions differ. Public-domain status of an underlying text does not automatically establish the license of a particular digital dataset or its formatting/alignment metadata.

**Safe interim:** KJV only. Do not expose unverified translations as installed or downloadable.

### 2.3 First relationship dataset

**Why it matters:** relationship coverage, editorial method, source revision, attribution, and license must be reviewed independently. A dataset's public availability does not establish redistribution permission.

Candidate resources mentioned during research planning are leads only, not approved sources. Each file and embedded source must be checked.

**Safe interim:** Explore supports a clear no-verified-data state. Do not synthesize or invent relationships.

### 2.4 Lexical and original-language data

**Why it matters:** word alignment is edition-specific and may be one-to-many, partial, or absent. A Strong's number or lemma association must not be inferred from surface spelling alone.

**Safe interim:** word selection and text inspection may be designed, but lexical claims remain unavailable until source data, alignment, and provenance are verified.

### 2.5 Resource-pack trust model

**Why it matters:** checksums detect corruption relative to a manifest but do not authenticate the publisher. Remote packs need a trust model, signing-key lifecycle, revocation, and rollback strategy.

**Safe interim:** bundled/local verified resources only. Do not install arbitrary remote archives.

### 2.6 Sync expansion

**Why it matters:** existing Firestore sync uses a legacy payload and timestamp-based conflict behaviour. New record types need schema versioning, stable IDs, tombstones, concurrent-edit handling, and old-client compatibility.

**Safe interim:** retain existing sync scope; do not sync new record types.

## 3. Technical questions to resolve empirically

| Question | Evidence required | Do not assume |
|---|---|---|
| FTS5 vs LIKE search | Correctness corpus, Android runtime coverage, latency, memory, index size | FTS5 is always available or faster |
| JSON import vs streaming/staged import | Peak memory, import duration, transaction integrity, crash recovery | Smaller batches are automatically safer |
| Room auto-migration vs manual SQL | Captured v3 schema, generated SQL, semantic mapping needs | Auto-migration can perform identity conversion |
| Compose Canvas vs OpenGL ES | Frame-time, input latency, memory, battery, device compatibility | Lower-level graphics automatically improve UX |
| Global screen-on flag | Intended use, reader lifecycle, battery impact | Keeping screen awake globally is desirable |
| Android backup behaviour | Actual backup rules and restore test | allowBackup alone guarantees useful backup |

## 4. Risk register

| Risk | Impact | Mitigation / release gate |
|---|---|---|
| New v2 personal records lost or corrupted | Critical | Room transactions, stable identities, repository tests and versioned backup/restore before release |
| Incorrect cross-translation mapping | Critical | Explicit mapping dataset; unavailable state when ambiguous |
| Unlicensed Bible/reference content | Critical | Source/revision/license/attribution review before bundling |
| Unsupported relationship shown as fact | Critical | Provenance required by schema and UI; reject incomplete records |
| Backup exposes private notes | High | Approved encryption/export policy and explicit user consent |
| Old/new sync clients overwrite data | High | Versioned payloads, tombstones, conflict tests, staged rollout |
| Resource update corrupts installed data | High | Staging, checksums, atomic activation, previous-release rollback |
| Search optimization changes results | Medium/High | Fixed correctness corpus and result-equivalence tests |
| Graph drains battery or performs poorly | Medium/High | Bounded data, on-demand rendering, device profiling, list fallback |
| Session restoration blocks app launch | High | Session failure isolation and fresh-reader fallback |
| Feature scope overwhelms delivery | High | Phase gates; reader and data preservation before graph/lexical expansion |

## 5. Change control

A new decision should be recorded with:
- decision and date;
- alternatives considered;
- evidence or reason;
- affected specs and implementation phases;
- migration/compatibility impact;
- approval owner when the decision changes privacy, licensing, data loss, or user-visible product scope.

Do not silently revise a confirmed product-owner decision in implementation. Update the relevant specification and this register together.
