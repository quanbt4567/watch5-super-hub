# Redmi Watch Hub (`v2.6.3` — Redmi Watch Active Series Edition)

**Hệ sinh thái mở rộng toàn diện cho toàn bộ dòng Redmi Watch Active / Lite** (**Redmi Watch 3 Active**, **Redmi Watch 5 Active**, **Redmi Watch 5 Lite**, **Redmi Watch 6 Active**) — kết hợp kênh điều khiển 3 nút (`MediaSessionCompat`) + thông báo chữ TO tiếng Việt có dấu qua **`ntfy`** + App Android OLED **5 tab** (chọn dòng máy & lọc **Kho Mặt Đồng Hồ `.bin`** theo đúng độ phân giải, **tự cập nhật OTA trong app**) + **Muse Laptop Command Center** (`http://localhost:3456/muse`).

- 🌐 **Trang giới thiệu & Mô phỏng tương tác:** [https://quanbt4567.github.io/watch5-super-hub/](https://quanbt4567.github.io/watch5-super-hub/)
- 🎬 **Video hướng dẫn sử dụng chi tiết (Full HD • Lồng tiếng Việt & Phụ đề):** [Xem ngay trên Website](https://quanbt4567.github.io/watch5-super-hub/#tutorial)
- 📦 **Tải bản cài sẵn mới nhất (`v2.6.3` — `.apk` + trọn bộ `.bin` 4 dòng Active/Lite):** [GitHub Releases](https://github.com/quanbt4567/watch5-super-hub/releases/latest)
- 🛡️ **An toàn 100% với app ngân hàng VN:** Không sử dụng `AccessibilityService` (Quyền Trợ năng), không vẽ đè màn hình (`SYSTEM_ALERT_WINDOW`), giữ nguyên firmware gốc của đồng hồ.

---

## Để dùng TỐI ƯU 100% tính năng cần cài những gì?

### 1. Trên Điện thoại Android (Bắt buộc để dùng full tính năng di động & 4G)
| # | Ứng dụng cần cài | Nguồn tải | Vai trò & Lưu ý quan trọng |
|---|---|---|---|
| **1** | **Redmi Watch Hub (`v2.6.3`)** | [GitHub Releases](https://github.com/quanbt4567/watch5-super-hub/releases/latest) (`Watch5SuperHub_ProMax.apk`) | App trung tâm chứa **14 chế độ cổ tay**, **Kho Mặt Đồng Hồ `.bin`** (lưu vào Downloads / mở thẳng Notify & Gadgetbridge), tự cập nhật OTA ngay trong app, chạy bền khi khóa màn hình (nhớ chọn **Pin → Không hạn chế** trên HyperOS). |
| **2** | **ntfy** (Miễn phí) | **Google Play Store** | Nhận thông báo đẩy **tiếng Việt có dấu chữ TO** cho câu trả lời Gemini AI, Chỉ đường Maps (báo sắp rẽ), Lịch nhắc tự động & tin từ Muse PC. Tạo 1 tên topic riêng (VD `watch5-tenban-123`) rồi nhập cùng topic đó vào **Redmi Watch Hub → Cài đặt** và `http://localhost:3456/muse`. |
| **3** | **App kết nối đồng hồ** *(chọn 1 trong 3)* | **CH Play** / **F-Droid** | • **Mi Fitness chính chủ (CH Play — Khuyên dùng cho thông báo):** Chuyển tiếp **100% thông báo có dấu chữ to MIỄN PHÍ** cho `ntfy`, `Redmi Watch Hub`, Zalo, Messenger, kể cả khi màn hình điện thoại đang sáng.<br>• **Notify for Xiaomi (CH Play):** Hỗ trợ nạp thẳng mặt đồng hồ `.bin` tùy biến không cần Gadgetbridge *(lưu ý bản Free giới hạn hiển thị nội dung văn bản thông báo một số app)*.<br>• **Gadgetbridge (F-Droid / Codeberg):** Mã nguồn mở 100%, nạp `.bin` + xuất DB SQLite sức khỏe *(trên HyperOS 2 cần cấp quyền thông báo đầy đủ)*. |
| **4** | **Gemini API Key** *(Miễn phí)* | [Google AI Studio](https://aistudio.google.com/apikey) | Nhập vào **Redmi Watch Hub → Cài đặt** để dùng **2 nút hỏi nhanh AI** (`gemini-helium` tự động dự phòng `gemini-3.8-flash`) chạy trực tiếp bằng 4G không cần PC. |

### 2. Trên Laptop / PC Windows (Tùy chọn — mở khóa điều khiển PC & Muse AI)
| # | Công cụ cần cài | Nguồn tải | Vai trò |
|---|---|---|---|
| **1** | **Node.js (v18+)** | [nodejs.org](https://nodejs.org/) | Chạy `node server.js` (**0 thư viện npm ngoài**) để mở **PC Hub (`http://localhost:3456`)** và **Muse Command Center (`http://localhost:3456/muse`)** — điều khiển 12 Macro Windows, Slide/Cuộn/Loa, Lịch nhắc tự động server → `ntfy`, Theo dõi trang web & Hỏi duyệt 2 chiều trên cổ tay. |
| **2** | **Tailscale** *(Miễn phí — Tùy chọn)* | [tailscale.com](https://tailscale.com/) (cài cả PC + ĐT) | Khi ra ngoài dùng **4G** vẫn điều khiển được 12 Macro PC, xem CPU/RAM và nhận lệnh từ Muse ở nhà (nhập IP `100.x.x.x:3456` vào app). |
| **3** | **Python 3** *(Tùy chọn)* | [python.org](https://www.python.org/) | Dùng cho CLI `tools/watch_cli.py`, Khóa PC tự động `tools/proximity_lock.py`, đọc DB sức khỏe `tools/parse_gadgetbridge_db.py` và biên dịch lại mặt đồng hồ `tools/generate_watchface.py`. |

---

## Bối cảnh phần cứng & Kiến trúc 2 kênh tối ưu

**Redmi Watch 5 Active** sử dụng chip **SiFli SF32LB551** chạy **RT-Thread RTOS** đóng (không hỗ trợ `.rpk` mini-app, không có GPS tích hợp, chỉ hỗ trợ mặt đồng hồ Gen2 tối đa `FaceProgramma_Version 101`). **Redmi Watch Hub** biến giới hạn này thành lợi thế bằng 3 lớp sạch:

1. **Kênh nhập lệnh 3 nút (`MediaSessionCompat`):** Bắt 3 nút `⏮`, `⏯`, `⏭` trên màn hình Nhạc của đồng hồ kể cả khi điện thoại tắt màn hình. **Bấm 4 lần nút giữa (`⏯`) liên tiếp** để về **Mini-OS Menu** chọn nhanh 14 chế độ!
2. **Kênh xuất chữ TO tiếng Việt có dấu (`ntfy` JSON UTF-8):** Thay vì đọc chữ nhỏ li ti trên màn hình Nhạc, mọi câu trả lời **Gemini AI**, **Chỉ đường Maps báo sắp rẽ**, **đổi chế độ**, **lật Flashcard**, **lịch nhắc** đều tự bắn thông báo có dấu chữ to qua `ntfy` → Mi Fitness / Notify!
3. **Mặt đồng hồ Gen2 bản địa (`CyberDragonProMax_v2.bin`, ID `167210089`):** Chuẩn 100% `Version 0` (loại bỏ hoàn toàn `FrameAnimation v102` không tương thích gây treo máy trên Redmi Watch 5 Active).

---

## 14 Chế độ cổ tay & Kho Mặt Đồng Hồ trong App Android (`v2.6.3`)

Giao diện **OLED Obsidian 5 Tab** (Đồng hồ · 13 Ứng dụng · **Mặt ĐH** · PC & AI · Cài đặt) với 33+ icon vector nét mảnh, xử lý chuẩn Edge-to-Edge Android 15, **tự động đồng bộ kho mặt đồng hồ `.bin`** từ GitHub Releases và **tự cập nhật OTA ngay trong app**:

1. **✨ AI & Tin nhanh (2 nút hỏi nhanh → `ntfy`):** `⏮` Hỏi nhanh AI #1 · `⏯` Hỏi nhanh AI #2 · `⏭` Tải Crypto Binance / Thời tiết / Tin HN — tự bắn câu trả lời tiếng Việt có dấu chữ to qua `ntfy`. Mặc định dùng **`gemini-helium`** với dự phòng **`gemini-3.8-flash`** (tùy chỉnh model trong Cài đặt).
2. **🎵 Nhạc điện thoại (Tính năng gốc):** Điều khiển trực tiếp **Spotify, YouTube Music, Zing MP3, TikTok** đang phát trên điện thoại qua `MediaSessionManager` — hiển thị tên bài + ca sĩ + trạng thái phát, tự báo khi đổi bài qua `ntfy`. Vẫn bấm **4 lần `⏯`** để quay về Menu Redmi Watch Hub!
3. **🧭 Chỉ đường Maps qua thông báo:** Nhập địa điểm → dùng **Fused/Wi-Fi/GPS** (chạy được cả trong nhà!) + OpenStreetMap/OSRM miễn phí → tự động báo **Sắp rẽ (~150m)** và **Rẽ ngay (~40m)** tiếng Việt có dấu qua `ntfy`.
4. **💻 PC HUD & Slide Remote:** Xem CPU/RAM/Pin PC, đổi chế độ Slide / Cuộn trang / Âm lượng, bắn phản hồi trực tiếp qua `ntfy`.
5. **🎛️ Stream Deck Windows (12 Macro):** Khóa PC, tắt màn hình chạy nền, về Desktop (`Win+D`), tắt/bật loa & mic, chụp màn hình PNG, Alt+Tab, hẹn tắt máy 30 phút.
6. **⚔️ Hầm Ngục 3 Nút (Text RPG):** Đánh quái, chí mạng, thủ phản, hồi máu, shop nâng cấp, Boss mỗi 5 tầng.
7. **🃏 Flashcard Cổ Tay:** IELTS, Triết học & thẻ tự nhập (`Mặt trước | Mặt sau`); lật đáp án tự gửi nghĩa tiếng Việt đầy đủ qua `ntfy`.
8. **🏍️ Đồng hồ Tốc Độ GPS Xe Máy:** Hiển thị tốc độ `km/h`, quãng đường `Trip km` và `Max km/h` theo thời gian thực.
9. **🏆 Tỷ số & Tập Gym:** Bảng điểm 2 đội + đếm hiệp & đếm ngược giờ nghỉ Gym (hết giờ nghỉ báo qua `ntfy`).
10. **⏱️ Pomodoro Tập Trung:** Đếm ngược chạy ngầm + Quick Settings Tile Android (đổi phiên báo qua `ntfy`).
11. **🧮 Tính nhẩm nhanh 3 nút (Speed Math):** Mini-game chọn đáp án Trái / Giữa / Phải theo chuỗi kỷ lục.
12. **🔢 Bộ đếm đa năng (Counter):** Đếm uống nước, lượt học, chống đẩy, tùy chỉnh — đạt mục tiêu tự báo `ntfy`.
13. **⚡ Webhook & Nhà thông minh (Home Assistant):** Gọi HTTP GET/POST tùy biến từ 3 nút cổ tay & báo kết quả qua `ntfy`.
14. **🎤 Nhắc ý thuyết trình (Teleprompter):** Nhập kịch bản, bấm ⏮/⏭ để chuyển ý, bấm ⏯ để đọc đầy đủ qua `ntfy` — tùy chọn đồng bộ slide PC.

*(Ngoài ra có sẵn **Lịch nhắc nhở tự động** chạy nền trên cả Điện thoại và PC Server, cùng bảng **Hướng dẫn 14 chế độ** tích hợp ngay trong app.)*

---

## Muse Command Center trên Laptop (`http://localhost:3456/muse`)

Chạy PC Server bằng 1 lệnh duy nhất:
```powershell
node server.js
```
Sau đó mở **`http://localhost:3456/muse`** trên trình duyệt Laptop để bạn hoặc trợ lý **Muse** quản lý tập trung:
- Gửi thông báo tiếng Việt có dấu trực tiếp qua `ntfy` → đồng hồ.
- Hỏi **Gemini (`gemini-helium` / `gemini-3.8-flash`)** và bắn thẳng kết quả qua `ntfy`.
- Tạo/bật/tắt **Lịch nhắc nhở tự động hằng ngày** (Server tự chạy nền bắn `ntfy` đúng giờ).
- Đăng **Bảng tin Muse** (tự chia trang cổ tay + báo `ntfy`), **Theo dõi trang web (URL Watcher)** và **Hỏi duyệt 2 chiều trên cổ tay**.
- Có sẵn khung **Copy Prompt mẫu** để dán thẳng giao việc cho Muse!

---

## Mặt đồng hồ tùy biến cho 4 dòng Redmi Watch Active / Lite (An toàn `Version 0`)
![CyberDragonProMax v2 Watchface Preview](docs/assets/preview_all_stages.png)

| Dòng đồng hồ | `DeviceType` | Độ phân giải | File `.bin` tương ứng |
|---|---|---|---|
| **Redmi Watch 3 Active** | `12` | `240×280` | `CyberDragonV2_Watch3Active.bin` |
| **Redmi Watch 5 Active** | `3651` | `320×385` | `CyberDragonProMax_v2.bin` |
| **Redmi Watch 5 Lite** | `3652` | `410×502` | `CyberDragonV2_Watch5Lite.bin` |
| **Redmi Watch 6 Active** | `66590` | `390×450` | `CyberDragonV2_Watch6Active.bin` |

- Tất cả đều sử dụng **100% widget `FaceProgramma_Version = 0`** đã xác minh từ `DeviceInfo.db`: Đồng hồ 24h, `BAT` % / `CAL` (Calo tiêu thụ thật) / `BPM` (Nhịp tim), Thứ tiếng Việt (`T2`–`CN`) + Ngày/Tháng, Nhiệt độ `°C` (có bảo vệ `Visible_Src="4"`), Rồng tiến hóa 5 cấp theo `% bước chân` và 3 vùng chạm an toàn `SPO2` / `STEP` / `HR`.
- Mở **Redmi Watch Hub → Tab `Mặt ĐH`** → chọn đúng chip tên dòng máy của bạn để tải đúng độ phân giải và nạp thẳng qua **Notify for Xiaomi / Gadgetbridge**.

---

## Ghi chú & Nguồn tham khảo (References & Credits)

1. **[Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge)** — Ứng dụng Android mã nguồn mở hỗ trợ giao thức Xiaomi protobuf, xuất SQLite và nạp tệp `.bin`.
2. **[m0tral/EasyFace](https://github.com/m0tral/EasyFace)** — Công cụ **EasyFace Gen2 Compiler (`DeviceType=3651`)** và bảng đặc tả `DeviceInfo.db`.
3. **[hoangpixel/WristNav](https://github.com/hoangpixel/WristNav) & [hoangpixel/WristNav-OS](https://github.com/hoangpixel/WristNav-OS)** — Nghiên cứu chỉ đường qua thông báo và dịch ngược tĩnh firmware `M2351W1 Global HyperOS V2.2.111`.
4. **[Byterialab/xiaomi-smart-watch-research](https://github.com/Byterialab/xiaomi-smart-watch-research)** — Phân tích kiến trúc chip SiFli SF32LB551.
5. **[Pzqqt/MiBand8_WatchFace_SMB1](https://github.com/Pzqqt/MiBand8_WatchFace_SMB1)** — Tham khảo XML `.fprj` và `Index_Src="1021"`.
6. **[ntfy.sh (binwiederhier/ntfy)](https://github.com/binwiederhier/ntfy)** — Hệ thống đẩy thông báo mã nguồn mở hỗ trợ JSON UTF-8.
7. **[OpenStreetMap Nominatim](https://nominatim.openstreetmap.org/) & [OSRM](https://project-osrm.org/)** — Định tuyến chỉ đường Turn-by-Turn mã nguồn mở miễn phí.

## Giấy phép
Phát hành theo giấy phép [MIT License](LICENSE).
