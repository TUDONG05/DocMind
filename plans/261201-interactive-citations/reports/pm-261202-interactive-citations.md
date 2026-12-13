---
title: "Tiến độ nguồn trích dẫn tương tác"
date: 2026-12-02
status: in-progress
branch: feature/interactive-citations
---

# Tiến độ nguồn trích dẫn tương tác

## Bối cảnh

Triển khai từ `origin/develop` tại `de4b367`. Cả bốn phase đã có mã; phase 01/02 hoàn tất, phase 03/04 còn các xác minh thiết bị/thủ công. Đã đồng bộ toàn bộ phase: 20/23 tiêu chí được xác minh (khoảng 87%), 3 tiêu chí rộng còn chờ thiết bị/thủ công.

## Đã triển khai

- Canonical parser/locator UTF-16 có phiên bản cho PDF, DOCX, XLSX, TXT/MD; SHA-256, giới hạn file/ZIP/chunk.
- Room v3/schema export; snapshot bất biến, atomic answer+citation, owner/scope/index revision, FK CASCADE/SET_NULL.
- Resolver kiểm tra chủ sở hữu và file/version; nguồn lịch sử không phụ thuộc current scope/chunk ID.
- Thẻ/marker nguồn, overlay, native text/table highlight và PDF glyph highlight; cuộn đúng dòng/ô, bản nháp và scroll ổn định.
- PDF một trang hiển thị, tối đa 2 triệu pixel/bitmap; `withSession` sở hữu renderer/PFD/tệp tạm cùng IO scope.
- Legacy backfill local exact unique; explicit rebuild khi mơ hồ. Ordinary retry không tự re-embed.
- Shared canonical parser cho cả mở file thường; TXT/MD có viewer văn bản thuần.

## Kiểm chứng

| Kiểm tra | Kết quả |
| --- | --- |
| Unit + assembleDebug + lintDebug cuối | Thành công; 59 unit đạt, 1 bỏ qua, 0 lỗi |
| Full connected instrumentation API37 | 53 đạt, 0 lỗi |
| QA class chọn lọc sau khi thêm trust-boundary case | 2 đạt, 0 lỗi; 1 test mới, 1 chạy lại |
| Tổng ca thiết bị riêng biệt đã chạy đạt | 54; không phải một lượt full 54 |
| Migration | DB mới, v1/v2→v3, legacy assistant/footer nguyên vẹn |
| PDF native | 8 tổ hợp rotation/crop, text xoay, Unicode/ligature, đoạn lặp; ngưỡng cạnh 2 px |
| PDF failure/lifetime | Font không nhúng reject; hủy khi mở/đang render, close cleanup, 300 trang |
| UI | Chạm nguồn, highlight DOCX, sheet/ô XLSX thưa, TXT/MD dòng 501, giữ/restore draft khi Room tải lại |
| QA/security | ID lạ bị từ chối, ID trùng dedupe, nongrounded không thêm nguồn; owner/file/reindex race |

Review ban đầu phát hiện cancellation allocation gap, retry tự re-embed, fallback khó đọc và parse lại index; đã sửa, reviewer kiểm tra lại không còn blocker tại các đường đó. Runtime phát hiện factory thiếu SavedState owner và đơn vị glyph TrueType; sửa rồi các ca chạy lại đạt.

## Khác biệt triển khai đã ghi nhận

- Dùng canonical parser mới trực tiếp cho Word/Excel viewer; không giữ đường parser legacy làm nguồn định vị.
- PDF pager render từng trang thay vì lazy-list bitmap/LRU; không render toàn bộ tài liệu.
- Native PDF chỉ nhận font nhúng có glyph ánh xạ được; fallback cho font thay thế/không hỗ trợ có nhãn và cho mở trang đã kiểm tra fingerprint.

## Phần chưa xác minh

- API24 và thiết bị thật; emulator hiện có là API37.
- Process-death end-to-end toàn Activity (đã kiểm thử component restoration và state null→loaded).
- TalkBack, screenshot và dark/light đối chiếu thủ công; heap/GC profiling không được thực hiện.

Giữ kế hoạch `in-progress` cho các release gate còn lại. Không commit/push trong lượt triển khai này.
