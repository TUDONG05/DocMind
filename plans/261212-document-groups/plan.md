---
title: Nhóm tài liệu
status: completed
priority: P1
effort: medium
branch: feature/document-groups
tags: [android, room, documents, chat]
created: 2026-12-12
---

# Nhóm tài liệu

Base: origin/develop a78c130. Baseline và bản sửa UX phạm vi chat đã hoàn tất, review và kiểm chứng tương ứng đã qua.

## Phạm vi đã thống nhất
- Tab Tài liệu có hai mục Tất cả tài liệu / Nhóm tài liệu.
- Chọn nhiều tài liệu để thêm vào nhóm mới hoặc có sẵn; một tệp có thể thuộc nhiều nhóm.
- Danh sách và chi tiết nhóm hỗ trợ tạo, đổi tên, thêm/bớt tệp, xác nhận xóa nhóm.
- Xóa nhóm chỉ xóa liên kết; xóa tài liệu tự dọn liên kết nhóm.
- Phạm vi chat thêm nhanh từ nhiều nhóm, kết hợp chọn từng tệp và loại trùng.
- Chat lưu danh sách ID tại lúc áp dụng; thay đổi nhóm không tác động chat cũ.
- Chỉ tệp INDEXED còn thuộc tài khoản được thêm; giao diện báo số tệp sẵn sàng.
- Không đổi backend hay luồng hỏi đáp/tóm tắt/trắc nghiệm; không khôi phục thay đổi tự đặt tên đã bỏ.
- Giữ giới hạn nhập 5 tài liệu/lần, 15 MiB/tệp; không áp dụng giới hạn nhập này cho số thành viên nhóm.

## Thiết kế và quyết định
- Room 6 → 7: DocumentGroups và DocumentGroupDocuments, khóa ngoại cascade, chỉ mục, liên kết nhiều-nhiều; migration cộng thêm giữ dữ liệu hiện hữu.
- DocumentGroupRepository riêng: kiểm tra chủ sở hữu và tên đã trim 1–80 ký tự UTF-16 trong transaction. Tên nhóm không bắt buộc duy nhất.
- DocumentGroupsViewModel dùng UserSession, xóa cache và hủy tác vụ khi chuyển tài khoản.
- DocumentLibraryScreen bọc màn hình tài liệu hiện tại, giữ các chức năng tải/xem/xóa/AI.
- ConversationScopeDialog gộp nhóm thành ID tệp và loại trùng, không lưu tham chiếu nhóm vào chat; tránh thay đổi nhóm làm phạm vi chat cũ thay đổi ngầm.

## Các giai đoạn
| Giai đoạn | Trạng thái | Bằng chứng |
|---|---|---|
| Khảo sát, thiết kế | Hoàn tất | Phạm vi và hợp đồng dữ liệu đã duyệt |
| Room, repository, ViewModel, UI và test | Hoàn tất | Schema 7 sinh thành công; unit và full connected instrumentation qua |
| Review và tài liệu | Hoàn tất | Sửa group_name_hint ở ba locale để bỏ cam kết tên duy nhất; docs/journal đồng bộ |
| Kiểm chứng baseline | Hoàn tất | Gates 84,700 giây; full connected + lint cuối 138,209 giây, exit 0; kiểm tra trực quan qua |
| Sửa UX phạm vi chat | Hoàn tất | Build/unit/lint/biên dịch androidTest 36,296 giây; ChatGroupScopeUiTest (7 ca) và ConversationScopeTest 47,298 giây, exit 0; review không còn findings |

Không có file phase riêng trong thư mục kế hoạch tại lần đồng bộ này. Theo dõi toàn bộ công việc bằng checklist dưới đây.

## Phụ thuộc và tiêu chí thành công
- Room migration 6 → 7 giữ dữ liệu tài khoản, tài liệu, chat và quiz cũ.
- Mọi thao tác nhóm giới hạn theo tài khoản; chuyển phiên hủy công việc và dọn trạng thái.
- Xóa nhóm giữ tài liệu; xóa tài liệu dọn liên kết; nhóm trùng không tạo ID trùng trong phạm vi chat.
- Kiểm tra tự động và kiểm tra giao diện xác nhận các hợp đồng trên trước khi đánh dấu hoàn tất.
- Không dùng Gemini thật trong lượt kiểm chứng này.

## Kiểm chứng
- [x] Khảo sát code và duyệt thiết kế.
- [x] Tạo nhánh từ develop, giữ thay đổi IDE cá nhân.
- [x] Triển khai dữ liệu nhóm, migration, kiểm thử repository và migration.
- [x] Triển khai chọn nhóm trong phạm vi chat và kiểm thử UI.
- [x] ViewModel, DI và nối trạng thái vào ứng dụng.
- [x] Giao diện quản lý nhóm và chọn nhiều tài liệu.
- [x] Rà soát code; chỉnh mô tả giới hạn tên nhóm cho khớp hợp đồng dữ liệu.
- [x] Unit tests, build, biên dịch androidTest và lượt lint ban đầu (84,7 giây).
- [x] Đồng bộ docs/document-groups.md và nhật ký quyết định.
- [x] Full connected instrumentation chạy một lần và lint cuối: 138,209 giây, exit 0.
- [x] Kiểm tra trực quan trên máy ảo: tab Tất cả/Nhóm, tạo nhóm tạm KiemTraNhom, thêm Bai8_DeCuongBaiGiang.pdf (1 thành viên), xác nhận xóa nhóm; kho vẫn đủ 16 tài liệu và tệp còn hiện.
- [x] Chủ tính năng cung cấp bằng chứng cuối baseline và hoàn tất đồng bộ baseline.
- [x] Triển khai và kiểm chứng tập trung UX phạm vi chat mới, review không còn findings; YAML completed đã đồng bộ.

## Bổ sung UX phạm vi chat
- Từ chế độ Tất cả, lần chuyển sang chọn riêng bắt đầu rỗng; mở lại phạm vi tùy chọn đã lưu giữ các ID cũ.
- Checkbox nhóm ba trạng thái phản ánh toàn bộ/một phần/chưa chọn các thành viên hiện INDEXED và thuộc tài khoản; chọn/bỏ chọn tác động toàn bộ tập đó.
- Có xóa hết và số lượng đã chọn. Thay đổi chỉ là bản nháp tới khi Áp dụng; Hủy giữ phạm vi đã lưu.
- Không đổi Room, ViewModel hay backend. Kiểm chứng tập trung đã qua; không lặp toàn bộ baseline cho thay đổi dialog này.

## Bằng chứng bản sửa UX
- shell47: build/unit/lint/biên dịch androidTest qua trong 36,296 giây.
- shell48: ChatGroupScopeUiTest (7 ca) và ConversationScopeTest qua trong 47,298 giây, exit 0.
- Static review duyệt, không còn findings; git diff --check sạch tại lần kiểm tra của chủ tính năng.
- Mở lại ứng dụng production đã cập nhật, chỉ đọc kho và xác nhận vẫn có 16 tài liệu.
- Không thử trực tiếp thay đổi/hủy phạm vi mới khi người dùng đang index tài liệu. Checkbox và bản nháp/Hủy được kiểm chứng tự động; kiểm tra CRUD nhóm trực tiếp thuộc baseline bên dưới.

## Bằng chứng và giới hạn kiểm chứng baseline
- shell41: :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin :app:lintDebug qua trong 84,700 giây.
- shell42: full :app:connectedDebugAndroidTest và lint cuối qua trong 138,209 giây, exit 0; schema Room 7 đã sinh.
- Static review duyệt, không còn findings; group_name_hint đồng bộ ba locale. git diff --check sạch tại lần kiểm tra của chủ tính năng.
- Live UI xác nhận dữ liệu 16 tài liệu còn nguyên, chỉ xóa nhóm thử nghiệm; ứng dụng để ở Tất cả tài liệu.
- Luồng chọn nhóm cho chat được ChatGroupScopeUiTest kiểm tra tự động; không chạy smoke chat nhóm thủ công. Không tải tệp ngoài hay gọi Gemini thật.

## Tham chiếu
- docs/document-groups.md
- docs/journals/261212-document-groups.md
