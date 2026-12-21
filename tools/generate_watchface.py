"""
EasyFace Gen2 Multi-Device Watchface Compiler for Redmi Watch Active / Lite Series:
  - Redmi Watch 3 Active (DeviceType=12,    240x280) -> CyberDragonV2_Watch3Active.bin
  - Redmi Watch 5 Active (DeviceType=3651,  320x385) -> CyberDragonProMax_v2.bin (and CyberDragonV2_Watch5Active.bin)
  - Redmi Watch 5 Lite   (DeviceType=3652,  410x502) -> CyberDragonV2_Watch5Lite.bin
  - Redmi Watch 6 Active (DeviceType=66590, 390x450) -> CyberDragonV2_Watch6Active.bin

100% FaceProgramma_Version = 0 safe widgets (verified against DeviceInfo.db for all 4 models):
  - Big 24h Pixel Clock (HH:MM)
  - Top Row: BAT % (841), Active CAL (823), BPM (822)
  - Date Row: Vietnamese Day-of-Week (2012: CN, T2..T7), Day (1812), Month (1012), Temp C (2031, Visible_Src=4)
  - 5-Stage Cyber Dragon Evolution by Step Goal % (1021) + Live Steps (821)
  - 3 Safe Tap Zones: SPO2 (spo2), STEP (steps), HR (hrm) (all proven 0x...0001 RTOS actions; avoids 0x05 weather crash!)
"""

import os
import shutil
import struct
import subprocess
import zlib

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_DIR = os.path.join(BASE_DIR, "watchface_pack")
COMPILER_EXE = os.path.join(BASE_DIR, "tools", "easyface_gen2", "Compiler.exe")

DEVICES = [
    {
        "slug": "watch3_active",
        "name": "Redmi Watch 3 Active",
        "device_type": "12",
        "w": 240,
        "h": 280,
        "preview_size": (156, 182),
        "title": "CyberDragonW3A",
        "out_bin": "CyberDragonV2_Watch3Active.bin",
        "unique_id": "167210103",
        # Tuned integer scales for crisp 240x280 layout
        "pad_x": 10,
        "top_y": 8,
        "top_h": 88,
        "hud_scale": 1,       # char 6x7 -> sdigit 8x12
        "sdigit_w": 8,
        "sdigit_h": 12,
        "clock_scale": 5,     # digit 28x40, colon 16x40
        "digit_w": 28,
        "digit_h": 40,
        "colon_w": 16,
        "pet_scale": 6,       # 16*6 = 96x96
        "arena_y": 102,
        "arena_h": 124,
        "btn_y": 232,
        "btn_h": 40,
        "btn_scale": 2,
    },
    {
        "slug": "watch5_active",
        "name": "Redmi Watch 5 Active",
        "device_type": "3651",
        "w": 320,
        "h": 385,
        "title": "CyberDragonV2",
        "out_bin": "CyberDragonProMax_v2.bin",
        "extra_copy": "CyberDragonV2_Watch5Active.bin",
        "unique_id": "167210102",
        "pad_x": 18,
        "top_y": 12,
        "top_h": 118,
        "hud_scale": 2,
        "sdigit_w": 14,
        "sdigit_h": 18,
        "clock_scale": 7,
        "digit_w": 40,
        "digit_h": 56,
        "colon_w": 24,
        "pet_scale": 8,       # 128x128
        "arena_y": 136,
        "arena_h": 170,
        "btn_y": 314,
        "btn_h": 54,
        "btn_scale": 3,
    },
    {
        "slug": "watch6_active",
        "name": "Redmi Watch 6 Active",
        "device_type": "66590",
        "w": 390,
        "h": 450,
        "title": "CyberDragonW6A",
        "out_bin": "CyberDragonV2_Watch6Active.bin",
        "unique_id": "167210106",
        "pad_x": 22,
        "top_y": 14,
        "top_h": 138,
        "hud_scale": 2,
        "sdigit_w": 15,
        "sdigit_h": 20,
        "clock_scale": 8,     # digit 46x64, colon 26x64
        "digit_w": 46,
        "digit_h": 64,
        "colon_w": 26,
        "pet_scale": 10,      # 160x160
        "arena_y": 160,
        "arena_h": 204,
        "btn_y": 374,
        "btn_h": 60,
        "btn_scale": 3,
    },
    {
        "slug": "watch5_lite",
        "name": "Redmi Watch 5 Lite",
        "device_type": "3652",
        "w": 410,
        "h": 502,
        "title": "CyberDragonW5L",
        "out_bin": "CyberDragonV2_Watch5Lite.bin",
        "unique_id": "167210105",
        "pad_x": 24,
        "top_y": 18,
        "top_h": 152,
        "hud_scale": 2,
        "sdigit_w": 16,
        "sdigit_h": 20,
        "clock_scale": 9,     # digit 52x70, colon 28x70
        "digit_w": 52,
        "digit_h": 70,
        "colon_w": 28,
        "pet_scale": 11,      # 176x176
        "arena_y": 180,
        "arena_h": 228,
        "btn_y": 418,
        "btn_h": 64,
        "btn_scale": 3,
    },
]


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

    def resize(self, nw, nh):
        out = Canvas(nw, nh)
        for ny in range(nh):
            sy = (ny * self.h) // nh
            for nx in range(nw):
                sx = (nx * self.w) // nw
                si = (sy * self.w + sx) * 4
                di = (ny * nw + nx) * 4
                out.buf[di:di + 4] = self.buf[si:si + 4]
        return out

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


def text_width(text, scale):
    return max(0, len(text) * 6 * scale - scale)


def draw_text(canvas, text, x, y, scale, color):
    cx = x
    for ch in text.upper():
        glyph = FONT_5X7.get(ch, FONT_5X7[" "])
        for ry, line in enumerate(glyph):
            for rx, bit in enumerate(line):
                if bit == "1":
                    canvas.rect(cx + rx * scale, y + ry * scale, scale, scale, color)
        cx += 6 * scale


def render_sprite(grid, scale):
    c = Canvas(16 * scale, 16 * scale)
    for r, row in enumerate(grid):
        for col, ch in enumerate(row):
            color = PALETTE.get(ch, (0, 0, 0, 0))
            if color[3] > 0:
                c.rect(col * scale, r * scale, scale, scale, color)
    return c


def build_device(cfg):
    W, H = cfg["w"], cfg["h"]
    pad = cfg["pad_x"]
    box_w = W - 2 * pad
    top_y, top_h = cfg["top_y"], cfg["top_h"]
    hs = cfg["hud_scale"]
    sw, sh = cfg["sdigit_w"], cfg["sdigit_h"]
    cs = cfg["clock_scale"]
    dw, dh, cw = cfg["digit_w"], cfg["digit_h"], cfg["colon_w"]
    ps = cfg["pet_scale"]
    pet_size = 16 * ps
    arena_y, arena_h = cfg["arena_y"], cfg["arena_h"]
    btn_y, btn_h = cfg["btn_y"], cfg["btn_h"]
    bs = cfg["btn_scale"]

    proj_dir = os.path.join(OUT_DIR, f"project_{cfg['slug']}")
    images_dir = os.path.join(proj_dir, "images")
    os.makedirs(images_dir, exist_ok=True)
    os.makedirs(os.path.join(proj_dir, "output"), exist_ok=True)

    # Computed layout positions (guaranteed zero overflow on 240..410px widths!)
    stat_y = top_y + max(6, top_h // 14)
    bat_lbl_x = pad + 8
    bat_num_x = bat_lbl_x + text_width("BAT", hs) + max(4, hs * 3)
    cal_lbl_x = pad + box_w // 3 + 2
    cal_num_x = cal_lbl_x + text_width("CAL", hs) + max(4, hs * 3)
    bpm_lbl_x = pad + (box_w * 2) // 3 + 2
    bpm_num_x = bpm_lbl_x + text_width("BPM", hs) + max(4, hs * 3)

    clock_total_w = dw * 4 + cw + 4 * max(2, W // 64)
    gap_c = max(2, W // 64)
    clock_x0 = (W - clock_total_w) // 2
    clock_y = top_y + (top_h - dh) // 2 - max(1, top_h // 32)
    h1_x = clock_x0
    h2_x = h1_x + dw + gap_c
    col_x = h2_x + dw + gap_c
    m1_x = col_x + cw + gap_c
    m2_x = m1_x + dw + gap_c

    date_y = top_y + top_h - sh - max(4, top_h // 20)
    week_w = max(22, text_width("CN", hs) + 8)
    week_x = pad + max(10, box_w // 9)
    day_x = week_x + week_w + max(8, box_w // 18)
    slash_x = day_x + sw * 2 + max(3, hs * 2)
    month_x = slash_x + text_width("/", hs) + max(3, hs * 2)
    temp_c_x = pad + box_w - text_width("C", hs) - 10
    temp_deg_x = temp_c_x - max(4, hs * 3)
    temp_num_x = temp_deg_x - sw * 3 - 2

    pet_x = (W - pet_size) // 2
    pet_y = arena_y + max(4, (arena_h - pet_size - sh - 16) // 2)
    bar_y = pet_y + pet_size + 3
    bar_w = int(box_w * 0.65)
    bar_x = (W - bar_w) // 2
    step_y = arena_y + arena_h - sh - max(4, arena_h // 26)
    step_lbl_w = text_width("STEP", hs)
    step_total_w = step_lbl_w + 6 + sw * 5
    step_lbl_x = (W - step_total_w) // 2
    step_num_x = step_lbl_x + step_lbl_w + 6

    btn_gap = max(6, W // 34)
    btn_w = (box_w - 2 * btn_gap) // 3
    btn1_x = pad
    btn2_x = btn1_x + btn_w + btn_gap
    btn3_x = btn2_x + btn_w + btn_gap

    def make_bg():
        bg = Canvas(W, H, bg=(4, 7, 12, 255))
        step_g = max(18, W // 12)
        for y in range(16, H, step_g):
            bg.rect(8, y, W - 16, 1, (16, 26, 40, 255))
        for x in range(12, W, step_g):
            bg.rect(x, 8, 1, H - 16, (14, 22, 34, 255))

        bg.rect(pad, top_y, box_w, top_h, (11, 17, 27, 255))
        bg.border_rect(pad, top_y, box_w, top_h, (16, 185, 129, 255), thickness=2)
        draw_text(bg, "BAT", bat_lbl_x, stat_y + 2, hs, (134, 239, 172, 255))
        draw_text(bg, "CAL", cal_lbl_x, stat_y + 2, hs, (251, 191, 36, 255))
        draw_text(bg, "BPM", bpm_lbl_x, stat_y + 2, hs, (252, 165, 165, 255))
        draw_text(bg, ":", col_x + (cw - text_width(":", cs)) // 2, clock_y + (dh - 7 * cs) // 2, cs, (34, 197, 94, 255))
        draw_text(bg, "/", slash_x, date_y + 2, hs, (148, 163, 184, 255))
        deg_sz = max(3, hs * 2 + 1)
        bg.border_rect(temp_deg_x, date_y + 1, deg_sz, deg_sz, (56, 189, 248, 255), thickness=1)
        draw_text(bg, "C", temp_c_x, date_y + 2, hs, (56, 189, 248, 255))

        bg.rect(pad, arena_y, box_w, arena_h, (9, 14, 22, 255))
        bg.border_rect(pad, arena_y, box_w, arena_h, (56, 189, 248, 255), thickness=2)
        bg.rect(bar_x, bar_y, bar_w, max(4, H // 64), (24, 34, 52, 255))
        draw_text(bg, "STEP", step_lbl_x, step_y + 2, hs, (253, 224, 71, 255))

        for bx, bcol, txt, tcol in [
            (btn1_x, (56, 189, 248, 255), "SPO2", (125, 211, 252, 255)),
            (btn2_x, (245, 158, 11, 255), "STEP", (253, 224, 71, 255)),
            (btn3_x, (239, 68, 68, 255), "HR", (252, 165, 165, 255)),
        ]:
            bg.rect(bx, btn_y, btn_w, btn_h, (14, 23, 36, 255))
            bg.border_rect(bx, btn_y, btn_w, btn_h, bcol, thickness=2)
            tw = text_width(txt, bs)
            th = 7 * bs
            draw_text(bg, txt, bx + (btn_w - tw) // 2, btn_y + (btn_h - th) // 2, bs, tcol)
        return bg

    # 1. Background
    make_bg().save(os.path.join(images_dir, "bg_main.png"))

    # 2. 5 Evolution Stage Sprites
    rendered_pets = []
    for fname, label, grid in STAGES:
        sp = render_sprite(grid, scale=ps)
        sp.save(os.path.join(images_dir, fname))
        rendered_pets.append((fname, label, sp))

    # 3. Big Clock Digits + Colon
    for ch in "0123456789":
        d = Canvas(dw, dh)
        tw = text_width(ch, cs)
        th = 7 * cs
        draw_text(d, ch, max(0, (dw - tw) // 2), max(0, (dh - th) // 2), cs, (248, 250, 252, 255))
        d.save(os.path.join(images_dir, f"digit_{ch}.png"))
    col_c = Canvas(cw, dh)
    draw_text(col_c, ":", max(0, (cw - text_width(":", cs)) // 2), max(0, (dh - 7 * cs) // 2), cs, (34, 197, 94, 255))
    col_c.save(os.path.join(images_dir, "colon.png"))

    # 4. Small HUD Digits
    for ch in "0123456789-":
        sd = Canvas(sw, sh)
        draw_text(sd, ch, max(0, (sw - text_width(ch, hs)) // 2), max(0, (sh - 7 * hs) // 2), hs, (248, 250, 252, 255))
        sd.save(os.path.join(images_dir, f"sdigit_{'dash' if ch == '-' else ch}.png"))

    # 5. Vietnamese Day of Week sprites (0=CN, 1=T2..6=T7)
    vn_days = ["CN", "T2", "T3", "T4", "T5", "T6", "T7"]
    for i, dlabel in enumerate(vn_days):
        wc = Canvas(week_w, sh)
        col = (248, 113, 113, 255) if i == 0 else (134, 239, 172, 255)
        draw_text(wc, dlabel, max(0, (week_w - text_width(dlabel, hs)) // 2), max(0, (sh - 7 * hs) // 2), hs, col)
        wc.save(os.path.join(images_dir, f"week_{i}.png"))

    # 6. Button overlay sprites
    for bname, bcol, txt, tcol in [
        ("btn_spo2.png", (56, 189, 248, 255), "SPO2", (125, 211, 252, 255)),
        ("btn_step.png", (245, 158, 11, 255), "STEP", (253, 224, 71, 255)),
        ("btn_hr.png", (239, 68, 68, 255), "HR", (252, 165, 165, 255)),
    ]:
        b = Canvas(btn_w, btn_h, bg=(14, 23, 36, 255))
        b.border_rect(0, 0, btn_w, btn_h, bcol, thickness=2)
        draw_text(b, txt, (btn_w - text_width(txt, bs)) // 2, (btn_h - 7 * bs) // 2, bs, tcol)
        b.save(os.path.join(images_dir, bname))

    # 7. Preview PNG
    prev = make_bg()
    draw_text(prev, "85", bat_num_x, stat_y + 2, hs, (248, 250, 252, 255))
    draw_text(prev, "320", cal_num_x, stat_y + 2, hs, (248, 250, 252, 255))
    draw_text(prev, "72", bpm_num_x, stat_y + 2, hs, (248, 250, 252, 255))
    draw_text(prev, "1", h1_x + (dw - text_width("1", cs)) // 2, clock_y + (dh - 7 * cs) // 2, cs, (248, 250, 252, 255))
    draw_text(prev, "6", h2_x + (dw - text_width("6", cs)) // 2, clock_y + (dh - 7 * cs) // 2, cs, (248, 250, 252, 255))
    draw_text(prev, ":", col_x + (cw - text_width(":", cs)) // 2, clock_y + (dh - 7 * cs) // 2, cs, (34, 197, 94, 255))
    draw_text(prev, "4", m1_x + (dw - text_width("4", cs)) // 2, clock_y + (dh - 7 * cs) // 2, cs, (248, 250, 252, 255))
    draw_text(prev, "5", m2_x + (dw - text_width("5", cs)) // 2, clock_y + (dh - 7 * cs) // 2, cs, (248, 250, 252, 255))
    draw_text(prev, "T2", week_x + 4, date_y + 2, hs, (134, 239, 172, 255))
    draw_text(prev, "21", day_x, date_y + 2, hs, (248, 250, 252, 255))
    draw_text(prev, "12", month_x, date_y + 2, hs, (248, 250, 252, 255))
    draw_text(prev, "29", temp_num_x + sw, date_y + 2, hs, (56, 189, 248, 255))
    prev.blit(rendered_pets[4][2], pet_x, pet_y)
    draw_text(prev, "10240", step_num_x, step_y + 2, hs, (248, 250, 252, 255))
    prev.save(os.path.join(images_dir, "preview_full.png"))
    if cfg.get("preview_size"):
        pw, ph = cfg["preview_size"]
        prev.resize(pw, ph).save(os.path.join(images_dir, "preview.png"))
    else:
        prev.save(os.path.join(images_dir, "preview.png"))

    # 8. Generate EasyFace Gen2 .fprj XML (100% Version-0 Safe!)
    digits_0_9 = "|".join(f"({i}):digit_{i}.png" for i in range(10))
    digits_0_2 = "|".join(f"({i}):digit_{i}.png" for i in range(3))
    digits_0_5 = "|".join(f"({i}):digit_{i}.png" for i in range(6))
    week_list = "|".join(f"({i}):week_{i}.png" for i in range(7))
    sdigits_list = "|".join([f"sdigit_{i}.png" for i in range(10)] + ["sdigit_dash.png"])

    # RW3ActivePacker requires numeric Name ("101", "102"...) for non-background widgets & 156x182 preview
    is_rw3a = cfg["device_type"] == "12"
    def wn(label, num):
        return str(num) if is_rw3a else label
    btn_block = "" if is_rw3a else f'''
        <Widget Shape="30" Name="btn_[spo2]" X="{btn1_x}" Y="{btn_y}" Width="{btn_w}" Height="{btn_h}" Alpha="255" Visible_Src="0" Bitmap="btn_spo2.png" />
        <Widget Shape="30" Name="btn_[steps]" X="{btn2_x}" Y="{btn_y}" Width="{btn_w}" Height="{btn_h}" Alpha="255" Visible_Src="0" Bitmap="btn_step.png" />
        <Widget Shape="30" Name="btn_[hrm]" X="{btn3_x}" Y="{btn_y}" Width="{btn_w}" Height="{btn_h}" Alpha="255" Visible_Src="0" Bitmap="btn_hr.png" />'''

    fprj_xml = f'''<?xml version="1.0" encoding="UTF-8" ?>
<FaceProject DeviceType="{cfg['device_type']}">
    <Screen Title="{cfg['title']}" Bitmap="preview.png">
        <Widget Shape="30" Name="Background" X="0" Y="0" Width="{W}" Height="{H}" Alpha="255" Visible_Src="0" Bitmap="bg_main.png" />

        <Widget Shape="32" Name="{wn('BatteryNum', 101)}" X="{bat_num_x}" Y="{stat_y}" Width="{sw * 3}" Height="{sh}" Alpha="255" Digits="3" Alignment="0" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="841" BitmapList="{sdigits_list}" />
        <Widget Shape="32" Name="{wn('CaloriesNum', 102)}" X="{cal_num_x}" Y="{stat_y}" Width="{sw * 4}" Height="{sh}" Alpha="255" Digits="4" Alignment="0" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="823" BitmapList="{sdigits_list}" />
        <Widget Shape="32" Name="{wn('HeartRateNum', 103)}" X="{bpm_num_x}" Y="{stat_y}" Width="{sw * 3}" Height="{sh}" Alpha="255" Digits="3" Alignment="0" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="822" BitmapList="{sdigits_list}" />

        <Widget Shape="31" Name="{wn('HourHigh', 104)}" X="{h1_x}" Y="{clock_y}" Width="{dw}" Height="{dh}" Alpha="255" Visible_Src="0" Index_Src="1000911" DefaultIndex="0" BitmapList="{digits_0_2}" />
        <Widget Shape="31" Name="{wn('HourLow', 105)}" X="{h2_x}" Y="{clock_y}" Width="{dw}" Height="{dh}" Alpha="255" Visible_Src="0" Index_Src="911" DefaultIndex="0" BitmapList="{digits_0_9}" />
        <Widget Shape="31" Name="{wn('MinHigh', 107)}" X="{m1_x}" Y="{clock_y}" Width="{dw}" Height="{dh}" Alpha="255" Visible_Src="0" Index_Src="1211" DefaultIndex="0" BitmapList="{digits_0_5}" />
        <Widget Shape="31" Name="{wn('MinLow', 108)}" X="{m2_x}" Y="{clock_y}" Width="{dw}" Height="{dh}" Alpha="255" Visible_Src="0" Index_Src="1111" DefaultIndex="0" BitmapList="{digits_0_9}" />

        <Widget Shape="31" Name="{wn('WeekVN', 109)}" X="{week_x}" Y="{date_y}" Width="{week_w}" Height="{sh}" Alpha="255" Visible_Src="0" Index_Src="2012" DefaultIndex="1" BitmapList="{week_list}" />
        <Widget Shape="32" Name="{wn('DayNum', 110)}" X="{day_x}" Y="{date_y}" Width="{sw * 2}" Height="{sh}" Alpha="255" Digits="2" Alignment="0" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="1812" BitmapList="{sdigits_list}" />
        <Widget Shape="32" Name="{wn('MonthNum', 111)}" X="{month_x}" Y="{date_y}" Width="{sw * 2}" Height="{sh}" Alpha="255" Digits="2" Alignment="0" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="1012" BitmapList="{sdigits_list}" />
        <Widget Shape="32" Name="{wn('TempNum', 112)}" X="{temp_num_x}" Y="{date_y}" Width="{sw * 3}" Height="{sh}" Alpha="255" Digits="3" Alignment="0" Spacing="0" Blanking="1" Visible_Src="4" Value_Src="2031" BitmapList="{sdigits_list}" />

        <Widget Shape="31" Name="{wn('CyberDragonPet', 113)}" X="{pet_x}" Y="{pet_y}" Width="{pet_size}" Height="{pet_size}" Alpha="255" Visible_Src="0" Index_Src="1021" DefaultIndex="0" BitmapList="(0):pet_stage_0_egg.png|(25):pet_stage_1_baby.png|(50):pet_stage_2_drake.png|(75):pet_stage_3_wyvern.png|(100):pet_stage_4_apex.png" />
        <Widget Shape="32" Name="{wn('StepsNum', 114)}" X="{step_num_x}" Y="{step_y}" Width="{sw * 5}" Height="{sh}" Alpha="255" Digits="5" Alignment="0" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="821" BitmapList="{sdigits_list}" />{btn_block}
    </Screen>
</FaceProject>
'''
    fprj_path = os.path.join(proj_dir, f"{cfg['title']}.fprj")
    with open(fprj_path, "w", encoding="utf-8") as f:
        f.write(fprj_xml)

    out_bin = os.path.join(OUT_DIR, cfg["out_bin"])
    if os.path.exists(COMPILER_EXE):
        if os.path.exists(out_bin):
            os.remove(out_bin)
        cmd = [COMPILER_EXE, "-b", fprj_path, "output", out_bin, cfg["unique_id"]]
        p = subprocess.Popen(cmd, cwd=os.path.dirname(COMPILER_EXE), stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        try:
            p.wait(timeout=18)
        except subprocess.TimeoutExpired:
            p.kill()
        if os.path.exists(out_bin):
            raw = bytearray(open(out_bin, "rb").read())
            uid = cfg["unique_id"].encode("ascii")
            if raw[0x28:0x28 + 9] == b"167210065" and len(uid) == 9:
                raw[0x28:0x28 + 9] = uid
                with open(out_bin, "wb") as f:
                    f.write(raw)
            if cfg.get("extra_copy"):
                shutil.copy2(out_bin, os.path.join(OUT_DIR, cfg["extra_copy"]))
            print(f"OK [{cfg['name']:<20s}] {cfg['out_bin']} ({os.path.getsize(out_bin)} bytes, ID={raw[0x28:0x28+9].decode('ascii')}, magic={raw[:4].hex()})")
        else:
            print(f"ERROR [{cfg['name']}]: bin not produced!")


def main():
    for cfg in DEVICES:
        build_device(cfg)


if __name__ == "__main__":
    main()
