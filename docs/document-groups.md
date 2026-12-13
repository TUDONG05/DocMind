# Nhóm tài liệu

## Cách dùng
Trong tab **Tài liệu**, chọn **Tất cả tài liệu** hoặc **Nhóm tài liệu**.
Nhấn giữ một tệp hoặc dùng nút chọn để chọn nhiều tài liệu, rồi thêm vào nhóm có sẵn hoặc tạo nhóm mới.
Một tài liệu có thể xuất hiện trong nhiều nhóm.

Mục **Nhóm tài liệu** hiển thị tên và số tệp. Mở một nhóm để thêm/bớt tài liệu, đổi tên hoặc xóa nhóm.
Xóa nhóm không xóa tệp trong kho; xóa một tệp khỏi kho tự bỏ liên kết của tệp trong mọi nhóm.
Nhóm được lưu riêng theo tài khoản, tên được bỏ khoảng trắng đầu/cuối, không được để trống và dài tối đa 80 ký tự UTF-16. Nhiều nhóm có thể trùng tên; định danh nhóm là ID.

## Thêm nhanh vào cuộc trò chuyện
Mở **Phạm vi tài liệu**, chọn chế độ chọn riêng, rồi thêm các nhóm mong muốn.
Có thể thêm nhiều nhóm và chọn/bỏ từng tệp; tài liệu trùng được gộp thành một.

Từ Tất cả sang chọn riêng bắt đầu rỗng, còn phạm vi tùy chọn đã lưu được giữ khi mở lại. Checkbox nhóm ba trạng thái phản ánh chọn đủ/một phần/chưa chọn và chọn/bỏ toàn bộ thành viên sẵn sàng thuộc tài khoản. Có xóa hết và số lượng đã chọn; bản nháp chỉ được lưu khi Áp dụng, Hủy giữ phạm vi cũ.
Giao diện báo số tệp đã sẵn sàng trên tổng số tệp trong nhóm; chỉ tài liệu INDEXED hiện thuộc tài khoản mới được thêm.
Backend hiện tại không tham gia lưu nhóm.

Khi bấm lưu, cuộc trò chuyện lưu danh sách ID tài liệu và kiểm tra lại quyền sở hữu/trạng thái.
Sửa, thêm, xóa nhóm sau đó không tự thay đổi phạm vi của cuộc trò chuyện.
Hỏi đáp, tóm tắt và trắc nghiệm tiếp tục dùng phạm vi tài liệu của chat như trước.

## Dữ liệu và vòng đời
Room nâng từ phiên bản 6 lên 7 bằng migration bổ sung hai bảng DocumentGroups và DocumentGroupDocuments.
Không xóa hoặc tạo lại bảng tài liệu, tài khoản, cuộc trò chuyện, tin nhắn, trích dẫn hay bài trắc nghiệm.
Repository kiểm tra chủ sở hữu của nhóm và toàn bộ tài liệu đầu vào trong transaction trước khi ghi.
Danh sách nhóm không trả tài liệu thuộc tài khoản khác, kể cả khi liên kết trong cơ sở dữ liệu bị sai.
ViewModel dùng chung UserSession và xóa trạng thái, hủy thao tác đang chờ khi đăng xuất/chuyển tài khoản.

Các giới hạn tải lên hiện tại (5 tài liệu/lần, 15 MiB/tệp = 15 × 1024 × 1024 byte) tiếp tục áp dụng, độc lập với số tài liệu trong một nhóm.

## Kiểm chứng
Bản sửa UX qua build/unit/lint/biên dịch androidTest; `ChatGroupScopeUiTest` (7 ca) và `ConversationScopeTest` qua, exit 0; static review không còn findings. Mở lại ứng dụng cập nhật xác nhận kho vẫn có 16 tài liệu. Không thử trực tiếp chọn/hủy phạm vi mới khi người dùng đang index tài liệu; các hành vi này được kiểm chứng tự động.

Bằng chứng baseline trước bản sửa UX:
Unit/build/biên dịch androidTest/lint đã qua; full connected instrumentation và lint cuối exit 0. Schema Room 7 đã sinh.
Kiểm tra trực quan tạo nhóm tạm, thêm `Bai8_DeCuongBaiGiang.pdf` và xác nhận xóa nhóm: toàn bộ 16 tài liệu cũ vẫn còn. Ứng dụng để ở Tất cả tài liệu.
Chọn nhóm cho chat được `ChatGroupScopeUiTest` kiểm tra tự động, chưa smoke thủ công luồng này. Không tải tệp ngoài hay gọi Gemini thật. Bằng chứng chi tiết nằm trong kế hoạch.

## Tham chiếu
- Kế hoạch và trạng thái kiểm chứng: `plans/261212-document-groups/plan.md`.
- Quyết định và bài học: `docs/journals/261212-document-groups.md`.
