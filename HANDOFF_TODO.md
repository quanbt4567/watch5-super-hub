# Watch5 Super Hub — Việc còn dang dở (bàn giao cho AI khác)

Thư mục dự án: `C:\Users\MinhQuan\.gemini\antigravity\scratch\watch5-hub`
Repo: https://github.com/quanbt4567/watch5-super-hub (nhánh `main`, đã push đến commit `662e0a6` + topics)
Bản đã phát hành: Android `v2.5.0`. Bản `v2.6.0` mới chỉ viết code, **chưa build, chưa test, chưa commit**.

## Việc ưu tiên 1 — Code v2.6.0 chưa từng được biên dịch
Các file đã sửa/thêm nhưng chưa chạy `gradle assembleDebug` lần nào, nên có thể còn lỗi biên dịch:
- `android-app/app/src/main/java/com/watch5/hub/Gen2WatchfaceStudio.kt` (mới): VietQR/Wi-Fi QR, quét QR từ ảnh (ZXing), bộ nén ảnh Gen2, vá template `.bin`.
- `MainActivity.kt`: thêm dialog VietQR/QR Wi-Fi/Ảnh cá nhân, Teleprompter, ngưỡng pin, thời khóa biểu, các launcher chọn ảnh/.ics.
- `WatchHubEngine.kt`: thêm `WatchMode.TELEPROMPTER`, cảnh báo pin, thời khóa biểu (+ nhập `.ics`).
- `Watch5BridgeService.kt`: đăng ký receiver pin.
- `res/layout/activity_main.xml`: thêm card Studio, card báo pin, card thời khóa biểu (cần kiểm tra các id/màu `@color/border_subtle` có tồn tại không).
- `build.gradle.kts`: `versionName 2.6.0`, thêm `com.google.zxing:core:3.5.3`.
- `when (mode)` ở nhiều chỗ khác có thể cần nhánh `TELEPROMPTER` (ví dụ hướng dẫn 13 chế độ `showAllModesGuideDialog`, `renderQuickModeStrip`).
- Mô hình `WatchMode` giờ có 14 chế độ nhưng giao diện/tài liệu vẫn ghi "13 chế độ".

## Việc ưu tiên 2 — Bộ tạo mặt đồng hồ `.bin` trên điện thoại là phỏng đoán, chưa kiểm chứng trên đồng hồ
- Thuật toán nén ảnh lấy theo `hoangpixel/WristNav-OS` (`watchface/gen2_encoder.py`, giấy phép MIT) và chỉ đối chiếu với đầu ra của `Compiler.exe`, chưa đối chiếu với đồng hồ thật.
- Hàm `buildWatchfaceBin` chỉ dịch offset của bảng ảnh-danh-sách (nhóm `0x3`). Còn các bảng khác nằm SAU ảnh nền (nhóm `0x7` widget, nhóm `0x9` nút bấm, preview ở cuối file, trường `0x20`/`0xAC`, `0x172`...) có thể cũng cần dịch offset. Cần viết script Python so sánh byte-by-byte kết quả Kotlin với `Compiler.exe` cho cùng một ảnh nền; làm đến khi giống 100% rồi mới tin.
- Mẫu `assets/wf_template_3651.bin` / `wf_template_3652.bin` sinh bởi `tools/generate_qr_templates.py`. Cần kiểm tra Watch 5 Lite (3652) thật sự dùng cùng định dạng.
- Chưa hỗ trợ Watch 3 Active (`wsql`/RW3ActivePacker) và Watch 6 Active (`wsql`): Studio hiện chỉ cho 5 Active và 5 Lite.
- Cần thử quét thật mã VietQR bằng app ngân hàng từ màn hình đồng hồ, và đo kích thước mã QR đủ lớn.
- Nếu ảnh có quá 256 màu, hàm nén gán về chỉ số 0 (sai màu) — nên bắt buộc lượng tử hóa trước.

## Việc ưu tiên 3 — Yêu cầu mới nhất của người dùng chưa làm
- **Chỉ đường Maps phải hiện thông báo liên tục** (không chỉ 2 chặng 150m/40m): thêm thông báo cập nhật định kỳ (mỗi ~10–20 giây hoặc khi khoảng cách đổi đáng kể) với khoảng cách còn lại, tên đường, hướng rẽ kế tiếp; nên dùng một thông báo cố định có thể cập nhật (cùng `tag`/`sequence_id` trên ntfy) để không spam. Code liên quan: `handleNavigation`, `updateLocation`, `pushWatchAlert` trong `WatchHubEngine.kt`.
- **Chế độ Nhạc điện thoại chưa nhận diện được bài đang phát** (người dùng báo mới nhất): bấm Phát/Dừng/Chuyển bài chỉ gửi phím media, nhưng app không biết nhạc nào đang chạy nên không hiển thị tên bài/ca sĩ/trạng thái phát trên đồng hồ và trong app, và không biết lệnh có tới nơi hay không.
  - Cần đọc phiên nhạc đang hoạt động: `MediaSessionManager.getActiveSessions(ComponentName của NotificationListenerService)` rồi dùng `MediaController` (`metadata`, `playbackState`, `registerCallback`). Việc này cần thêm một `NotificationListenerService` rỗng và hướng dẫn người dùng cấp "Truy cập thông báo" (đây không phải Trợ năng, vẫn giữ nguyên cam kết an toàn app ngân hàng; cần nói rõ trong README).
  - Gửi lệnh trực tiếp bằng `controller.transportControls.play()/pause()/skipToNext()/skipToPrevious()` thay vì tắt `mediaSession` rồi `dispatchMediaKeyEvent` (cách hiện tại trong `Watch5BridgeService.dispatchPhoneMusicKey` dễ hỏng trên HyperOS và còn làm đồng hồ mất kết nối điều khiển 300ms).
  - Hiển thị tên bài + ca sĩ + trạng thái (đang phát/tạm dừng) lên `getDisplay()` của `MUSIC_PASS`, lên thẻ chế độ trong app, và đẩy một thông báo ntfy khi đổi bài (ví dụ "Đang phát: tên bài — ca sĩ").
  - Kiểm tra với Spotify, YouTube Music, Zing MP3, TikTok; xử lý khi không có phiên nhạc nào (báo "Chưa có nhạc đang phát — mở app nhạc trước").
  - Sửa `WatchHubEngine.musicLastAction` để hiển thị kết quả thật (đã chuyển bài hay chưa), không chỉ ghi lại nút vừa bấm.
- **Đổi tên app cho hợp lý**: mới đổi nhãn hiển thị thành "Redmi Watch Hub" (manifest, tiêu đề trong layout, album MediaSession). Còn phải: README, trang `docs/index.html`, mô tả GitHub, tên repo (`watch5-super-hub`, cân nhắc đổi), tên file APK `Watch5SuperHub_ProMax.apk`, chuỗi "Watch5 Hub" trong thông báo `ntfy`, video hướng dẫn. Package `com.watch5.hub` giữ nguyên để OTA không phá.

## Việc ưu tiên 4 — Dọn dẹp và an toàn trước khi phát hành
- **Lộ IP LAN thật**: `WatchHubEngine.kt` (hai chỗ `http://10.11.4.179:3456`) và hint trong `activity_main.xml` (`etPcUrl`) đã nằm trong repo công khai. Đổi mặc định thành `http://192.168.1.100:3456` hoặc rỗng.
- **Hook quay video còn trong `MainActivity.kt`** (hàm `handleDemoIntent`, các extra `demo_*`): ai cũng có thể gửi Intent để đổi tab/ghi đè ô nhập. Xóa trước khi phát hành, hoặc chỉ bật ở bản debug.
- Kiểm tra lại Android 13+ cho quyền ghi `Downloads/Watch5Faces/` bằng MediaStore (`saveBinToDownloads`).
- `Gen2WatchfaceStudio.saveBinToDownloads` ghi trùng tên file sẽ sinh `(1)`; nên xóa bản cũ.

## Việc ưu tiên 5 — Phát hành và tài liệu
- Build `v2.6.0` (và gộp bản `2.5.1` đã đặt `versionName` nhưng chưa phát hành release), tạo GitHub Release `v2.6.0` kèm APK. Giữ `releases/latest` là APK Android; các bản iOS phải để `--prerelease`.
- Sửa mô tả thẻ mặt đồng hồ trong app: `AppUpdater.kt` và `MainActivity.kt` đã đổi thành `SPO2/STEP/HR`; kiểm tra bản `.bin` Watch 3 Active.
- Cập nhật `README.md`, `docs/index.html`, mô tả GitHub, và quay lại video hướng dẫn để có Studio VietQR, báo pin, thời khóa biểu, nhắc ý thuyết trình (script ở `scratch/` thư mục hội thoại: `generate_tts_and_subs.py`, `record_phone_clips.py`, `compose_tutorial_video.py`; giọng đọc dùng `gTTS` vì `edge-tts` bị chặn).
- Ghi chú về giấy phép: mã nén ảnh lấy từ WristNav-OS (MIT) cần ghi công trong README và thư mục `docs/`.

## Ý tưởng cũ chưa làm / chưa chắc chắn
- Bản iOS: chỉ có bản thử nghiệm kiểm tra `MPRemoteCommandCenter`; người dùng chưa có iPhone để thử. Release `v0.1.0-ios-test`.
- Bản `Dragon v2` trên Watch 3 Active / Watch 6 Active / Watch 5 Lite chưa được thử trên đồng hồ thật (chỉ 5 Active đã thử).
- Nút `BT` ban đầu luôn đỏ trên 5 Active nên đã thay bằng calo (`CAL`).
- Không thể và sẽ không bẻ khóa bản PRO của Notify for Xiaomi.
- Giao diện `muse.html` trên laptop và `server.js` đã chạy nhưng chưa thêm: báo pin, thời khóa biểu, nhắc ý thuyết trình.

## Cách build (đã dùng được)
```
$env:JAVA_HOME = ".toolchain\jdk17"; $env:ANDROID_HOME = ".toolchain\android-sdk"
.toolchain\gradle-8.7\bin\gradle.bat assembleDebug --no-daemon   # trong thư mục android-app
```
APK ra ở `android-app/app/build/outputs/apk/debug/app-debug.apk`; cài bằng `.toolchain\scrcpy\scrcpy-win64-v5.1\adb.exe -s e80cc692 install -r`.
Không commit: `data/`, `.toolchain/`, `tools/easyface_gen2/`, `*.apk`, `*.ipa`, `watchface_pack/*.bin`, `*.mp4`.
