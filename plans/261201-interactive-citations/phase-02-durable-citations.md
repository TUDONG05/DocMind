---
phase: 2
title: "Durable citations, migration và source resolver"
status: completed
priority: P1
dependencies: [1]
---

# Phase 02: Durable citations
## Overview
Lưu câu trả lời và nguồn atomically; mở lịch sử dựa trên snapshot đã được xác thực, không phụ thuộc vòng đời chunks.

## Requirements
- API backend không đổi. Nguồn do app lấy từ selected chunks; model chỉ trả source IDs.
- Snapshot giữ toàn bộ chunk đã gửi model (tối đa 1.200 UTF-16 units); vượt giới hạn phải reject, không truncate; preview UI tối đa 280.
- Locator serializer giới hạn payload 64 KiB/citation, tối đa 256 spans. Chunker xử lý giới hạn trước embedding theo phase 01; persistence reject payload sai hoặc vượt giới hạn, không bỏ spans âm thầm.
- Bảo toàn tin nhắn cũ, phân quyền theo owner và generation session.
- Không đọc file/hash/parse trong Room transaction dài.

## Evidence và control flow
Tiền tố S = `app/src/main/java/com/example/docmind/`.
- `app/src/main/java/com/example/docmind/model/qa/DocumentQaService.kt:13`: hỏi → ensureIndexed → retrieve → API → validate IDs → complete.
- `app/src/main/java/com/example/docmind/model/qa/DocumentQaService.kt:46` reject ID ngoài selected; dòng 52 hiện ghép sources vào content.
- `app/src/main/java/com/example/docmind/model/qa/QaApi.kt:4` QaSource; dòng 6 QaAnswer vẫn giữ contract.
- `app/src/main/java/com/example/docmind/model/repository/DocMindRepository.kt:209` transaction kiểm tra scope/question rồi insert assistant.
- `app/src/main/java/com/example/docmind/model/repository/DocMindRepository.kt:181` replaceQaIndex xóa chunk; không FK citation→chunk.
- `app/src/main/java/com/example/docmind/model/repository/DocMindRepository.kt:234` ownedDocument kiểm tra document owner.
- `app/src/main/java/com/example/docmind/model/local/DocMindDatabase.kt:29` v2, dòng 42 migration1→2; hiện chưa export schema.
- `app/src/main/java/com/example/docmind/model/local/dao/MessageDao.kt:14` REPLACE có thể delete/reinsert; cần tránh làm mất citation bởi cascade.
- `app/src/main/java/com/example/docmind/model/local/relation/Relations.kt:96` CompleteConversation hiện gắn messages; thêm projection citation riêng.

## Architecture / data flow
Contracts mới, chưa có trong source:
- MessageCitationEntity: citationId, messageId, ordinal, documentId nullable, labelSnapshot, evidenceText, fingerprint, sourceVersion, locatorVersion, locatorPayload.
- FK messageId CASCADE; documentId SET_NULL, nullable Long; unique(messageId,ordinal), indexes FK.
- DocumentEntity thêm sourceFingerprint: String?, sourceVersion: String?, indexRevision: Long = 0; DocumentChunkEntity thêm locatorPayload: String?, sourceFingerprint: String?, sourceVersion: String?. Legacy metadata để null; SQL indexRevision DEFAULT 0 phải khớp @ColumnInfo(defaultValue = "0"). locatorVersion nằm trong payload envelope và được snapshot riêng ở citation.
- CitedSourceSnapshot là dữ liệu bất biến trong một lần hỏi; ánh xạ sourceId → document identity + stored chunk metadata.
- answer body chỉ chứa ordinal markers; citations UI đọc relation. Legacy messages không sửa nội dung hoặc parse footer.
- require grounded=true có nguồn hợp lệ; dedup source ID giữ thứ tự; nongrounded không có citation.
- completeQaAnswer nhận answer + snapshots + expected scope/document/index versions, xác thực tất cả rồi insert message và nguồn cùng transaction.
- Load canonical fingerprint ngoài transaction; khi commit so revision/hash đã lưu để loại race delete/reindex. Không hash file trong transaction.
- Resolver nhận citationId và current user/session; kiểm tra message→conversation owner trước đọc evidence/path, lấy owned document.
- Không dùng scope hội thoại hiện tại để chặn lịch sử cùng owner. Khác user luôn deny.
- Hash file hiện tại trước parse; mismatched hash/version → stale, không tự tô vị trí mới.
- State: Loading, Ready(target), DeletedDocument(snapshot), MissingFile(snapshot), StaleSource(snapshot), UnsupportedLocator(snapshot), NoExactLocation(snapshot), AccessDenied.
- Không trả snapshot/path cho AccessDenied; unknown ID báo an toàn. Recheck session sau mỗi suspend.

## Migration / existing data
1. Room v3 explicit migration2→3; giữ migration1→2; không destructive fallback.
2. Tạo citation table/index/FK và nullable metadata ở document/chunk, không gọi mạng trong migration.
3. Vì exportSchema=false trước đây, bật export cho v3 và tạo fixture schema v1/v2 từ DDL thực; không giả định có JSON schema cũ.
4. Với chunk legacy: parse cùng bytes local; chỉ attach locator khi exact canonical match duy nhất và metadata xác minh.
5. Đoạn lặp/khác canonical text không tự chọn match đầu; đánh dấu cần reindex. Reindex từ thao tác rõ ràng; không tự re-embed mọi tài liệu.
6. SourceVersion/index version phải đổi nếu canonical input thay đổi; không reuse embedding của text cũ.
7. Reindex không chạm citation snapshots; xóa document null FK, giữ evidence. Xóa message/conversation/account cascade citations; cache nguồn tương ứng phải được purge.

## Related Code Files / ownership
- Modify: `app/src/main/java/com/example/docmind/model/local/DocMindDatabase.kt:29`, `app/src/main/java/com/example/docmind/model/local/entity/DocumentEntity.kt:23`, `app/src/main/java/com/example/docmind/model/local/entity/DocumentChunkEntity.kt:23`.
- Modify: `app/src/main/java/com/example/docmind/model/local/dao/MessageDao.kt:14`, `app/src/main/java/com/example/docmind/model/local/relation/Relations.kt:96`.
- Modify: `app/src/main/java/com/example/docmind/model/repository/DocMindRepository.kt:181`, `app/src/main/java/com/example/docmind/model/qa/DocumentIndexer.kt:24`, `app/src/main/java/com/example/docmind/model/qa/DocumentQaService.kt:13`.
- Create: `app/src/main/java/com/example/docmind/model/local/entity/MessageCitationEntity.kt`, `app/src/main/java/com/example/docmind/model/local/dao/MessageCitationDao.kt`.
- Create: `app/src/main/java/com/example/docmind/model/source/CitedSourceSnapshot.kt`, `app/src/main/java/com/example/docmind/model/source/CitationResolver.kt`, citation projection models and v3 schema artifacts.
- Modify: `app/build.gradle.kts` để cấu hình KSP room.schemaLocation cho schema v3; lưu schema vào `app/schemas/`, chỉ nối test assets nếu kiểm thử dùng MigrationTestHelper.
- Tests owned here: DB/migration, QA citation persistence, resolver/index backfill tests.
- Existing signatures keep defaults/adapter where needed; no UI/DI wiring edits until phase 04.

## Implementation Steps
1. Validate schema constraints with failing tests; implement migration and explicit inserts (ABORT for new messages; update for existing).
2. Persist canonical metadata from phase 01 without changing API.
3. Replace answer footer construction with structured snapshots and answer-body projection.
4. Keep sourceId mapping alive from retrieve through commit; never recover document identity from label.
5. Preserve completeQaAnswer existing owner/last-question/scope checks and add revision/citation invariants.
6. Add owner-scoped resolver, cancellation, fingerprint invalidation and controlled local legacy backfill.
7. Audit completeQaAnswer/insertMessage callers and existing test fixtures via find_usages before changing signatures.

## Test Matrix
| Lớp | Trường hợp | Expected |
|---|---|---|
| Unit | IDs giả, trùng, nongrounded | reject giả; stable ordinal; no citation |
| Integration | invalid source giữa batch | rollback cả message/citations |
| Room | new DB,1→2→3,2→3 | messages/docs preserved; valid schema |
| Room | delete msg/doc/conversation; UPDATE vs REPLACE | cascade đúng; snapshot survives doc |
| Resolver | owner khác, deleted/missing/stale, duplicate filename | deny an toàn hoặc trạng thái rõ |
| Race | logout/reindex/delete khi hỏi/mở | không commit/hiển thị dữ liệu stale |
| Legacy | unique match, repeating passage, changed text | backfill exact hoặc needsReindex |

## Success Criteria
- [x] Answer/citations all-or-nothing; không orphan/duplicate ordinal.
- [x] Lịch sử cũ byte-for-byte content nguyên vẹn và inert.
- [x] Reindex không làm lịch sử trỏ sang chunk khác.
- [x] Không gọi embed API vì migration/backfill; rebuild có trạng thái rõ ràng.
- [x] Owner được kiểm tra trước resolve và trước xuất kết quả async.

## Risk Assessment / rollback
| Risk | Likelihood × Impact | Mitigation |
|---|---|---|
| Mất lịch sử do migration/REPLACE | Vừa × Cao = High | fixture DB migration; ABORT/update; transactional tests |
| Race scope/session/reindex | Vừa × Cao = High | revision+session checks, cancellation, atomic validation |
| FK doc delete mất snapshot | Vừa × Cao = High | SET_NULL và delete regression |
| Hash input thay đổi giữa parse/render | Thấp × Cao = Medium | immutable bytes/descriptor snapshot + recheck file |
Rollback behavior bằng ngừng ghi/hiển thị nguồn mới nhưng giữ v3. Không mở DB v3 bằng APK chỉ biết v2.
Rollback database chỉ từ backup v2 đã xác minh; không xóa bảng để downgrade tại runtime.

## Kết quả triển khai 2026-12-02
- Room v3 xuất schema tại `app/schemas/`; migration fixtures v1/v2 dựng từ DDL cũ, giữ nguyên assistant/footer khi nâng cấp.
- Snapshot được xác thực với retrieved chunk, document revision/hash/version, lưu cùng answer trong transaction; duplicate callback không tạo bản sao.
- Resolver owner/file/version, document-delete snapshot, history ngoài current scope, reindex race đều đã kiểm thử trên API37.
- QA trust-boundary test đạt: reject ID lạ, dedupe ID trùng giữ ordinal, nongrounded không ghi nguồn.
- Legacy backfill chỉ local exact unique; retry thường không vượt qua trạng thái yêu cầu reindex, explicit rebuild từ Documents mới gọi API.

## Dependencies / unresolved
Blocked bởi phase 01 contract+compatibility classification. Phase 03 dùng resolver; phase 04 nối repository projection vào UI.
Không có câu hỏi sản phẩm mới.

## References
- [Room migration](https://developer.android.com/training/data-storage/room/migrating-db-versions)
- [Room foreign keys](https://developer.android.com/reference/androidx/room/ForeignKey)
