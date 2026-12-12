# Nhóm tài liệu: lời hứa giao diện phải khớp dữ liệu

**Date**: 2026-12-12 23:06
**Severity**: Low
**Component**: Documents / Chat scope / Room 7
**Status**: Resolved

## What Happened

Thêm nhóm nhiều-nhiều và chọn nhóm làm nguồn chat. Review phát hiện group_name_hint ở ba locale nói tên phải duy nhất, nhưng repository cho phép trùng. Đã sửa hướng dẫn.

## The Brutal Truth

Khó chịu ở chỗ chúng ta tự viết một cam kết mà dữ liệu không thực hiện. Người dùng có quyền nghĩ ứng dụng hỏng khi hướng dẫn và hành vi mâu thuẫn. Build xanh không cứu được câu chữ sai.

## Technical Details

Room 6 → 7 thêm DocumentGroups và DocumentGroupDocuments, khóa ngoại cascade. DocumentGroupRepository kiểm tra chủ sở hữu trong transaction. Tên được trim, dài 1–80 ký tự UTF-16, được phép trùng. DocumentGroupsViewModel hủy tác vụ và dọn trạng thái khi UserSession đổi.

## What We Tried

Chọn lưu nhóm cục bộ, gộp ID INDEXED thuộc tài khoản với lựa chọn từng tệp và loại trùng. Chat lưu snapshot ID khi áp dụng. Bỏ tham chiếu nhóm động vì sửa nhóm sẽ âm thầm đổi nguồn chat cũ. Xóa nhóm chỉ xóa liên kết; backend giữ nguyên.

## Root Cause Analysis

Lỗi hướng dẫn đến từ giả định tên phải duy nhất, không từ hợp đồng đã duyệt. Một rủi ro khác là coi nhóm động như nguồn lịch sử cố định. Quyết định snapshot chặn việc đổi nguồn ngầm trước phát hành; đây là rủi ro thiết kế, chưa phải lỗi runtime quan sát được.

## Lessons Learned

Đối chiếu hướng dẫn với validation ở mọi locale. Nhận diện nhóm bằng ID. Biên dịch được test chưa có nghĩa kiểm chứng xong.

## Next Steps

Gates qua trong 84,700 giây; full connected và lint cuối qua trong 138,209 giây, exit 0. Live UI tạo nhóm KiemTraNhom, thêm Bai8_DeCuongBaiGiang.pdf, xác nhận xóa nhóm; vẫn đủ 16 tệp. Không tải tệp ngoài hay gọi Gemini thật. Chủ tính năng chỉ kiểm tra chat thủ công trước demo khi người dùng ngừng index; không đổi phạm vi đang dùng.

## Bổ sung UX đã sửa

Tất cả → chọn riêng trước đây kế thừa mọi ID, khiến người dùng phải bỏ hàng loạt tệp: thật bực khi thao tác chọn lại thành dọn rác. Quyết định bắt đầu rỗng, giữ phạm vi tùy chọn đã lưu; thêm checkbox nhóm ba trạng thái, xóa hết và số lượng. Hủy giữ nguyên, chỉ Áp dụng lưu nháp. Không đổi DB/ViewModel. Build/unit/lint/biên dịch test qua 36,296 giây; ChatGroupScopeUiTest (7 ca) và ConversationScopeTest qua 47,298 giây, exit 0; review sạch. Mở lại vẫn đủ 16 tệp. Checkbox/Hủy chỉ được kiểm chứng tự động; không smoke trực tiếp khi người dùng đang index.
