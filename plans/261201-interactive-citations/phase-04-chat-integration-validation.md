---
phase: 4
title: "Chat integration, session safety và release verification"
status: in-progress
priority: P2
dependencies: [2, 3]
---

# Phase 04: Chat integration và validation
## Overview
Nối structured citations với chat, overlay viewer và DI hiện có; kiểm chứng toàn luồng với API giả lập, không gọi Gemini thật.

## Requirements
- Thẻ nguồn có ordinal, filename, vị trí, preview 280 ký tự; full snapshot tối đa 1.200 ký tự xem được.
- Chạm thẻ luôn mở resolver; inline [n] chỉ clickable khi map chính xác tới citation của message.
- Tin nhắn legacy vẫn text nguyên vẹn; không gắn link theo regex footer.
- Đóng nguồn quay lại đúng chat, giữ draft và vị trí cuộn; back đóng viewer trước.
- Loading/error/retry có tiếng Việt và tiếng Anh, hỗ trợ TalkBack và dark/light theme.

## Evidence và control flow
Tiền tố S = `app/src/main/java/com/example/docmind/`.
- `app/src/main/java/com/example/docmind/view/screens/ChatDetailScreen.kt:71`: màn chat nhận dữ liệu và callbacks.
- `app/src/main/java/com/example/docmind/view/DocMindApp.kt:64` factory và ViewModels root; selected conversation ở dòng 78.
- `app/src/main/java/com/example/docmind/viewmodel/ChatViewModel.kt:62` combine session identity với selected conversation.
- `app/src/main/java/com/example/docmind/viewmodel/ChatViewModel.kt:170` gửi QA; `app/src/main/java/com/example/docmind/model/session/UserSession.kt:17` identity/generation.
- `app/src/main/java/com/example/docmind/di/DocMindContainer.kt:16` shared container; `app/src/main/java/com/example/docmind/di/DocMindViewModelFactory.kt:14` tạo ViewModels.
- Existing viewer callers cần giữ: `app/src/main/java/com/example/docmind/view/screens/DocumentsScreen.kt:374`, dòng 378 và 382.
- `app/src/main/java/com/example/docmind/model/repository/DocMindRepository.kt:209` last-question transaction guard có sẵn; kiểm tra duplicate callbacks, không thêm request schema vô ích.

## Architecture / data flow
1. Repository projection messages+citations → ChatViewModel state → message body và thẻ nguồn.
2. Tap(messageId,citationId) → SourceViewerViewModel.resolve(current identity) → state → overlay host.
3. Root giữ chat composed, overlay đặt phía trên nhánh chat thay vì điều hướng sang màn khác.
4. Save route bằng IDs; sau process recreation phải resolve lại owner/file/version. Không lưu path/bytes/bitmap vào SavedStateHandle.
5. SourceViewerViewModel có scope riêng, observe session generation; logout/switch user hủy resolve/parse/render và reset ngay.
6. Shared container chỉ inject resolver; không chứa mutable selected citation hay bitmap.
7. Không cho ViewModel gọi ViewModel. Host chuyển event và state theo MVVM hiện tại.
8. Đổi scope chat không làm nguồn lịch sử cùng owner bị từ chối; đổi conversation có thể đóng overlay để tránh UI lẫn ngữ cảnh.
9. Account/conversation deletion purge citations và caches liên quan; document deletion giữ snapshot theo SET_NULL.
10. Clear cache không xóa tài liệu/citation; không ghi evidence/path vào logs hoặc crash messages.

## Related Code Files / ownership
- Modify: `app/src/main/java/com/example/docmind/view/screens/ChatDetailScreen.kt:71`, `app/src/main/java/com/example/docmind/view/DocMindApp.kt:62`.
- Modify: `app/src/main/java/com/example/docmind/viewmodel/ChatViewModel.kt:62`, `app/src/main/java/com/example/docmind/di/DocMindContainer.kt:16`, `app/src/main/java/com/example/docmind/di/DocMindViewModelFactory.kt:14`.
- Modify: `app/src/main/java/com/example/docmind/view/screens/DocumentsScreen.kt:374` chỉ khi nối text viewer hoặc adapting optional target.
- Create: `app/src/main/java/com/example/docmind/viewmodel/SourceViewerViewModel.kt`, `app/src/main/java/com/example/docmind/view/source/SourceViewerHost.kt`, `app/src/main/java/com/example/docmind/view/source/CitationCard.kt`.
- Modify: `app/src/main/res/values/strings.xml`, `app/src/main/res/values-en/strings.xml` nếu đúng locale folders hiện có; xác minh bằng find_files trước edit.
- Create: SourceViewerViewModelTest, InteractiveCitationTest và các test regression QA/session riêng; không sửa DB/QA test files thuộc phase 02.
- Existing test filenames phải tìm lại trước edit, không tự tạo duplicate test class.

## Implementation Steps
1. Wire dependency và factory theo pattern hiện có; kiểm tra ViewModel lifetime/root ownership trước lưu state.
2. Thêm source cards tách khỏi message content; chỉ map marker hợp lệ, unknown marker để plain text.
3. Overlay host dispatch theo loại file, hiển thị loading/cancel/error và snapshot fallback.
4. Lưu route IDs; restore target qua resolver và lưu scroll bằng viewer state thích hợp. Chat giữ draft bằng rememberSaveable và LazyListState theo conversation; auto-scroll chỉ khi có tin nhắn mới phù hợp, không kéo xuống đáy sau restore hoặc đóng overlay.
5. Nối generation invalidation, conversation/account purge và cache cleanup.
6. Chạy QA API fake happy/error routes; duplicate completion/retry phải không tạo hai answers/citation sets.
7. Kiểm tra regression mở tài liệu thường, scope editor, send/retry và history.
8. Cập nhật tài liệu sử dụng nguồn và giới hạn scan/không xác định vị trí; chỉ sau khi kiểm thử đạt.

## Test Matrix toàn feature
| Level | Cases | Gate |
|---|---|---|
| Unit | locators/ranges/normalization/ordinal/resolver | deterministic, no network |
| Unit ViewModel | logout giữa resolve, tap nhanh, restore IDs | latest route wins, no stale data |
| Room instrumentation | migration paths/FK/delete/rollback/duplicate callback | không mất dữ liệu/nguồn |
| Integration QA fake | retrieved IDs→answer→persist→reopen | body/sources thứ tự đúng |
| E2E | 5 formats, tap→position→highlight→back | exact source+draft/scroll preserved |
| E2E failure | deleted/missing/stale/invalid/denied | lý do rõ, no wrong highlight |
| Lifecycle | rotate, process recreation, switch user | revalidate; user khác không thấy dữ liệu |
| Regression | legacy footer, scope change, reindex, ordinary viewers | giữ hành vi đã định |
| Performance | 300-page bounded fixture, repeated open/close | <=3 page bitmaps; không leak resources |
| Accessibility | TalkBack, dark/light, long filename | controls đọc được, evidence accessible |

## Validation commands (implementation phase only)
Chạy tuần tự qua IDE, không thực thi trong lần lập kế hoạch:
- `.\gradlew.bat :app:testDebugUnitTest`
- `.\gradlew.bat :app:assembleDebug :app:lintDebug :app:compileDebugAndroidTestKotlin`
- `.\gradlew.bat :app:connectedDebugAndroidTest` khi có emulator/device; ghi API và fixture kết quả.
Backend API không đổi; backend tests chỉ regression bổ sung nếu implementation đụng contract.
Không coi compileAndroidTest là đã chạy instrumentation; thiếu device thì nêu phần chưa xác minh.

## Success Criteria / release gate
- [x] Định vị/highlight đạt fixtures API37 của các format; PDF geometry pass, UI cards/markers có kiểm thử.
- [x] Locator giữ định danh block/cell, resolver/fingerprint chặn stale; test đoạn lặp/reindex/owner đạt.
- [x] Reopen lịch sử giữ nguồn; source ngoài current scope vẫn mở khi cùng owner.
- [ ] Dismiss/rotate/process restore giữ draft và scroll; logout xóa toàn bộ viewer state/cache.
- [x] Dữ liệu cũ giữ nguyên; invalid citation rollback cả transaction.
- [ ] All required commands qua, manual source comparison có bằng chứng; ghi limitations còn lại.
- [x] Fallback minh bạch, không dùng làm chứng cứ native-highlight done.
- [x] File/schema/API và thay đổi viewer so với kế hoạch đã được ghi trong các kết quả triển khai.

## Risk Assessment / rollback
| Risk | Likelihood × Impact | Mitigation |
|---|---|---|
| Cross-user content từ async/cache | Vừa × Cao = High | generation gate mọi suspend, cache viewer-owned, session tests |
| Root early return làm mất overlay/chat state | Vừa × Cao = High | compose host cùng nhánh chat, restoration E2E |
| Citation bị hiểu thành xác nhận đúng | Vừa × Vừa = Medium | label “đoạn căn cứ”, evidence và source rõ |
Rollback bằng tắt click/overlay và giữ text+snapshot đọc được, giữ DB v3. Không tự downgrade Room.
Nếu phát hiện quyền truy cập sai: chặn resolver entry point trước, hủy cache/session tasks rồi phát hành bản sửa.

## Kết quả triển khai 2026-12-02
- Structured source cards và marker `[n]` chỉ ánh xạ tới citation của message, host mở overlay và giữ chat trong composition.
- Stable conversation ID được truyền riêng cho state bản nháp/cuộn; không dùng ID nullable từ Room projection đang tải. Compose restoration test đã qua khi details chuyển null rồi tải lại.
- SavedStateHandle lưu conversation/owner; route nguồn chỉ lưu message/citation ID. Factory vẫn hỗ trợ bare ViewModelStore không có SavedState owner.
- Full instrumentation: 53 đạt, 0 lỗi trên API37. Sau đó bổ sung trust-boundary QA: class 2 test đạt (1 test cũ chạy lại), tổng 54 ca thiết bị riêng biệt đã được kiểm chứng; không tuyên bố một lượt full 54. Unit/assemble/lint cuối: thành công, 59 unit test đạt, 1 bỏ qua.
- Chưa xác minh process-death end-to-end của toàn Activity, API24 và TalkBack/theme thủ công; giữ các tiêu chí rộng tương ứng chưa hoàn thành.

## Dependencies / unresolved
Blocked bởi persistence phase 02 và targeted viewers phase 03. Không có phase song song sửa chung file.
Chỉ câu hỏi kỹ thuật PDF spike ở phase 01 còn cần thực nghiệm; không yêu cầu thêm quyết định người dùng trước triển khai.
