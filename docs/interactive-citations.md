# Nguồn trích dẫn tương tác

## Tổng quan

DocMind lưu căn cứ của câu trả lời thành dữ liệu riêng để người học chạm vào nguồn, mở đúng vị trí và đối chiếu với tài liệu. Phần tô sáng cho biết đoạn văn bản được dùng làm căn cứ; người đọc vẫn phải kiểm tra xem đoạn đó có thực sự hỗ trợ kết luận của AI hay không.

## Cách sử dụng

1. Nhập tài liệu và chờ trạng thái lập chỉ mục thành công.
2. Chọn phạm vi tài liệu của hội thoại rồi đặt câu hỏi.
3. Chạm số trích dẫn như `[1]` trong câu trả lời hoặc thẻ nguồn bên dưới. Chỉ số có bản trích dẫn tương ứng mới là liên kết.
4. Trình xem mở đến vị trí nguồn và tô sáng phần văn bản căn cứ. Với nhiều vị trí, dùng nút trước/sau để chuyển phần cần đối chiếu.
5. Đóng trình xem để quay về hội thoại. Bản nháp và vị trí đọc hội thoại được giữ khi mở/đóng nguồn.

| Định dạng | Cách định vị |
| --- | --- |
| PDF có lớp văn bản | Trang, khoảng văn bản và vùng glyph trên trang gốc. |
| DOCX | Khối văn bản hoặc ô trong bảng; không gán số trang giả cho nội dung có thể dàn lại. |
| XLSX | Sheet và địa chỉ ô thật, ví dụ `Sheet1!C12`, kể cả hàng/ô thưa. |
| TXT, Markdown UTF-8 | Khoảng ký tự trong văn bản chuẩn hóa, hiển thị theo dòng. Markdown được đọc dưới dạng văn bản thuần. |

Các đoạn của cùng nguồn có thể trải qua nhiều khối hoặc ô. Trình xem giữ các vị trí đó thay vì chọn lần xuất hiện đầu tiên của một chuỗi giống nhau.

## Khi không mở được vị trí chính xác

| Tình huống | Hành vi |
| --- | --- |
| Tài liệu đã xóa hoặc tệp không còn | Hiển thị bản trích đoạn đã lưu và thông báo tình trạng; không tạo đường dẫn giả. |
| Tệp hoặc phiên bản trích xuất đã thay đổi | Thông báo nguồn không còn khớp; giữ bản căn cứ cũ để đối chiếu. |
| Vị trí không được hỗ trợ hoặc không khớp nội dung | Hiển thị bản trích đoạn, không đoán vùng tô sáng. |
| PDF không ánh xạ được hình học glyph | Tự mở đúng trang nguồn sau khi kiểm tra tệp, không cần bấm mở thêm; thông báo không tô sáng được và có nút xem đoạn căn cứ đã lưu để đối chiếu. |
| Không còn quyền truy cập | Không hiển thị nội dung nguồn của tài khoản khác. |

PDF scan/ảnh chưa có OCR. Tô sáng PDF chỉ hỗ trợ font được nhúng trong tệp và glyph ánh xạ được; font dọc, font không nhúng hoặc glyph không được hỗ trợ dùng luồng dự phòng. PDFium dùng để render và PDFBox dùng để đọc glyph có thể chọn font thay thế khác nhau khi tệp không nhúng font, khiến vùng tô sáng lệch dù văn bản giống nhau. Một trang mở được không có nghĩa là app đã xác định được vùng tô sáng chính xác.

Với TrueType, đường bao glyph cần đổi đơn vị bằng hệ số `1000 / unitsPerEm` trước phép biến đổi tọa độ. Fixture hình học nhúng chính xác font được kiểm tra; sai số cho phép giữ ở 2 px, không nới để che chênh lệch font thay thế.

Footer nguồn trong câu trả lời cũ vẫn được giữ nguyên dưới dạng văn bản. App không suy đoán vị trí từ tên tệp hoặc nội dung footer để biến chúng thành liên kết.

## Lưu trữ và kiến trúc

- `CanonicalDocumentParser` tạo văn bản chuẩn và các khối có vị trí cho từng định dạng. `SourceLocator` lưu loại nguồn, phiên bản và danh sách khoảng UTF-16 `[start, end)`; mỗi khoảng có thông tin trang/khối/ô phù hợp.
- SHA-256 của byte tệp cùng `sourceVersion` ràng buộc vị trí với đúng nội dung. `indexRevision` bảo vệ việc lưu kết quả khi chỉ mục thay đổi trong lúc hỏi đáp.
- `DocumentQaService` chỉ chấp nhận ID nguồn có trong tập đã truy hồi, loại trùng theo thứ tự và chuyển ID thành số thứ tự hiển thị. Backend tiếp tục trả `answer`, `sourceIds`, `grounded`; mô hình không được quyết định tọa độ trên tài liệu.
- Room schema v3 thêm `MessageCitations` và metadata định vị. Câu trả lời và trích dẫn được lưu cùng giao dịch. Mỗi trích dẫn giữ tên nguồn, đầy đủ đoạn căn cứ và vị trí; 280 ký tự chỉ là phần xem trước trên thẻ.
- Khóa ngoại tới tin nhắn dùng `CASCADE`; tới tài liệu dùng `SET_NULL`. Xóa tài liệu giữ căn cứ lịch sử, còn xóa hội thoại/tài khoản xóa các trích dẫn phụ thuộc. Có migration `1 → 2 → 3` và `2 → 3`, không dùng khôi phục phá hủy dữ liệu.
- `CitationResolver` kiểm tra nguồn thuộc hội thoại của người dùng, kiểm tra tệp và đối chiếu lại đoạn căn cứ. `SourceViewerViewModel` quản lý yêu cầu mở, hủy yêu cầu cũ và bỏ kết quả từ phiên đăng nhập đã hết hiệu lực.
- PDF dùng `PdfRenderUtils.withSession`: tạo, dùng và đóng renderer trong cùng phạm vi sở hữu tài nguyên trên IO. Đóng trình xem/đăng xuất hủy công việc; renderer, descriptor và tệp tạm được thu hồi kể cả khi coroutine bị hủy. Trình xem chỉ giữ/render trang đang hiển thị, giới hạn 2.000.000 pixel/trang; không render trước toàn bộ PDF và không duy trì cache LRU nhiều trang.

Chỉ mục hiện đại kiểm tra dấu vân tay và phiên bản rồi tái sử dụng đoạn đã lưu; không phân tích lại toàn bộ tài liệu cho mỗi câu hỏi. Chỉ mục cũ chỉ được bổ sung vị trí cục bộ khi có một kết quả khớp duy nhất. Nếu dữ liệu thay đổi hoặc mơ hồ, app yêu cầu tạo lại chỉ mục bằng thao tác rõ ràng ở màn hình Tài liệu. Thử trả lời lại trong chat không tự tạo lại embedding cho trạng thái này.

## Kiểm tra dành cho người phát triển

Các ca kiểm tra gồm migration, lưu/xóa trích dẫn, quyền sở hữu, hủy phiên, vị trí DOCX/XLSX/TXT, hình học PDF và luồng chạm nguồn. Test dùng dữ liệu và API giả lập khi phù hợp, không cần gửi tài liệu cá nhân lên Gemini.

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug :app:lintDebug :app:compileDebugAndroidTestKotlin
.\gradlew.bat :app:connectedDebugAndroidTest
```

Lệnh cuối cần thiết bị/emulator kết nối. Phiên xác minh 2026-12-02 có 53/53 test thiết bị đạt trên emulator API 37, gồm PDF 300 trang; build/lint qua và unit test có 59 đạt, 1 bỏ qua. Sau đó, 2/2 ca QA chạy chọn lọc đạt, có ca trust-boundary mới: tổng cộng 54 ca thiết bị khác nhau đã được xác minh qua hai lượt, chưa phải một lượt chạy đầy đủ 54 ca. Chi tiết ở nhật ký triển khai.

Chưa xác minh trên API 24, vòng đời Activity/process death đầy đủ, TalkBack hoặc giao diện sáng/tối bằng kiểm tra thủ công. Kết quả emulator API 37 không đại diện cho các mục này.

## Tham chiếu

- [Kiến trúc MVVM](MVVM.md)
- [Kế hoạch triển khai](../plans/261201-interactive-citations/plan.md)
- [Nhật ký triển khai](journals/261202-interactive-citations.md)
