# Verset Screen Flows and State Specification

**Status:** UX design specification; not implementation approval  
**Version:** 1.0  
**Recorded:** 2026-12-12  
**Branch:** `docs/workspace-ux-spec-v1`  
**Depends on:** [WORKSPACE_UX_SPEC.md](WORKSPACE_UX_SPEC.md), [EXISTING_FEATURE_MAPPING.md](EXISTING_FEATURE_MAPPING.md)

This document turns the approved workspace direction into screen-level behaviour, navigation transitions, and state requirements. It deliberately avoids prescribing exact Compose classes or implementation structure.

## 1. Global shell

### Persistent elements

- Top app bar with current destination/title and global search action.
- Main destination content.
- Four-item bottom navigation: Explore, Read, Library, My Study.
- Contextual inspector when an object is selected.
- Optional overflow/settings action outside primary navigation.

### Top bar rules

- Search action is consistently available from all four destinations.
- Destination title and actions must not shift unpredictably between screens.
- Back navigation returns to the previous context, not always to the app root.
- When a modal/inspector is open, back first dismisses/collapses that layer before navigating away.
- Avoid stacking multiple full-screen layers without a visible way back.

### Bottom navigation rules

- Explore, Read, Library, and My Study remain the only primary destinations.
- Reselecting the active destination returns it to its root state only if that behaviour is clearly communicated; do not silently erase filters or scroll state.
- Switching destinations preserves each destination's useful local state.
- Search is not a fifth tab.

## 2. Launch and restoration

### Screen: Launch decision

**Purpose:** Let the user choose whether to continue a previous study session.

**Previous session available**
- Heading: Welcome back / Continue studying.
- Passage reference and translation.
- Short passage excerpt if cached.
- Previous activity label: Reading, Exploring, or Search.
- Primary action: Continue previous session.
- Secondary action: Start fresh.

**No previous session**
- Brief welcome state.
- Primary action: Start studying.
- Suggested default entry: Reader, chapter mode, last valid reading position or configured starting passage.

**Invalid or incomplete previous session**
- Explain what could not be restored in plain language.
- Offer Continue from last valid passage and Start fresh.
- Do not expose internal database errors.

### Transitions

| From | Action | To |
|---|---|---|
| Launch decision | Continue | Restored destination and context |
| Launch decision | Start fresh | Read, chapter mode |
| Launch decision | No valid session | First-use start state |
| Restored Explore | Select passage | Explore list/graph with selected passage |
| Restored Read | Continue | Reader at restored passage and position |

### Persistence contract

A session checkpoint should contain only the information needed to restore the experience:
- Last destination.
- Canonical passage identity and translation-specific location.
- Reader mode and passage/scroll anchor.
- Explore origin, selected node and filters when relevant.
- Search query/results context only when useful.
- Timestamp and schema/version information.

Checkpoint writes should be debounced and performed at meaningful transitions and safe lifecycle boundaries. A failed checkpoint must not corrupt the previous valid checkpoint.

## 3. Explore destination

### Screen: Explore root

**Purpose:** Start relationship discovery from a passage or a supported topic/person/place.

**Content hierarchy**
1. Current passage/context selector.
2. Relationship-type filters.
3. Relationship list.
4. Explicit List / Graph view switch.
5. Search or choose a passage action.

**Default state:** List view.

**List item**
- Reference.
- Relationship type.
- Short preview where available.
- Source/dataset indicator.
- Open passage action.
- Inspect relationship action.

**Empty state**
- Explain that no supported relationships are available for this passage/resource.
- Offer Read in context and Search.
- Do not fabricate suggested connections.

### Screen: Relationship details

Can be shown in the contextual inspector.

Required fields:
- Source and target passage.
- Relationship type.
- Source dataset and version.
- Derivation method.
- Supporting evidence/reference.
- Any known limitation.

### Screen: Graph view

**Entry:** Explicit user selection of Graph view.

**Initial graph state**
- Center selected passage.
- Load bounded neighbourhood only.
- Show clear labels and selected-node state.
- Provide List view switch, filters, zoom and reset-to-selection.
- Provide accessible list alternative.

**Graph interactions**
- Tap node: select and show passage preview.
- Open passage: navigate to Read while preserving graph context.
- Expand node: load next bounded neighbourhood.
- Tap edge/relationship: inspect provenance.
- Filter: change visible relationship types.
- Back to list: preserve selected passage and filters.

**Failure state**
- If graph data is unavailable, rendering fails, or device capability is insufficient, show the relationship list with a brief explanation.
- Never block relationship access behind graph rendering.

## 4. Read destination

### Screen: Reader, chapter mode

**Purpose:** Read one chapter with predictable navigation.

**Content hierarchy**
1. Book/chapter selector.
2. Translation selector.
3. Chapter heading.
4. Verse list.
5. Previous/next chapter controls.
6. Reader mode switch.
7. Contextual verse actions.

**Behaviour**
- Chapter is loaded independently.
- Previous/next follows canonical book order and wraps only if existing product behaviour explicitly supports it.
- Book/chapter selector remains reachable.
- Current passage is identifiable.
- Selected verse is visually distinct without relying only on colour.

**Empty/loading/error**
- Loading: restrained progress state.
- Empty chapter: explain unavailable content and provide navigation.
- Database error: preserve last valid location and offer retry/recovery.

### Screen: Reader, continuous mode

**Purpose:** Read through chapter boundaries in one scrolling surface.

**Behaviour**
- Chapter headings remain visible.
- Load adjacent chapters lazily.
- Preserve current passage anchor when switching to chapter mode.
- Avoid loading the whole Bible into one UI list.
- Maintain accessible chapter navigation.

### Screen: Verse action surface

**Entry:** Explicit verse selection or long-press action.

Actions:
- Inspect.
- Explore connections.
- Add/edit note.
- Highlight.
- Bookmark.
- Copy/share.

Do not make tap on ordinary verse text toggle immersive mode. Use an explicit control for immersive reading so ordinary reading and text selection remain predictable.

**Selection requirements**
- Verse selection, word/phrase selection, and multi-verse selection are distinct states.
- Multi-select has visible selected count and cancel action.
- Accessibility actions are available without requiring long-press precision.

### Screen: Word/phrase selection

- Selected text remains visibly anchored in the verse.
- Inspector identifies translation and passage context.
- Original-language details appear only when supported by verified alignment data.
- Explore connections is explicit.
- Missing alignment is clearly indicated.

## 5. Contextual inspector

### Phone presentation

Use a modal bottom sheet with:
1. Collapsed preview.
2. Expanded primary information.
3. Near-full-height detail view.

### General structure

- Object type and identity.
- Passage/context.
- Main details.
- Provenance/source where applicable.
- Primary action.
- Secondary actions.

### Dismissal and restoration

- Swipe down, close action, or system Back dismisses/collapses the sheet.
- Dismissal returns to the same reader or Explore state.
- Selecting a different object updates inspector content without creating a confusing stack of sheets.
- Do not let the sheet intercept normal reader scrolling when it is not being dragged.

## 6. Global search

### Screen: Search overlay

**Entry:** Search icon from any destination.

**Content**
- Focused search field.
- Query clear action.
- Search scope/filter chips.
- Recent searches only if locally stored and user-controllable.
- Results grouped by result type where useful.

**Supported scopes**
- Scripture.
- References.
- Words/phrases.
- Topics.
- People/places.
- My Study.
- Installed Library resources.

**Result card**
- Result identity/reference.
- Result type and resource.
- Relevant excerpt.
- Match highlighting.
- Open action.

### Search behaviour

- Exact reference lookup takes priority.
- Exact phrase results precede broad token results.
- Conservative typo correction is offered only when literal search yields no results.
- Show when corrected terms are being used.
- Do not silently replace the user's query.
- Search installed resources offline.
- Clearly identify online-only resources as unavailable while offline.

### Search transitions

| Action | Result |
|---|---|
| Open search | Full-screen search with focus |
| Submit reference | Navigate to mapped passage |
| Open Scripture result | Reader at matching passage |
| Open note result | My Study note detail |
| Open Library result | Library resource detail |
| Back | Return to exact originating destination/context |

### Empty/error states

- Empty query: browsing/recent search state, not an error.
- No results: explain and suggest a narrower/broader query without inventing matches.
- Offline missing resource: show unavailable resource state.
- Search failure: preserve query and offer retry.

## 7. Library destination

### Screen: Library root

Sections:
- Bible translations.
- Dictionaries and lexical resources.
- Cross-reference collections.
- Topical indexes.
- Other verified reference works.
- Installed / Available / Online-only filters.

Each resource card:
- Name.
- Resource type.
- Version.
- Source/publisher.
- Installed state.
- Size.
- Offline availability.

### Screen: Resource detail

Show:
- Description and scope.
- Source/publisher.
- Version and release.
- License/attribution.
- Data coverage and limitations.
- Download/installed size.
- Offline capability.
- Integrity status.
- Install/update/remove action with confirmation where destructive.

### Screen: Data-pack manager

States:
- Not installed.
- Download queued.
- Downloading with progress.
- Paused/interrupted.
- Verifying.
- Installing.
- Installed.
- Update available.
- Failed/retry.
- Removal confirmation.

Requirements:
- Resume interrupted downloads where supported.
- Verify package integrity against a trusted manifest.
- Never treat checksum success as proof of source authenticity.
- Do not delete user notes or bookmarks when a resource is updated or removed.
- Make storage requirements visible before download.

## 8. My Study destination

### Screen: My Study root

Sections:
- Recent notes.
- Bookmarks.
- Highlights.
- Tags.
- Collections.
- Reading history.
- Saved sessions.

Existing tags and verse-tag notes should be migrated/reused, not discarded or duplicated.

### Screen: Notes

- Search/filter notes.
- Sort by recently edited or passage.
- Show attachment type and passage identity.
- Empty state explains how to create a note.

### Screen: Note editor

Fields:
- Note content.
- Attached object/reference.
- Optional title.
- Save/cancel.
- Clear indication of local save status.

**Autonomous default:** save drafts locally and visibly distinguish saved from unsaved state. Avoid a cloud dependency.

### Screen: Bookmarks and highlights

- Separate navigation labels may be used, but their data semantics must not duplicate existing tagged verse entries.
- Allow passage navigation.
- Preserve original translation/reference metadata.
- Define migration before introducing a second representation for an already-saved verse.

### Screen: Collections

- User-created named groupings.
- Add/remove passages and study items.
- Empty state and rename/delete confirmation.
- Deleting a collection must not delete the passages or notes it references.

### Screen: History and saved sessions

- Reading history is chronological and distinct from session restoration.
- A saved session can be resumed or deleted without deleting notes/bookmarks.
- Clear-history action requires confirmation and describes exactly what is removed.

## 9. Settings and secondary actions

Settings is not a primary bottom tab in the new design.

Reach it through a consistent global overflow/settings action.

Initial settings:
- Theme: System / Light / Dark.
- Reader text size.
- Reading mode preference.
- Offline resource/data-pack management shortcut.
- Backup/export and restore.
- Optional sync/account settings.
- Accessibility options that are not already handled by Android system settings.
- About, licenses, data sources, privacy.

Avoid burying frequent reader controls in Settings. Translation and reading mode belong in the reader context.

## 10. Global state and navigation rules

### Preserve context

- Search launched from Explore can return to the same selected passage and filters.
- Search launched from Read returns to the same reader position.
- Opening a result from My Study returns to the relevant note/collection context.
- Opening a passage from Explore changes the reader passage but retains the origin for Back/Return to Explore.
- Switching bottom destinations does not erase unrelated destination state.

### Back priority

1. Dismiss keyboard.
2. Dismiss/collapse inspector or modal.
3. Exit selection mode.
4. Return from nested screen/result to parent context.
5. Return to previous destination.
6. Exit app only at root.

This priority must be tested on Android system Back and gesture navigation.

## 11. Accessibility and interaction details

- All icon-only actions have meaningful content descriptions.
- Focus order follows visual reading order.
- Touch targets remain usable at common Android font scales.
- Text reflows; controls must not overlap at large font sizes.
- Graph nodes and edges have accessible textual equivalents.
- Relationship type and provenance are expressed in text, not colour alone.
- Selected verse/word/phrase state is exposed to accessibility services.
- Reduced-motion preference is respected.
- Do not require swipe-only actions.
- Bottom sheet drag gestures must not conflict with scrolling content.

## 12. Cross-screen empty/loading/error states

A consistent state language should be used throughout:
- **Loading:** short progress feedback; no indefinite blank screen.
- **Empty:** explain why content is absent and provide a relevant next action.
- **Offline:** distinguish locally available from online-only resources.
- **Unavailable:** identify missing dataset or mapping without fabricating content.
- **Error:** plain-language message, retry where safe, preserve user input.
- **Recovery:** never silently overwrite or delete user data.

## 13. Screen-flow acceptance checklist

- [ ] Launch with no session.
- [ ] Launch with valid reading session.
- [ ] Launch with valid Explore session.
- [ ] Continue and Start fresh both behave correctly.
- [ ] Search can open from all four destinations and return to origin.
- [ ] Read chapter mode navigates all books/chapters correctly.
- [ ] Continuous mode crosses chapter boundaries and restores position.
- [ ] Verse, word, phrase, and multi-verse selection are distinguishable.
- [ ] Inspector opens, expands, collapses, and returns to prior context.
- [ ] Explore defaults to list and supports graph alternative.
- [ ] Graph fallback preserves list access.
- [ ] Every relationship exposes provenance.
- [ ] Library clearly distinguishes installed, downloadable, and online-only resources.
- [ ] My Study preserves current tags and notes.
- [ ] Backup/restore states prevent silent data loss.
- [ ] Android Back and gesture navigation follow the defined priority.
- [ ] TalkBack, font scaling, contrast, and reduced-motion behaviour are reviewed.
- [ ] Offline operation is demonstrated for installed core resources.

## 14. Current status and next step

This is a design specification only. No application code, dependencies, Room schema, or runtime behaviour has been changed.

Next: review the end-to-end screen flows against the existing repository and turn the accepted design into an implementation sequence with data contracts, migration safeguards, acceptance tests, and device benchmarks. Do not begin implementation until that plan is explicitly approved.
