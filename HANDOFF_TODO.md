# Redmi Watch Hub — Việc còn dang dở (cập nhật 22/12/2026)

Thư mục dự án: `C:\Users\MinhQuan\.gemini\antigravity\scratch\watch5-hub`
Repo: https://github.com/quanbt4567/watch5-super-hub (nhánh `main`)
Bản đã phát hành mới nhất: Android `v2.6.5` (versionCode 18) — GitHub Release + APK debug-signed.
Bản iOS: `v0.1.0-ios-test` (prerelease, spike kiểm tra MPRemoteCommandCenter, chờ người dùng iPhone test).

## Đã xong (v2.6.0 → v2.6.4, không làm lại)

- Biên dịch + phát hành: v2.6.0, v2.6.1, v2.6.2, v2.6.3, v2.6.4 đều đã build qua GitHub Actions và có Release.
- Chỉ đường Maps thông báo liên tục mỗi 15 giây, một thông báo cố định cập nhật (tag ntfy cố định), khoảng cách còn lại + hướng rẽ kế tiếp.
- Nhạc điện thoại nhận diện bài đang phát: `MediaSessionManager` + `MusicNotificationListener` (Truy cập thông báo, KHÔNG phải Trợ năng); hiển thị tên bài/ca sĩ/trạng thái; lệnh qua `transportControls`; xác thực trạng thái thật sau lệnh 400ms (v2.6.4); thông báo ntfy khi đổi bài; báo "Chưa có nhạc đang phát" khi không có phiên.
- Gen2 Watchface Studio: VietQR/Wi-Fi QR, quét QR từ ảnh (ZXing), nén ảnh + lượng tử hóa 240 màu Floyd-Steinberg, vá template `.bin` 3651/3652, thời khóa biểu AI từ ảnh (v2.6.3).
- Teleprompter (chế độ thứ 14), cảnh báo pin, thời khóa biểu + nhập `.ics`, onboarding 4 trang, What's New dialog.
- An toàn/dọn dẹp: gỡ hook `handleDemoIntent`, thay IP LAN thật bằng `192.168.1.100`, sửa MediaStore trùng tên file (xóa trước khi ghi).
- Đổi tên hiển thị thành "Redmi Watch Hub" (manifest, UI, thông báo, docs). Package `com.watch5.hub` giữ nguyên để OTA không phá.
- Ghi công WristNav/WristNav-OS (MIT) trong README và `docs/index.html`.
- Server Command Center bản Vercel có mật khẩu (giao diện + API serverless: notify, bản tin, nhắc lịch, watcher, hỏi duyệt, AI, nav-route) — gói riêng, deploy bằng biến môi trường `HUB_PASSWORD` + `NTFY_TOPIC`.

## Còn lại — cần đồng hồ/thiết bị thật để kiểm chứng

- **Bộ tạo mặt đồng hồ `.bin` trên điện thoại chưa đối chiếu với đồng hồ thật.** Thuật toán nén lấy theo `hoangpixel/WristNav-OS` (MIT), mới đối chiếu đầu ra `Compiler.exe`.
  - `buildWatchfaceBin` mới dịch offset bảng ảnh-danh-sách (nhóm `0x3`). Các bảng sau ảnh nền (nhóm `0x7` widget, `0x9` nút bấm, preview cuối file, trường `0x20`/`0xAC`, `0x172`...) có thể cũng cần dịch offset.
  - Dùng `tools/compare_bin.py` so sánh byte-by-byte file Kotlin sinh ra với file `Compiler.exe` cho cùng một ảnh nền; sửa đến khi giống 100% rồi mới tin.
  - Kiểm tra Watch 5 Lite (3652) thật sự dùng cùng định dạng template `wf_template_3652.bin`.
  - Quét thử mã VietQR bằng app ngân hàng từ màn hình đồng hồ; đo kích thước mã QR đủ lớn.
  - Mặt Dragon v2 trên Watch 3 Active / Watch 6 Active / Watch 5 Lite chưa thử trên đồng hồ thật (chỉ 5 Active đã thử).
- **Studio chưa hỗ trợ Watch 3 Active và Watch 6 Active** (định dạng `wsql`): hiện chỉ 5 Active + 5 Lite.
- **iOS:** chờ kết quả test của người dùng iPhone; bước quyết định là tắt hẳn Mi Fitness xem 3 nút còn ăn không (phân biệt đường media hệ thống hay qua Mi Fitness). Không hứa hẹn bản iOS khi chưa có máy test.

## Còn lại — đổi tên/tài liệu (chưa quyết)

- Tên repo `watch5-super-hub`: cân nhắc đổi (đổi tên repo GitHub tự redirect link cũ, nhưng link trong bài đăng cộng đồng nên kiểm tra lại).
- Tên file APK đính kèm Release: thống nhất một tên (ví dụ `RedmiWatchHub-vX.Y.Z.apk`) — workflow `release.yml` đã đặt tên theo tag.
- Quay lại video hướng dẫn có Studio VietQR, báo pin, thời khóa biểu, Teleprompter (script ở thư mục hội thoại `scratch/`; giọng đọc gTTS).
- `public/muse.html` + `server.js` local chưa có báo pin/thời khóa biểu/Teleprompter (bản Vercel cũng chưa có 3 mục này; cân nhắc có cần đồng bộ không).

## Cách build/phát hành

- CI: push vào `android-app/**` → workflow `build-apk.yml` chạy `gradle assembleDebug`, APK ở artifact.
- Release: gắn tag `vX.Y.Z` rồi push tag → workflow `release.yml` build APK và tạo GitHub Release kèm APK. Bản iOS giữ `--prerelease`, không để đè `releases/latest`.
- Build local (Windows):
  ```
  $env:JAVA_HOME = ".toolchain\jdk17"; $env:ANDROID_HOME = ".toolchain\android-sdk"
  .toolchain\gradle-8.7\bin\gradle.bat assembleDebug --no-daemon   # trong thư mục android-app
  ```
  APK ra ở `android-app/app/build/outputs/apk/debug/app-debug.apk`.
- Không commit: `data/`, `.toolchain/`, `tools/easyface_gen2/`, `*.apk`, `*.ipa`, `watchface_pack/*.bin`, `*.mp4`.
