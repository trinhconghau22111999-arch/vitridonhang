# Trợ lý GHN

## Tải và cập nhật
- Link tải bản mới nhất (cố định, không đổi): https://github.com/trinhconghau22111999-arch/vitridonhang/releases/latest/download/ViTriSo.apk
- Trong app: bấm **Cập nhật** ở góc trái trên để kiểm tra bản mới. Nếu có, bấm **Cập nhật** lần nữa để tải và cài đè (dữ liệu vẫn giữ nguyên).

App Android lưu vị trí hiện tại gắn với số điện thoại, xem bản đồ / khoảng cách / đường đi,
và tính tuyến đường **ngắn nhất** đi qua tất cả các điểm đã đánh dấu trong ngày.

## Cập nhật app (mỗi lần sửa code)
1. Sửa code rồi push lên nhánh `main` (hoặc vào tab **Actions** -> **Build APK** -> **Run workflow**).
2. Actions tự build APK đã ký, đặt số phiên bản = số lần build (versionCode tăng dần, versionName `1.0.N`).
3. Vào mục **Releases** của repo, tải file `ViTriSo-v1.0.N.apk` mới nhất rồi cài đè lên bản cũ.
   Dữ liệu đã lưu không mất.

Thông tin app: ID `com.vitriso.app`, ký bằng `app/vitriso.keystore` (alias `vitriso`, mật khẩu `vitriso123`).
Không đổi keystore và ID này, nếu không APK mới sẽ không cài đè được bản cũ.

## Độ chính xác vị trí
- Khi lưu số mới, app dò GPS tới 25 giây (kết hợp Google Fused Location), tự chốt khi sai số <= 6 m,
  và lấy trung bình có trọng số các điểm tốt. Sai số chỉ dùng nội bộ, không hiện cho người dùng.
- Có thể bấm **Dùng ngay** nếu không muốn chờ. Đứng ngoài trời hoặc gần cửa sổ sẽ chính xác hơn.
- Cần cấp quyền vị trí **chính xác** (không phải "gần đúng").

## Làm app gọi điện thật (đặt làm mặc định)
- Nút **Bàn phím** mở trang gọi điện: bàn phím số, nút **Gọi**, nút **Vị trí** (xem vị trí của số đang nhập), giữ nút 0 để nhập +, giữ nút xóa để xóa hết.
- Bấm **Đặt làm app gọi mặc định** -> chọn đồng ý trong hộp hệ thống. Từ đó mọi cuộc gọi đi / đến đi qua app
  và dùng **màn hình cuộc gọi của app**, bố cục giống màn hình gọi của máy (trả lời, từ chối, kết thúc, im lặng, loa ngoài, giữ).
- Bấm vào số điện thoại ở bất kỳ app nào sẽ vào thẳng Trợ lý GHN. Nút **Gọi** trong app gọi qua hệ thống.
- Muốn đổi lại: Cài đặt > Ứng dụng > Ứng dụng mặc định > Ứng dụng điện thoại.

## Khi bấm vào một số điện thoại
- Số **đã lưu vị trí**: vào thẳng trang bản đồ, tự phóng **50x** vào vị trí của số đó (vẫn phóng to / thu nhỏ bằng tay được) và hiện khoảng cách tới bạn.
- Số **chưa lưu**: hiện trang riêng với hai nút: **Lưu vị trí** và **Gọi** (gọi luôn, không cần lưu).
- Bấm **Lưu vị trí**: dò GPS chính xác, nhập tên, có nút **Chụp ảnh** để chụp một tấm ảnh gắn với vị trí.
  Ảnh hiện ở ô góc phải bảng dưới, bấm vào ảnh để xem toàn màn hình (Back để thoát).
  Chưa có ảnh thì ô hiện biểu tượng máy ảnh: bấm vào để mở trang chụp và lưu ảnh cho số đó.
  Mỗi vị trí được lưu tối đa **3 ảnh**; ô góc dưới ghi số ảnh (vd 2/3). Trong màn hình xem ảnh có nút ‹ › để lướt và nút **Chụp thêm**.
- **Quét mã vận đơn** (QR / mã vạch) gắn với vị trí của số đó: bấm **📦 Quét mã**, quét lần 1, app chụp ảnh cục hàng,
  rồi quét lần 2 để xác nhận. Hai lần phải giống nhau thì mới lưu. Bấm **📋 Mã (n)** để xem danh sách mã và ảnh cục hàng.

## Cách dùng
- Bấm nút gọi (biểu tượng điện thoại xanh) hoặc bấm vào một số điện thoại ở bất kỳ app nào -> hộp chọn hiện ra
  gồm app gọi và **Trợ lý GHN (lưu vị trí)**. Chọn **Chỉ một lần** để lần sau vẫn được chọn lại.
- Bôi chọn một số điện thoại ở bất kỳ app nào (trình duyệt, tin nhắn, ghi chú...) -> trên thanh công cụ
  chọn chữ bấm **Lưu vị trí** (có thể nằm trong dấu ba chấm) -> app mở ra.
  - Số mới: nhập tên vị trí, bấm Lưu (lưu vị trí GPS hiện tại, vĩnh viễn, mỗi số chỉ một lần).
  - Số đã lưu: hiện bản đồ, khoảng cách tới bạn, nút **Chỉ đường** (bản đồ tự xoay để bạn ở phía dưới, đích ở phía trên, phóng hết cỡ vẫn thấy cả hai điểm), **Sửa tên**, **Gọi**.
- Khi app đang mở và bạn đứng trong vòng **30 m** quanh một điểm đã lưu, app tự chọn điểm đó để hiện thông tin. Vẫn có thể bấm điểm khác để chọn.
- Cũng có thể nhập số ở ô tìm kiếm phía trên app.
- Mỗi số được tìm trong ngày sẽ được đánh dấu **cam** cho hôm nay.
- Nút **Tạo chuyến đi**: tính thứ tự đi qua tất cả điểm hôm nay sao cho tổng quãng đường ngắn nhất,
  vị trí hiện tại đánh số **0**, các điểm kế tiếp đánh số 1, 2, 3... Vẽ **đường đỏ** có dấu ">" chỉ hướng đi, nút đánh dấu đổi sang **xanh dương** kèm số thứ tự.
  **Tạo chuyến đi** luôn tính tuyến ngắn nhất từ vị trí hiện tại (theo đường đi thật). Khi bấm **✔ Đã giao**, tuyến được tính lại từ vị trí hiện tại.
  Khi bấm vào một điểm trong chuyến hôm nay, nút **✔ Đã giao** xuất hiện: bấm để bỏ điểm đó khỏi chuyến.
- Bản đồ xoay được bằng hai ngón tay; ô số bên phải (vd **2,5x**) luôn hiện độ phóng hiện tại, bấm vào để nhập số hoặc chọn nhanh 1x / 2x / 5x / 10x / 25x / 50x / 100x (1x là mức xem cả khu vực).
- Nút **Tất cả**: xem danh sách toàn bộ điểm đã lưu.

## Ghi chú kỹ thuật
- Kotlin, bản đồ OpenStreetMap (osmdroid), cơ sở dữ liệu SQLite trong máy.
- Khoảng cách và đường đi **cho xe máy** lấy từ máy chủ Valhalla công khai (profile motorcycle, theo đường một chiều; cần mạng). Mất mạng hoặc máy chủ lỗi thì tự dùng đường chim bay.
- Tuyến ngắn nhất: tối ưu tuyệt đối (Held-Karp) tới 15 điểm; nhiều hơn thì dùng 2-opt + Or-opt.
- `minSdk 24` (Android 7.0), `targetSdk 34`.

## Ghi âm cuộc gọi (tự động)
- Máy hỗ trợ ghi âm cuộc gọi: app **tự bật ghi âm khi cuộc gọi kết nối** và **tự dừng, tự lưu khi cuộc gọi kết thúc**, không cần bấm gì. Màn hình cuộc gọi hiện nút "Đang ghi âm" khi đang ghi.
- Máy không hỗ trợ: app không ghi và ẩn nút ghi âm.
- Cần cấp quyền **Micro** (app xin khi đặt làm app gọi mặc định, hoặc lần đầu mở màn hình cuộc gọi).
- File lưu ở **Nhạc/CallRecords** (Android 10+), tên `GoiDien_<số>_<ngày_giờ>.m4a`.
- Trong **Lịch sử cuộc gọi**, cuộc gọi nào có ghi âm sẽ hiện nút **Nghe ghi âm** ở giữa dòng; bấm để nghe lại (phát / tạm dừng / tua).
