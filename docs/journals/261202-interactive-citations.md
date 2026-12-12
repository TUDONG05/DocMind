# Nguồn trích dẫn: đọc được chưa có nghĩa là kiểm chứng được

**Date**: 2026-12-02 21:59
**Severity**: Medium
**Component**: RAG, Room v3, trình xem nguồn
**Status**: Resolved

## Context

Mục tiêu: chạm nguồn để mở đúng vị trí và đối chiếu căn cứ. Trước đây `DocumentQaService` ghép tên tệp và 280 ký tự vào tin nhắn. Chúng ta đã lưu bản trình bày thay vì dữ liệu định vị.

## What Happened

Đã thêm `SourceLocator`, SHA-256 và `MessageCitations`, migration Room v1/v2 lên v3. Review bắt bốn vấn đề: mất chủ sở hữu tài nguyên PDF khi coroutine bị hủy; chat tự tạo embedding sau `INDEX_FAILED:reindex`; PDF dự phòng thiếu cách đọc căn cứ/mở trang; parse lại chỉ mục hiện đại mỗi câu hỏi.

Build/lint qua; unit test: 59 đạt, 1 bỏ qua. Thiết bị lần đầu: 46/50 đạt; lỗi factory extras rỗng, đơn vị Unicode/glyph, font thay thế và giả định descriptor.

TrueType thiếu hệ số `1000 / unitsPerEm`; font không nhúng khiến PDFium/PDFBox chọn font thay thế khác nhau, lệch 2,2 px vượt ngưỡng 2 px. Đã sửa đơn vị, nhúng đúng font fixture, giữ ngưỡng.

Sau sửa, toàn bộ 53 test thiết bị API 37 đạt: có PDF 300 trang, Unicode/ligature, xoay/crop, DOCX lặp, XLSX `AZ12`, TXT/MD 500 dòng và bản nháp khi Room chưa tải xong. Build/unit/lint mới nhất vẫn qua. Sau đó 2/2 ca QA chọn lọc đạt, gồm trust-boundary mới: 54 ca khác nhau được xác minh qua hai lượt, không phải một lượt đầy đủ 54 ca.

## Reflection — The Brutal Truth

Bực nhất là thẻ nguồn trông đúng trong khi highlight lệch. Nhìn ảnh chụp rồi coi tính năng đã xong sẽ tự lừa mình.

Nguyên nhân: thiết kế cũ làm mất vị trí; chúng ta còn bỏ sót đơn vị glyph và sự khác nhau giữa hai bộ render font. Test thiết bị đã bắt điều mà build xanh không chứng minh được.

## Decisions Made

- `PdfRenderUtils.withSession` tạo/dùng/đóng trong cùng phạm vi IO; bỏ cách trả tài nguyên qua ranh giới coroutine dễ bị hủy.
- Tạo lại chỉ mục bằng thao tác rõ ràng; nút thử trả lời lại không âm thầm gọi API embedding.
- Chỉ tô sáng PDF có font nhúng và glyph ánh xạ được; còn lại giữ căn cứ, mở trang không highlight. Không nới ngưỡng 2 px để che sai lệch font.
- Kiểm tra fingerprint/version rồi tái sử dụng chỉ mục; bỏ parse toàn bộ mỗi câu hỏi.
- Xóa tài liệu dùng `SET_NULL` để giữ căn cứ lịch sử; xóa tin nhắn dùng `CASCADE` để dọn dữ liệu phụ thuộc.

## Lessons Learned

Đừng đồng nhất căn cứ được lưu với câu trả lời đúng. Kiểm tra quyền, phiên, byte tệp và vòng đời tài nguyên trước khi tin highlight. Test cancellation và migration là điều kiện hoàn thành.

## Next Steps

- QA: trước phát hành, kiểm tra API 24, Activity/process death đầy đủ, TalkBack và giao diện sáng/tối thủ công; các mục này chưa được xác minh.
- QA: kiểm tra điện thoại thực trước khi mở rộng tuyên bố hỗ trợ PDF.
