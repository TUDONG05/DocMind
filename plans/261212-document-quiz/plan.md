---
title: Document quizzes
status: completed
priority: P1
effort: medium
branch: feature/document-quiz
tags: [quiz, gemini, room, android]
created: 2026-12-12
---
# Document quizzes

Reviewed by planner before implementation. User authorized a new branch and implementation.

## Acceptance
- Open a document quiz from the document library; generate 5 or 10 questions in app language.
- Four distinct answers, one correct answer, explanation and verbatim supporting document excerpt per question.
- Invalid AI output fails generation without persisting a partial quiz.
- Persist drafts and each answer in Room; reopen to resume after closing/recreating app.
- Submit only when every question is answered. Compute score from stored answers; submitted attempts are immutable.
- Show correct answers, explanations and evidence after submission; retain attempt history.
- Enforce document/account ownership, cascade deletion and cancel/suppress stale session results.
- Route chat quiz commands before embeddings/RAG; default to 5 or accept 5/10, reject unsupported/overflow counts without misrouting definition questions.
- Resolve owned documents within conversation scope, including unindexed files; single file opens immediately, multiple files require choice, full filename selects directly.
- Invalidate one-shot document choices across navigation, dismiss, new requests, scope/session changes or conversation deletion; retry failed commands without duplicate user messages.

## Scope
Kotlin Compose/MVVM/manual DI/Room and existing Ktor Gemini backend. Reuse document extraction: max 15 MiB, 300 PDF pages, 2 million text characters. Backend request limit: 16 MiB.
No timers, difficulty levels, export or leaderboards. Follow-up adds imperative Vietnamese/English quiz commands in chat, reusing the existing quiz UI/backend.
Existing summary, RAG, settings and authentication contracts remain compatible.
Long documents use evenly distributed source parts; questions do not assess every section.

## Phases
- [x] 1. Backend `/quiz` strict JSON contract and Gemini generation with selected original chunks.
- [x] 2. Quiz models, validation, Room v5 additive migration, transactional QuizRepository and test implementation.
- [x] 3. DocumentQuizService, QaApiClient, QuizViewModel, Compose quiz screen, library entry and DI.
- [x] 4. Independent review and verification: backend/unit/lint/build, Room migration and emulator draft/submission/review flow passed. Review cancellation issue fixed; rereview reported no blocker.
- [x] 5. Documentation and progress sync: user guide and decision journal written.

- [x] 6. Follow-up chat command routing, scoped document selection and start-from-chat integration: parser, ViewModel, entry-token race and regression verification passed; three review findings fixed and focused rereview reported no blocker.

- [x] 7. Live Gemini evidence fix: generation, persistence, display, targeted regression and latest lint verified.

Only `plan.md` exists in this plan directory; no separate phase files to reconcile. Progress: 7/7 phases. Initial and follow-up verification are recorded separately below.

## Contract
`POST /quiz {title,content,language,questionCount:5|10}`
Response `{questions:[{question,options:[four strings],correctAnswerIndex:0..3,explanation,evidence}]}`.
Existing Gateway and QaApi gain compatible default methods.
Room QuizAttempts stores owner/document references and frozen questions, answers, source fingerprint/version, createdAt/submittedAt.
Source fingerprint rechecked before saving generated attempt.

## Verification and remaining work
Chat follow-up verification completed. No backend contract change. The entry token is captured before preparing a request to prevent leave/reenter-same-conversation races; choice consumption revalidates document scope and session.

Verified by root implementer on 2026-12-12:
- `:backend:test :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin :app:lintDebug` passed (2m33s).
- Targeted 12-class `:app:connectedDebugAndroidTest` passed on API 37 emulator (52s): quiz service/UI/ViewModel, HTTP cancellation, API parsing, repository, migration and existing document/chat regression coverage.
- Checks covered stalled HTTP cancellation under 3s, source changes/deletion, owner isolation/cascade, draft resume, submission and immutability. Room schema `5.json` generated.
- Independent review found network cancellation issue; fixed and rereviewed without blockers. `git diff --check` passed before final docs sync.

Follow-up results verified by root implementer:
- App unit tests: 76 total, 75 passed, 0 failed, 1 existing Windows symlink skip.
- Selected instrumentation: 13/13 passed, 0 skipped (5 chat routing, 3 quiz ViewModel, 1 UI, 2 summary and 2 QA tests).
- Build, Android test compilation and lint passed (initial run 2m7s). Final unit/instrumentation rerun recompiled the latest parser and passed (31s), covering negative/fractional/overflow counts.
- All three follow-up review findings fixed; focused rereview reported no blocker.

## Live Gemini evidence follow-up
The original 6,728-character Markdown file produced an actual Gemini HTTP 200 for `/quiz` with 10 questions, but backend `stage=evidence` rejected its quote mismatch. Exact source quoting by the model was unreliable despite valid JSON.

Backend now constructs exact source passages up to 1,500 characters and asks Gemini for an enum `evidenceId`; strict server lookup returns the unchanged public `evidence` field. Android uses `/quiz`-specific allowed response codes and a dedicated invalid-response message so this failure no longer masquerades as a network problem.

Fresh results verified by root implementer:
- App unit tests, debug build and Android test compilation passed (shell 78 exit 0).
- All backend tests plus instrumentation `QuizApiClientTest`, `QuizViewModelTest`, `QuizUiTest` passed (shell 79 exit 0).
- Independent review reported no blockers.
- Actual same-file generation succeeded on API 37 emulator in 6.3 seconds (15:16:10–15:16:17), persisted and displayed 10 questions. UI remains at 0/10, unsubmitted for the user.
- Fresh `:app:lintDebug` passed (shell 82 exit 0, BUILD SUCCESSFUL in 1m19s); `git diff --check` passed (exit 0).

The live run confirms generation, persistence and display, not semantic correctness of every answer. Feature owner must assess all questions and explanations before making factual-quality claims.

## References
- [Feature guide](../../docs/document-quiz.md)
- [Decision journal](../../docs/journals/2026-12-12-document-quiz.md)
