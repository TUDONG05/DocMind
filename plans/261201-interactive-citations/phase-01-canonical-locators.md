---
phase: 1
title: "Canonical text, typed locators và PDF feasibility"
status: completed
priority: P1
dependencies: []
---

# Phase 01: Canonical locators
## Overview
Tạo bản đồ ổn định từ đoạn retrieve đến vị trí hiển thị. Đây là gate kỹ thuật trước persistence và viewer; chưa thay luồng chat.

## Requirements
- Giữ giới hạn file/ZIP/chunk và cancellation hiện tại.
- Định danh vị trí theo cấu trúc file, không theo filename hoặc chỉ số item UI.
- Mỗi offset là UTF-16, start inclusive/end exclusive; nhiều span cho chunk trải nhiều block/cell.
- Hash SHA-256 toàn bộ bytes; sourceVersion gồm extractor/canonicalization/chunker.
- Không OCR, không đoán bbox từ text length.

## Evidence và control flow
Tiền tố S = `app/src/main/java/com/example/docmind/`.
- `app/src/main/java/com/example/docmind/model/qa/DocumentTextExtractor.kt:27` đọc bytes có giới hạn → dispatch theo loại → split.
- `app/src/main/java/com/example/docmind/model/qa/DocumentTextExtractor.kt:68` PDFTextStripper theo trang; `app/src/main/java/com/example/docmind/model/qa/DocumentTextExtractor.kt:86` OOXML riêng với newline/cell separator.
- `app/src/main/java/com/example/docmind/model/qa/RagMath.kt:7` TextChunk chỉ text/page; splitter ở dòng 11.
- `app/src/main/java/com/example/docmind/model/qa/DocumentIndexer.kt:24` ensureIndexed là điểm nhận extraction.
- `app/src/main/java/com/example/docmind/util/WordParserUtils.kt:15` Paragraph và dòng 16 Table chưa có identity.
- `app/src/main/java/com/example/docmind/util/ExcelParserUtils.kt:280` sort rows rồi dòng 284 bỏ key hàng thực.
- `app/src/main/java/com/example/docmind/util/PdfRenderUtils.kt:22` bitmap renderer hiện tách biệt extraction.
Toàn bộ caller của extractor cần sửa được liệt kê qua ensureIndexed ở trên; trước implementation phải find_usages lại và cập nhật test constructors.

## Architecture
Contracts mới dưới đây là thiết kế, chưa tồn tại trong code:
- CanonicalDocument: fingerprint, sourceVersion, ordered blocks, canonical text, span map.
- SourceLocator envelope: version + kind + nonempty spans; payload giải mã theo allowlist, không reflection.
- PDF span: pageNumber 1-based + canonical page range; lưu bbox normalized chỉ khi đã chứng minh hệ tọa độ. Viewer có thể tái tạo bbox từ cùng bytes/version.
- DOCX span: body block ordinal; table ordinal/row/column + text range trong cell. Không hứa số trang DOCX vì layout phụ thuộc renderer.
- XLSX span: workbook sheet identity/name + A1 cell coordinates + text range; không dùng dense UI row.
- TXT/MD span: canonical UTF-16 range + line label; hiển thị văn bản thuần nhất quán với extractor.
- Text normalization có reverse map về glyph/block/cell; newline, whitespace, BOM, CRLF, ligature không làm lệch offset. Không bỏ dấu tiếng Việt.
- Chunker giữ full evidence và spans tương ứng; delimiter tổng hợp không được highlight như chữ gốc.
- Nếu bản đồ vượt 256 spans hoặc payload 64 KiB, gộp các range tương thích hoặc chia chunk sớm tại ranh giới nguồn trước embedding; tăng phiên bản chunker khi thay đổi kết quả, không cắt bỏ evidence/spans.

## PDF spike bắt buộc
1. Dùng dependency PDFBoxAndroid sẵn có; subclass stripper lấy text và TextPosition cùng pipeline.
2. Phân biệt page rotation với text direction; không scale mù getXDirAdj/getYDirAdj.
3. Lập transform từ PDF crop/rotation → raster bitmap → Compose content rectangle; tính cả ContentScale và padding.
4. Gom hình chữ nhật theo dòng, giữ đoạn nhiều dòng/cột; không tô bounding rectangle bao cả khoảng trống.
5. Fixtures: rotation 0/90/180/270, crop origin khác 0, chữ xoay, ligature, tiếng Việt, nhiều cột và đoạn lặp.
6. So expected glyph regions trên fixture có vị trí biết trước; sai lệch cạnh tối đa 2 px tại bitmap fixture cố định, không phủ cột lân cận.
7. Nếu không đạt: báo khả năng unsupported rõ ràng, điều chỉnh thiết kế/ước lượng và chặn native PDF gate. Snapshot fallback không tính là hoàn thành native highlight.

## Related Code Files / ownership
Chỉ phase 01 sửa các file production sau, phase sau dùng contract:
- Modify: `app/src/main/java/com/example/docmind/model/qa/DocumentTextExtractor.kt:24`, `app/src/main/java/com/example/docmind/model/qa/RagMath.kt:7`.
- Modify: `app/src/main/java/com/example/docmind/util/WordParserUtils.kt:15`, `app/src/main/java/com/example/docmind/util/ExcelParserUtils.kt:280`.
- Create: `app/src/main/java/com/example/docmind/model/source/SourceLocator.kt`, `app/src/main/java/com/example/docmind/model/source/CanonicalDocument.kt`.
- Create: `app/src/main/java/com/example/docmind/model/source/CanonicalDocumentParser.kt`, `app/src/main/java/com/example/docmind/model/source/PdfTextGeometry.kt`.
- Create: unit/instrumentation SourceLocatorTest, CanonicalDocumentParserTest, PdfGeometryTest + deterministic fixture assets.
- Không sửa indexer/entity trong phase này; phase 02 nhận metadata mới rồi persist.

## Implementation Steps
1. Khóa contracts và fixtures trước, ghi phiên bản parser/chunker.
2. Tách parse chung cho extractor và viewer; giữ reader bounds hiện có, reject ZIP bomb và cancellation như cũ.
3. Giữ sheet XML relationship thực và row/cell reference; đổi viewer parser output thêm metadata có default tương thích.
4. Bổ sung chunk spans, kiểm tra coverage và valid bounds; phối hợp PDF text+glyph extraction.
5. Chạy spike PDF và so canonical text cũ/mới cho từng format.
6. Ghi compatibility result: unchanged text có thể bổ sung locator; changed text cần explicit index version/rebuild.
7. Review parser không chứa state user/document hiện tại; mỗi parse có context riêng và close resources.

## Test Matrix
| Lớp | Trường hợp | Kết quả |
|---|---|---|
| Unit | offset overlap/Unicode/CRLF/ligature | split spans bao đúng text, không vượt bounds |
| Unit | DOCX đoạn+bảng; XLSX sparse/multisheet | stable identity, giữ row/cell thực |
| Integration | extraction bằng bytes cùng viewer parse | cùng fingerprint/version/text map |
| Instrumentation | PDF rotation/crop/columns | đạt sai số fixture và không tô nhầm |
| Regression | giới hạn 15MiB/200chunks/ZIP | giữ chặn input, cancellation đóng resource |

## Success Criteria
- [x] Roundtrip locator serialization đúng; reject unknown version/invalid range.
- [x] Text và vị trí tái tạo ổn định từ cùng bytes, sourceVersion.
- [x] Giữ tọa độ hàng/ô thưa XLSX, không nhầm đoạn DOCX trùng nội dung.
- [x] PDF feasibility gate đạt trên API37: 0/90/180/270 × crop, text xoay, Unicode/ligature và đoạn lặp; sai số 2 px.
- [x] Khác biệt canonical text được phân loại trước khi quyết định reindex.

## Risk Assessment
| Risk | Likelihood × Impact | Mitigation |
|---|---|---|
| PDF transform sai | Cao × Cao = High | spike rotation/crop trước viewer; không fuzzy highlight |
| Canonicalization đổi vector input | Vừa × Cao = High | version bump có chủ đích, không reuse vector khác text |
| Shared parser lưu target giữa user | Thấp × Cao = Medium | pure per-call context; không mutable target singleton |
| Parser tăng memory | Vừa × Vừa = Medium | bounds hiện có, geometry theo trang, close/cancel |

## Compatibility / rollback
Thêm metadata với default/null; callers viewer cũ còn chạy. Chưa migration và chưa lưu citation nên có thể revert phase độc lập.
Nếu parser mới đổi text, không tự động gửi cả kho lên API hoặc overwrite index cũ; phase 02 quản lý rebuild được người dùng khởi tạo.

## Kết quả triển khai 2026-12-02
- Canonical parser trực tiếp giữ metadata DOCX/XLSX. Các viewer thường cũng dùng parser này qua `DocumentSourceLoader`; không sửa parser legacy không còn nằm trên đường viewer.
- Glyph TrueType được đổi đơn vị bằng `1000 / unitsPerEm`. Native highlight chỉ dùng font nhúng có glyph ánh xạ được; font thay thế, font dọc hoặc glyph không hỗ trợ trả fallback rõ ràng.
- Fixtures hình học dùng cùng font nhúng cho extractor/raster; không nới ngưỡng 2 px. Có test riêng từ chối font không nhúng.
- Chuẩn hóa BOM/CRLF, chunk/spans có giới hạn, UTF-16 surrogate không bị cắt đôi; `sourceVersion = extractor-3/canonical-1/chunker-2`.

## Dependencies / unresolved
Phase 02 phụ thuộc contract, compatibility result; phase 03 phụ thuộc PDF spike pass.
Câu hỏi kỹ thuật còn mở: có đủ geometry chính xác cho các PDF fixture mục tiêu không? Spike trả lời; không cần thêm quyết định sản phẩm.

## Primary references
- [PDFTextStripper source](https://raw.githubusercontent.com/TomRoush/PdfBox-Android/master/library/src/main/java/com/tom_roush/pdfbox/text/PDFTextStripper.java)
- [TextPosition coordinate semantics](https://raw.githubusercontent.com/TomRoush/PdfBox-Android/master/library/src/main/java/com/tom_roush/pdfbox/text/TextPosition.java)
- [PdfRenderer.Page API levels](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer.Page): text API mới không là baseline API 24.
