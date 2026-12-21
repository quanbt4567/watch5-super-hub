# EasyFace Gen2 Watchface Pack - Cyber Dragon Evolution (Redmi Watch 5 Active)

Bo tai nguyen nay da duoc tao san dung chuan **320 x 385 px** cho **Redmi Watch 5 Active**, dung luong cuc nhe (tong < 120 KB, an toan tuyet doi duoi nguong 1.5 MB).

## 1. Bo cuc toa do trong EasyFace (Gen2 Compiler)
| Thanh phan | File trong `assets/` | Toa do (X, Y) | Kich thuoc | Gan du lieu / Chuc nang |
| :--- | :--- | :--- | :--- | :--- |
| Hinh nen | `bg_320x385.png` | `(0, 0)` | `320 x 385` | Background |
| Dong ho (Gio:Phut) | `digit_0.png`..`digit_9.png`, `colon.png` | `(38, 38)` | `40 x 56` / so | Time Hour & Minute |
| **Thu ao tien hoa 5 cap** | `pet_stage_0_egg.png` -> `pet_stage_4_apex.png` | `(96, 144)` | `128 x 128` | **Image List / Progress Array gan theo `% Muc tieu buoc chan` (Steps Progress)** |
| **Phim tat an mo Watch5 Hub** | `btn_music_watch5hub.png` | `(18, 314)` | `88 x 54` | **Button -> Open Music Control** (cham 1 phat mo thang Watch5 Hub!) |
| Phim tat an Bao thuc / Buoc chan | `btn_alarm_shortcut.png` | `(116, 314)` | `88 x 54` | Button -> Activity / Alarm |
| Phim tat an Nhip tim | `btn_hr_shortcut.png` | `(214, 314)` | `88 x 54` | Button -> Heart Rate |

## 2. Cac buoc dong goi & nap len dong ho
1. Tai **EasyFace** (`m0tral/EasyFace` tren GitHub) ve thu muc ngan khong dau (vi du `C:\EasyFace`).
2. Tao du an moi khung `320 x 385`, keo cac file trong `assets/` vao dung toa do o bang tren.
3. Chon **Build -> Gen2 Compiler** (bat buoc dung Gen2 Compiler de tranh loi chia dai anh 128 dong gay khoi dong lai dong ho).
4. Copy file `.bin` sang dien thoai -> mo **Gadgetbridge -> FW/App Installer** -> chon file `.bin` de nap len **Redmi Watch 5 Active**.
