# DocMind

<p align="center">
  <img src="https://img.shields.io/badge/Android-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android" />
  <img src="https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack_Compose-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Material_3-757575?style=for-the-badge&logo=materialdesign&logoColor=white" alt="Material 3" />
  <img src="https://img.shields.io/badge/Room-003B57?style=for-the-badge&logo=sqlite&logoColor=white" alt="Room trên SQLite" />
  <img src="https://img.shields.io/badge/Ktor-087CFA?style=for-the-badge&logo=ktor&logoColor=white" alt="Ktor" />
  <img src="https://img.shields.io/badge/Gemini-8E75B2?style=for-the-badge&logo=googlegemini&logoColor=white" alt="Google Gemini" />
  <img src="https://img.shields.io/badge/Gradle-02303A?style=for-the-badge&logo=gradle&logoColor=white" alt="Gradle" />
  <img src="https://img.shields.io/badge/GitHub_Actions-2088FF?style=for-the-badge&logo=githubactions&logoColor=white" alt="GitHub Actions" />
</p>

**Trợ lý học tập trên Android: quản lý và nhóm tài liệu, hỏi đáp có nguồn, tóm tắt AI và luyện tập trắc nghiệm.**

DocMind là dự án học phần gồm ứng dụng Kotlin/Jetpack Compose và backend Kotlin/Ktor kết nối Gemini. Hỏi đáp dùng RAG: truy hồi các đoạn liên quan trên thiết bị trước khi yêu cầu AI trả lời. Tóm tắt và tạo đề có luồng đọc nội dung riêng, không phụ thuộc việc tài liệu đã tạo embedding.

## Mục lục

- [Cài đặt và chạy](#cài-đặt-và-chạy)
- [Chức năng hiện có](#chức-năng-hiện-có)
- [Hướng dẫn sử dụng](#hướng-dẫn-sử-dụng)
- [Luồng AI và giới hạn](#luồng-ai-và-giới-hạn)
- [Kiến trúc và dữ liệu](#kiến-trúc-và-dữ-liệu)
- [Công nghệ và cấu trúc](#công-nghệ-và-cấu-trúc)
- [API backend](#api-backend)
- [Kiểm thử và CI](#kiểm-thử-và-ci)
- [Bảo mật và phạm vi triển khai](#bảo-mật-và-phạm-vi-triển-khai)
- [Khắc phục sự cố](#khắc-phục-sự-cố)
- [Tài liệu và đóng góp](#tài-liệu-và-đóng-góp)

## Cài đặt và chạy

### Yêu cầu

- Android Studio tương thích AGP của dự án; **JDK 25** chạy Gradle daemon, cùng phiên bản CI.
- Android SDK platform **android-37.1**, Build Tools **36.0.0**, Platform Tools (`adb`).
- Emulator/điện thoại **Android 7.0/API 24 trở lên**; dự án dùng `compileSdk 37.1`, `targetSdk 37`.
- Gemini API key hợp lệ, quyền truy cập model và Internet để dùng AI.

Backend biên dịch JVM 17, Android tương thích Java 11; đây là mức bytecode, không phải JDK chạy Gradle.

### 1. Mở dự án

```powershell
git clone https://github.com/TUDONG05/DocMind.git
cd DocMind
git switch develop
```

Mở thư mục gốc trong Android Studio, chọn Gradle JDK 25 và đồng bộ cả `app` lẫn `backend`.

### 2. Cấu hình Gemini

Nếu chưa có `backend/.env`, sao chép [backend/.env.example](backend/.env.example) bằng IDE, đặt tên `.env` và điền khóa riêng:

```dotenv
GEMINI_API_KEY=your_key
GEMINI_MODEL=gemini-3.5-flash-lite
GEMINI_EMBEDDING_MODEL=gemini-embedding-001
PORT=8080
```

Không ghi đè cấu hình đã có, không commit khóa và không đưa khóa vào APK. Biến môi trường hệ điều hành được ưu tiên hơn file; khởi động lại backend sau khi sửa.

### 3. Chạy backend và nối thiết bị

Từ thư mục gốc trong PowerShell, giữ terminal backend hoạt động:

```powershell
.\gradlew.bat :backend:run
```

Mở terminal khác:

```powershell
Invoke-RestMethod http://127.0.0.1:8080/health
adb devices
adb reverse tcp:8080 tcp:8080
```

Backend mặc định bind `127.0.0.1:8080`. Nhiều thiết bị: dùng `adb -s <serial> reverse tcp:8080 tcp:8080`. Chạy lại reverse khi mất kết nối/khởi động lại thiết bị. Health thành công **không xác nhận** khóa, model hay quota Gemini hợp lệ.

### 4. Chạy ứng dụng

Cách chạy một nút trên Android Studio: Sync Gradle, mở emulator (hoặc kết nối điện thoại USB đã cấp quyền), chọn cấu hình **DocMind Full** rồi nhấn **Run**. Cấu hình tự khởi động backend local cổng 8080, chờ `/health`, nối cổng cho các thiết bị đang kết nối rồi build/cài/mở app. Cần cấu hình `backend/.env` như bước 2; có thể bỏ qua bước 3 khi dùng DocMind Full.

Backend đang chạy được tái sử dụng. Backend tự chạy nền và vẫn hoạt động sau khi Stop app; log tại `backend/build/local-run/backend.log`. Sau khi đổi `.env` hoặc mã backend, dừng backend bằng `.\gradlew.bat :backend:stopLocalBackend` rồi Run lại. Lệnh dừng chỉ quản lý backend do cấu hình này khởi động; nếu chạy thủ công, dừng ở terminal tương ứng. Cấu hình một nút dùng cổng 8080 mặc định.

Để chạy app riêng, chọn cấu hình **app**, hoặc:

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:installDebug
```

**Run app không tự khởi động backend.** Các chức năng AI cần backend đang chạy; quản lý và đọc dữ liệu cục bộ vẫn dùng được khi backend dừng.

Debug mặc định gọi `http://127.0.0.1:8080` qua `adb reverse`. Khi đổi `PORT`, đổi cả URL build và cổng reverse. Với backend HTTPS đã triển khai:

```powershell
.\gradlew.bat :app:assembleDebug -PqaBaseUrl=https://your-backend.example
```

Release yêu cầu cấu hình URL HTTPS rõ ràng; không cho HTTP. Backend hiện dành cho local, **chưa sẵn sàng mở công khai** nếu chưa bổ sung xác thực, phân quyền và rate limit theo người dùng.

## Chức năng hiện có

| Nhóm | Khả năng |
| --- | --- |
| Tài khoản cục bộ | Đăng ký, đăng nhập, khôi phục phiên, đăng xuất; đổi tên, ảnh đại diện và mật khẩu. |
| Kho tài liệu | Nhập nhiều tệp, thống kê trạng thái, tìm tên/MIME không phân biệt dấu, lọc định dạng/trạng thái, xem và xóa tài liệu. |
| Nhóm tài liệu | Tạo/đổi tên/xóa nhóm; chọn nhiều tài liệu để thêm/bớt; một tài liệu thuộc nhiều nhóm; thêm nhanh nhóm vào phạm vi chat. |
| Đọc tài liệu | PDF, DOCX, XLSX, TXT và Markdown; Markdown hiển thị văn bản thuần. |
| Lập chỉ mục | Trích xuất văn bản, chia đoạn, embedding, tiến độ; tạo lại/thử lại lỗi hoặc xử lý gián đoạn. |
| Hội thoại | Tạo, đổi tên, xóa; lưu tin nhắn và phạm vi riêng; tự đặt tên từ tin nhắn đầu tiên; thử lại câu hỏi lỗi. |
| Hỏi đáp có nguồn | Truy hồi cục bộ, trả lời kèm nguồn; mở đúng trang/đoạn/ô, tô sáng khi định vị được; giữ bản trích đoạn để đối chiếu. |
| Tóm tắt AI | Tổng quan và kiến thức trọng tâm; nút trên tài liệu hoặc lệnh trong chat; cache theo nội dung/ngôn ngữ, tạo lại khi cần. |
| Trắc nghiệm AI | Tạo đề một/nhiều nguồn, 1–50 câu; lưu nháp, làm tiếp, nộp/chấm cục bộ, xem đáp án, giải thích và căn cứ. |
| Cá nhân hóa | Sáng/tối/theo hệ thống; cỡ chữ 1×, 1,15×, 1,30×; Việt/Anh/theo hệ thống. |
| Bộ nhớ | Xem dung lượng lưu trữ/cache, xóa cache và đặt lại cài đặt. |

Đổi mật khẩu cần mật khẩu cũ và mật khẩu mới ít nhất 6 ký tự. Tài khoản nằm trên thiết bị, không phải tài khoản máy chủ hoặc dịch vụ đồng bộ.

## Hướng dẫn sử dụng

### Nhập và tổ chức tài liệu

1. Đăng nhập, vào **Tài liệu → Tất cả tài liệu**, nhấn **+**. Trong trình chọn tệp Android, nhấn giữ để chọn nhiều tệp nếu trình cung cấp hỗ trợ.
2. Chọn tối đa **5 tệp/lần**, mỗi tệp tối đa **15 MiB** (app hiển thị 15 MB). Chọn quá 5 phải chọn lại; tệp không hợp lệ báo lỗi riêng, tệp hợp lệ vẫn được nhập.
3. App giữ bản sao riêng và tự xếp hàng tạo embedding. Xem tiến độ/trạng thái; dùng **Tạo embedding/Thử lại** cho tệp chưa sẵn sàng.
4. Nhấn giữ thẻ tài liệu hoặc dùng nút chọn để chọn nhiều tệp, rồi thêm vào nhóm mới/có sẵn.
5. Trong **Nhóm tài liệu**, mở nhóm để thêm/bớt tệp, đổi tên hoặc xóa nhóm.

Tệp trùng tên được lưu thành bản ghi/bản sao riêng với tên lưu nội bộ duy nhất: **không ghi đè**, chưa có tự loại trùng theo nội dung. Tên nhóm có thể trùng nhau. Xóa nhóm/bỏ thành viên không xóa tài liệu; xóa tài liệu khỏi kho tự xóa liên kết nhóm.

### Hỏi đáp và phạm vi chat

- Tạo hội thoại, mở **Phạm vi tài liệu**: dùng **Tất cả** hoặc **Chọn tài liệu riêng**.
- Tất cả tự bao gồm tài liệu mới khi lập chỉ mục xong. Chuyển từ Tất cả sang chọn riêng bắt đầu rỗng; mở lại phạm vi tùy chọn đã lưu giữ các lựa chọn cũ.
- Checkbox nhóm có ba trạng thái: chưa chọn/chọn một phần/chọn đủ. Chạm để chọn/bỏ các thành viên đã sẵn sàng; nhiều nhóm được gộp, không nhân đôi tài liệu. Có số lượng đã chọn và **Bỏ chọn tất cả**.
- Chỉ tài liệu đã embedding thuộc tài khoản được chọn thủ công. **Áp dụng** lưu danh sách ID tại thời điểm đó; **Hủy** không đổi phạm vi. Sửa nhóm sau này không tự sửa phạm vi đã lưu.
- Đặt câu hỏi theo nội dung. Chạm số `[1]` hoặc thẻ nguồn để mở căn cứ; dùng nút trước/sau khi có nhiều vị trí. Lỗi kết nối có thể thử lại câu hỏi cũ.
- Hội thoại mặc định tự lấy tên từ tin nhắn đầu tiên của người dùng, gộp khoảng trắng và rút gọn tối đa 80 ký tự UTF-16, không cắt đôi emoji. Không gọi AI để đặt tên; tên riêng đã đặt và tin nhắn sau không bị ghi đè.

Đổi phạm vi/xóa tài liệu giữ tin nhắn cũ hiển thị, nhưng không dùng lịch sử thuộc phạm vi cũ làm ngữ cảnh AI cho phạm vi mới.

### Tóm tắt AI

- Nhấn **Tóm tắt AI** trên tài liệu hoặc gửi **“tóm tắt”**, **“tóm tắt tên_tệp.pdf”**, **“summarize”** trong chat.
- Nếu có nhiều tài liệu và chưa chỉ rõ, chatbot hỏi tài liệu nào. Gửi **“tóm tắt tất cả tài liệu”** để nhận bản tóm tắt **riêng từng tệp**, tối đa **10 tệp/lần**, không phải một bản tổng hợp chung nhiều nguồn.
- Luồng đọc văn bản gốc, không chỉ vài đoạn RAG và không cần embedding. Trong phạm vi Tất cả, có thể đọc cả tệp chưa lập chỉ mục.
- Kết quả gồm tổng quan và ý chính, dùng chung cache giữa nút và chat. Cache được kiểm tra theo fingerprint tệp, ngôn ngữ và phiên bản xử lý; có thể tạo lại.
- Bản tóm tắt xác định tên tệp, chưa có trích dẫn tương tác theo trang/đoạn như câu trả lời RAG.

### Tạo và làm trắc nghiệm

1. Nhấn **Trắc nghiệm** trên một tài liệu; hoặc chat **“tạo trắc nghiệm đi”**, **“tạo 20 câu trắc nghiệm”**, **“tạo 20 câu”**.
2. Không nêu tên tệp: dùng mọi tài liệu trong phạm vi chat, kể cả chưa embedding, không hỏi chọn từng tệp. Nêu đầy đủ tên tệp để thu hẹp nguồn.
3. Mặc định **5 câu**; chọn nhanh **5/10/20** hoặc nhập số nguyên **1–50**. Tối đa **10 nguồn**, số câu phải ít nhất bằng số nguồn.
4. App chia đều câu hỏi theo nguồn; mọi nguồn phải đóng góp. Ví dụ 20 câu/3 nguồn → 7+7+6. Lỗi/thiếu nội dung ở một nguồn làm cả yêu cầu thất bại, không lưu đề thiếu.
5. Mỗi câu có bốn lựa chọn, một đáp án đúng. Chọn đáp án được lưu nháp; mở lại bài trong đúng tập tài liệu để làm tiếp.
6. Trả lời đủ rồi nộp: app chấm từ đáp án đã lưu, không gọi AI. Xem điểm, đáp án đúng **xanh lá**, lựa chọn sai **đỏ**, giải thích, tên nguồn và trích đoạn.
7. Bài đã nộp không sửa được. Lịch sử thuộc tài khoản và đúng tập nguồn, không phụ thuộc thứ tự chọn. Xóa bất kỳ nguồn nào sẽ xóa các bài liên quan.

Đề từ tài liệu dài dùng các phần đại diện, không bảo đảm bao phủ mọi mục. Chưa có tùy chọn độ khó, đếm giờ, xuất đề hoặc bảng xếp hạng. Xem [chi tiết trắc nghiệm](docs/document-quiz.md).

## Luồng AI và giới hạn

```mermaid
flowchart LR
    File["Tệp riêng trên Android"] --> Parse["Trích xuất văn bản"]
    Parse --> Index["Chia đoạn → backend embedding"]
    Index --> Room["Room: đoạn và vector"]
    Question["Câu hỏi"] --> Retrieve["Embedding câu hỏi + truy hồi cục bộ"]
    Room --> Retrieve
    Retrieve --> Answer["Backend/Gemini → trả lời có nguồn"]
    Parse --> Summary["Backend/Gemini → tóm tắt nhiều tầng"]
    Parse --> Quiz["Backend/Gemini → đề → lưu/làm/chấm cục bộ"]
```

| Phần | Giới hạn/hành vi |
| --- | --- |
| Nhập tệp | 5 tệp/lần; 15 MiB/tệp; kiểm tra metadata và byte thực khi sao chép, xóa bản sao dở nếu vượt mức. |
| Định dạng | PDF có lớp văn bản, DOCX, XLSX, TXT/Markdown UTF-8; PDF tối đa 300 trang; chưa OCR, chưa DOC/XLS cũ. |
| Embedding | Tối đa 200 đoạn và 200.000 ký tự sau chia đoạn/tài liệu; đoạn tối đa 1.200 ký tự, overlap 180; tối đa 16 đoạn/request. |
| Hỏi đáp RAG | Cosine similarity tối thiểu 0,25, tối đa 6 đoạn nguồn và 8 tin lịch sử; thiếu nguồn phù hợp thì không gọi sinh câu trả lời. |
| Tóm tắt | Tối đa 2.000.000 ký tự/tệp, gồm nhãn ô XLSX; phần dài tối đa 30.000 ký tự được tóm tắt rồi tổng hợp nhiều tầng. Không âm thầm bỏ phần cuối; vượt mức báo lỗi. |
| Trắc nghiệm | Tổng văn bản mọi nguồn tối đa 2.000.000 ký tự; backend xử lý một nguồn/request, mỗi lượt Gemini tối đa 10 câu; chọn các phần phân bố đều, một câu dùng phần đầu. |
| Thời gian | Tóm tắt backend tối đa 15 phút, app chờ tối đa 16 phút; toàn bộ tạo đề nhiều nguồn tối đa 15 phút. Tài liệu dài cần nhiều lượt AI, tăng thời gian và quota. |
| Văn bản/Office | Parser TXT/Markdown giới hạn byte tối đa 4 lần mức ký tự của tác vụ, đồng thời kiểm tra số ký tự; DOCX/XLSX giới hạn XML giải nén. XLSX đọc giá trị ô đã lưu, không tính lại công thức. |

**200.000 ký tự là giới hạn chỉ mục embedding, không phải giới hạn riêng của luồng tóm tắt/trắc nghiệm.** Các giới hạn đọc tệp/định dạng vẫn áp dụng trước giới hạn văn bản của từng tác vụ. Xử lý lỗi không lưu chỉ mục, bản tóm tắt hoặc đề đang tạo dở.

Embedding được điều tiết **tuần tự trong mỗi tiến trình backend**, các lượt bắt đầu cách nhau ít nhất 2 giây. Lỗi Gemini 429 thử lại tối đa 3 lần với chờ 5/10/20 giây, xét `Retry-After`; hết lượt hoặc cần chờ dài thì báo quota và tạm chặn lượt mới. Timeout mỗi request embedding 4 phút gồm chờ hàng đợi; app chờ tối đa 5 phút. Thử lại không làm tăng quota đã hết. Xem [backend](backend/README.md) để biết chi tiết.

Nguồn RAG được kiểm tra ID và trạng thái `grounded`. Quiz dùng mã đoạn nguồn cho Gemini chọn, backend lấy lại trích đoạn gốc và kiểm tra cấu trúc/số câu. **Trích dẫn hợp lệ không chứng minh mọi nội dung hoặc đáp án AI đúng về ngữ nghĩa**; cần đối chiếu tài liệu.

## Kiến trúc và dữ liệu

**MVVM + Coroutines/StateFlow**, DI thủ công bằng container/factory: Compose → ViewModel → repository/dịch vụ → Room, tệp và API.

- Android lưu tài khoản, tài liệu, đoạn/vector, chat/phạm vi, trích dẫn, tóm tắt, bài trắc nghiệm và nhóm trong Room. Tệp/ảnh đại diện nằm trong bộ nhớ riêng; phiên/cài đặt trong SharedPreferences.
- Backend là proxy không lưu trạng thái nội dung cho embedding, hỏi đáp, tóm tắt và quiz; API key chỉ ở máy chủ. Truy hồi vector và chấm bài diễn ra trên thiết bị.
- Room hiện **schema 7**, có migration cộng thêm, không đặt lại dữ liệu cũ. Nhóm dùng `DocumentGroups` và `DocumentGroupDocuments`, quan hệ **nhiều–nhiều** với tài liệu; khóa cặp ngăn liên kết trùng.
- Phạm vi chat lưu snapshot ID tài liệu, không tham chiếu nhóm động. Bài quiz lưu câu/đáp án và nguồn tại lúc tạo.
- Đăng xuất/chuyển tài khoản hủy tác vụ liên quan, xóa trạng thái UI và kiểm tra phiên để kết quả cũ không cập nhật sang tài khoản mới.
- Xóa tài liệu giữ bản căn cứ trong lịch sử chat, nhưng xóa bài quiz liên quan. Xóa hội thoại/tài khoản xóa dữ liệu phụ thuộc tương ứng.
- Khi mở trích dẫn, app kiểm tra sở hữu, fingerprint và vị trí. Không định vị chắc chắn thì hiện trích đoạn đã lưu thay vì tô sáng sai; DOCX/XLSX không gán số trang giả. PDF phụ thuộc ánh xạ glyph/font. Nguồn lịch sử cũ không tự biến thành liên kết tương tác.

Xem [MVVM](docs/MVVM.md), [nhóm tài liệu](docs/document-groups.md) và [trích dẫn tương tác](docs/interactive-citations.md).

## Công nghệ và cấu trúc

| Thành phần | Phiên bản/công nghệ trong kho mã |
| --- | --- |
| Android | Kotlin 2.4.21, Compose BOM 2026.11.01, Material 3, Coroutines/StateFlow |
| Dữ liệu/sinh mã | Room 2.8.5, SQLite, KSP 2.3.14 |
| Backend/AI | Kotlin/Ktor 3.5.1, Gemini, Gemini Embedding |
| PDF | PDFBox Android 2.0.27.0 |
| Build/CI | AGP 9.5.1, Gradle 9.6.0, GitHub Actions |

```text
DocMind/
├── app/src/
│   ├── main/java/com/example/docmind/
│   │   ├── di/            # Container, ViewModel factory
│   │   ├── model/         # Room, repository, nguồn, RAG, quiz, phiên/cài đặt
│   │   ├── view/          # Compose, tài liệu, chat, quiz, viewer, cài đặt
│   │   ├── viewmodel/     # StateFlow và xử lý hành động
│   │   └── util/          # Parser, tệp, mật khẩu
│   ├── test/             # Unit test
│   └── androidTest/      # Room, migration, vòng đời và Compose UI
├── app/schemas/           # Schema Room xuất bản theo phiên bản
├── backend/              # Ktor, Gemini, .env.example và hướng dẫn riêng
├── docs/                 # Kiến trúc và hướng dẫn tính năng
├── plans/                # Kế hoạch và kết quả kiểm chứng từng đợt
├── .github/workflows/    # CI
└── gradle/               # Wrapper và version catalog
```

## API backend

| Endpoint | Request/kết quả chính |
| --- | --- |
| `GET /health` | Kiểm tra dịch vụ; không trả khóa. |
| `POST /embeddings` | `texts`, `task` (`RETRIEVAL_DOCUMENT`/`RETRIEVAL_QUERY`) → model/version, dimensions, vectors. |
| `POST /answer` | `question`, `history`, `sources` → `answer`, `sourceIds`, `grounded`. |
| `POST /summarize` | `title`, `content`, `language` (`vi/en/auto`) → `summary`, `keyPoints`. |
| `POST /quiz` | Một nguồn: `title`, `content`, `language`, `questionCount: 1..50` → `questions` với options, đáp án, explanation, evidence. App điều phối nhiều nguồn. |

Lỗi JSON `{code}`, không trả nguyên lỗi Gemini. Quiz không đủ căn cứ trả HTTP 422/`quiz_insufficient`; cấu trúc sai/lỗi kết nối được phân biệt. Body tóm tắt/quiz tối đa 16 MiB; phản hồi quiz cho app tối đa 2 MiB. Chi tiết tại [backend/README.md](backend/README.md).

## Kiểm thử và CI

Các lệnh kiểm tra từ thư mục gốc (không phải tuyên bố đã chạy lại trong lần sửa README này):

```powershell
.\gradlew.bat :backend:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
.\gradlew.bat :app:compileDebugAndroidTestKotlin
.\gradlew.bat :app:connectedDebugAndroidTest
```

Lệnh cuối cần emulator/điện thoại. Test tự động dùng Gemini giả lập, không đánh giá chất lượng dịch vụ thật. Các nhóm test bao gồm parser, RAG, nhận diện lệnh chat, summary/quiz, phạm vi, Room migration, nhóm tài liệu, tài khoản/vòng đời và Compose UI.

CI cho PR vào `develop/main` chạy build debug, unit test Android/backend, lint và lưu APK/báo cáo; **chưa chạy instrumentation trên thiết bị**. Kết quả kiểm chứng từng tính năng nằm trong tài liệu/kế hoạch, không thay thế việc chạy test cho thay đổi mới. Xem [CI](docs/ci.md).

## Bảo mật và phạm vi triển khai

- Tài liệu không chỉ ở thiết bị: khi embedding gửi văn bản qua backend tới Gemini; hỏi đáp gửi câu hỏi, đoạn nguồn và lịch sử chọn lọc; summary/quiz gửi nội dung để xử lý.
- Backend không lưu nội dung/vector/lịch sử; không ghi khóa hoặc prompt vào log. Model và khóa cấu hình bằng môi trường/`.env`, không nằm trong APK.
- Đăng nhập là **cục bộ**, không chứng thực API backend; chưa có đồng bộ nhiều thiết bị. Mật khẩu hiện SHA-256 với salt cố định của dự án, chưa đáp ứng xác thực production.
- Không mở backend loopback ra Internet khi chưa có HTTPS, danh tính phía máy chủ, phân quyền và rate limit. Không coi tách tài khoản trong Room là cơ chế bảo vệ API công khai.
- Chưa có OCR, đồng bộ đám mây hay bảo đảm ngữ nghĩa tuyệt đối cho câu trả lời/đề AI. Đọc, nhóm và làm/chấm bài đã lưu có thể thực hiện cục bộ; tạo nội dung AI cần kết nối.

## Khắc phục sự cố

| Hiện tượng | Kiểm tra |
| --- | --- |
| Chat/tóm tắt/quiz báo kết nối | Run app không chạy backend; kiểm tra terminal backend, `/health`, thiết bị và `adb reverse`. |
| Health tốt nhưng AI lỗi | Khóa/model/quyền truy cập/quota Gemini; khởi động lại backend sau khi đổi cấu hình. |
| Embedding lỗi 429/chờ lâu | Hàng đợi và quota; hạn chế nhập dồn, chờ phục hồi hoặc điều chỉnh quota. Nhấn Thử lại không khắc phục quota hết. |
| Không đọc/tạo chỉ mục được | Định dạng, 15 MiB, giới hạn trang/văn bản; PDF scan chưa OCR. Kiểm tra trạng thái và thử lại sau khi có kết nối. |
| Hỏi đáp không tìm thấy thông tin | Tệp đã embedding, đúng phạm vi và có căn cứ; hỏi cụ thể hơn. |
| Quiz không đủ căn cứ | Giảm số câu/chọn nguồn phù hợp; mỗi nguồn phải hỗ trợ số câu phân bổ. Không tự bỏ nguồn lỗi. |
| Nhóm không chọn thêm được tệp | Chỉ thành viên đã embedding thuộc tài khoản mới được thêm thủ công; kiểm tra số sẵn sàng/tổng số và trạng thái checkbox. |
| Gradle sync/build lỗi | JDK 25, SDK `android-37.1`, Build Tools 36.0.0, kết nối tải dependency. |

## Tài liệu và đóng góp

- [Kiến trúc MVVM](docs/MVVM.md) · [Trích dẫn](docs/interactive-citations.md) · [Nhóm tài liệu](docs/document-groups.md)
- [Trắc nghiệm](docs/document-quiz.md) · [Backend và cấu hình/API](backend/README.md) · [CI](docs/ci.md)

Tạo nhánh từ `develop`, giữ thay đổi đúng phạm vi, chạy kiểm tra liên quan và mở PR về `develop`. Mô tả hành vi/cách xác minh, kèm ảnh nếu thay đổi UI. Không commit API key, `.env` hoặc dữ liệu cá nhân.

**Giấy phép:** dự án được phát hành theo [MIT License](LICENSE). Copyright (c) 2026 TUDONG05. Các thư viện và dịch vụ bên thứ ba tuân theo giấy phép, điều khoản riêng.
