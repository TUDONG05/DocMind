---
phase: 3
title: "Viewer targets và native highlights"
status: in-progress
priority: P1
dependencies: [1, 2]
---

# Phase 03: Targeted viewers
## Overview
Mở chính xác vị trí đã resolve; highlight toàn bộ spans của nguồn, giữ khả năng mở tài liệu thông thường.

## Requirements
- Viewer nhận optional typed target, mặc định null; callers mở file cũ vẫn hoạt động.
- Không dò chuỗi rồi chọn kết quả đầu tiên; canonical locator + cùng fingerprint/version là điều kiện highlight.
- Native highlight cho cả năm format; fallback có nhãn rõ nhưng không thay tiêu chí hoàn thành.
- Parse/render off main thread, cancel khi dismiss/session change; tài nguyên có owner lifecycle rõ.

## Evidence và control flow
Tiền tố S = `app/src/main/java/com/example/docmind/`.
- `app/src/main/java/com/example/docmind/view/screens/PdfViewerDialog.kt:56`, `app/src/main/java/com/example/docmind/view/screens/WordViewerDialog.kt:60`, `app/src/main/java/com/example/docmind/view/screens/ExcelViewerDialog.kt:63` hiện chỉ mở document.
- Existing callers đầy đủ: PDF `app/src/main/java/com/example/docmind/view/screens/DocumentsScreen.kt:374`, Word dòng 378, Excel dòng 382.
- `app/src/main/java/com/example/docmind/view/screens/PdfViewerDialog.kt:155` itemsIndexed là zero-based, dữ liệu pageNumber 1-based.
- `app/src/main/java/com/example/docmind/util/PdfRenderUtils.kt:22` render tất cả trang trước; không dùng cho targeted bounded rendering nguyên trạng.
- `app/src/main/java/com/example/docmind/util/WordParserUtils.kt:15` blocks; `app/src/main/java/com/example/docmind/util/ExcelParserUtils.kt:284` row IDs phải được phase 01 giữ lại.
- `app/src/main/java/com/example/docmind/model/qa/DocumentTextExtractor.kt:27` hỗ trợ TXT/MD nhưng chưa có text viewer tương ứng trong luồng Documents.

## Architecture / data flow
Resolver Ready(target) → canonical parser cùng fingerprint/version → locate ordered spans → viewer scroll → overlay/annotated text.
- PDF: page 1-based→index page-1; auto-scroll trang đầu, nút chuyển các span nếu cần.
- PDF hiện chunk theo từng trang; không giả định chunk hiện tại kéo qua nhiều trang. Locator list vẫn mở rộng được.
- DOCX: tìm block/table identity; scroll LazyColumn; highlight AnnotatedString range của paragraph hoặc từng cell.
- XLSX: chọn sheet thực, scroll đến row thực trong sparse model, scroll ngang để lộ cột; highlight cell và substring đã cite.
- TXT/MD: plain text line/block model có canonical mapping; scroll line đầu, highlight exact range, không rich markdown làm lệch offsets.
- Nếu có nhiều spans: highlight tất cả, focus span đầu, hiện vị trí hiện tại/tổng số span và điều khiển trước/sau.
- Header: filename snapshot/current, vị trí dễ hiểu, giải thích đây là đoạn làm căn cứ; không gắn nhãn “đã xác minh sự thật”.
- Error UI giữ snapshot evidence và lý do không highlight; không vẽ overlay nếu mapping chưa xác minh.

## PDF rendering và resource lifetime
1. Bỏ eager-all-pages cho đường PDF viewer; page metadata nhẹ và lazy render target/visible pages.
2. Tối đa ba bitmap trong LRU (target/visible/neighbors), memory bound theo kích thước bitmap; resize hợp lý theo viewport.
3. Không giữ mọi page bitmap trong list ngoài cache; dispose recycle an toàn khi không còn dùng.
4. Serialize PdfRenderer operations, close từng Page trong use/finally, close renderer+descriptor khi dismiss/cancel.
5. Ràng buộc bitmap, fingerprint và page geometry cùng file snapshot; file đổi giữa hai bước phải fail stale.
6. Dùng explicit render/display transform từ phase 01, cập nhật khi viewport đổi; không cache tọa độ pixel màn hình.
7. Geometry/cache chỉ trong viewer instance gắn session; logout xóa cache, không để container singleton giữ nội dung user.
8. Không dùng API35 text bounds làm baseline; PDFBox cho API24+.

## Related Code Files / ownership
- Modify: `app/src/main/java/com/example/docmind/view/screens/PdfViewerDialog.kt:56`, `app/src/main/java/com/example/docmind/view/screens/WordViewerDialog.kt:60`, `app/src/main/java/com/example/docmind/view/screens/ExcelViewerDialog.kt:63`.
- Modify: `app/src/main/java/com/example/docmind/util/PdfRenderUtils.kt:22` sang targeted page render với bounded cache.
- Create: `app/src/main/java/com/example/docmind/view/source/TextSourceViewerDialog.kt`, `app/src/main/java/com/example/docmind/view/source/SourceHighlight.kt`, viewer target UI models.
- Tests owned here: viewer-target fixtures and instrumentation/screenshot assertions for geometry/scroll.
- Không sửa parsers (phase 01), schema/resolver (phase 02), DocumentsScreen/root/chat (phase 04).
- Các API viewer giữ optional target default để không buộc sửa caller trong phase này.

## Implementation Steps
1. Chỉ bắt đầu native PDF sau phase 01 gate pass; áp dụng target contract thống nhất.
2. Triển khai bounded PDF render trước overlay; đo bitmap count và resource close.
3. Vẽ overlay theo các line rect, clip đúng page content; accessibility cung cấp evidence text.
4. DOCX: metadata→LazyColumn item→annotated ranges, tables scroll được mà không mất highlight.
5. XLSX: restore selected sheet/row/column, cung cấp label sheet!A1; không tự tính tọa độ từ dense item index.
6. Thêm TXT/MD plain viewer; giữ nguyên nội dung canonical/Unicode.
7. Kiểm tra target bounds trước UI; mapping lỗi trả NoExactLocation, không crash.
8. Expose onDismiss và trạng thái viewer cho overlay host phase 04, không gọi ViewModel khác.

## Test Matrix
| Lớp | Fixture / thao tác | Expected |
|---|---|---|
| Unit | 1-based PDF / 0-based list | page không lệch một |
| Instrumentation | PDF crop/rotation/multicolumn | đúng overlay và scroll |
| UI | DOCX table + multi-block chunk | tô đủ spans, focus đúng item |
| UI | XLSX sheet2!C12, sparse rows, cột xa | sheet/row/cột đúng, không nhầm C3 |
| UI | TXT/MD Unicode, BOM, CRLF | đúng ký tự và dòng |
| Lifecycle | rotate/resize/dismiss while rendering | transform mới, không leak/crash |
| Failure | unsupported/invalid range/stale | snapshot và lý do, không highlight giả |
| Performance | tài liệu PDF 300 trang được phép | bitmap cache <=3, không eager all |

## Success Criteria
- [x] Native highlight đạt fixtures trên API37 cho các format; PDF không dùng snapshot-only để pass.
- [x] Mọi span nguồn được hiển thị và có điều khiển chuyển vị trí cho text/table; PDF chunk theo trang.
- [x] Mở thường với target=null dùng parser chung; UI/extraction regression đạt.
- [x] Render từng trang, tối đa 2 triệu pixel/bitmap; test 300 trang và close/cancel cleanup đạt. Không giữ danh sách bitmap toàn tài liệu.
- [ ] Viewer hiển thị đúng trên API24 và API35+; screenshot thủ công đối chiếu fixture hình học.

## Risk Assessment
| Risk | Likelihood × Impact | Mitigation |
|---|---|---|
| Tọa độ PDF lệch do scale | Cao × Cao = High | contract transform, fixture pixel tolerance từ phase 01 |
| OOM eager PDF | Vừa × Cao = High | targeted lazy renderer, cache <=3, bounds |
| DOCX/XLSX locator mismatch | Vừa × Cao = High | shared canonical parser, fingerprint; no first-match |
| Highlight màu khó thấy | Vừa × Vừa = Medium | contrast, accessible text label, dark/light check |

## Compatibility / rollback
Optional target giữ API mở file cũ. Rollback viewer interaction về mở file thông thường và snapshot có nhãn; không xóa citation DB.
Nếu rollback renderer, không triển khai lại eager-all-pages cho citation path; tắt PDF open entry point có thông báo trong lúc sửa.

## Kết quả triển khai 2026-12-02
- Thay lazy danh sách bitmap bằng trình xem PDF từng trang với nút trước/sau: một bitmap hiển thị, không có LRU giữ cả tài liệu. `withSession` sở hữu renderer/descriptor/snapshot trong cùng phạm vi IO.
- DOCX/XLSX mở thường và mở nguồn đều dùng `CanonicalDocumentParser`; ô bảng giữ địa chỉ thật, tự cuộn ngang tới ô đích.
- TXT/MD hiển thị văn bản chuẩn theo dòng; test tới dòng 501 giữ chính xác offset UTF-16.
- Native PDF xác minh raster fixtures trên API37, chỉ cho font nhúng có ánh xạ. Khi không hỗ trợ, cho đọc đúng snapshot có thể cuộn và mở trang đã kiểm tra fingerprint với nhãn không highlight.
- Chưa có emulator API24 và chưa hoàn tất đối chiếu screenshot thủ công trên API24/TalkBack/dark-light.

## Dependencies / unresolved
Blocked bởi phase 01 geometry và phase 02 validated target resolver. Phase 04 sở hữu overlay route/lifecycle và strings.
Không có câu hỏi mới; geometry gate thất bại là blocker kỹ thuật, không tự hạ scope thành mở trang.
