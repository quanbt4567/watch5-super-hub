# Watch5 Super Hub

**Hệ sinh thái mở rộng toàn diện cho Redmi Watch 5 Active (`M2351W1`, `320×385`, HyperOS / RT-Thread RTOS)** — biến màn hình điều khiển Nhạc thành kênh tương tác 2 chiều 3 nút, tích hợp App Android gốc chạy ngầm 4G/Offline, Windows Companion Server cho AI Agent/Automation và dây chuyền biên dịch mặt đồng hồ Gen2 `.bin`.

- 🌐 **Trang giới thiệu & Mô phỏng tương tác:** [https://quanbt4567.github.io/watch5-super-hub/](https://quanbt4567.github.io/watch5-super-hub/)
- 📦 **Tải bản cài sẵn (`.apk` + `.bin`):** [GitHub Releases](https://github.com/quanbt4567/watch5-super-hub/releases)
- 🛡️ **An toàn với app ngân hàng VN:** Không sử dụng `AccessibilityService` (Quyền Trợ năng), không vẽ đè màn hình (`SYSTEM_ALERT_WINDOW`), giữ nguyên firmware gốc của đồng hồ.

---

## Bối cảnh phần cứng & Kiến trúc

**Redmi Watch 5 Active** sử dụng chip **SiFli SF32LB551** chạy **RT-Thread RTOS** đóng (~2.5 MB bộ nhớ trống, không Wi-Fi, không GPS tích hợp, từ chối cài mini-app `.rpk` hay script Lua). Thay vì cố flash firmware ngoài dễ gây hỏng máy, **Watch5 Super Hub** khai thác đồng thời 3 kênh hợp lệ sẵn có của hệ sinh thái:

1. **Kênh tương tác 2 chiều im lặng (`MediaSessionCompat`):** Điện thoại Android đẩy 2 dòng dữ liệu (`Title` + `Artist`) sang màn hình Nhạc của đồng hồ mà không rung ồn, đồng thời bắt trực tiếp 3 nút `⏮`, `⏯`, `⏭` gửi ngược lại về App/PC.
2. **Kênh thông báo rung & duyệt lệnh AI (`ntfy.sh` + SSE Long-Polling):** Đẩy thông báo rung thật qua `ntfy` → Gadgetbridge / Mi Fitness, và cho phép AI Agent (như Muse, CLI, script) gửi câu hỏi duyệt 3 nút lên cổ tay (`POST /api/ask-watch`).
3. **Mặt đồng hồ Gen2 tùy biến (`.bin`, `DeviceType="3651"`):** Sinh tự động bằng Python thuần (không cần Pillow) và biên dịch qua **EasyFace Gen2 Compiler**, bổ sung thú ảo tiến hóa 5 cấp, thứ/ngày tiếng Việt, trạng thái Bluetooth, hoạt ảnh năng lượng và 6 vùng chạm `_RGBA`.

---

## Tính năng nổi bật

### 1. App Android gốc (`android-app/` — `Watch5SuperHub_ProMax.apk`)
Viết bằng **Kotlin + Material 3 + `MediaSessionCompat` Foreground Service**, chạy bền khi khóa màn hình và hỗ trợ **4G / Offline không cần PC**:
- **Mini-OS 3 nút trên cổ tay:** Bấm nhanh `⏮` rồi `⏭` (trong 0.95 giây) để mở menu chuyển đổi giữa 8 ứng dụng ngay trên đồng hồ.
- **⚔️ Hầm Ngục 3 Nút (Text RPG):** Đánh quái, chí mạng, thủ phản, hồi máu, shop nâng cấp, đánh Boss mỗi 5 tầng, tự lưu tiến trình.
- **🃏 Flashcard Cổ Tay:** Bộ thẻ mẫu IELTS/Tech, Ôn nhanh Triết học Mác-Lênin + nhập bộ thẻ tùy biến (`Mặt trước | Mặt sau`), hỗ trợ chế độ 2 nút dự phòng.
- **🏍️ Đồng hồ Tốc Độ GPS Xe Máy:** Tận dụng GPS điện thoại đẩy tốc độ (`km/h`), quãng đường (`Trip km`) và tốc độ tối đa (`Max km/h`) lên cổ tay mỗi giây.
- **💻 PC Live HUD & Slide Remote:** Xem CPU/RAM/Pin thật + chuyển slide PowerPoint (`←` / màn hình đen `B` / `→`), cuộn trang, điều chỉnh âm lượng.
- **🎛️ Wrist Macro Deck (12 lệnh Windows):** Khóa máy, tắt màn hình chạy nền, về Desktop (`Win+D`), tắt/bật loa & mic, chụp màn hình lưu PNG, Alt+Tab, hẹn tắt máy 30 phút.
- **🤖 AI & Tin Nhanh 4G:** Tự gọi trực tiếp **Giá Crypto Binance**, **Thời tiết VN**, **Hacker News Top 5**, và **Gemini AI** (tự cắt câu trả lời thành từng trang 2 dòng đọc trên đồng hồ).
- **🏆 Bảng Tỷ Số & Đếm Hiệp Gym:** Đếm điểm 2 đội (có hoàn tác) + đếm hiệp tập và tự đếm ngược thời gian nghỉ giữa hiệp.
- **⏱️ Pomodoro Timer & Quick Settings Tile:** Đếm ngược chạy ngầm trong Service + ô bật/tắt nhanh ngay trên thanh kéo xuống của Android.

### 2. Windows Companion Server & Automation (`server.js` + `tools/`)
Viết bằng **Node.js thuần (0 thư viện npm ngoài)** và **Python 3 stdlib**:
- `POST /api/hud` — Bắn 2 dòng chữ im lặng lên đồng hồ từ bất kỳ script nào.
- `POST /api/notify` — Gửi thông báo rung thật qua `ntfy.sh` + SSE.
- `POST /api/push-pages` — Đẩy báo cáo/tóm tắt dài tự phân trang đọc trên cổ tay.
- `POST /api/ask-watch` — Long-poll HTTP duyệt lệnh AI Agent 2 chiều 3 nút trên đồng hồ.
- **Web Watcher:** Tự canh thay đổi URL / từ khóa định kỳ và rung đồng hồ báo ngay.
- **Health Dashboard (`tools/parse_gadgetbridge_db.py`):** Đọc file SQLite `Gadgetbridge.db` vẽ biểu đồ bước chân, heatmap 30 ngày và tính tương quan Giấc ngủ ↔ Nhịp tim nghỉ.
- **Proximity Auto-Lock (`tools/proximity_lock.py`):** Khóa Windows tự động khi rời bàn (Watchdog nhịp tim điện thoại hoặc BLE RSSI).
- **One-line CLI (`tools/watch_cli.py`):** Dành cho AI Agent (Muse, Antigravity, script PowerShell/Python) gọi đồng hồ chỉ bằng 1 dòng lệnh.

### 3. Mặt đồng hồ tùy biến `CyberDragonProMax_v2.bin` (`tools/generate_watchface.py`)
![CyberDragonProMax v2 Watchface Preview](docs/assets/preview_all_stages.png)
- Chuẩn phần cứng **Redmi Watch 5 Active (`DeviceType="3651"`, `320×385`)**, dung lượng siêu nhẹ **~21 KB**.
- Hiển thị đồng hồ số 24h, Thứ/Ngày tháng tiếng Việt (`T2`–`CN`), Pin %, Nhịp tim, Nhiệt độ °C, đèn báo kết nối `BT`, thanh năng lượng nhấp nháy 4 khung hình (`anim_[0@350]_RGBA`), Rồng tiến hóa 5 cấp theo `% bước chân`, và 6 vùng chạm `_RGBA`.

---

## Hướng dẫn chạy nhanh

### Chạy Windows Companion Server (0 dependency)
```powershell
node server.js
```
Mở `http://localhost:3456` trên PC hoặc `http://<IP-LAN-PC>:3456` trên Chrome điện thoại.

### Sử dụng CLI cho AI Agent / Script (`tools/watch_cli.py`)
```powershell
# Đẩy trạng thái im lặng lên đồng hồ
python tools/watch_cli.py hud "Muse: Dang quet Gmail" "3 thu moi" --ttl 60

# Bắn thông báo rung thật qua ntfy
python tools/watch_cli.py notify "Hoan thanh!" "Da xuat xong file bao cao" --priority high

# Hỏi duyệt 2 chiều 3 nút trên cổ tay (chờ người dùng bấm << hoặc >>)
python tools/watch_cli.py ask "Duyet gui email cho Thay?" --left Huy --center Xem --right DUYET

# Canh tiến trình PC chạy xong rồi báo rung + tắt màn hình
python tools/watch_cli.py wait-proc ffmpeg.exe --then-screen-off
```

### Tự build Android APK
Dự án đi kèm workflow GitHub Actions tại [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml) hoặc chạy trực tiếp bằng Gradle 8.7 + JDK 17 + Android SDK 35 trong thư mục `android-app/`.

---

## Ghi chú & Nguồn tham khảo (References & Credits)

Dự án này được xây dựng dựa trên kiến thức, tài liệu và công cụ mã nguồn mở tuyệt vời từ cộng đồng nghiên cứu thiết bị đeo Xiaomi/Redmi:

1. **[Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge)** — Ứng dụng Android mã nguồn mở hỗ trợ giao thức Xiaomi protobuf, quản lý Bluetooth, xuất SQLite và nạp tệp `.bin` cho Redmi Watch 5 Active.
2. **[m0tral/EasyFace](https://github.com/m0tral/EasyFace)** — Công cụ biên dịch **EasyFace Gen2 Compiler (`DeviceType=3651`)** và bộ tài liệu Wiki chi tiết về Tap Zones (`btn_[action]_RGBA`) và Animation (`anim_[0@yy]_RGBA`).
3. **[hoangpixel/WristNav](https://github.com/hoangpixel/WristNav) & [hoangpixel/WristNav-OS](https://github.com/hoangpixel/WristNav-OS)** — Nghiên cứu chuyên sâu về chỉ đường xe máy và dịch ngược tĩnh firmware `M2351W1 Global HyperOS V2.2.111` (báo cáo bằng chứng `W0.19a` xác nhận giới hạn `.rpk`, 40 nguồn dữ liệu Gen2 và bộ công cụ Python Gen2).
4. **[Byterialab/xiaomi-smart-watch-research](https://github.com/Byterialab/xiaomi-smart-watch-research)** — Phân tích kiến trúc phần cứng chip SiFli SF32LB551 và định dạng mặt đồng hồ của Redmi Watch 5 Active.
5. **[Pzqqt/MiBand8_WatchFace_SMB1](https://github.com/Pzqqt/MiBand8_WatchFace_SMB1)** — Tham khảo cấu trúc XML `.fprj` và ánh xạ `Index_Src="1021"` cho thanh tiến trình bước chân.
6. **[ntfy.sh (binwiederhier/ntfy)](https://github.com/binwiederhier/ntfy)** — Hệ thống gửi thông báo đẩy mã nguồn mở gọn nhẹ qua HTTP PUT/POST.

---

## Giấy phép

Phát hành theo giấy phép [MIT License](LICENSE). Sử dụng tự do cho mục đích học tập, vọc vạch và tùy biến cá nhân. Lưu ý luôn giữ ít nhất 1 mặt đồng hồ mặc định trên thiết bị khi thử nghiệm nạp file `.bin`.
