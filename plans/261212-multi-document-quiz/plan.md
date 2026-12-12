---
title: "Multi-document quizzes with 1–50 questions"
description: "Use the selected chat source set and configurable counts without losing existing quiz history."
status: completed
priority: P1
effort: 8h
branch: feature/document-quiz
tags: [quiz, room, chat, gemini]
created: 2026-12-12
---

# Multi-document quizzes with 1–50 questions

## Scope and approval

User approved implementation of combined quizzes from the current chat document scope, quick counts 5/10/20, custom integer 1–50, source labels and clear insufficient-content errors. No timer, difficulty, bulk backend API, background jobs or changes to existing answer colors.

Previous quiz plan is completed: `plans/261212-document-quiz/plan.md:1`. This is its extension, not a replacement. No blocking unfinished quiz plan discovered. Project AGENTS.md and docs/development-rules.md were not returned by IDE discovery; no additional rules inferred.

## Verified existing flow

- Chat request interception precedes normal QA in `app/src/main/java/com/example/docmind/viewmodel/ChatViewModel.kt:40`. Preparation reads owned scoped documents, optional filename selection, records the question/acknowledgement, then publishes a one-shot launch request at `app/src/main/java/com/example/docmind/viewmodel/ChatViewModel.kt:222`.
- Choice consumption at `app/src/main/java/com/example/docmind/viewmodel/ChatViewModel.kt:252` rechecks session generation, selection token, conversation and scope revision. Its two production callers are `app/src/main/java/com/example/docmind/view/DocMindApp.kt:154` and `app/src/main/java/com/example/docmind/view/DocMindApp.kt:166`; both are replaced by one automatic whole-set consumption path.
- Single-document generation at `app/src/main/java/com/example/docmind/model/qa/DocumentQuizService.kt:16` extracts canonical content, calls API, validates evidence and rechecks fingerprint before repository creation.
- Persistence at `app/src/main/java/com/example/docmind/model/repository/QuizRepository.kt:14` is transactional; list/get/answer/submit are at lines 37/42/46/62 of the same file. Ownership currently checks only the anchor document. Room version 5/migration registration are `app/src/main/java/com/example/docmind/model/local/DocMindDatabase.kt:38` and `app/src/main/java/com/example/docmind/model/local/DocMindDatabase.kt:99`.
- Binary questions currently version 1 and 600,000 hex-character cap at `app/src/main/java/com/example/docmind/model/quiz/QuizPayloadCodec.kt:9`. Questions/answers decode count is capped at 10 at lines 27/41/49 of that file.
- API validation currently accepts only 5/10 at `backend/src/main/kotlin/com/example/docmind/backend/Application.kt:104`; generator selects parts, issues structured output requests and validates evidence IDs at `backend/src/main/kotlin/com/example/docmind/backend/DocumentQuizGenerator.kt:12`, `backend/src/main/kotlin/com/example/docmind/backend/DocumentQuizGenerator.kt:62` and `backend/src/main/kotlin/com/example/docmind/backend/DocumentQuizGenerator.kt:138`.
- Existing UI count chips at `app/src/main/java/com/example/docmind/view/screens/QuizScreen.kt:115`; submitted green/red radio behavior at `app/src/main/java/com/example/docmind/view/screens/QuizScreen.kt:202` must remain unchanged.

## Architecture and data contracts

### Input → generation → persistence → display

1. Chat parser validates requested count before AI work: default 5, integer 1–50 only; no clamping, decimals, negative/overflow or silent substitution. Explicit filenames still narrow the source set; otherwise use every document in the current selected scope. Limit 10 unique sources. If count is smaller than source count, reject with quiz_count_sources and ask for at least that many questions; never silently omit selected documents.
2. Chat one-shot request is atomically consumed and revalidated against current ownership, generation, conversation, scope revision and exact source IDs. Automatic launch replaces the document-choice dialog.
3. Service sorts unique source IDs into a canonical immutable set. Resolve ownership, extract each canonical source using existing limits and a two-million-character aggregate limit across all sources, retain fingerprints/version, allocate count by quotient/remainder across sorted sources. Every selected source receives at least one question; total equals requested count.
4. Sequential per-source API calls reuse single-source POST /quiz. Backend now accepts 1–50, internally requests at most 10 questions per Gemini batch, includes prior question text as untrusted exclusion data within that document, and verifies global exact count/distinct questions before returning. Single-question chunk sampling has a dedicated branch, avoiding division by zero. Existing evidenceId lookup continues producing verbatim public evidence.
5. Service annotates every question with trusted source ID/name from local resolved sources, not model output; validates total/global distinctness/evidence; rechecks all sources/fingerprints and cancellation. One atomic repository transaction checks all ownership again and stores attempt plus every source. Any failed source, malformed output, duplicate or cancellation means no partial attempt.
6. UI shows source count/names and per-question source label; immutable results, draft resume, history and green/red answer circles remain unchanged.

### Public/client API

Keep POST /quiz body and response shape compatible; extend questionCount to 1..50. Existing 5/10 clients still work. Add allowlisted quiz_insufficient error with HTTP422. Schema questions minItems=0, maxItems=batchCount so empty output is expressible; accept exactly batchCount or empty only, empty maps to quiz_insufficient, all other malformed/short output remains response error. Do not retry quota or fabricate questions.

Per-request deadline remains 900 seconds, each Gemini batch remains bounded; app cancellation disconnects current HTTP. Sequential source work limits concurrency and cost. Service operation has a 15-minute overall timeout, translated to a user-visible recoverable error, to prevent 10 sources each consuming a full independent deadline. Allow /quiz responses up to 2 MiB only; preserve other endpoint response limits. No document text or credentials logged.

### Models/storage compatibility

- New QuizSource(documentId, documentName, sourceFingerprint, sourceVersion).
- Append nullable sourceDocumentId/sourceDocumentName with defaults to QuizQuestion; both null or both valid. Append sources: List<QuizSource> = emptyList() to QuizAttempt. Existing positional constructors retain meaning.
- Keep anchor documentId/name/fingerprint/version for compatibility, deterministically the first sorted source.
- New Room 6 QuizAttemptSources junction: primary key (quizId,documentId), FK attempt CASCADE, FK document CASCADE, snapshot name/fingerprint/version, indexed documentId. Migration 5→6 creates table and inserts one source row per old attempt from existing snapshot fields; no destructive fallback.
- Delete-any-source policy: AFTER DELETE ON QuizAttemptSources deletes OLD.quizId from QuizAttempts. Source document FK cascade therefore deletes whole attempt; deletion already cascading from attempt safely deletes an absent parent (no-op). Install identical trigger in migration and fresh database callback; use shared callback for in-memory test builders. Test all cascade orders and reopen.
- Repository create(userId,sources,questions) and list(userId,documentIds) overloads; retain old single-source create/list adapters. All reads/answer/submit validate every source owner, never merely anchor. History requires exact canonical source set, not overlap or anchor match.
- Codec version 2 writes source labels and reads versions 1/2. Version 1 has no source fields; repository hydrates old questions from migrated anchor. Answers remain backward-readable. Bound count at 50. Write framed Base64 v2 (for example b2:) and retain legacy hex v1 reader; cap encoded input at 2.5 million characters and decoded bytes at a calculated bound. Maximum-field 50-question Unicode payload must fit a Room CursorWindow row below 2 MiB; test that worst case, not only ordinary ASCII. Base64 reduces the approximately 2.6-million-character worst-case hex to approximately 1.8 million. Preserve trailing-byte, invalid version/index/length rejection. Question labels bounded to filename length.
- VM append documentIds to state, keep anchor field compatibility, save source IDs/count/owner/attempt in SavedStateHandle, compare exact source identity plus operation generation after suspension. Shared VM/service/repository instances contain no per-operation mutable source state.

Lifetime evidence: repository/service are container singletons at `app/src/main/java/com/example/docmind/di/DocMindContainer.kt:25`; VM construction is retained by factory at `app/src/main/java/com/example/docmind/di/DocMindViewModelFactory.kt:24` and `app/src/main/java/com/example/docmind/di/DocMindViewModelFactory.kt:37`. Keep generation snapshots local; do not store source-specific state in singleton services.

## Phases, dependencies and exclusive ownership

| Phase | Owner | Exclusive files | Blockers | Done |
|---|---|---|---|---|
| 1 Data contract/migration | data worker | QuizModels.kt, QuizPayloadCodec.kt, QuizAttemptEntity.kt/new source entity, QuizAttemptDao.kt, QuizRepository.kt, DocMindDatabase.kt, schema6, codec/model/repository/migration tests | Agreed contracts above | Old draft/results survive; 50-question roundtrip; ownership and delete-any-source verified |
| 2 Backend counts/batches | backend worker | backend Application.kt, DocumentQuizGenerator.kt, backend quiz generator/route tests | Count/error contracts above | 1,20,50 exact questions; max10/batch; empty yields quiz_insufficient; 0/51 rejected; 1 has no divide-by-zero |
| 3 UI/VM | UI worker | QuizViewModel.kt, QuizScreen.kt, QuizViewModelTest.kt, QuizUiTest.kt | Phase1 signatures, root string IDs | 5/10/20/custom input, exact source-set restore/history; source labels; no answer color regression |
| 4 Chat/service integration | root | ChatQuizRequest.kt, ChatViewModel.kt, DocMindApp.kt, DocumentQuizService.kt, QaApiClient.kt, localized quiz_strings.xml, parser/chat/service/API tests | Phase1 overloads, Phase2 backend contract; in parallel with3 via agreed signatures | 2-doc chat20 auto-opens, distribution10+10, no picker; race guards/atomic failures pass |
| 5 Verification/docs | root/reviewer | docs/document-quiz.md, journal and this plan status; review is read-only | Phases1–4 complete, no concurrent builds | Focused tests then full relevant build/lint; actual emulator combined quiz persists/resumes/submits |

No worker may edit another owner's files. Tests owned with their production module. Root serializes Gradle/device/shell commands. No commit/push/new branch requested for this extension.

Root integration call sites explicitly: QuizViewModel.open/startFromChat/load/selectCount/generate/openAttempt/selectAnswer/submit/showHistory/runOperation in `app/src/main/java/com/example/docmind/viewmodel/QuizViewModel.kt:63`, `app/src/main/java/com/example/docmind/viewmodel/QuizViewModel.kt:73`, `app/src/main/java/com/example/docmind/viewmodel/QuizViewModel.kt:84`, `app/src/main/java/com/example/docmind/viewmodel/QuizViewModel.kt:97`, `app/src/main/java/com/example/docmind/viewmodel/QuizViewModel.kt:103`, `app/src/main/java/com/example/docmind/viewmodel/QuizViewModel.kt:118`, `app/src/main/java/com/example/docmind/viewmodel/QuizViewModel.kt:126`, `app/src/main/java/com/example/docmind/viewmodel/QuizViewModel.kt:138`, `app/src/main/java/com/example/docmind/viewmodel/QuizViewModel.kt:153`, `app/src/main/java/com/example/docmind/viewmodel/QuizViewModel.kt:183`. These are the 10 production VM operations tied to single-anchor identity today.

## Execution status

- [x] Phase 1: data contracts, Room 6 additive migration/junction/cascade and backward-readable codec implemented.
- [x] Phase 2: backend 1–50 counts, ≤10-question batches and insufficient-content error implemented.
- [x] Phase 3: UI/VM quick/custom counts, multiple sources and result labels implemented.
- [x] Phase 4: chat whole-scope launch, per-source generation and atomic persistence integration implemented.
- [x] Phase 5: core gates, 13-class instrumentation, final UI/build/lint rerun and review passed; live two-source generation/persistence/draft resume verified after manual retry. Submission/grading/review covered by instrumentation, not performed on the user's live draft.

Directory scan found only `plan.md`; no separate phase files to reconcile. All five phases complete. Acceptance evidence is distinguished between automated and live checks below.
Guide and backend API documentation updated; journal: `docs/journals/261212-multi-document-quiz.md`. No commit/push performed.

Verified intermediate results from root:
- Shell 88 exit 0: app unit tests, backend tests, debug build, Android test compilation and lint (93.942s).
- Shell 89 exit 0: focused 13-class instrumentation (72.471s). Exact test totals unavailable through IDE report access; no per-test totals claimed.
- Fixtures cover max-50 Unicode CursorWindow payload, repository/migration, all-source ownership/cascade and atomic source failure.
- Review found short command “tạo 20 câu” was not recognized; fixed, tested and approved on rereview.
- Full source names added to setup UI (`quiz_source_list`), with a test beyond two display lines. Final build/lint/UI rerun passed (shell 90 exit 0, 104.097s). Final review approved shorthand and full source-name list.
- First live two-file/20-question launch skipped the picker; source one completed, source two failed. No partial attempt was saved. Cause remains unknown; no proven provider/network explanation.
- Manual retry on the same two actual files with “tao20cau” succeeded: first 10 questions at 16:01:01.700–16:01:08.699, next 10 at 16:01:08.791–16:01:13.416, about 11.7 seconds total. API 37 UI showed 0/20 and two sources. Back to history displayed draft 0/20; reopening resumed it. Left unanswered and unsubmitted for the user.
- Safe GeminiGateway WARN diagnostics now report only non-200 status or unexpected exception class; no source text, keys or filenames. Fresh backend tests and staged/unstaged whitespace checks passed (shell 95 exit 0, 5.89s).
- Live check confirms generation, persistence and draft resume. Grading/submission/source-result behavior is covered by instrumentation; every live answer's semantic correctness was not assessed.

## Risks and mitigations

| Phase | Likelihood × impact | Failure | Mitigation |
|---|---|---|---|
| 1 | Medium × High | Old payload/history lost; source deletion leaves leaked quiz | Additive migration, fixed v1 fixtures, all-source ownership, fresh/migrated trigger/cascade tests |
| 2 | High × High | 50 questions truncate/time out or repeat | Batch≤10, explicit prior question exclusions, exact global duplicate check, cancellation/deadline, no partial persistence |
| 2 | Medium × High | Insufficient facts coerced into invented quiz | Empty array legal schema, explicit insufficient error, never weaken evidence checks |
| 3/4 | Medium × High | Stale scope/session launches or saves wrong source set | Existing selection token + session generation + exact source IDs; fingerprint recheck all sources; operation token after suspension |
| 3 | Medium × Medium | Invalid typed count silently uses previous valid count | Keep raw input/error, disable generate for invalid value; preserve input across recreation |
| 4 | Medium × High | 10 sources multiply memory/cost/time | Sequential extraction/network, max10sources/max50questions, reject count<sourcecount, bounded overall timeout; disclose representative coverage |
| 5 | Low × Medium | Testing claims exceed actual live verification | Record exact commands/results and source counts, no semantic accuracy claims from HTTP success |

## Test matrix

- Unit: parser1/5/10/20/50, default,0/51,negative,decimal,overflow; source allocation exact totals/each≥1/count<sourcecount; codec v1/v2 Unicode max50 and malformed/oversize/trailing data; scoring50; question/source pair validation.
- Backend: route accepts1..50 integer only; 20/50 batched≤10; 1question with manychunks; distinct across batches; schema empty allowed; insufficient vs malformed; correct evidence ID mapping; invalid answer/options/finish reason; existing5/10 behavior.
- Instrumented persistence: migrate populated5→6 preserving draft/results; fresh callback installed; exact-set history order-independent; ownership all sources; delete non-anchor and anchor cascade; answer/submit immutable; payload labels survive restart.
- Service/API integration: 2docs20→10+10,3docs20→7+7+6,1doc50; failure in second source saves nothing; sourcechanged/deleted/logout/cancel; duplicate across docs rejected; API2MiB bound and cancellation preserved; no hidden source omission.
- VM/Compose/chat: quick20/custom37; invalid typing disables action; restored37+allIDs; same-source-set history; automatic two-file launch; explicitfilename narrows; scopechange/leave/reenter/newrequest token blocks stale launch; source labels; correctgreen/wrongred circles unchanged in light/dark.
- E2E emulator: chat with2selectedsources requests20, no picker, creates20 with both source labels; answer/resume/submit/review; retry after configured insufficient source. Live generation verifies mechanics, not every answer's factual correctness.
- Gates: backend tests, app unit, assembleDebug, compileDebugAndroidTestKotlin, lintDebug, focused connected tests, diff whitespace. No unrelated failures fixed.

## Rollback

- Before Room6 ships: revert owned changes together and restore known-good backend/client5/10 behavior; preserve existing uncommitted/user edits.
- After Room6 used: do not downgrade schema or delete DB. Roll back UI/chat generation behind existing single-source behavior while retaining schema6, codecv2 reader and migration. Older APK cannot safely open6; ship forward compatibility patch rather than destructive downgrade.
- Backend can roll back only after new count generation disabled in client; otherwise 1/20–50 requests fail validation. Existing5/10 compatibility retained throughout.
- No attempt stored until all generated questions validated; failed or cancelled operations need no data cleanup. No destructive source rewriting.

## Measurable acceptance

- [x] “Tạo20câu” with2selecteddocs launches automatically and stores exactly20,10perdoc.
- [x] Quick5/10/20 plus every custom integer1–50 accepted; invalid counts cannot generate.
- [x] More sources than questions and >10sources produce actionable messages with no AI request.
- [x] Every generated question displays trusted source name and unchanged evidence after reload.
- [x] Room5 drafts/results readable after migration; deleting any source removes combined quiz.
- [x] All-source ownership/session/scope/fingerprint guards and no-partial-save tests pass.
- [x] Existing radio green/red results and single-document entry remain working.
- [x] Test/build/lint results recorded; no commit/push without request.

## Unresolved questions

None blocking. Deliberate MVP tradeoff: allocation is equal by document count, not content length; insufficient content in any selected source fails the whole request with a specific explanation rather than redistributing silently.
