# Verset Database Reset Decision

**Date:** 2026-12-13  
**Approval:** Product owner  
**Implementation branch:** `redesign/database-v2`

## Approved decision

Replace the old Room v3 database with a clean-start Room v2 database. The product owner explicitly accepted losing existing local records stored in the v3 database. Therefore, a v3-to-v2 personal-data migration, v3 migration fixture, and pre-upgrade backup are not prerequisites for this redesign.

This approval applies only to the old v3 database records. It does not authorize deleting records created in the new v2 database, weakening data integrity, removing product capabilities, deleting repository history, force-pushing, or merging into `main`.

## What remains mandatory

The new database must preserve the application's capabilities: offline KJV reading, reference navigation, search, tags, tag-associated notes, reading history, sharing, image-card and PDF export, theme preferences and reader typography. New personal data must have stable identities, transactional writes, validated relationships, and reliable offline persistence.

A versioned backup and restore system remains required before production readiness. Permission to discard old v3 data is not permission to lose new v2 data.

## Implementation consequences

1. Remove v3-to-v2 migration and v3 fixture work from the critical path.
2. Test fresh v2 schema creation, foreign keys, uniqueness constraints, repository invariants and rollback.
3. Treat the old source-code feature inventory as a capability-preservation checklist, not as a data-migration specification.
4. Keep implementation isolated on `redesign/database-v2`; `main` remains untouched.

This decision supersedes earlier requirements that all v3 personal records must be preserved during this specific redesign. A future in-place upgrade or explicit import from an old v3 installation would require a separate decision.

