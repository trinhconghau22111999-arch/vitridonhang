# Vị Trí Số

App Android lưu vị trí hiện tại gắn với số điện thoại, xem bản đồ / khoảng cách / đường đi,
và tính tuyến đường **ngắn nhất** đi qua tất cả các điểm đã đánh dấu trong ngày.

## Cập nhật app (mỗi lần sửa code)
1. Sửa code rồi push lên nhánh `main` (hoặc vào tab **Actions** -> **Build APK** -> **Run workflow**).
2. Actions tự build APK đã ký, đặt số phiên bản = số lần build (versionCode tăng dần, versionName `1.0.N`).
3. Vào mục **Releases** của repo, tải file `ViTriSo-v1.0.N.apk` mới nhất rồi cài đè lên bản cũ.
   Dữ liệu đã lưu không mất.

Thông tin app: ID `com.vitriso.app`, ký bằng `app/vitriso.keystore` (alias `vitriso`, mật khẩu `vitriso123`).
Không đổi keystore và ID này, nếu không APK mới sẽ không cài đè được bản cũ.

## Bật biểu tượng nổi khi chọn số điện thoại (làm một lần)
1. Mở app, bấm nút **Bật biểu tượng nổi khi chọn số điện thoại** -> mở Cài đặt Hỗ trợ tiếp cận.
2. Chọn **Vị Trí Số - biểu tượng nổi khi chọn số** -> bật.
3. Máy Xiaomi/Android 13 trở lên có thể báo "cài đặt bị hạn chế": vào Cài đặt -> Ứng dụng -> Vị Trí Số
   -> dấu ba chấm góc trên -> **Cho phép cài đặt bị hạn chế**, rồi bật lại ở bước 2.
4. Từ giờ, bôi chọn một số điện thoại ở bất kỳ app nào, biểu tượng app hiện nổi ngay; bấm vào để mở app.
   Biểu tượng kéo đi chỗ khác được và tự ẩn sau 15 giây.

## Độ chính xác vị trí
- Khi lưu số mới, app dò GPS tới 25 giây (kết hợp Google Fused Location), tự chốt khi sai số <= 6 m,
  và lấy trung bình có trọng số các điểm tốt. Sai số chỉ dùng nội bộ, không hiện cho người dùng.
- Có thể bấm **Dùng ngay** nếu không muốn chờ. Đứng ngoài trời hoặc gần cửa sổ sẽ chính xác hơn.
- Cần cấp quyền vị trí **chính xác** (không phải "gần đúng").

## Cách dùng
- Bấm nút gọi (biểu tượng điện thoại xanh) hoặc bấm vào một số điện thoại ở bất kỳ app nào -> hộp chọn hiện ra
  gồm app gọi và **Vị Trí Số (lưu vị trí)**. Chọn **Chỉ một lần** để lần sau vẫn được chọn lại.
- Bôi chọn một số điện thoại ở bất kỳ app nào (trình duyệt, tin nhắn, ghi chú...) -> trên thanh công cụ
  chọn chữ bấm **Lưu vị trí** (có thể nằm trong dấu ba chấm) -> app mở ra.
  - Số mới: nhập tên vị trí, bấm Lưu (lưu vị trí GPS hiện tại, vĩnh viễn, mỗi số chỉ một lần).
  - Số đã lưu: hiện bản đồ, khoảng cách tới bạn, nút **Chỉ đường**, **Sửa tên**, **Gọi**.
- Cũng có thể nhập số ở ô tìm kiếm phía trên app.
- Mỗi số được tìm trong ngày sẽ được đánh dấu **cam** cho hôm nay.
- Nút **Thống kê tuyến đường**: tính thứ tự đi qua tất cả điểm hôm nay sao cho tổng quãng đường ngắn nhất,
  bắt đầu từ vị trí hiện tại. Vẽ **đường đỏ** nối các điểm, nút đánh dấu đổi sang **xanh dương** kèm số thứ tự.
- Nút **Hôm nay** / **Tất cả**: xem danh sách điểm hôm nay / toàn bộ điểm đã lưu.

## Ghi chú kỹ thuật
- Kotlin, bản đồ OpenStreetMap (osmdroid), cơ sở dữ liệu SQLite trong máy.
- Khoảng cách và đường đi thật lấy từ máy chủ OSRM công khai (cần mạng); mất mạng thì tự dùng đường chim bay.
- Tuyến ngắn nhất: tối ưu tuyệt đối (Held-Karp) tới 13 điểm; nhiều hơn thì dùng 2-opt + Or-opt.
- `minSdk 24` (Android 7.0), `targetSdk 34`.
