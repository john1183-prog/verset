# Verset Screen Layout and Interaction Specification

**Status:** Design baseline; not implementation approval  
**Version:** 1.0  
**Recorded:** 2026-12-12  
**Branch:** `docs/workspace-ux-spec-v1`  
**Depends on:** `WORKSPACE_UX_SPEC.md`, `EXISTING_FEATURE_MAPPING.md`, and `SCREEN_FLOWS_AND_STATES.md`

This document turns the agreed workspace and screen flows into a more concrete layout and interaction contract. It remains platform-independent at the UX level. It does not prescribe exact Compose classes, modify the database, or authorize application implementation.

## 1. Design principles

1. Scripture reading remains the primary, independently usable activity.
2. Navigation and state changes must be predictable and reversible.
3. The same passage and relationship data must be represented consistently across Read, Explore, Search, Library, and My Study.
4. List interfaces are the reliable baseline; visual graph presentation is optional.
5. Important information is never conveyed by colour alone.
6. Offline availability and data provenance are visible rather than implied.
7. Small-screen and constrained-device behaviour is the baseline, not a degraded afterthought.
8. Avoid decorative motion, excessive cards, unnecessary overlays, and persistent background work.
9. Preserve user data and existing useful functionality.
10. Do not fill missing Scripture, lexical, historical, or relationship data with generated guesses.

## 2. Global application shell

### 2.1 Persistent shell

The normal application shell contains:

- A top app bar with destination title and global search action.
- A destination content region.
- A persistent four-item bottom navigation bar.
- A contextual inspector when an object is selected.
- A secondary overflow/settings entry.

The four destinations are Explore, Read, Library, and My Study. Search is a global action and is not a fifth destination.

### 2.2 Top app bar

- Keep title, search, and overflow actions in stable positions.
- Use the current destination's title except where a nested screen needs a clear contextual title.
- Avoid placing frequently used reader controls exclusively in overflow.
- Search must be reachable from every primary destination.
- When space is constrained, preserve the search action and move only secondary actions into overflow.
- Use text labels or accessible descriptions for icon-only controls.

### 2.3 Bottom navigation

- Four equal-priority destinations: Explore, Read, Library, My Study.
- Show both icon and text label.
- Active destination must be distinguishable through more than colour alone.
- Switching destinations preserves each destination's useful state.
- Reselecting the current destination must not silently clear its scroll position, filters, or selection.
- Do not hide bottom navigation behind an undiscoverable gesture.
- On the reader, transient system bars may be managed by an explicit immersive-reading action, not by tapping arbitrary Scripture text.

### 2.4 Back behaviour

Back action priority:

1. Dismiss the keyboard.
2. Dismiss or collapse the inspector/modal.
3. Exit word, phrase, verse, or multi-verse selection mode.
4. Return from a nested detail/result to its parent context.
5. Return to the previous destination while preserving its state.
6. Exit the application only at the root.

Android system Back and gesture navigation must produce equivalent, predictable results.

## 3. Layout foundations and visual hierarchy

### 3.1 Layout principles

- Use a consistent spacing scale rather than screen-specific arbitrary gaps.
- Keep touch controls comfortably targetable; use Android accessibility guidance as the minimum target.
- Respect system font scaling and display-size settings.
- Avoid fixed heights for text-bearing content.
- Allow content to scroll rather than clipping at larger font sizes.
- Keep Scripture text within a comfortable reading measure on wide displays.
- Use semantic surface, text, outline, selected, and status colours from the theme rather than hardcoded colours in individual features.

### 3.2 Typography

Initial typography policy:

- Use platform-supported system typography for interface controls and labels.
- Use a highly legible default system text face for Scripture in the initial release; do not bundle decorative fonts without measured value.
- Keep verse numbers visually subordinate to Scripture text.
- Keep book/chapter headings distinct from verse body text.
- Support adjustable Scripture text size independently of general interface text.
- Respect Android system font scaling.
- Avoid fixed text containers that truncate Scripture.
- Preserve line spacing and paragraph separation at larger font sizes.

A serif reader option may be considered later if usability testing demonstrates demand. It is not a release blocker and should not delay the core reader.

### 3.3 Theme

Initial modes:

- System.
- Light.
- Dark.

Use semantic theme tokens. Dark appearance follows a restrained charcoal direction with muted-gold accents; light appearance follows a warm neutral direction. Exact colour values remain subject to contrast testing.

Relationship type, selection, warning, and offline states must remain understandable in monochrome or high-contrast contexts. Do not use gold as the only indication of a verified relationship.

## 4. Launch and session choice

### 4.1 Previous session available

Content order:

1. Application identity.
2. Welcome-back heading.
3. Previous session summary.
4. Passage reference and translation, where applicable.
5. Brief cached excerpt, where available.
6. Previous activity label: Reading, Exploring, or Search.
7. Primary action: Continue previous session.
8. Secondary action: Start fresh.

Keep this screen compact. Do not turn restoration into a dashboard.

### 4.2 No previous session

- Show a short first-use welcome.
- Provide one clear Start studying action.
- Default entry is the reader in chapter mode.
- Use the configured starting passage or last valid reading position if one exists.
- Explain that optional reference resources may need installation, without blocking the bundled Bible.

### 4.3 Invalid session

- Explain in plain language that some previous context could not be restored.
- Offer Continue from last valid passage and Start fresh.
- Do not expose raw database exceptions.
- Never delete notes, bookmarks, highlights, or collections as part of session recovery.

## 5. Read destination

### 5.1 Reader header

The reader header contains:

- Book/chapter selector.
- Translation selector when more than one translation is installed.
- Reader-mode control.
- Optional chapter progress/navigation affordance.

Do not make the header taller than necessary. Controls must remain reachable at large font sizes and narrow widths.

### 5.2 Chapter mode

Default reading mode.

Content order:

1. Reader header.
2. Chapter heading.
3. Scripture verses.
4. Previous/next chapter navigation.

Rules:

- Display one chapter at a time.
- Keep book and chapter identity visible.
- Previous/next follows canonical book order.
- Do not wrap from the last chapter to the first unless explicitly specified as a user setting.
- Preserve the current passage when opening selectors or the inspector.
- Provide a direct reference jump.

### 5.3 Continuous mode

- Present successive chapters in one scrollable reading surface.
- Keep chapter headings and boundaries visually clear.
- Load adjacent chapter content lazily.
- Maintain a stable current-passage anchor.
- Do not load the entire Bible into one UI collection.
- Provide a direct jump to a book/chapter/reference.
- Switching to chapter mode opens the chapter containing the current anchor.

### 5.4 Verse and text selection

Support distinct selection states:

- Verse selection.
- Word/phrase text selection.
- Multi-verse selection.

Verse actions:

- Inspect.
- Explore connections.
- Add/edit note.
- Highlight.
- Bookmark.
- Copy/share.

Rules:

- Do not require tiny verse-number taps as the only way to select a verse.
- Avoid making a normal tap on Scripture unexpectedly open immersive mode.
- Keep selected text visibly anchored.
- Make selection and actions available through accessibility services.
- Multi-verse selection displays a selected count and an explicit cancel action.
- Tapping a word opens inspection; it does not automatically filter or expand the graph.
- Exploring relationships is an explicit user action.

## 6. Explore destination

### 6.1 Explore root

Content order:

1. Current passage/context selector.
2. Relationship-type filters.
3. Relationship list.
4. Explicit List / Graph switch.
5. Search or choose-passage action.

List is the default.

### 6.2 Relationship list item

Each item should expose:

- Destination passage reference.
- Relationship classification in plain language.
- Short Scripture preview where available.
- Source/dataset indicator.
- Open passage action.
- Inspect relationship action.

Do not show unsupported relationship counts, relevance scores, or confidence percentages. Do not rank relationships using fabricated significance.

### 6.3 Empty Explore state

When no supported relationship data exists:

- Say that no indexed relationships are available for the selected passage/resource.
- Offer Read in context and Search.
- Do not invent suggested connections.
- Distinguish absence of indexed data from proof that no relationship exists.

### 6.4 Graph view

Graph is an explicit alternate presentation of the same relationship records.

Controls:

- Return to List.
- Relationship filters.
- Zoom in/out.
- Reset to selected passage.
- Expand selected node's neighbourhood.
- Open selected passage.
- Inspect selected relationship/edge.

Behaviour:

- Start with a bounded local neighbourhood.
- Preserve selected passage and filters when returning to List.
- Use stable deterministic 2D positioning where possible.
- Minimize motion and preserve positions during local expansion.
- Do not imply a hierarchy, strength, chronology, or theological ranking unless the underlying source explicitly defines it.
- If rendering is unavailable or too costly, fall back to List without loss of access.

## 7. Contextual inspector

### 7.1 Phone presentation

Use an expandable bottom sheet with three states:

1. Collapsed preview.
2. Expanded primary details.
3. Near-full-height detailed inspection.

The sheet must have a clear drag handle and an explicit close/collapse affordance. System Back dismisses or collapses the sheet before navigating away.

Do not allow sheet gestures to make ordinary reading scroll or text selection unreliable.

### 7.2 Inspector content hierarchy

Every inspector begins with:

1. Object type.
2. Object identity.
3. Passage/context.
4. Main information.
5. Source/provenance where applicable.
6. Primary action.
7. Secondary actions.

Object-specific content:

| Object | Required content |
|---|---|
| Verse | Reference, translation, nearby context, actions |
| Word | Selected occurrence, passage context, supported lexical data, indexed occurrences, dictionary entries |
| Phrase | Selected text, passage context, supported occurrences and relationships |
| Relationship | Source/target, type, dataset/version, derivation, evidence and limitations |
| Topic | Topic label/description, indexed passages, source |
| Person/place | Reference information, associated passages and provenance |

Missing lexical alignment, dictionary entries, or reference information must be identified as unavailable. Never fill gaps with plausible-sounding text.

## 8. Global search

### 8.1 Search entry

- Opens a full-screen search surface from every destination.
- Focuses the query field when appropriate.
- Preserves the originating destination and state.
- Offers a clear close/back action.
- Does not erase the query when opening a result and returning.

### 8.2 Search scope

Provide understandable scope filters for:

- Scripture.
- References.
- Words and phrases.
- Topics.
- People and places.
- My Study.
- Installed Library resources.

### 8.3 Results

Group by result type where that improves comprehension. Each result exposes:

- Result identity/reference.
- Result type and source resource.
- Relevant excerpt.
- Match highlighting.
- Open action.

Exact reference matches rank first. Exact phrase matches precede broad token matches. Typo correction is a conservative fallback when literal matching fails; show the corrected query and never silently replace what the user typed.

### 8.4 Search empty and failure states

- Empty query: show a neutral start state or user-controlled recent searches.
- No results: explain that no matching indexed content was found.
- Offline unavailable resource: identify the missing/online-only resource.
- Search failure: preserve query and offer retry.
- Do not imply that an uninstalled resource was searched.

## 9. Library

### 9.1 Library root

Organize resources by type:

- Bible translations.
- Dictionaries and lexical resources.
- Cross-reference collections.
- Topical indexes.
- Other verified reference works.

Provide clear Installed, Available, and Online-only states.

### 9.2 Resource card

Expose:

- Resource name and type.
- Publisher/source.
- Version.
- Installed state.
- Download/installed size where known.
- Offline availability.

### 9.3 Resource detail and data-pack manager

Show source, license/attribution, version, coverage, limitations, size, offline support, integrity status, and available actions.

Represent these states distinctly:

- Not installed.
- Queued.
- Downloading.
- Paused/interrupted.
- Verifying.
- Installing.
- Installed.
- Update available.
- Failed/retry.
- Removal confirmation.

Do not remove personal study data when a reference pack is removed or updated. A checksum is package-integrity evidence, not proof of textual authenticity.

## 10. My Study

### 10.1 Root organization

Sections:

- Recent notes.
- Bookmarks.
- Highlights.
- Tags.
- Collections.
- Reading history.
- Saved sessions.

Reuse existing tags and notes where possible. Do not create duplicate representations of the same saved verse without a migration and data-ownership decision.

### 10.2 Note editor

- Provide a clear editing surface.
- Show the attached passage/object.
- Allow an optional title.
- Save drafts locally.
- Distinguish saved, saving, and unsaved/error states.
- Preserve user text after recoverable failures.
- Do not require network access.

Notes can attach to verses, passages, words, phrases, topics, or relationships. Relationship notes retain stable source/relationship identity.

### 10.3 Collections and history

- Collections group references; deleting a collection does not delete the items it references.
- Reading history is chronological and distinct from saved sessions.
- A saved session can be resumed or deleted without deleting notes/bookmarks.
- Destructive clear/delete actions require confirmation and a precise description of what will be removed.

## 11. Settings and secondary screens

Settings is reached through a consistent overflow/settings action, not a fifth bottom tab.

Initial settings:

- Theme: System / Light / Dark.
- Reader text size.
- Preferred reading mode.
- Library/data-pack management shortcut.
- Backup/export and restore.
- Optional sync/account settings.
- Accessibility-related app settings.
- About, licenses, data sources, and privacy.

Do not bury frequently used reader controls in Settings.

## 12. Responsive behaviour

### Phones

- Bottom navigation.
- Full-width reader.
- Full-screen Explore list or graph.
- Expandable bottom-sheet inspector.
- Full-screen search.
- Avoid permanent split-screen reader/graph layout.

### Larger screens

- Keep the same four destinations and state model.
- Use a comfortable reading column rather than stretching text across the full width.
- Use additional width for a contextual side panel only when it improves the task.
- Do not introduce a side rail in the initial design.
- Preserve navigation semantics and selected context across size changes.

## 13. Accessibility

- Meaningful descriptions for icon-only actions.
- Logical focus order.
- Touch targets that meet Android accessibility guidance.
- Text reflows at larger system font scales.
- Graph content has an equivalent list representation.
- Relationship types and provenance are textually identifiable, not colour-only.
- Selection states are exposed to accessibility services.
- Respect reduced-motion preferences.
- No critical action is swipe-only.
- Bottom-sheet gestures do not block reader scrolling or selection.
- Contrast must be checked in both themes and at selected/disabled/error states.

## 14. Empty, loading, offline, and error patterns

Use consistent state language:

- Loading: restrained progress and a useful label where delay is meaningful.
- Empty: explain why content is absent and offer a relevant next action.
- Offline: distinguish installed/local data from unavailable online-only content.
- Unavailable: identify missing data or mapping without inventing content.
- Error: plain-language explanation, safe retry, preserved input.
- Recovery: protect user data and explain the next safe action.

Graph failure falls back to List. Missing optional reference data never blocks reading. Session restoration, database migration, backup, and restore failures must not silently overwrite or delete user data.

## 15. Design decisions made autonomously

The following defaults resolve routine details without requiring product-owner interruption:

| Area | Initial default | Reason |
|---|---|---|
| Initial reader mode | Chapter | Predictable navigation boundary |
| Reader typography | Platform system typeface | Low dependency and reliable rendering |
| Graph layout | Stable deterministic 2D | Reduces motion and preserves spatial context |
| Explore initial data | Bounded local neighbourhood | Controls memory and rendering cost |
| Search ranking | Exact reference, exact phrase, broad token, conservative correction | Protects literal intent |
| Note persistence | Local-first draft saving | Avoids data loss and network dependency |
| Large-screen navigation | Retain bottom navigation | Avoids unnecessary navigation redesign |
| Missing data | Explicit unavailable state | Prevents fabricated content |
| Session checkpointing | Meaningful transitions and lifecycle checkpoints, debounced | Balances recovery and write overhead |
| Graph fallback | Relationship list | Keeps information accessible |
| Theme customization | System/light/dark only | Limits initial complexity |

These are defaults, not claims that implementation has already been validated.

## 16. Questions that require product-owner input

Do not interrupt progress for routine layout details. Escalate only when one of these becomes concrete:

1. A proposed Bible translation or reference dataset has ambiguous licensing or attribution.
2. A data-source choice changes the product's accuracy, provenance, or theological presentation.
3. Backup/restore semantics could overwrite or discard existing personal data.
4. Optional synchronization introduces a material privacy or account requirement.
5. A feature materially changes product scope or requires a user-visible trade-off that cannot be settled by testing.
6. A destructive or externally visible repository action is proposed.

For other details, use the conservative defaults above, record the rationale, and validate empirically.

## 17. Validation checklist

- [ ] Launch with no saved session.
- [ ] Continue and Start fresh with a valid session.
- [ ] Recover from an invalid or partial session.
- [ ] Switch among all four destinations without losing useful state.
- [ ] Open and close global search from every destination.
- [ ] Return from a search result to the exact originating context.
- [ ] Read chapter mode at normal and large font sizes.
- [ ] Read continuous mode across chapter boundaries.
- [ ] Switch reading modes without losing the current passage.
- [ ] Distinguish verse, word, phrase, and multi-verse selection.
- [ ] Open, expand, collapse, and dismiss the inspector.
- [ ] Explore list-first and switch to graph.
- [ ] Return from graph to list with selection and filters preserved.
- [ ] Fall back to list when graph rendering is unavailable.
- [ ] Inspect provenance for every displayed relationship.
- [ ] Verify installed, downloadable, and online-only library states.
- [ ] Create/edit notes offline and recover drafts after interruption.
- [ ] Confirm collection deletion does not delete referenced content.
- [ ] Verify backup/restore conflict handling before implementation.
- [ ] Test system Back and gesture navigation.
- [ ] Test TalkBack, font scaling, contrast, and reduced motion.
- [ ] Test offline operation for all installed core resources.
- [ ] Validate on a representative budget Android device.

## 18. Status and next step

This document is a UX design contract only. It does not authorize application implementation, dependency changes, database schema changes, or changes to runtime behaviour.

Next design/engineering preparation:
1. Review passage identity and translation mapping requirements.
2. Define relationship and provenance records with source/version/derivation fields.
3. Define resource-pack manifest and integrity requirements.
4. Define local session, notes, and backup data contracts.
5. Turn UX acceptance criteria into test cases and a benchmark plan.
6. Review migration and data-preservation risks against the existing Room schema.
7. Present a consolidated implementation plan for explicit approval before changing application code.
