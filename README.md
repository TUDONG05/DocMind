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

**Trợ lý đọc hiểu tài liệu trên Android: quản lý tệp, đặt câu hỏi và xem nguồn trích dẫn trong cùng một ứng dụng.**

DocMind là dự án học phần phát triển ứng dụng di động, gồm ứng dụng Android viết bằng Kotlin/Jetpack Compose và backend Kotlin/Ktor kết nối Gemini. Ứng dụng dùng RAG (Retrieval-Augmented Generation): tìm các đoạn liên quan trong tài liệu trước khi yêu cầu AI trả lời.

## Mục lục

- [Chức năng](#chức-năng)
- [Luồng hoạt động](#luồng-hoạt-động)
- [Kiến trúc](#kiến-trúc)
- [Công nghệ](#công-nghệ)
- [Cấu trúc dự án](#cấu-trúc-dự-án)
- [Cài đặt và chạy](#cài-đặt-và-chạy)
- [Hướng dẫn sử dụng](#hướng-dẫn-sử-dụng)
- [API backend](#api-backend)
- [Kiểm thử và CI](#kiểm-thử-và-ci)
- [Giới hạn và dữ liệu](#giới-hạn-và-dữ-liệu)
- [Khắc phục sự cố](#khắc-phục-sự-cố)
- [Đóng góp](#đóng-góp)

## Chức năng

| Nhóm | Khả năng hiện có |
| --- | --- |
| Tài khoản cục bộ | Đăng ký, đăng nhập, khôi phục phiên, đăng xuất; đổi tên, ảnh đại diện và mật khẩu. |
| Quản lý tài liệu | Nhập tệp qua trình chọn tệp Android, sao chép vào bộ nhớ riêng của app; tìm theo tên/MIME không phân biệt dấu, lọc theo loại và trạng thái xử lý, xóa tài liệu. |
| Đọc tài liệu | Xem trực tiếp PDF, DOCX, XLSX, TXT và Markdown; văn bản Markdown hiển thị dạng văn bản thuần. |
| Tạo chỉ mục AI | Trích xuất văn bản, chia đoạn, tạo embedding; hiển thị tiến độ và cho phép tạo lại/thử lại khi lỗi hoặc gián đoạn. |
| Hội thoại | Hỏi đáp trên tất cả tài liệu sẵn sàng hoặc một tập tài liệu đã chọn; lưu phạm vi, hội thoại và tin nhắn theo tài khoản. |
| Nguồn trả lời | Chạm số trích dẫn hoặc thẻ nguồn để mở đúng trang/đoạn/ô và tô sáng nội dung căn cứ; lưu bản trích đoạn để đối chiếu khi tệp bị xóa hoặc thay đổi. |
| Cá nhân hóa | Giao diện sáng/tối/theo hệ thống; cỡ chữ 1×, 1,15×, 1,30×; tiếng Việt/tiếng Anh/theo hệ thống. |
| Bộ nhớ | Xem dung lượng lưu trữ/cache, xóa cache và đặt lại cài đặt. |

Đổi mật khẩu yêu cầu mật khẩu cũ hợp lệ và mật khẩu mới ít nhất 6 ký tự. Tài khoản hiện nằm trong Room trên thiết bị, chưa phải tài khoản máy chủ hoặc tài khoản đồng bộ đám mây.

## Luồng hoạt động

```mermaid
flowchart TD
    Import["Chọn tài liệu trên Android"] --> Copy["Sao chép vào bộ nhớ riêng"]
    Copy --> Extract["Trích xuất văn bản và chia đoạn"]
    Extract --> Embed["Backend gọi Gemini tạo embedding"]
    Embed --> Store["Lưu đoạn và vector trong Room"]
    Store --> Ready["Tài liệu sẵn sàng hỏi đáp"]
    Question["Câu hỏi và phạm vi tài liệu"] --> Query["Tạo embedding cho câu hỏi"]
    Query --> Search["Tìm đoạn liên quan trên thiết bị"]
    Ready --> Search
    Search --> Evidence{"Có đoạn đủ tương đồng?"}
    Evidence -->|Không| Empty["Thông báo không tìm thấy thông tin"]
    Evidence -->|Có| Generate["Backend gọi Gemini với nguồn và lịch sử"]
    Generate --> Validate["Kiểm tra ID nguồn và trạng thái grounded"]
    Validate --> Answer["Lưu và hiển thị câu trả lời kèm nguồn"]
```

### Khi thêm tài liệu

1. App nhận tệp qua Storage Access Framework và lưu bản sao tại `filesDir/documents`.
2. Bộ trích xuất đọc lớp văn bản PDF hoặc nội dung DOCX, XLSX, TXT, Markdown.
3. Văn bản được chia thành đoạn tối đa 1.200 ký tự, chồng lấn 180 ký tự; backend nhận tối đa 16 đoạn mỗi lần tạo embedding.
4. Đoạn, vector và thông tin model/version được lưu trong Room. Công việc lập chỉ mục chạy tuần tự; tiến độ chỉ đạt 100% khi giao dịch lưu chỉ mục hoàn tất.

### Khi gửi câu hỏi

1. App tạo embedding cho câu hỏi qua backend.
2. Trên thiết bị, app xếp hạng bằng cosine similarity trong phạm vi tài liệu đang chọn: ngưỡng tối thiểu 0,25, lấy tối đa 6 đoạn.
3. Nếu không có đoạn phù hợp, app báo thiếu thông tin và không gọi bước sinh câu trả lời.
4. Backend gửi câu hỏi, các đoạn nguồn và tối đa 8 tin lịch sử tới Gemini.
5. App kiểm tra ID nguồn trả về và trạng thái `grounded`, rồi lưu câu trả lời cùng các trích dẫn có cấu trúc trong một giao dịch Room. Thẻ nguồn xem trước tối đa 280 ký tự; bản lưu giữ đầy đủ đoạn căn cứ.
6. Chạm nguồn để app xác minh quyền sở hữu, dấu vân tay tệp và vị trí trước khi mở/tô sáng. Nếu không còn định vị chính xác, app thông báo và hiển thị bản trích đoạn đã lưu.

Phạm vi được lưu riêng theo hội thoại. Khi đổi phạm vi hoặc xóa tài liệu, tin nhắn cũ vẫn hiển thị nhưng ngữ cảnh trước đó không được dùng cho phạm vi mới. Tài liệu mới lập chỉ mục xong tự tham gia phạm vi “Tất cả”.

## Kiến trúc

Ứng dụng dùng **MVVM**, Kotlin Coroutines và `StateFlow`. Compose hiển thị trạng thái từ ViewModel; repository và các dịch vụ xử lý dữ liệu chịu trách nhiệm truy cập Room, tệp và backend. Dependency injection được nối thủ công bằng container/factory.

```mermaid
flowchart LR
    UI["Compose UI / Material 3"] --> VM["ViewModel / StateFlow"]
    VM --> Data["Repository và dịch vụ tài liệu / RAG"]
    Data --> Room["Room: tài khoản, tài liệu, đoạn, chat"]
    Data --> Files["Bộ nhớ riêng: tệp và ảnh đại diện"]
    VM --> Prefs["SharedPreferences: phiên và cài đặt"]
    Data --> Backend["Ktor backend"]
    Backend --> Gemini["Gemini: embedding và trả lời"]
```

- **Android:** lưu tệp, dữ liệu tài khoản, chỉ mục vector, lịch sử chat và phạm vi tài liệu trên thiết bị; thực hiện truy hồi cục bộ.
- **Backend:** proxy không lưu trạng thái cho các yêu cầu embedding/sinh câu trả lời; giữ API key ngoài APK, không có cơ sở dữ liệu người dùng từ xa.
- **Vòng đời:** hủy công việc liên quan khi đăng xuất/xóa dữ liệu; kiểm tra phiên để tránh kết quả bất đồng bộ cũ cập nhật sang tài khoản mới.

Xem [tài liệu MVVM](docs/MVVM.md), [nguồn trích dẫn tương tác](docs/interactive-citations.md) và [hướng dẫn backend](backend/README.md).

## Công nghệ

| Thành phần | Công nghệ / phiên bản trong dự án | Vai trò |
| --- | --- | --- |
| Ngôn ngữ | Kotlin 2.4.21 | Android và backend |
| Giao diện | Compose BOM 2026.11.01, Material 3 | UI khai báo và hệ thống giao diện |
| Trạng thái | Coroutines, StateFlow | Xử lý bất đồng bộ, cập nhật UI |
| Dữ liệu | Room 2.8.5, SQLite | Lưu dữ liệu và vector cục bộ |
| Sinh mã | KSP 2.3.14 | Xử lý annotation Room |
| Backend | Ktor 3.5.1 | API HTTP kết nối Gemini |
| AI | Gemini, Gemini Embedding | Sinh câu trả lời và vector văn bản |
| PDF | PDFBox Android 2.0.27.0 | Trích xuất văn bản PDF |
| Build | AGP 9.5.1, Gradle 9.6.0 | Build, kiểm thử và lint |
| CI | GitHub Actions | Kiểm tra PR và lưu artifact |

## Cấu trúc dự án

```text
DocMind/
├── app/                         # Ứng dụng Android
│   └── src/
│       ├── main/java/com/example/docmind/
│       │   ├── di/              # Container và ViewModel factory
│       │   ├── model/           # Room, repository, RAG, phiên và cài đặt
│       │   ├── view/            # Màn hình Compose, đăng nhập và viewer
│       │   ├── viewmodel/       # Trạng thái và xử lý hành động UI
│       │   └── util/            # Tiện ích tệp, parser và mật khẩu
│       ├── test/                # Unit test
│       └── androidTest/         # Kiểm thử trên thiết bị
├── backend/                     # Kotlin/Ktor và tích hợp Gemini
│   ├── .env.example             # Mẫu cấu hình, không chứa khóa thật
│   └── README.md                # Chi tiết backend và API
├── docs/
│   └── MVVM.md                  # Mô tả kiến trúc ứng dụng
├── .github/workflows/           # Quy trình CI
└── gradle/                      # Wrapper và cấu hình phụ thuộc
```

Cây trên chỉ liệt kê các vị trí chính; xem [mã nguồn Android](app/src/main/java/com/example/docmind) và [backend](backend) để duyệt đầy đủ.

## Cài đặt và chạy

### Yêu cầu

- Android Studio hỗ trợ cấu hình AGP của dự án, **JDK 25** cho Gradle daemon (cùng phiên bản CI).
- Android SDK: platform **android-37.1**, Build Tools **36.0.0**, Platform Tools (`adb`).
- Emulator hoặc thiết bị Android **7.0/API 24 trở lên**. Dự án dùng `compileSdk 37.1`, `targetSdk 37`.
- Gemini API key hợp lệ và kết nối Internet cho lập chỉ mục/hỏi đáp AI.

Backend biên dịch JVM 17, Android dùng mức tương thích Java 11; đây là mức bytecode, không phải phiên bản JDK chạy Gradle.

### 1. Lấy mã nguồn

```powershell
git clone https://github.com/TUDONG05/DocMind.git
cd DocMind
git switch develop
```

Mở thư mục gốc bằng Android Studio, chọn Gradle JDK 25 và chờ đồng bộ cả `app` lẫn `backend`.

### 2. Cấu hình Gemini

Nếu chưa có `backend/.env`, tạo bản sao từ [backend/.env.example](backend/.env.example) bằng IDE, đặt tên `.env`, rồi điền khóa của bạn:

```dotenv
GEMINI_API_KEY=your_key
GEMINI_MODEL=gemini-3.5-flash-lite
GEMINI_EMBEDDING_MODEL=gemini-embedding-001
PORT=8080
```

Không ghi đè `.env` đã có và không commit khóa. Biến môi trường hệ điều hành được ưu tiên hơn file; khởi động lại backend sau khi sửa cấu hình.

### 3. Chạy backend

Từ thư mục gốc trong PowerShell, giữ terminal này hoạt động:

```powershell
.\gradlew.bat :backend:run
```

Backend mặc định lắng nghe tại `127.0.0.1:8080`. Mở terminal khác để kiểm tra và nối cổng thiết bị:

```powershell
Invoke-RestMethod http://127.0.0.1:8080/health
adb devices
adb reverse tcp:8080 tcp:8080
```

Nếu có nhiều thiết bị, dùng `adb -s <serial> reverse tcp:8080 tcp:8080`. Cần chạy lại lệnh reverse sau khi khởi động lại emulator hoặc kết nối lại thiết bị. `/health` thành công chỉ xác nhận backend đang chạy, chưa xác nhận API key Gemini.

### 4. Chạy ứng dụng

Chọn cấu hình **app** và nhấn Run trong Android Studio, hoặc build/cài bằng Gradle:

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:installDebug
```

Bản debug mặc định gọi `http://127.0.0.1:8080` qua `adb reverse`. Khi đổi `PORT`, cần đổi cổng reverse và URL build tương ứng. Với backend HTTPS đã triển khai, cấu hình lúc build:

```powershell
.\gradlew.bat :app:assembleDebug -PqaBaseUrl=https://your-backend.example
```

Release yêu cầu URL HTTPS được cấu hình rõ ràng. Backend hiện phục vụ phát triển local; trước khi mở ra Internet cần bổ sung xác thực máy chủ, phân quyền và giới hạn tần suất theo người dùng.

## Hướng dẫn sử dụng

1. Đăng ký/đăng nhập bằng tài khoản cục bộ trên thiết bị.
2. Vào **Tài liệu**, chọn tệp được hỗ trợ và chờ tạo embedding. Với tệp cũ hoặc bị lỗi, dùng **Tạo embedding**/**Thử lại**.
3. Tạo hội thoại, mở **Phạm vi tài liệu** để dùng “Tất cả” hoặc chọn các tài liệu đã sẵn sàng.
4. Gửi câu hỏi cụ thể theo nội dung tài liệu; chạm số `[1]` trong câu trả lời hoặc thẻ nguồn bên dưới để mở căn cứ được tô sáng. Dùng nút trước/sau nếu nguồn gồm nhiều vị trí, rồi đóng trình xem để quay lại hội thoại.
5. Khi lỗi kết nối, khôi phục backend/cổng reverse rồi chọn **Thử trả lời lại**.
6. Vào hồ sơ/cài đặt để đổi thông tin cá nhân, giao diện, ngôn ngữ, cỡ chữ hoặc quản lý bộ nhớ.

Các thao tác quản lý dữ liệu cục bộ không cần Gemini; tạo embedding và hỏi đáp AI cần backend cùng Internet. Ứng dụng chưa có đồng bộ dữ liệu giữa thiết bị.

## API backend

| Endpoint | Dữ liệu / mục đích |
| --- | --- |
| `GET /health` | Kiểm tra trạng thái dịch vụ, không trả khóa. |
| `POST /embeddings` | Nhận `texts` và `task` (`RETRIEVAL_DOCUMENT`/`RETRIEVAL_QUERY`); trả model/version, số chiều và vector. |
| `POST /answer` | Nhận `question`, `history`, `sources`; trả `answer`, `sourceIds`, `grounded`. |

Lỗi được trả bằng JSON `{code}`, không trả nguyên lỗi Gemini. Xem giới hạn request và cấu hình tại [backend/README.md](backend/README.md).

## Kiểm thử và CI

Chạy từ thư mục gốc:

```powershell
.\gradlew.bat :backend:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Kiểm thử trên thiết bị cần emulator/điện thoại đang kết nối:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest
```

Unit test dùng Gemini giả lập; đánh giá câu trả lời thực tế cần khóa hợp lệ và tài liệu mẫu. CI cho PR vào `develop`/`main` chạy build debug, unit test Android/backend và lint, sau đó lưu APK/báo cáo. CI chưa chạy kiểm thử thiết bị.

## Giới hạn và dữ liệu

- **Định dạng hỏi đáp:** PDF có lớp văn bản, DOCX, XLSX, TXT và Markdown UTF-8. Chưa có OCR cho ảnh/PDF scan; DOC/XLS cũ chưa được hỗ trợ.
- **Dung lượng:** tối đa 15 MiB/tệp, 300 trang PDF, 200 đoạn và 200.000 ký tự sau chia đoạn; TXT/Markdown tối đa 640.000 byte. DOCX/XLSX có giới hạn bổ sung với nội dung giải nén.
- **Bảng tính:** dùng giá trị ô đã lưu, không tính lại công thức. DOCX/XLSX không tạo số trang giả cho nguồn trích dẫn.
- **Độ tin cậy:** phần tô sáng là nội dung được dùng làm căn cứ, không phải chứng nhận câu trả lời đúng. PDF chỉ tô sáng khi font được nhúng và glyph ánh xạ được; font không nhúng có thể bị các thư viện thay thế khác nhau. Trường hợp không xác định chính xác sẽ hiện trích đoạn và cho mở trang mà không tô sáng.
- **Lịch sử và chỉ mục cũ:** footer nguồn cũ vẫn là văn bản, không tự biến thành liên kết. App chỉ bổ sung vị trí cho chỉ mục cũ khi khớp duy nhất; trường hợp mơ hồ yêu cầu tạo lại chỉ mục rõ ràng, không tự gọi API để tạo lại.
- **Bản trích đoạn đã lưu:** xóa tài liệu vẫn giữ căn cứ trong lịch sử chat; xóa hội thoại/tài khoản sẽ xóa dữ liệu trích dẫn liên quan. Room schema v3 có migration từ v1/v2, không đặt lại cơ sở dữ liệu.
- **Lưu trữ:** tài khoản, metadata tài liệu, đoạn văn bản, vector, hội thoại và phạm vi nằm trong Room; tệp gốc/ảnh đại diện nằm trong bộ nhớ riêng; phiên/cài đặt nằm trong SharedPreferences.
- **Truyền dữ liệu:** khi lập chỉ mục, nội dung văn bản được gửi qua backend tới Gemini; khi hỏi đáp, câu hỏi, đoạn nguồn và lịch sử được chọn cũng được gửi tới Gemini.
- **Backend:** không lưu nội dung/vector/lịch sử và không ghi khóa hoặc prompt vào log. Khóa chỉ đặt ở backend qua `.env` hoặc biến môi trường.
- **Tài khoản:** cơ chế đăng nhập cục bộ dành cho dự án học phần; mật khẩu dùng SHA-256 với salt cố định của dự án, chưa đáp ứng yêu cầu xác thực production.

## Khắc phục sự cố

| Hiện tượng | Kiểm tra |
| --- | --- |
| “Chưa thể nhận câu trả lời” | Backend còn chạy; `/health` truy cập được; thiết bị đúng và đã chạy `adb reverse tcp:8080 tcp:8080`. |
| Health thành công nhưng AI lỗi | `GEMINI_API_KEY`, tên model, quyền truy cập model và quota; khởi động lại backend sau khi sửa `.env`. |
| Không tạo được chỉ mục | Định dạng/dung lượng; PDF có lớp văn bản hay chỉ là ảnh; thử lại sau khi khôi phục kết nối. |
| Không tìm thấy thông tin | Tài liệu đã embedding xong và nằm trong phạm vi; nội dung có căn cứ cho câu hỏi; thử hỏi cụ thể hơn. |
| Gradle sync/build lỗi | Gradle JDK 25, SDK `android-37.1`, Build Tools 36.0.0 và kết nối tải dependency. |

## Đóng góp

Tạo nhánh từ `develop`, giữ thay đổi đúng phạm vi, chạy các bước kiểm tra liên quan và mở PR về `develop`. Mô tả hành vi thay đổi, cách xác minh và ảnh giao diện nếu có. Không đưa API key, `.env` hoặc dữ liệu cá nhân vào commit.

Dự án hiện chưa có tệp `LICENSE`; kho mã chưa công bố giấy phép sử dụng.
