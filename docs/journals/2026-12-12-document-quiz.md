# Trắc nghiệm chạy được nhưng chat bỏ lỡ ý định

**Date**: 2026-12-12 14:00
**Severity**: Medium
**Component**: Quiz / ChatViewModel / Gemini / Room
**Status**: Resolved

## What Happened

Luồng thư viện tạo 5/10 câu, lưu nháp, nộp và xem giải thích đã qua kiểm tra. Nhưng người dùng nhắn “tạo trắc nghiệm đi” trong chat nhận lỗi RAG chung. Đã nối lệnh với màn hình tạo đề; 75 unit test đạt, 1 symlink test bỏ qua; 13/13 instrumentation đạt. Build/lint qua; ba phát hiện review đã sửa.

## The Brutal Truth

Chúng ta hoàn thành một màn hình nhưng bỏ sót cách người dùng thực sự gọi tính năng. Cảm giác bực bội hoàn toàn có cơ sở: chatbot hiểu được hỏi đáp mà lại đẩy lệnh tạo đề vào tìm kiếm. Lỗi chung chẳng giúp người dùng biết phải làm gì.

## Technical Details

`ChatQuizRequest` nhận lệnh VI/EN trước embedding/RAG. Mặc định 5 câu, chỉ chấp nhận 5/10. Một tệp trong phạm vi mở đề ngay; nhiều tệp cần chọn. `QuizRepository.submit()` chặn thiếu đáp án với `Answer every question before submitting`. Room v5 giữ dữ liệu qua migration `4 → 5`.

## What We Tried

Luồng thư viện ban đầu hoạt động, nhưng không nối ý định chat. Giờ tái sử dụng luồng quiz hiện có, không yêu cầu RAG tự sinh đề. Review trước đó cũng phát hiện hủy coroutine chưa ngắt HTTP treo; đã sửa, kiểm tra hủy dưới 3 giây.

## Root Cause Analysis

Phạm vi ban đầu bỏ lệnh chat trong một sản phẩm lấy chat làm trung tâm. Thiếu tuyến điều phối khiến lệnh chạy sai chức năng. Kết quả bất đồng bộ còn có thể quay về sau khi đổi hội thoại; chỉ kiểm tra ID không đủ nếu rời rồi mở lại cùng hội thoại.

## Lessons Learned

Dùng token lựa chọn một lần, chụp token trước chuẩn bị yêu cầu; kiểm tra lại phiên, phạm vi và tài liệu trước mở đề. Chọn màn hình quiz chung thay vì tạo luồng chấm riêng trong chat. Giữ đáp án đóng băng để chấm cục bộ. Với tài liệu dài, chọn phần gốc phân bố đều; không hứa bao phủ mọi mục. JSON hợp lệ và trích dẫn nguyên văn vẫn không chứng minh AI suy luận đúng.

## Next Steps

Người triển khai đã hoàn tất test parser, routing, token và hồi quy trước bàn giao bản sửa. Người phụ trách tính năng đối chiếu đáp án, giải thích và trích dẫn từ Gemini thật trên tài liệu ngắn/dài trước demo. Kiểm thử giả lập không thay thế đánh giá đó.

## Live Follow-up — 15:16

Gemini trả HTTP 200 cho Markdown 6.728 ký tự nhưng `stage=evidence` từ chối trích dẫn sai. Bực ở chỗ mock đã che đúng chỗ mô hình không đáng tin. Không nới kiểm tra: server chia nguồn thành đoạn ≤1.500 ký tự, nhận enum `evidenceId`, tra chính xác rồi trả `evidence` như cũ. Android báo lỗi phản hồi riêng thay vì lỗi mạng giả.

Unit/build/biên dịch test Android, toàn bộ backend test và ba lớp instrumentation đều qua; review không còn blocker. Cùng tệp trên API 37 tạo/lưu/hiện 10 câu trong 6,3 giây; để nguyên 0/10 chưa nộp cho người dùng. Lint mới qua trong 1 phút 19 giây; `git diff --check` cũng qua. Chủ tính năng vẫn phải đối chiếu ngữ nghĩa cả 10 câu trước demo.
