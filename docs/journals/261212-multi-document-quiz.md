# Ghép nguồn mà không âm thầm bỏ tài liệu

**Date**: 2026-12-12 16:00
**Severity**: Medium
**Component**: Quiz / Chat / Room 6 / Gemini
**Status**: Resolved

## What Happened

Mở rộng đề từ một tệp 5/10 câu thành 1–50 câu, tối đa 10 nguồn trong phạm vi chat. Không có tên tệp thì dùng toàn bộ phạm vi, không bắt chọn một tệp. Kiểm tra tự động, build/lint và review đã qua. Chạy thật hai tệp tạo 20 câu và mở lại nháp thành công sau thử lại.

## The Brutal Truth

Bực nhất là một đề nhìn đầy đủ nhưng bỏ mất nguồn người dùng đã chọn. Giới hạn cũ chỉ tạo từ một tệp, nên ghép giao diện mà không đổi định danh lưu trữ sẽ đánh lừa cả lịch sử lẫn người học. Đây là rủi ro thiết kế cần chặn, chưa phải sự cố mất dữ liệu đã quan sát.

## Technical Details

`DocumentQuizService` sắp ID nguồn rồi chia thương/phần dư: 20 câu/3 nguồn thành 7+7+6. Số câu ít hơn nguồn trả `quiz_count_sources`. `/quiz` vẫn nhận một tài liệu, tối đa 50 câu, mỗi batch Gemini ≤10. Thiếu căn cứ trả HTTP 422 `quiz_insufficient`. Room 6 thêm `QuizAttemptSources` qua migration `5 → 6`; payload v2 Base64 vẫn đọc v1 hex.

## What We Tried

Chọn gọi tuần tự từng nguồn, kiểm tra tất cả rồi lưu một giao dịch. Không tái phân phối khi một nguồn thiếu căn cứ: làm vậy sẽ âm thầm phá cam kết mọi nguồn đóng góp. Không gọi một lần khổng lồ cho 50 câu vì dễ cắt đầu ra và lặp. Core unit/backend/build/lint đã qua; instrumentation 13 lớp qua. Review phát hiện lệnh ngắn “tạo 20 câu” bị bỏ sót; đã sửa và test. Rerun UI/build/lint và review đã qua. Lần thật đầu lỗi ở nguồn hai, không lưu dở; nguyên nhân chưa rõ. Thử lại “tao20cau” cùng hai tệp thành công 10+10 trong 11,7 giây. Thêm WARN chỉ status/loại exception, không log nội dung/khóa/tên tệp, để lần sau có bằng chứng.

## Root Cause Analysis

Mô hình một tài liệu làm khóa lịch sử không diễn tả được bộ nguồn. Chỉ kiểm tra chủ sở hữu tệp đầu cũng bỏ lọt nguồn khác. Payload hex lớn còn làm tăng kích thước hàng khi lên 50 câu. Vì vậy cần thay hợp đồng dữ liệu, không chỉ thêm ô nhập số.

## Lessons Learned

Lịch sử phải khớp chính xác tập nguồn; xóa bất kỳ nguồn xóa cả bài. Giữ migration cộng thêm và đọc payload cũ. Giới hạn tổng 2 triệu ký tự và 15 phút cho cả tác vụ, tránh nhân ngân sách theo số tệp. Tên nguồn phải lấy cục bộ; câu trả lời đúng xanh/sai đỏ giữ nguyên. Trích dẫn đúng nguồn vẫn không chứng minh AI đúng ngữ nghĩa.

## Next Steps

Backend test và kiểm tra khoảng trắng cuối đã qua. Bài Gemini thật lưu/mở lại 0/20 trên API 37, để chưa trả lời/chưa nộp cho người dùng; chấm/nộp/xem nguồn được instrumentation kiểm tra. Chủ tính năng đối chiếu ngữ nghĩa trước demo và dùng log an toàn nếu lỗi đầu tái diễn.
