---
title: "Nguồn trích dẫn tương tác cho DocMind"
description: "Chạm nguồn của câu trả lời để mở đúng vị trí và làm nổi bật đoạn tài liệu đã được dùng làm căn cứ."
status: in-progress
priority: P2
effort: 48h
branch: feature/interactive-citations
tags: [android, rag, citations, room, document-viewer]
created: 2026-12-01
blockedBy: []
---

# Nguồn trích dẫn tương tác

## Mục tiêu và phạm vi
- Người học chạm thẻ nguồn [1] → xem tên tài liệu, vị trí, toàn bộ đoạn căn cứ → mở đúng trang/đoạn/ô và thấy highlight.
- Hỗ trợ PDF có lớp chữ, DOCX, XLSX, TXT, MD đang dùng cho QA; PDF scan không thêm OCR.
- Highlight phần tài liệu cung cấp cho model, không khẳng định từng câu AI đã được chứng minh đúng.
- Giữ API Gemini/backend, kiến trúc MVVM và DI thủ công. Không thêm Navigation 3, Hilt, AI local hay dịch vụ cloud.
- Triển khai từ `origin/develop` tại `de4b367` trên nhánh `feature/interactive-citations` (2026-12-02).

## Hiện trạng trước triển khai đã đối chiếu
Tiền tố mã nguồn `S = app/src/main/java/com/example/docmind/`; mọi đường dẫn S bên dưới là đường dẫn repo tương đối.
- `app/src/main/java/com/example/docmind/model/qa/DocumentQaService.kt:13`: hỏi → embedding → index → retrieve → answer; source ID ở dòng 29, kiểm tra ID dòng 46; đoạn cuối nguồn đang ghép vào chuỗi trả lời dòng 52.
- `app/src/main/java/com/example/docmind/model/repository/DocMindRepository.kt:209`: lưu assistant trong transaction sau kiểm tra owner/question/scope; `app/src/main/java/com/example/docmind/model/repository/DocMindRepository.kt:181` xóa và tạo lại chunks khi index.
- `app/src/main/java/com/example/docmind/model/local/entity/MessageEntity.kt:23`: chưa có citation riêng; `app/src/main/java/com/example/docmind/model/local/DocMindDatabase.kt:29`: Room v2, migration 1→2 tại dòng 42.
- `app/src/main/java/com/example/docmind/model/qa/DocumentTextExtractor.kt:68`: PDF có số trang; DOCX/XLSX nối chuỗi ở dòng 86 làm mất vị trí; `app/src/main/java/com/example/docmind/model/qa/RagMath.kt:11` chia 1.200 ký tự, overlap 180.
- `app/src/main/java/com/example/docmind/view/screens/PdfViewerDialog.kt:56`, `app/src/main/java/com/example/docmind/view/screens/WordViewerDialog.kt:60`, `app/src/main/java/com/example/docmind/view/screens/ExcelViewerDialog.kt:63`: chưa nhận target.
- `app/src/main/java/com/example/docmind/util/ExcelParserUtils.kt:284` bỏ số hàng thực; `app/src/main/java/com/example/docmind/util/WordParserUtils.kt:15` chưa giữ block ID; `app/src/main/java/com/example/docmind/util/PdfRenderUtils.kt:22` render toàn bộ trang.
- `app/src/main/java/com/example/docmind/view/DocMindApp.kt:64` tạo ViewModel tại root; `app/src/main/java/com/example/docmind/di/DocMindContainer.kt:30` là singleton: không lưu target/session riêng của người dùng trong parser/container.

## Quyết định kiến trúc
1. Canonical text + bản đồ vị trí dùng chung cho index và viewer; UTF-16 offsets, typed locator có phiên bản. PDF ánh xạ ký tự→glyph→hình chữ nhật, không đoán từ số ký tự.
2. Citation bất biến thuộc message: snapshot tên/đoạn đầy đủ, fingerprint bytes, phiên bản extraction, typed locator. Không liên kết chunk ID dễ bị xóa.
3. Room v3: message FK CASCADE, document FK nullable SET_NULL; xóa tài liệu giữ snapshot nhưng nguồn không còn mở được.
4. Chỉ nguồn nằm trong tập retrieve và được API trả ID hợp lệ mới thành citation. Không parse footer, đoán theo tên file hoặc nhận tọa độ từ LLM.
5. Overlay viewer giữ chat còn trong composition; route lưu citation ID/message ID, resolver kiểm tra user và file tại thời điểm mở.
6. Native highlight là tiêu chí hoàn thành. Khi không định vị được phải báo rõ và cho đọc snapshot; không tô vị trí gần đúng.

## Luồng dữ liệu
```text
File bytes → fingerprint + canonical text/location map → chunks + locators → Room/index
Question → retrieve selected chunks → unchanged QaSource/API → validated source IDs
→ answer body + citation snapshots → one Room transaction → message/citation UI
Tap citation ID → owner/session check → file fingerprint + locator validation
→ viewer target → scroll to page/block/cell/range → evidence highlight
```
Chi tiết contracts, trạng thái lỗi và migration nằm trong các phase.

## Phases và ownership
| Phase | Deliverable | Chặn bởi | Effort | Chủ sở hữu | Trạng thái |
|---|---|---|---|---|---|
| [01](phase-01-canonical-locators.md) | Canonical locators và PDF feasibility gate | Không; fixtures sẵn sàng | 16h | Parser/index metadata | Hoàn thành |
| [02](phase-02-durable-citations.md) | Room v3, atomic citations, resolver | 01 contract được chốt | 12h | Persistence/QA | Hoàn thành |
| [03](phase-03-targeted-viewers.md) | Viewer định vị và native highlight | 01 PDF gate + 02 resolver | 12h | Viewer/rendering | Đã triển khai; còn xác minh API24 |
| [04](phase-04-chat-integration-validation.md) | Tích hợp chat, session/lifecycle, regression | 02 + 03 | 8h | UI/DI/release | Đã triển khai; còn kiểm tra thủ công |
Ước lượng 48 giờ kỹ thuật, chưa gồm chờ review; PDF spike có thể làm thay đổi ước lượng.
Các phase thực thi tuần tự. Mỗi file production có một phase sở hữu; test chung chỉ phase 02 sửa DB/QA, phase 04 thêm test end-to-end riêng; không giao sửa đồng thời.

## Tương thích và rollback
- Tin nhắn cũ giữ nguyên text, footer nguồn cũ đọc được nhưng không có liên kết suy đoán.
- Chunks cũ nullable locator; chỉ backfill local khi khớp duy nhất với cùng file; khác canonical text phải reindex có thông báo.
- Reindex không phá snapshot lịch sử. Citation không còn khớp file chuyển trạng thái stale.
- Rollback hành vi bằng tắt entry point tương tác, giữ Room v3; không hạ DB về v2 hoặc destructive migration.
- Chỉ khôi phục DB backup v2 khi hạ APK có chủ đích, chấp nhận mất dữ liệu tạo sau backup; xem rollback từng phase.

## Definition of done
- [x] Fixtures API37 định vị đúng trang/block/cell/range và highlight, không chọn nhầm đoạn lặp; PDF native chỉ font nhúng ánh xạ được.
- [ ] Đóng viewer giữ draft, cuộn chat; xoay màn hình khôi phục citation; logout đóng viewer và hủy tác vụ.
- [x] Migration 1→2→3, 2→3, DB mới bảo toàn dữ liệu; owner/FK/atomic rollback đều qua.
- [x] File thiếu/đã xóa/đổi nội dung, locator lạ và không tìm được vị trí có trạng thái rõ ràng; không crash hoặc highlight nhầm.
- [ ] Renderer chỉ giữ tối đa ba page bitmap; kiểm tra cancellation và giải phóng tài nguyên trên API 24 và API 35+.
- [ ] Unit/instrumentation/E2E matrix trong phase 04 qua; không cần gọi Gemini thật.

## Kết quả triển khai 2026-12-02
- Nhánh `feature/interactive-citations` từ `origin/develop` tại `de4b367`; đã triển khai bốn phase, hai phase nền tảng hoàn tất.
- Unit/assemble/lint thành công: 59 unit test đạt, 1 bỏ qua, không lỗi. Thiết bị API37: full 53/53 đạt; QA bổ sung chọn lọc 2/2 đạt, tổng 54 ca riêng biệt.
- Native PDF đã qua raster fixtures xoay/crop/Unicode với ngưỡng 2 px; font không nhúng/không hỗ trợ có fallback rõ. Renderer từng trang có ca 300 trang và cancellation/resource cleanup.
- Checklist các phase: 20/23 tiêu chí đã xác minh (khoảng 87%). Còn xác minh API24, process-death toàn Activity và TalkBack/dark-light thủ công; kế hoạch giữ `in-progress`, không đánh dấu toàn bộ release gate hoàn tất.
- Báo cáo chi tiết: [Tiến độ triển khai](reports/pm-261202-interactive-citations.md); hướng dẫn: [Nguồn tương tác](../../docs/interactive-citations.md).

## Rủi ro và câu hỏi còn mở
Rủi ro cao nhất: phép biến đổi tọa độ PDF; phase 01 bắt buộc chứng minh bằng fixtures trước phase 03.
Không có quyết định sản phẩm đang chặn kế hoạch. Khả năng map PDF chính xác là câu hỏi kỹ thuật cần spike; không tuyên bố đã xác minh khi chưa chạy.
