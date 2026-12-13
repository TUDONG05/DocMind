# Trắc nghiệm từ một hoặc nhiều tài liệu

## Tổng quan

DocMind tạo đề **1–50 câu** từ tối đa **10 tài liệu** bằng Gemini qua backend. Mỗi câu có bốn lựa chọn, một đáp án đúng, giải thích và trích đoạn nguyên văn. Tạo đề cần backend/Gemini; làm tiếp, chấm và xem bài đã lưu diễn ra trên máy.

## Cách sử dụng

1. Trong **Tài liệu**, mở **Trắc nghiệm** để tạo đề từ một tệp; hoặc dùng chat với phạm vi nhiều tài liệu.
2. Chọn nhanh **5/10/20** hoặc nhập số nguyên **1–50**. Giá trị rỗng, âm, thập phân hoặc ngoài giới hạn không thể tạo đề.
3. Chọn đáp án; từng lựa chọn được lưu vào Room. Mở đúng bộ tài liệu và chọn bài nháp trong lịch sử để làm tiếp.
4. Trả lời đủ mọi câu rồi nộp. App chấm từ đáp án đã lưu, không gọi AI để chấm.
5. Xem điểm, đáp án đúng màu xanh, lựa chọn sai màu đỏ, giải thích, **tên tệp nguồn của từng câu** và trích dẫn. Kết quả đã nộp không sửa được; tạo bài mới để làm lượt khác.

Ngôn ngữ câu hỏi theo thiết lập ứng dụng; trích dẫn giữ nguyên ngôn ngữ nguồn. Lịch sử chỉ hiện bài thuộc tài khoản và **đúng cùng tập tài liệu**, không phụ thuộc thứ tự chọn. Xóa bất kỳ tài liệu nguồn hoặc tài khoản sẽ xóa cả bài liên quan.

## Tạo đề từ chat

Gửi **“tạo 20 câu trắc nghiệm”**, **“tạo 20 câu”**, **“tạo trắc nghiệm đi”** (mặc định 5) hoặc lệnh tương đương tiếng Anh. Câu hỏi định nghĩa như “trắc nghiệm là gì?” vẫn đi theo hỏi đáp.

Nếu không nêu tên tệp, app dùng **tất cả tài liệu trong phạm vi hội thoại hiện tại**, kể cả tệp chưa lập chỉ mục, và mở đề ngay, **không có hộp chọn từng tệp**. Ghi đầy đủ tên tệp để thu hẹp nguồn. Tệp ngoài phạm vi hoặc khác tài khoản không được sử dụng.

Số câu phải ít nhất bằng số nguồn; tối đa 10 nguồn. App sắp nguồn theo ID và chia đều: 20 câu/2 nguồn → 10+10; 20 câu/3 nguồn → 7+7+6. Mọi nguồn đều đóng góp ít nhất một câu. Nguồn không đủ nội dung làm cả yêu cầu thất bại; app không tự bỏ nguồn hay chuyển phần câu sang nguồn khác.

Lệnh và lời xác nhận mở bài được lưu trong chat; thử lại lệnh thất bại không nhân đôi câu hỏi. Yêu cầu mở đề dùng token một lần và kiểm tra lại phiên, hội thoại, phạm vi và toàn bộ nguồn. Điều hướng, yêu cầu mới, đổi phạm vi, đăng xuất hoặc xóa hội thoại vô hiệu yêu cầu cũ.

## Hợp đồng và lưu trữ

`POST /quiz` vẫn nhận **một tài liệu**: `{title, content, language: "vi"|"en"|"auto", questionCount: 1..50}`. App gọi tuần tự cho từng nguồn. Phản hồi `questions` có `question`, bốn `options` khác nhau, `correctAnswerIndex` từ 0 đến 3, `explanation`, `evidence`.

Backend chia mỗi lượt Gemini tối đa 10 câu, gửi các câu trước làm danh sách tránh lặp và kiểm tra số câu/trùng lặp cuối cùng. Đoạn nguồn tối đa 1.500 ký tự có mã; Gemini chọn `evidenceId`, backend tra nguyên văn cho `evidence`. Mã lạ hoặc cấu trúc sai bị từ chối. Mảng rỗng do thiếu căn cứ trả **HTTP 422 / `quiz_insufficient`**. Phản hồi sai định dạng được báo riêng với lỗi kết nối.

App gắn ID/tên nguồn từ dữ liệu sở hữu cục bộ, không tin tên do AI tạo. Chỉ lưu sau khi mọi nguồn thành công, số câu hợp lệ, trích dẫn khớp và fingerprint tất cả nguồn còn đúng. Hủy hoặc lỗi một nguồn không lưu bài dở dang.

Room **6** dùng migration cộng thêm **5 → 6**, giữ bài nháp/kết quả cũ và thêm bảng liên kết `QuizAttemptSources`. Xóa bất kỳ nguồn xóa cả bài. Payload **v2 Base64** giữ nhãn nguồn; vẫn đọc dữ liệu **v1 hex** cũ. Các câu và đáp án được đóng băng; chấm cục bộ. Bài cũ nhận nguồn từ ảnh chụp tài liệu đã lưu.

## Giới hạn

- Mỗi tệp: **15 MiB**, PDF **300 trang**. Tổng văn bản của tất cả nguồn: **2.000.000 ký tự**. Request backend tối đa **16 MiB**, phản hồi quiz cho app tối đa **2 MiB**.
- Toàn bộ tác vụ tạo đề nhiều nguồn có hạn **15 phút**; các nguồn được xử lý tuần tự. Hết hạn báo lỗi để thử lại.
- Tài liệu dài dùng các phần gốc đại diện phân bố đều; khi chỉ tạo một câu dùng phần đầu. Không bảo đảm kiểm tra mọi mục tài liệu.
- Chưa có độ khó, đồng hồ đếm giờ, xuất đề hoặc bảng xếp hạng.

## Xác minh

Phần mở rộng đã qua unit/backend test, build, biên dịch test Android, lint và instrumentation chọn lọc 13 lớp. Rerun UI/build/lint cuối và review đã qua. Lần chạy Gemini thật đầu lỗi ở nguồn thứ hai, không lưu bài dở dang; chưa xác định nguyên nhân. Thử lại thủ công cùng hai tài liệu bằng “tao20cau” tạo thành công 20 câu (10+10) trong khoảng 11,7 giây trên API 37, không hiện hộp chọn. Đã xác nhận lịch sử lưu nháp và mở lại ở 0/20; để nguyên chưa trả lời/chưa nộp cho người dùng. Chấm/nộp/xem nguồn được kiểm tra bằng instrumentation, không nộp bài thật này. Backend test và kiểm tra khoảng trắng cuối cũng qua. Trạng thái và kết quả được cập nhật tại [kế hoạch mở rộng](../plans/261212-multi-document-quiz/plan.md). Lịch sử kiểm tra luồng cũ giữ tại [kế hoạch ban đầu](../plans/261212-document-quiz/plan.md).

Định dạng hợp lệ và trích dẫn thuộc nguồn không chứng minh mọi đáp án đúng về ngữ nghĩa. Cần đối chiếu tài liệu thực tế trước khi tuyên bố chất lượng kiến thức.
