# Verset Phase 0 Evidence Capture Checklist

**Status:** Preparation checklist; no application changes authorized  
**Recorded:** 2026-12-12  
**Branch:** `docs/workspace-ux-spec-v1`  
**Baseline:** `main` at `47e3625709feb51ba87d03c729b50fd3baf676b1`

This checklist turns Phase 0 of `IMPLEMENTATION_PLAN.md` into a reproducible evidence-gathering task. It must be completed against the unmodified baseline before production schema or runtime changes are proposed.

## 1. Safety boundaries

- Work from a clean checkout of the baseline commit or a separate worktree. Do not use the design branch as the application test branch.
- Do not edit Kotlin, Gradle, Room entities, database version, assets, manifests, Firestore payloads, or runtime behaviour during this phase.
- Do not run destructive migration or clear application data on a device containing personal study records.
- Do not upload a real personal database, Firebase credentials, signing keys, tokens, or private notes.
- Use a clean test install and synthetic tag/note/history content for the database fixture.
- Keep protected repository rule files unchanged.
- Record command output and failures honestly. A failed or unavailable test is evidence, not a reason to invent a pass.

## 2. Repository and toolchain baseline

- [ ] Record the exact checked-out commit SHA and branch.
- [ ] Confirm the working tree is clean before any build.
- [ ] Record Windows version, JDK vendor/version, Gradle wrapper version, Android Gradle Plugin version, Kotlin version, compile SDK, target SDK and min SDK.
- [ ] Record Android SDK/build-tools versions used by the build.
- [ ] Inspect repository rules and note their requirements without editing them.
- [ ] Confirm the app module and application ID from the checked-out Gradle configuration.
- [ ] Record whether dependencies resolve from cache or require network access.

Suggested Windows PowerShell commands from the repository root:

```powershell
git status --short --branch
git rev-parse HEAD
git branch --show-current
java -version
.\gradlew.bat --version
.\gradlew.bat :app:tasks --all
```

The final task listing is for confirming actual module task names. Do not assume a task exists if Gradle reports otherwise.

## 3. Baseline build

- [ ] Run the existing debug build without changing source.
- [ ] Save the complete build log and exit code.
- [ ] Record build duration and whether dependency downloads occurred.
- [ ] Record warnings separately from failures.
- [ ] Record the generated APK path, byte size and SHA-256 checksum.
- [ ] Install only on a test device/emulator or a device whose app data is safely backed up.
- [ ] Launch and record startup/crash behaviour.

Suggested command after confirming the module/task:

```powershell
.\gradlew.bat :app:assembleDebug
```

Do not describe the build as reproducible until the same documented environment can repeat it.

## 4. Room v3 schema and sanitized fixture

The source audit reported Room schema version 3. Confirm this from the baseline source and a database actually created by the baseline app.

- [ ] Install the baseline debug APK as a clean test installation.
- [ ] Launch the app and allow its normal KJV import/initialization to complete.
- [ ] Create synthetic test records through existing UI flows: multiple tags, multiple tag entries, non-empty and empty notes, special characters, long note text, and reading-history entries.
- [ ] Where the existing app permits it, include records with non-default timestamps and sync bookkeeping states. Do not fabricate columns that do not exist.
- [ ] Close the app normally and confirm the database is stable.
- [ ] Capture SQLite `user_version`, Room version, table names, columns, types, nullability, defaults, primary keys, indices and foreign keys.
- [ ] Record row counts and representative synthetic values for each user-owned table.
- [ ] Record the exact database file checksum.
- [ ] Sanitize the fixture and independently verify that it contains no real user content, authentication material, or cloud credentials.
- [ ] Store the schema snapshot and sanitized fixture in a test-only location after confirming repository size and privacy policy.
- [ ] Add a fixture README documenting how it was generated, the baseline commit, device/API level, SQLite version and checksum.

Do not reconstruct the fixture from Kotlin entity declarations alone. The database file and its actual SQLite schema are the evidence.

## 5. Existing feature regression inventory

For each item, record steps, expected result, observed result, screenshots/logs where useful, and pass/fail/not-tested status.

- [ ] KJV import on first launch.
- [ ] KJV remains readable after process death and airplane-mode restart.
- [ ] Book/chapter navigation, including first and last chapters.
- [ ] Reference parsing and navigation, including aliases and multi-verse references.
- [ ] Single-term, multi-term and phrase search.
- [ ] Typo-correction fallback and no-result behaviour.
- [ ] Tag creation, rename, deletion and verse assignment.
- [ ] Tag-specific note create/edit/display.
- [ ] Reading-history update and retrieval.
- [ ] Verse sharing and image-card generation.
- [ ] PDF export and file readability.
- [ ] Theme and reader-font preferences after process recreation.
- [ ] Home-screen widget behaviour.
- [ ] Firestore sign-in/sync only if test credentials and a safe test project are available.
- [ ] WorkManager retry/duplicate behaviour only if it can be tested without touching production user data.

Do not treat unavailable Firebase credentials as a product failure. Record the sync path as not tested and inspect its serialization/source code separately.

## 6. Sync compatibility capture

Before any sync changes are proposed:

- [ ] Identify exact Firestore collection/document paths from source.
- [ ] Record serialized field names and their types.
- [ ] Record absent-vs-null semantics and ID construction.
- [ ] Identify create/update/delete behaviour and dirty-flag transitions.
- [ ] Identify retry and duplicate-delivery behaviour.
- [ ] Identify conflict resolution and timestamp assumptions.
- [ ] Identify WorkManager constraints and retry policy.
- [ ] Confirm whether deletes are represented by tombstones or hard deletes.
- [ ] Record old-client compatibility assumptions.

Do not copy real user documents into the repository. Use synthetic examples with the same field structure.

## 7. Performance baseline

Capture raw observations before proposing numeric budgets. Use the Tecno Spark 30C as one target device when available, plus a representative emulator or second Android device. Record device model, Android version/API, RAM class, battery level, thermal state, build variant, commit, dataset size and cache state.

- [ ] Cold start: at least 5 repetitions.
- [ ] Warm start: at least 5 repetitions.
- [ ] First KJV availability/import duration.
- [ ] Chapter open and chapter-to-chapter navigation.
- [ ] Search: exact reference, common term, phrase, multi-term and typo.
- [ ] Memory after launch, import and repeated navigation.
- [ ] Continuous screen-on idle behaviour and whether the app prevents sleep globally.
- [ ] Offline launch and reading.
- [ ] Process death/relaunch recovery.
- [ ] Thermal behaviour during a sustained reading/search session.

For every measurement, retain individual observations and report median and p95 where the sample size supports it. Five repetitions are an initial exploratory baseline, not a statistically strong performance claim. Increase repetitions for any result used to set a release budget.

## 8. Required evidence bundle

The Phase 0 report should contain:

1. Baseline commit and clean-tree evidence.
2. Toolchain/environment record.
3. Build log, exit code, APK size and checksum.
4. Verified Room v3 schema snapshot.
5. Sanitized database fixture and generation instructions.
6. Feature regression matrix with pass/fail/not-tested statuses.
7. Sync field/behaviour inventory using synthetic examples.
8. Raw performance measurements and device details.
9. Known failures, blockers and deviations from the checklist.
10. A concise recommendation for Phase 1 scope.

Do not include private user databases, real notes, credentials, signing files, or Firebase secrets in the evidence bundle.

## 9. Phase 0 exit gate

Phase 0 is complete only when:

- The baseline build is reproducible in a documented environment.
- The actual v3 schema and sanitized fixture are captured and verified.
- Critical existing features have a recorded regression baseline.
- Sync semantics are understood well enough to avoid accidental payload incompatibility, or sync is explicitly excluded from the first implementation scope.
- Baseline performance observations exist for the target device class, with limitations clearly stated.
- Protected repository rules remain unchanged.
- The Phase 1 proposal names exact files, tests, expected changes, rollback strategy and acceptance criteria.

A missing physical device, unavailable cloud test project, or inaccessible production data must be reported as a limitation. Do not bypass privacy or safety boundaries to make the checklist appear complete.

## 10. Next phase boundary

Phase 1 may add test infrastructure, regression tests and Room schema export. It must not alter production schema or user-facing runtime behaviour. The v3 fixture must be available before any migration test is treated as authoritative.

Implementation still requires explicit product-owner approval under `IMPLEMENTATION_PLAN.md`.


## 11. Remote repository inspection record (2026-12-12)

This subsection records what could be verified through GitHub repository and Actions inspection. It does not substitute for a local build or physical-device capture.

### Verified repository facts

- Baseline commit inspected: `47e3625709feb51ba87d03c729b50fd3baf676b1`.
- Repository default branch is `main`; repository is public.
- Root Gradle plugins: Android Gradle Plugin 8.7.2, Kotlin Android 1.9.24, KSP 1.9.24-1.0.20, Google Services 4.4.2.
- App configuration: namespace/application ID `com.johndev.verset`, compile SDK 35, target SDK 35, min SDK 24, Java/Kotlin target 17.
- Room runtime/compiler: 2.6.1. The `AppDatabase` declaration includes Verse, BookMeta, Tag, VerseTagEntry and ReadingHistoryEntry, version 3, `exportSchema = true`.
- Migration 1→2 creates `reading_history`. Migration 2→3 repoints entries from duplicate tag rows to the lowest-ID tag, deletes duplicate tag rows, then creates a unique index on `tags.name`. This is historical v3 migration behaviour and must be represented in migration test history; do not rerun or reinterpret it as a v3→v4 strategy.
- `VerseTagEntry` contains its local ID, legacy verse ID, copied book/chapter/verse/text, tag ID, note, created/updated timestamps, nullable remote ID and dirty flag. Its declared foreign key is to Tag with cascade delete; no Verse foreign key is declared in the inspected entity.
- `ReadingHistoryEntry` uses book index as its primary key and stores book, chapter and viewed timestamp.
- Existing sync pulls remote entries before pushing dirty entries, reads from `users/{uid}/entries`, serializes the `VerseTagEntry` data class, and resolves a remote/local conflict by comparing `updatedAt`. Tags are written under `users/{uid}/tags`. No deletion tombstone path was observed in the inspected implementation.
- The checked-in Android CI workflow currently runs a debug APK build and uploads the APK. It does not invoke unit or instrumentation tests.
- Test dependencies are declared in the app Gradle file, but repository code search did not locate a `src/test` test suite at the inspected baseline.
- The README says Room schema JSON should be generated under `app/schemas/` and committed once it appears. Repository search found the README reference but no tracked schema JSON at the baseline.
- The README documents a Gradle CLI build command. The expected `gradle/wrapper/gradle-wrapper.properties` path was not found at the baseline, so a checked-in Gradle Wrapper has not been verified.
- The three paths `.agents/rules/backend-rules.md`, `.agents/rules/frontend-rules.md` and `.agents/rules/verification-rules.md` returned GitHub 404 on both `main` and the design branch. Their current repository presence/location is therefore unverified. No attempt was made to create, alter or delete them.

### CI evidence

Two Android CI runs associated with the baseline commit were returned by GitHub Actions:

| Run | Result | Evidence |
|---|---|---|
| #43 (`48982539013`) | Failed | Build debug APK step failed; setup and secret-injection steps completed; artifact upload skipped |
| #42 (`34300482502`) | Failed | Build debug APK step failed; setup and secret-injection steps completed; detailed log retrieval returned HTTP 410 |

The detailed log for run #43 reports that Gradle could not resolve plugin `org.jetbrains.kotlin.android:1.9.24` from the configured plugin repositories. This establishes a plugin-resolution failure in that CI run. It does **not** establish that the Kotlin plugin version is invalid or that the application source fails compilation. The underlying repository/network/plugin-resolution cause remains unverified. Run #42 has the same failing build step, but its detailed log could not be retrieved, so its root cause is unknown.

**Phase 0 consequence:** baseline CI is not currently a passing build signal. Before changing dependencies or source, reproduce the failure and determine whether it is transient repository/network resolution, repository configuration, or a real version/artifact issue. Do not blindly upgrade Kotlin or AGP to silence an unclassified resolution failure.

### Still not captured

- No local checkout/build was executed by this remote inspection.
- No APK was generated or installed during this work.
- No actual Room v3 database file, SQLite `user_version`, schema snapshot, row counts or sanitized fixture was captured.
- No physical-device regression pass was performed.
- No startup/import/search/memory/battery/thermal measurements were collected.
- No Firebase test project or synthetic remote-document round-trip was exercised.
- No exact upstream KJV source commit/license review was completed.

### Current Phase 0 assessment

<ins>Partial remote source/CI inventory complete; Phase 0 remains open.</ins>

The next safe action is to reproduce the CI plugin-resolution failure and capture the actual baseline database fixture in a controlled local Android environment. Phase 1 test/CI modifications remain blocked until those baseline inputs are available. This prevents us from building migration tests around an invented schema and prevents a test-infrastructure change from masking a pre-existing build failure.


### CI follow-up: retry and source-level failure (2026-12-12)

The failed build job from baseline run #43 was retried. The latest attempt completed dependency/plugin setup and reached Kotlin compilation, then failed in `app/src/main/java/com/johndev/verset/ui/screens/SearchPanel.kt`:

- Line 340, column 13: `Expecting an element`.
- Line 340, column 35: `Unexpected tokens`.
- Line 424, column 2: `Expecting '}'`.
- Failing Gradle task: `:app:kspDebugKotlin`.

The Android CI run for the design branch's latest documentation commit (#58, run ID `49016700202`) independently reached the same source file and reported the same three parser errors. The baseline retry and design-branch run therefore agree on a source-level Kotlin syntax failure. The file blob SHA is identical on `main` and `docs/workspace-ux-spec-v1` (`50072e6b7f5a1d67913da010b348835c8a208cb7`), confirming that the documentation branch did not introduce this failure.

Source inspection indicates the `SearchLevel.Chapters` branch opens at line 228, but the nesting closes the chapter grid and its containing Column without closing the `when` branch before the `is SearchLevel.Verses ->` branch begins at line 340. This is a likely missing closing brace immediately before the Level 3 comment. Treat that as a diagnosis from source inspection, not as a verified fix: no source file was changed and no corrected build was run.

This follow-up supersedes the earlier interpretation that plugin resolution was the only known cause for run #43. The first captured attempt reported plugin resolution trouble; the retried attempt passed setup and exposed the Kotlin parser failure. The evidence now shows that the build is not merely blocked at dependency resolution. Do not upgrade Kotlin or AGP on this evidence. Record the existing source defect as a baseline blocker and resolve it in a separately reviewed, narrowly scoped source-fix step before Phase 1 test infrastructure is added.

### Updated Phase 0 assessment

Remote repository and CI evidence is stronger, but Phase 0 remains open. The baseline application does not currently compile in CI. A local build, real Room v3 fixture, and device regression evidence are still missing. Phase 1 remains blocked until the baseline build blocker is repaired and the actual v3 database fixture is captured; otherwise new tests could merely codify a broken baseline or fabricate migration assumptions.


### CI follow-up: isolated build corrections (2026-12-13)

The source-level blockers identified above were corrected on a dedicated branch based directly on the recorded main baseline. The fixes were intentionally limited to compiler errors and did not alter database declarations, migrations, dependencies, assets, sync code, or runtime features.

| Commit | File | Change |
|---|---|---|
| `b9a0991c600845c922ccef916b122c5bcf387168` | `app/src/main/java/com/johndev/verset/ui/screens/SearchPanel.kt` | Added the missing closing brace for the chapter-search branch |
| `62c71e090870f2dac7582a726e73f4dac1244b27` | `app/src/main/java/com/johndev/verset/ui/screens/MyVersesScreen.kt` | Added the missing `androidx.compose.ui.Alignment` import |

The intermediate build after the SearchPanel correction exposed two additional compiler diagnostics in `MyVersesScreen.kt` (unresolved reference `Alignment` at lines 164 and 451). The import correction addressed both. The final branch comparison against baseline `47e3625709feb51ba87d03c729b50fd3baf676b1` reports exactly two files changed, one line added in each, zero deletions, and two commits ahead. No other source files changed in this correction branch.

### Successful CI evidence

- Workflow: Android CI, run #64, run ID `49067668278`.
- Tested commit: `62c71e090870f2dac7582a726e73f4dac1244b27`.
- Job conclusion: success.
- `Build debug APK`: success.
- `Upload APK`: success.
- Uploaded artifact: `verset-debug-apk`, 24,149,488 bytes.
- Artifact SHA-256 reported by GitHub: `e555109e8d7381d1d921bc08494a92f571db98f7219c7bed6c04698dbe613d71`.
- Run URL: https://github.com/john1183-prog/verset/actions/runs/49067668278

This proves that the corrected source at the tested commit compiles and the workflow uploads its debug APK. The workflow does not run unit or instrumentation tests. The artifact was not installed or exercised on a physical device as part of this remote check.

The correction branch is `fix/my-verses-alignment-import`. It remains separate from `main`; the main branch still points to `47e3625709feb51ba87d03c729b50fd3baf676b1`. The fixes have not been merged. Do not report main as build-green. For Phase 0 database capture, the corrected APK can be used as a test harness because the two changes are syntax/import-only and the Room declarations remain unchanged; the resulting fixture must identify tested source commit `62c71e0`, not mislabel itself as a build from the unmodified main commit.

### Revised Phase 0 assessment

Remote source inventory and CI compilation blocker diagnosis are complete. A corrected, isolated revision now builds and packages successfully in GitHub Actions. Phase 0 is still open because the following evidence is absent:

- A locally captured database created by the app, with its SQLite `user_version` and actual schema verified.
- A sanitized fixture containing only synthetic tags, notes and history.
- A recorded regression pass on a physical device or emulator.
- Startup, search, memory, idle/battery and thermal observations on the target device class.
- A reproducible local build record, including the actual toolchain and dependency-resolution conditions.

Phase 1 test-infrastructure and schema work therefore remain blocked. The next evidence-producing action is to install the exact successful debug artifact on an isolated test installation, populate it with synthetic records, and capture the Room database plus device/environment metadata. Do not uninstall or clear an installation containing personal data to make this capture possible.
