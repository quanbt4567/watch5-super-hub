"""
EasyFace Gen2 Watchface Pro Max v2 Compiler Pipeline for Redmi Watch 5 Active (DeviceType=3651, 320x385).
Outputs: watchface_pack/CyberDragonProMax_v2.bin (distinct filename & ID!)
Features:
  - Big 24h Pixel Clock (HH:MM)
  - Live Date (DD-MM) + Vietnamese Day of Week (CN, T2..T7)
  - Live Battery % (841), Heart Rate (822), Steps (821), Weather Temp C (2031), BT Connection Status (2041)
  - 5-Stage Cyber Dragon Evolution by Step Goal % (1021)
  - 4-Frame Cyber Energy Pulse Animation (anim_[0@350]_RGBA)
  - 6 Tap-Zone Shortcuts (_RGBA): WTH(weather), STEP(steps), HR(hrm), BAT(alarm), BPM(spo2), PET(music)
"""

import os
import struct
import subprocess
import zlib

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_DIR = os.path.join(BASE_DIR, "watchface_pack")
PROJ_DIR = os.path.join(OUT_DIR, "project_promax_v2")
IMAGES_DIR = os.path.join(PROJ_DIR, "images")
COMPILER_EXE = os.path.join(BASE_DIR, "tools", "easyface_gen2", "Compiler.exe")


def write_png(filepath, width, height, rgba_bytes):
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    raw = bytearray()
    stride = width * 4
    for y in range(height):
        raw.append(0)
        raw.extend(rgba_bytes[y * stride : (y + 1) * stride])

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", ihdr)
    png += chunk(b"IDAT", zlib.compress(bytes(raw), level=9))
    png += chunk(b"IEND", b"")

    os.makedirs(os.path.dirname(filepath), exist_ok=True)
    with open(filepath, "wb") as f:
        f.write(png)


class Canvas:
    def __init__(self, w, h, bg=(0, 0, 0, 0)):
        self.w = w
        self.h = h
        self.buf = bytearray(bytes(bg) * (w * h))

    def put(self, x, y, color):
        if 0 <= x < self.w and 0 <= y < self.h:
            r, g, b, a = color
            if a == 0:
                return
            idx = (y * self.w + x) * 4
            if a == 255:
                self.buf[idx:idx + 4] = bytes((r, g, b, 255))
            else:
                dr, dg, db, da = self.buf[idx], self.buf[idx + 1], self.buf[idx + 2], self.buf[idx + 3]
                inv = 255 - a
                nr = (r * a + dr * inv) // 255
                ng = (g * a + dg * inv) // 255
                nb = (b * a + db * inv) // 255
                na = min(255, a + (da * inv) // 255)
                self.buf[idx:idx + 4] = bytes((nr, ng, nb, na))

    def rect(self, x, y, w, h, color):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                self.put(xx, yy, color)

    def border_rect(self, x, y, w, h, color, thickness=2):
        self.rect(x, y, w, thickness, color)
        self.rect(x, y + h - thickness, w, thickness, color)
        self.rect(x, y, thickness, h, color)
        self.rect(x + w - thickness, y, thickness, h, color)

    def blit(self, other, ox, oy):
        for y in range(other.h):
            for x in range(other.w):
                idx = (y * other.w + x) * 4
                a = other.buf[idx + 3]
                if a:
                    self.put(ox + x, oy + y, (other.buf[idx], other.buf[idx + 1], other.buf[idx + 2], a))

    def save(self, filepath):
        write_png(filepath, self.w, self.h, self.buf)


PALETTE = {
    ".": (0, 0, 0, 0),
    "K": (15, 23, 42, 255),
    "W": (248, 250, 252, 255),
    "C": (56, 189, 248, 255),
    "B": (37, 99, 235, 255),
    "G": (34, 197, 94, 255),
    "L": (134, 239, 172, 255),
    "Y": (250, 204, 21, 255),
    "O": (249, 115, 22, 255),
    "R": (239, 68, 68, 255),
    "P": (168, 85, 247, 255),
}

STAGES = [
    ("pet_stage_0_egg.png", "LV.0 TRUNG DIEN", [
        "......KKKK......", "....KKCCCCKK....", "...KCCWWWWCCK...", "..KCWWCCCCWWCK..",
        "..KCCCCKKCCCCK..", ".KCCCKKYYKKCCCK.", ".KCCKYYYYYYKCCK.", ".KCCCCKYYKCCCCK.",
        ".KCCCCCKKCCCCCK.", ".KCCBBCCCCBBCCK.", "..KBBBBBBBBBBK..", "..KBBCCCCCCBBK..",
        "...KBBBBBBBBK...", "....KKBBBBKK....", "......KKKK......", "................",
    ]),
    ("pet_stage_1_baby.png", "LV.1 RONG CON", [
        "....KK....KK....", "...KGGK..KGGK...", "...KGGGGGGGGK...", "..KGGLLLLLLGGK..",
        "..KGLWKGGKWLGK..", "..KGLKKGGKKLGK..", "..KGGGGGGGGGGK..", "...KGGYYYYGGK...",
        "..KGGGYYYYGGGK..", ".KGG.KGGGGK.GGK.", ".KK..KGGGGK..KK.", ".....KGYYGK.....",
        "....KGG..GGK....", "....KKK..KKK....", "................", "................",
    ]),
    ("pet_stage_2_drake.png", "LV.2 RONG LUA", [
        "..KK........KK..", ".KOOK..KK..KOOK.", ".KOOOKOOOOOKOOOK", "..KOOOOOOOOOOOK.",
        "..KOOWKOOOKWOOK.", "..KOOKKOOOKKOOK.", ".KOOORRRRRROOOK.", "KROO.KYYYYK.OORK",
        "KRR..KYYYYK..RRK", ".KK..KOOOOK..KK.", "....KOOYYOOK....", "...KOOO..OOOK...",
        "...KRRK..KRRK...", "..KKKK....KKKK..", "................", "................",
    ]),
    ("pet_stage_3_wyvern.png", "LV.3 BAO TO", [
        ".KK..........KK.", "KCCK..KKKK..KCCK", "KCCCKPPPPPPKCCCK", "KCCKPPWWWWPPKCCK",
        ".KKKPWKPWPKPPKK.", "...KPPPPPPPPK...", "..KCCPPPPPPCCK..", ".KCCCPYYYYPCCCK.",
        "KCC..KPYYPK..CCK", "KCK..KPPPPK..KCK", ".K...KPCCPK...K.", "....KPP..PPK....",
        "...KCCK..KCCK...", "...KKKK..KKKK...", "................", "................",
    ]),
    ("pet_stage_4_apex.png", "LV.4 HUYEN THOAI", [
        ".....KY..YK.....", "....KYYYYYYK....", ".KK..KYYYYK..KK.", "KYYK.KRRRRK.KYYK",
        "KYYYKRRRRRRKYYYK", "KYYKRRWKKWRRKYYK", ".KKKRRKRRKRRKKK.", "..KYYRRRRRRYYK..",
        ".KYYYRCCCCRYYYK.", "KYY..KRCCRK..YYK", "KYK..KRRRRK..KYK", ".K...KRYYRK...K.",
        "....KRR..RRK....", "...KYYK..KYYK...", "...KKKK..KKKK...", "................",
    ]),
]

FONT_5X7 = {
    "0": ["01110", "10001", "10011", "10101", "11001", "10001", "01110"],
    "1": ["00100", "01100", "00100", "00100", "00100", "00100", "01110"],
    "2": ["01110", "10001", "00001", "00110", "01000", "10000", "11111"],
    "3": ["11110", "00001", "00001", "01110", "00001", "00001", "11110"],
    "4": ["00010", "00110", "01010", "10010", "11111", "00010", "00010"],
    "5": ["11111", "10000", "11110", "00001", "00001", "10001", "01110"],
    "6": ["01110", "10000", "11110", "10001", "10001", "10001", "01110"],
    "7": ["11111", "00001", "00010", "00100", "01000", "01000", "01000"],
    "8": ["01110", "10001", "10001", "01110", "10001", "10001", "01110"],
    "9": ["01110", "10001", "10001", "01111", "00001", "00001", "01110"],
    ":": ["00000", "00100", "00100", "00000", "00100", "00100", "00000"],
    "-": ["00000", "00000", "00000", "11111", "00000", "00000", "00000"],
    "/": ["00001", "00010", "00010", "00100", "01000", "01000", "10000"],
    "A": ["01110", "10001", "10001", "11111", "10001", "10001", "10001"],
    "B": ["11110", "10001", "10001", "11110", "10001", "10001", "11110"],
    "C": ["01110", "10001", "10000", "10000", "10000", "10001", "01110"],
    "D": ["11100", "10010", "10001", "10001", "10001", "10010", "11100"],
    "E": ["11111", "10000", "10000", "11110", "10000", "10000", "11111"],
    "G": ["01110", "10001", "10000", "10111", "10001", "10001", "01110"],
    "H": ["10001", "10001", "10001", "11111", "10001", "10001", "10001"],
    "I": ["01110", "00100", "00100", "00100", "00100", "00100", "01110"],
    "L": ["10000", "10000", "10000", "10000", "10000", "10000", "11111"],
    "M": ["10001", "11011", "10101", "10001", "10001", "10001", "10001"],
    "N": ["10001", "11001", "10101", "10011", "10001", "10001", "10001"],
    "O": ["01110", "10001", "10001", "10001", "10001", "10001", "01110"],
    "P": ["11110", "10001", "10001", "11110", "10000", "10000", "10000"],
    "R": ["11110", "10001", "10001", "11110", "10100", "10010", "10001"],
    "S": ["01111", "10000", "10000", "01110", "00001", "00001", "11110"],
    "T": ["11111", "00100", "00100", "00100", "00100", "00100", "00100"],
    "U": ["10001", "10001", "10001", "10001", "10001", "10001", "01110"],
    "V": ["10001", "10001", "10001", "10001", "10001", "01010", "00100"],
    "W": ["10001", "10001", "10001", "10101", "10101", "11011", "10001"],
    "Y": ["10001", "10001", "01010", "00100", "00100", "00100", "00100"],
    ".": ["00000", "00000", "00000", "00000", "00000", "00100", "00100"],
    " ": ["00000", "00000", "00000", "00000", "00000", "00000", "00000"],
}


def draw_text(canvas, text, x, y, scale, color):
    cx = x
    for ch in text.upper():
        glyph = FONT_5X7.get(ch, FONT_5X7[" "])
        for ry, line in enumerate(glyph):
            for rx, bit in enumerate(line):
                if bit == "1":
                    canvas.rect(cx + rx * scale, y + ry * scale, scale, scale, color)
        cx += 6 * scale


def render_sprite(grid, scale=8):
    c = Canvas(16 * scale, 16 * scale)
    for r, row in enumerate(grid):
        for col, ch in enumerate(row):
            color = PALETTE.get(ch, (0, 0, 0, 0))
            if color[3] > 0:
                c.rect(col * scale, r * scale, scale, scale, color)
    return c


def build_background():
    bg = Canvas(320, 385, bg=(4, 7, 12, 255))
    for y in range(20, 385, 24):
        bg.rect(12, y, 296, 1, (16, 26, 40, 255))
    for x in range(16, 320, 28):
        bg.rect(x, 12, 1, 360, (14, 22, 34, 255))

    # Top Pro Max Clock + Date + Status Box (18, 12, 284, 118)
    bg.rect(18, 12, 284, 118, (11, 17, 27, 255))
    bg.border_rect(18, 12, 284, 118, (16, 185, 129, 255), thickness=2)
    draw_text(bg, "BAT", 26, 20, 2, (134, 239, 172, 255))
    draw_text(bg, "BPM", 204, 20, 2, (252, 165, 165, 255))
    # Date separator & Temp degree + C label on sub-row y=106
    draw_text(bg, "/", 142, 106, 2, (148, 163, 184, 255))
    bg.border_rect(266, 105, 5, 5, (56, 189, 248, 255), thickness=1)
    draw_text(bg, "C", 274, 106, 2, (56, 189, 248, 255))

    # Center Evolution Arena (18, 136, 284, 170)
    bg.rect(18, 136, 284, 170, (9, 14, 22, 255))
    bg.border_rect(18, 136, 284, 170, (56, 189, 248, 255), thickness=2)
    bg.rect(64, 271, 192, 8, (24, 34, 52, 255))
    draw_text(bg, "STEP", 76, 285, 2, (253, 224, 71, 255))

    # Bottom 3 Pro Max Tap Zones (y=314..368)
    bg.rect(18, 314, 88, 54, (14, 23, 36, 255))
    bg.border_rect(18, 314, 88, 54, (56, 189, 248, 255), thickness=2)
    draw_text(bg, "WTH", 36, 333, 3, (125, 211, 252, 255))

    bg.rect(116, 314, 88, 54, (14, 23, 36, 255))
    bg.border_rect(116, 314, 88, 54, (245, 158, 11, 255), thickness=2)
    draw_text(bg, "STEP", 126, 333, 3, (253, 224, 71, 255))

    bg.rect(214, 314, 88, 54, (14, 23, 36, 255))
    bg.border_rect(214, 314, 88, 54, (239, 68, 68, 255), thickness=2)
    draw_text(bg, "HR", 242, 333, 3, (252, 165, 165, 255))
    return bg


def main():
    os.makedirs(IMAGES_DIR, exist_ok=True)
    os.makedirs(os.path.join(PROJ_DIR, "output"), exist_ok=True)

    # 1. Background
    build_background().save(os.path.join(IMAGES_DIR, "bg_320x385.png"))

    # 2. 5 Evolution Stage Sprites (128x128)
    rendered_pets = []
    for fname, label, grid in STAGES:
        sp = render_sprite(grid, scale=8)
        sp.save(os.path.join(IMAGES_DIR, fname))
        rendered_pets.append((fname, label, sp))

    # 3. Big Clock Digits (40x56) + Colon (24x56)
    for ch in "0123456789":
        d = Canvas(40, 56)
        draw_text(d, ch, 2, 3, 7, (248, 250, 252, 255))
        d.save(os.path.join(IMAGES_DIR, f"digit_{ch}.png"))
    col_c = Canvas(24, 56)
    draw_text(col_c, ":", 0, 3, 7, (34, 197, 94, 255))
    col_c.save(os.path.join(IMAGES_DIR, "colon.png"))

    # 4. Small HUD Digits (14x18)
    for ch in "0123456789-":
        sd = Canvas(14, 18)
        draw_text(sd, ch, 1, 2, 2, (248, 250, 252, 255))
        sd.save(os.path.join(IMAGES_DIR, f"sdigit_{'dash' if ch == '-' else ch}.png"))

    # 5. Vietnamese Day of Week sprites (36x18): 0=CN, 1=T2..6=T7
    vn_days = ["CN", "T2", "T3", "T4", "T5", "T6", "T7"]
    for i, dlabel in enumerate(vn_days):
        wc = Canvas(36, 18)
        col = (248, 113, 113, 255) if i == 0 else (134, 239, 172, 255)
        draw_text(wc, dlabel, 4, 2, 2, col)
        wc.save(os.path.join(IMAGES_DIR, f"week_{i}.png"))

    # 6. Live Bluetooth Connection Badges (40x18)
    bt_off = Canvas(40, 18, bg=(69, 10, 10, 255))
    bt_off.border_rect(0, 0, 40, 18, (239, 68, 68, 255), thickness=1)
    draw_text(bt_off, "BT", 8, 2, 2, (252, 165, 165, 255))
    bt_off.save(os.path.join(IMAGES_DIR, "bt_0.png"))

    bt_on = Canvas(40, 18, bg=(8, 47, 73, 255))
    bt_on.border_rect(0, 0, 40, 18, (56, 189, 248, 255), thickness=1)
    draw_text(bt_on, "BT", 8, 2, 2, (125, 211, 252, 255))
    bt_on.save(os.path.join(IMAGES_DIR, "bt_1.png"))

    # 7. Button overlays (88x54) + invisible tap overlays
    def make_btn_img(border_col, text, text_col, tx):
        b = Canvas(88, 54, bg=(14, 23, 36, 255))
        b.border_rect(0, 0, 88, 54, border_col, thickness=2)
        draw_text(b, text, tx, 19, 3, text_col)
        return b

    make_btn_img((56, 189, 248, 255), "WTH", (125, 211, 252, 255), 18).save(os.path.join(IMAGES_DIR, "btn_wth.png"))
    make_btn_img((245, 158, 11, 255), "STEP", (253, 224, 71, 255), 10).save(os.path.join(IMAGES_DIR, "btn_step.png"))
    make_btn_img((239, 68, 68, 255), "HR", (252, 165, 165, 255), 28).save(os.path.join(IMAGES_DIR, "btn_hr.png"))

    Canvas(96, 28, bg=(0, 0, 0, 1)).save(os.path.join(IMAGES_DIR, "tap_alarm.png"))
    Canvas(96, 28, bg=(0, 0, 0, 1)).save(os.path.join(IMAGES_DIR, "tap_spo2.png"))
    Canvas(128, 128, bg=(0, 0, 0, 1)).save(os.path.join(IMAGES_DIR, "tap_pet_music.png"))

    # 8. 4-frame Cyber Energy Pulse Bar (192x8) - crisp & unmistakable
    pulse_colors = [
        (56, 189, 248, 255),
        (34, 197, 94, 255),
        (168, 85, 247, 255),
        (250, 204, 21, 255),
    ]
    for fi, col in enumerate(pulse_colors):
        fc = Canvas(192, 8, bg=(18, 26, 42, 255))
        seg_w = 44 + fi * 38
        ox = (192 - seg_w) // 2
        fc.rect(ox, 1, seg_w, 6, col)
        fc.rect(4, 3, 184, 2, (col[0], col[1], col[2], 150))
        fc.save(os.path.join(IMAGES_DIR, f"pulse_{fi}.png"))

    # 9. Picker Preview + 5-Stage Web Preview Strip
    prev = build_background()
    draw_text(prev, "85", 70, 20, 2, (248, 250, 252, 255))
    prev.blit(bt_on, 140, 18)
    draw_text(prev, "72", 250, 20, 2, (248, 250, 252, 255))
    draw_text(prev, "16:45", 42, 44, 7, (248, 250, 252, 255))
    draw_text(prev, "T2", 60, 106, 2, (134, 239, 172, 255))
    draw_text(prev, "21", 112, 106, 2, (248, 250, 252, 255))
    draw_text(prev, "12", 156, 106, 2, (248, 250, 252, 255))
    draw_text(prev, "29", 242, 106, 2, (56, 189, 248, 255))
    prev.blit(rendered_pets[4][2], 96, 142)
    draw_text(prev, "10240", 140, 284, 2, (248, 250, 252, 255))
    prev.save(os.path.join(IMAGES_DIR, "preview.png"))

    strip = Canvas(5 * 320 + 6 * 12, 385 + 48, bg=(9, 12, 16, 255))
    sample_times = ["07:30", "10:15", "14:45", "18:20", "21:05"]
    sample_steps = ["0850", "3200", "6400", "8800", "11200"]
    for i, (_, label, sp) in enumerate(rendered_pets):
        ox = 12 + i * (320 + 12)
        frame = build_background()
        draw_text(frame, "85", 70, 20, 2, (248, 250, 252, 255))
        frame.blit(bt_on, 140, 18)
        draw_text(frame, "72", 250, 20, 2, (248, 250, 252, 255))
        draw_text(frame, sample_times[i], 42, 44, 7, (248, 250, 252, 255))
        draw_text(frame, "T2", 60, 106, 2, (134, 239, 172, 255))
        draw_text(frame, "21", 112, 106, 2, (248, 250, 252, 255))
        draw_text(frame, "12", 156, 106, 2, (248, 250, 252, 255))
        draw_text(frame, "29", 242, 106, 2, (56, 189, 248, 255))
        frame.blit(sp, 96, 142)
        draw_text(frame, sample_steps[i], 140, 284, 2, (248, 250, 252, 255))
        strip.blit(frame, ox, 12)
        draw_text(strip, f"{label} ({sample_steps[i]})", ox + 16, 385 + 22, 2, (148, 163, 184, 255))
    strip.save(os.path.join(OUT_DIR, "preview_all_stages.png"))

    # 10. Generate EasyFace Gen2 .fprj XML
    digits_0_9 = "|".join(f"({i}):digit_{i}.png" for i in range(10))
    digits_0_2 = "|".join(f"({i}):digit_{i}.png" for i in range(3))
    digits_0_5 = "|".join(f"({i}):digit_{i}.png" for i in range(6))
    week_list = "|".join(f"({i}):week_{i}.png" for i in range(7))
    sdigits_list = "|".join([f"sdigit_{i}.png" for i in range(10)] + ["sdigit_dash.png"])

    fprj_xml = f'''<?xml version="1.0" encoding="UTF-8" ?>
<FaceProject DeviceType="3651">
    <Screen Title="CyberDragonV2" Bitmap="preview.png">
        <Widget Shape="30" Name="Background" X="0" Y="0" Width="320" Height="385" Alpha="255" Visible_Src="0" Bitmap="bg_320x385.png" />

        <!-- Top Status: Battery % (841), BT Status (2041), Heart Rate (822) -->
        <Widget Shape="32" Name="BatteryNum" X="70" Y="18" Width="42" Height="18" Alpha="255" Digits="3" Alignment="0" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="841" BitmapList="{sdigits_list}" />
        <Widget Shape="31" Name="BtStatus" X="140" Y="18" Width="40" Height="18" Alpha="255" Visible_Src="0" Index_Src="2041" DefaultIndex="0" BitmapList="(0):bt_0.png|(1):bt_1.png" />
        <Widget Shape="32" Name="HeartRateNum" X="248" Y="18" Width="42" Height="18" Alpha="255" Digits="3" Alignment="0" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="822" BitmapList="{sdigits_list}" />

        <!-- Big 24h Clock HH:MM -->
        <Widget Shape="31" Name="HourHigh" X="42" Y="44" Width="40" Height="56" Alpha="255" Visible_Src="0" Index_Src="1000911" DefaultIndex="0" BitmapList="{digits_0_2}" />
        <Widget Shape="31" Name="HourLow" X="88" Y="44" Width="40" Height="56" Alpha="255" Visible_Src="0" Index_Src="911" DefaultIndex="0" BitmapList="{digits_0_9}" />
        <Widget Shape="30" Name="ClockColon" X="136" Y="44" Width="24" Height="56" Alpha="255" Visible_Src="0" Bitmap="colon.png" />
        <Widget Shape="31" Name="MinHigh" X="168" Y="44" Width="40" Height="56" Alpha="255" Visible_Src="0" Index_Src="1211" DefaultIndex="0" BitmapList="{digits_0_5}" />
        <Widget Shape="31" Name="MinLow" X="214" Y="44" Width="40" Height="56" Alpha="255" Visible_Src="0" Index_Src="1111" DefaultIndex="0" BitmapList="{digits_0_9}" />

        <!-- Date Row: Day-of-Week VN (2012), Day (1812), Month (1012), Temp C (2031) -->
        <Widget Shape="31" Name="WeekVN" X="56" Y="104" Width="36" Height="18" Alpha="255" Visible_Src="0" Index_Src="2012" DefaultIndex="1" BitmapList="{week_list}" />
        <Widget Shape="32" Name="DayNum" X="110" Y="104" Width="28" Height="18" Alpha="255" Digits="2" Alignment="2" Spacing="0" Blanking="0" Visible_Src="0" Value_Src="1812" BitmapList="{sdigits_list}" />
        <Widget Shape="32" Name="MonthNum" X="156" Y="104" Width="28" Height="18" Alpha="255" Digits="2" Alignment="2" Spacing="0" Blanking="0" Visible_Src="0" Value_Src="1012" BitmapList="{sdigits_list}" />
        <Widget Shape="32" Name="TempNum" X="220" Y="104" Width="42" Height="18" Alpha="255" Digits="3" Alignment="2" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="2031" BitmapList="{sdigits_list}" />

        <!-- 5-Stage Cyber Dragon Evolution by Step Goal % (1021) -->
        <Widget Shape="31" Name="CyberDragonPet" X="96" Y="142" Width="128" Height="128" Alpha="255" Visible_Src="0" Index_Src="1021" DefaultIndex="0" BitmapList="(0):pet_stage_0_egg.png|(25):pet_stage_1_baby.png|(50):pet_stage_2_drake.png|(75):pet_stage_3_wyvern.png|(100):pet_stage_4_apex.png" />

        <!-- Animated Cyber Energy Pulse Bar under Dragon -->
        <Widget Shape="31" Name="anim_[0@350]_RGBA" X="64" Y="271" Width="192" Height="8" Alpha="255" Visible_Src="0" Index_Src="0" DefaultIndex="0" BitmapList="(0):pulse_0.png|(1):pulse_1.png|(2):pulse_2.png|(3):pulse_3.png" />

        <!-- Live Step Count (821) -->
        <Widget Shape="32" Name="StepsNum" X="140" Y="283" Width="70" Height="18" Alpha="255" Digits="5" Alignment="0" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="821" BitmapList="{sdigits_list}" />

        <!-- 6 Interactive Tap Zones (_RGBA) -->
        <Widget Shape="30" Name="btn_[alarm]_RGBA" X="22" Y="14" Width="96" Height="28" Alpha="255" Visible_Src="0" Bitmap="tap_alarm.png" />
        <Widget Shape="30" Name="btn_[spo2]_RGBA" X="202" Y="14" Width="96" Height="28" Alpha="255" Visible_Src="0" Bitmap="tap_spo2.png" />
        <Widget Shape="30" Name="btn_[music]_RGBA" X="96" Y="142" Width="128" Height="128" Alpha="255" Visible_Src="0" Bitmap="tap_pet_music.png" />
        <Widget Shape="30" Name="btn_[weather]_RGBA" X="18" Y="314" Width="88" Height="54" Alpha="255" Visible_Src="0" Bitmap="btn_wth.png" />
        <Widget Shape="30" Name="btn_[steps]_RGBA" X="116" Y="314" Width="88" Height="54" Alpha="255" Visible_Src="0" Bitmap="btn_step.png" />
        <Widget Shape="30" Name="btn_[hrm]_RGBA" X="214" Y="314" Width="88" Height="54" Alpha="255" Visible_Src="0" Bitmap="btn_hr.png" />
    </Screen>
</FaceProject>
'''
    fprj_path = os.path.join(PROJ_DIR, "CyberDragonProMax.fprj")
    with open(fprj_path, "w", encoding="utf-8") as f:
        f.write(fprj_xml)

    out_bin = os.path.join(OUT_DIR, "CyberDragonProMax_v2.bin")
    if os.path.exists(COMPILER_EXE):
        if os.path.exists(out_bin):
            os.remove(out_bin)
        cmd = [COMPILER_EXE, "-b", fprj_path, "output", out_bin, "167210088"]
        p = subprocess.Popen(cmd, cwd=os.path.dirname(COMPILER_EXE), stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        try:
            p.wait(timeout=18)
        except subprocess.TimeoutExpired:
            p.kill()
        if os.path.exists(out_bin):
            # Patch Watchface ID at offset 0x28 so v2 never collides with v1 (167210065)
            raw = bytearray(open(out_bin, "rb").read())
            if raw[0x28:0x28 + 9] == b"167210065":
                raw[0x28:0x28 + 9] = b"167210088"
                with open(out_bin, "wb") as f:
                    f.write(raw)
            print(f"PROMAX_BIN_READY: {out_bin} ({os.path.getsize(out_bin)} bytes), ID={raw[0x28:0x28+9].decode('ascii')}")
        else:
            print("ERROR: bin not produced")


if __name__ == "__main__":
    main()
