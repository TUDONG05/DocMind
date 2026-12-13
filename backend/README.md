# DocMind QA backend (Kotlin + Ktor)

Backend chuyển tiếp embedding và sinh câu trả lời tới Gemini. Không lưu nội dung, vector hay lịch sử; không ghi khóa hoặc prompt vào log.

## Chạy local

Dùng JDK tương thích Gradle của dự án (hiện CI dùng JDK 25).
Mở `backend/.env` và điền khóa của bạn vào `GEMINI_API_KEY=`.
File `backend/.env.example` là mẫu để sao chép nếu chưa có `.env`.

```dotenv
GEMINI_API_KEY=khóa_của_bạn
GEMINI_MODEL=gemini-3.5-flash-lite
GEMINI_EMBEDDING_MODEL=gemini-embedding-001
PORT=8080
```

Từ thư mục gốc, trong PowerShell:

```powershell
.\gradlew.bat :backend:run
```

Backend tự nạp `backend/.env` khi chạy từ thư mục gốc hoặc `.env` khi chạy trong thư mục backend.
Biến môi trường của hệ điều hành được ưu tiên hơn giá trị trong file.
Khởi động lại backend sau khi sửa `.env`. File này được bỏ qua trong Git và không được đóng gói vào APK.
Không có `.env` vẫn có thể dùng biến môi trường như trước.

Mặc định bind **127.0.0.1:8080**, chỉ phục vụ phát triển. Đổi cổng bằng biến PORT.
Không đưa khóa vào mã nguồn, Gradle properties, APK hay commit.
Có thể kiểm tra sẵn sàng bằng GET http://127.0.0.1:8080/health.
Thiếu khóa vẫn cho phép chạy health; API Gemini trả lỗi cấu hình.

Emulator/thiết bị USB: chạy `adb reverse tcp:8080 tcp:8080`, rồi chạy app debug.
Debug mặc định dùng http://127.0.0.1:8080; chỉ loopback được phép HTTP.
URL khác được đặt khi build: `-PqaBaseUrl=https://your-backend.example`.
Release không có URL mặc định và không cho HTTP.

## Sử dụng trên app

1. Tải PDF có lớp văn bản, DOCX, XLSX, TXT hoặc Markdown (.md, UTF-8). Mỗi lần chọn tối đa 5 tài liệu, mỗi tệp tối đa 15 MiB (hiển thị 15 MB trên app). Chọn quá 5 tệp sẽ yêu cầu chọn lại; tệp quá dung lượng bị bỏ qua và báo tên, các tệp hợp lệ vẫn được nhập. App kiểm tra cả metadata và số byte thực tế trong lúc sao chép, xóa bản sao dở khi vượt giới hạn. App tự gửi nội dung tới Gemini để tạo embedding sau khi tải lên.
2. Màn hình Tài liệu hiển thị tổng số, số đã embedding/đang xử lý/chưa sẵn sàng và tiến độ theo số đoạn của từng tệp. Chỉ hiện 100% sau khi lưu chỉ mục trong Room.
3. Tài liệu cũ có nút Tạo embedding; lỗi hoặc gián đoạn có nút Thử lại. Đóng tiến trình app khi đang xử lý sẽ báo gián đoạn ở lần mở tiếp theo.
4. Nhấn tạo hội thoại để hỏi ngay trên tất cả tài liệu đã embedding của tài khoản. Mục Phạm vi tài liệu trong chat cho phép chọn riêng hoặc quay về Tất cả; lựa chọn được lưu theo từng hội thoại. Tài liệu mới xử lý xong tự xuất hiện trong phạm vi Tất cả.
   Khi đổi phạm vi hoặc xóa tài liệu, lịch sử cũ vẫn hiển thị nhưng không được gửi làm ngữ cảnh AI cho phạm vi mới. Hội thoại cũ giữ các tài liệu đã chọn; dữ liệu v1 được nâng cấp bằng migration, không xóa dữ liệu.
5. Câu trả lời hỏi đáp có danh sách nguồn và trích đoạn. Khi lỗi có thể thử lại câu hỏi cũ.
6. Trong chat, gửi “tóm tắt”, “hãy tóm tắt tài liệu này” hoặc “summarize” để gọi luồng tóm tắt toàn bộ thay vì truy hồi vài đoạn.
   Nếu phạm vi có nhiều tài liệu, gửi “tóm tắt tên_tệp.pdf”, chọn một tài liệu trong Phạm vi tài liệu,
   hoặc gửi “tóm tắt tất cả tài liệu” để nhận tóm tắt riêng từng tệp (tối đa 10 tệp/lần).
   Khi chưa rõ tệp nào, chatbot yêu cầu chọn, không tự đoán. Chỉ truy cập tài liệu thuộc tài khoản và phạm vi hội thoại.
   Với phạm vi Tất cả, tóm tắt đọc cả tài liệu chưa embedding; hỏi đáp thông thường vẫn chỉ dùng tài liệu đã embedding.
   Kết quả gồm tên tệp, tổng quan và kiến thức trọng tâm, được lưu vào lịch sử chat và dùng chung cache với nút Tóm tắt AI.
   Bản tóm tắt không có trích dẫn theo đoạn/trang; tên tệp xác định tài liệu đã tổng hợp.

7. Trong chat, gửi “tạo 20 câu trắc nghiệm” hoặc “tạo 20 câu” để tạo đề chung từ tất cả tài liệu thuộc phạm vi hiện tại, kể cả tệp chưa embedding. Không còn hộp chọn từng tệp; ghi đầy đủ tên tệp để thu hẹp nguồn. Mặc định 5 câu; hỗ trợ 1–50, tối đa 10 nguồn, số câu không được ít hơn số nguồn. App chia đều theo ID nguồn, mọi nguồn đóng góp; nguồn thiếu nội dung làm cả yêu cầu thất bại. Chọn nhanh 5/10/20 hoặc nhập tùy chỉnh ở màn hình quiz. Xem [hướng dẫn trắc nghiệm](../docs/document-quiz.md).

Embedding được điều tiết chung trong mỗi tiến trình backend: các lượt gọi bắt đầu cách nhau ít nhất 2 giây và xử lý tuần tự. Khi Gemini trả 429, backend thử lại tối đa 3 lần, chờ lần lượt 5/10/20 giây; ưu tiên thời gian `Retry-After` dài hơn nếu không quá 60 giây (hỗ trợ số giây và ngày giờ HTTP). Nếu thời gian yêu cầu dài hơn 60 giây hoặc đã thử hết, backend trả lỗi quota và tạm chặn các lượt embedding mới (ít nhất 60 giây khi hết lượt thử; tôn trọng `Retry-After` nếu dài hơn). Mỗi yêu cầu embedding có tổng thời gian tối đa 4 phút, gồm cả chờ hàng đợi; app chờ phản hồi tối đa 5 phút. Việc thử lại không khắc phục được quota đã hết: cần chờ hạn mức phục hồi hoặc điều chỉnh quota của dự án Gemini. Các đoạn chỉ được lưu thành chỉ mục sau khi toàn bộ tài liệu xử lý thành công.

Giới hạn embedding mỗi tài liệu: 15 MiB, 300 trang PDF, 200 đoạn, 200.000 ký tự sau chia đoạn.
Tóm tắt AI có giới hạn riêng: 15 MiB, 300 trang PDF, 2.000.000 ký tự văn bản (bao gồm nhãn ô XLSX).
Tài liệu trên 30.000 ký tự được chia theo đoạn/câu, tóm tắt từng phần rồi tổng hợp nhiều tầng nếu cần.
Không cắt bỏ phần cuối; tài liệu vượt giới hạn sẽ báo lỗi. Tài liệu dài cần nhiều lượt Gemini và có thể mất vài phút.
Backend giới hạn toàn bộ tác vụ tóm tắt ở 15 phút; app chờ tối đa 16 phút. Lỗi bất kỳ phần nào không lưu bản tóm tắt dở dang.
Bản tóm tắt cũ tự được tạo lại một lần để sử dụng luồng mới.
DOCX/XLSX giới hạn thêm kích thước XML giải nén. Chưa có OCR, chưa đọc DOC/XLS cũ.
XLSX dùng giá trị đã lưu của ô, không tính lại công thức. DOCX/XLSX không gán số trang giả.
Tài liệu không đủ căn cứ hoặc không có đoạn tương đồng sẽ trả thông báo không tìm thấy thông tin.
Không coi câu trả lời của LLM là bằng chứng nếu mô hình không trả ID nguồn hợp lệ.

## API

- GET /health: trạng thái dịch vụ; không lộ khóa.
- POST /embeddings: `{texts: string[], task: "RETRIEVAL_DOCUMENT" | "RETRIEVAL_QUERY"}`.
  Tối đa 16 đoạn/batch, 1.200 ký tự/đoạn (query 4.000); trả model/version, dimensions, vectors.
- POST /answer: `{question, history: [{role, content}], sources: [{id, text}]}`.
  Tối đa 6 nguồn, 8 tin lịch sử; trả `{answer, sourceIds, grounded}`.
- POST /summarize: `{title, content, language: "vi" | "en" | "auto"}`; trả `{summary, keyPoints}`.
  Tối đa 2.000.000 ký tự nội dung, body JSON tối đa 16 MiB. Tài liệu ngắn chỉ gọi Gemini một lần.
- POST /quiz: `{title, content, language: "vi" | "en" | "auto", questionCount: 1..50}` (số nguyên).
  API vẫn nhận một tài liệu; app điều phối tuần tự nhiều nguồn và chỉ lưu khi tất cả thành công.
  Backend chia mỗi lượt Gemini tối đa 10 câu, đưa câu trước vào danh sách tránh lặp và kiểm tra tổng số/trùng lặp.
  Gemini trả mảng câu hỏi rỗng vì thiếu căn cứ → HTTP 422 `{code: "quiz_insufficient"}`; thiếu một phần hoặc cấu trúc sai vẫn là lỗi phản hồi.
  Trả `{questions: [{question, options, correctAnswerIndex, explanation, evidence}]}`, mỗi câu có 4 lựa chọn khác nhau,
  chỉ số đáp án đúng từ 0 đến 3; evidence là trích đoạn nguyên văn trong tài liệu, không có số trang suy đoán.
  Giới hạn nội dung 2.000.000 ký tự, title 300 ký tự, body 16 MiB; tác vụ tối đa 15 phút, mỗi lượt Gemini tối đa 60 giây.
  Tài liệu dài chia thành phần tối đa 30.000 ký tự; chọn phần phân bố đều theo số câu, gồm đầu/cuối khi chọn nhiều phần; yêu cầu một câu dùng phần đầu.
  Đề mang tính đại diện, không bảo đảm bao phủ toàn bộ tài liệu. Một phần có thể cần nhiều lượt Gemini nếu tạo hơn 10 câu.
  App giới hạn tổng nhiều nguồn ở 2.000.000 ký tự và toàn bộ tác vụ 15 phút; giới hạn phản hồi `/quiz` cho app là 2 MiB.
  Chỉ trả kết quả khi đủ số câu hợp lệ; thiếu căn cứ, lỗi một phần hoặc đầu ra bị cắt đều không trả đề dở dang.
  Backend chia nguồn thành các đoạn nguyên văn tối đa 1.500 ký tự và cấp mã đoạn; Gemini chỉ chọn `evidenceId` trong danh sách cho phép.
  Backend tự lấy lại nguyên văn cho trường `evidence`, không yêu cầu mô hình chép lại Markdown/khoảng trắng. Mã đoạn lạ bị từ chối.
  Cách này bảo đảm trích đoạn thuộc nguồn, nhưng chưa tự xác minh ngữ nghĩa của mọi câu hỏi/đáp án.
- Lỗi: JSON `{code}`, không trả raw lỗi Gemini hoặc bí mật.
- Khóa cùng model cấu hình ở backend; đổi model embedding tự làm mới chỉ mục, không trộn không gian vector.

## Phạm vi triển khai

Đây là backend **local**, chưa có danh tính người dùng trên máy chủ.
Tài khoản Room trên Android không dùng làm chứng thực API. Trước khi mở ra Internet cần HTTPS,
xác thực người dùng phía máy chủ, phân quyền và rate limit theo người dùng.
Không đổi bind loopback thành public khi chưa bổ sung các phần này.

## Kiểm thử

```powershell
.\gradlew.bat :backend:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

Kiểm thử tự động sử dụng Gemini giả lập, không gọi dịch vụ trả phí.
Để xác minh chất lượng truy hồi và câu trả lời thực tế cần chạy backend với khóa hợp lệ.
Tài liệu tham khảo: [Gemini embeddings](https://ai.google.dev/api/embeddings),
[structured output](https://ai.google.dev/gemini-api/docs/structured-output),
[Ktor](https://ktor.io/docs/server-create-a-new-project.html).
