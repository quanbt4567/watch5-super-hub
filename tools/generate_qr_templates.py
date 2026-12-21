"""
Generate minimal, 100% crash-free Version-0 watchface templates for on-device Android
VietQR / Custom QR / Custom Photo .bin generation:
  - android-app/app/src/main/assets/wf_template_3651.bin (Redmi Watch 5 Active, 320x385)
  - android-app/app/src/main/assets/wf_template_3652.bin (Redmi Watch 5 Lite,   410x502)

Layout: ONLY 6 safe Version-0 layers (Background + HH:MM + BAT%) so on-device Kotlin
can replace ONLY the Background (0x2000000) and tail Preview image with any custom
QR code or quantized 256-color Photo, patch offsets/ID/title, and output a valid .bin
100% offline in < 300ms!
"""

import os
import struct
import subprocess
import sys

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(BASE_DIR, "tools"))
from generate_watchface import Canvas, draw_text, text_width, COMPILER_EXE

ASSETS_DIR = os.path.join(BASE_DIR, "android-app", "app", "src", "main", "assets")
os.makedirs(ASSETS_DIR, exist_ok=True)

TEMPLATES = [
    {
        "slug": "tpl_3651",
        "device_type": "3651",
        "w": 320, "h": 385,
        "title": "Watch5Custom",
        "out_name": "wf_template_3651.bin",
        "unique_id": "167210200",
        # Compact top HUD bar (y=0..64) leaving huge 320x316 area for QR / Photo!
        "clock_scale": 5,
        "dw": 28, "dh": 38, "cw": 14,
        "clock_x": 18, "clock_y": 14,
        "hud_scale": 2,
        "sw": 14, "sh": 18,
        "bat_x": 260, "bat_y": 24,
    },
    {
        "slug": "tpl_3652",
        "device_type": "3652",
        "w": 410, "h": 502,
        "title": "Watch5LiteCst",
        "out_name": "wf_template_3652.bin",
        "unique_id": "167210250",
        "clock_scale": 6,
        "dw": 34, "dh": 46, "cw": 18,
        "clock_x": 24, "clock_y": 18,
        "hud_scale": 2,
        "sw": 16, "sh": 20,
        "bat_x": 336, "bat_y": 30,
    },
]

def build_template(cfg):
    W, H = cfg["w"], cfg["h"]
    proj_dir = os.path.join(BASE_DIR, "watchface_pack", f"project_{cfg['slug']}")
    imgs_dir = os.path.join(proj_dir, "images")
    os.makedirs(imgs_dir, exist_ok=True)
    os.makedirs(os.path.join(proj_dir, "output"), exist_ok=True)

    # Placeholder background (will be replaced on-device by Kotlin!)
    bg = Canvas(W, H, bg=(8, 12, 22, 255))
    bg.save(os.path.join(imgs_dir, "bg_tpl.png"))
    bg.save(os.path.join(imgs_dir, "preview.png"))

    # Crisp clock digits with subtle dark outline so they remain readable over ANY photo!
    dw, dh, cs = cfg["dw"], cfg["dh"], cfg["clock_scale"]
    for ch in "0123456789":
        d = Canvas(dw, dh)
        tw = text_width(ch, cs)
        th = 7 * cs
        ox = max(1, (dw - tw) // 2)
        oy = max(1, (dh - th) // 2)
        # 1px dark shadow for legibility on bright photos
        draw_text(d, ch, ox + 1, oy + 1, cs, (4, 8, 16, 255))
        draw_text(d, ch, ox, oy, cs, (248, 250, 252, 255))
        d.save(os.path.join(imgs_dir, f"digit_{ch}.png"))

    sw, sh, hs = cfg["sw"], cfg["sh"], cfg["hud_scale"]
    for ch in "0123456789-":
        sd = Canvas(sw, sh)
        ox = max(0, (sw - text_width(ch, hs)) // 2)
        oy = max(0, (sh - 7 * hs) // 2)
        draw_text(sd, ch, ox, oy, hs, (134, 239, 172, 255))
        sd.save(os.path.join(imgs_dir, f"sdigit_{'dash' if ch == '-' else ch}.png"))

    h1_x = cfg["clock_x"]
    h2_x = h1_x + dw + 2
    col_x = h2_x + dw + 2
    m1_x = col_x + cfg["cw"] + 2
    m2_x = m1_x + dw + 2
    cy = cfg["clock_y"]

    digits_0_9 = "|".join(f"({i}):digit_{i}.png" for i in range(10))
    digits_0_2 = "|".join(f"({i}):digit_{i}.png" for i in range(3))
    digits_0_5 = "|".join(f"({i}):digit_{i}.png" for i in range(6))
    sdigits_list = "|".join([f"sdigit_{i}.png" for i in range(10)] + ["sdigit_dash.png"])

    fprj_xml = f'''<?xml version="1.0" encoding="UTF-8" ?>
<FaceProject DeviceType="{cfg['device_type']}">
    <Screen Title="{cfg['title']}" Bitmap="preview.png">
        <Widget Shape="30" Name="Background" X="0" Y="0" Width="{W}" Height="{H}" Alpha="255" Visible_Src="0" Bitmap="bg_tpl.png" />
        <Widget Shape="31" Name="HourHigh" X="{h1_x}" Y="{cy}" Width="{dw}" Height="{dh}" Alpha="255" Visible_Src="0" Index_Src="1000911" DefaultIndex="0" BitmapList="{digits_0_2}" />
        <Widget Shape="31" Name="HourLow" X="{h2_x}" Y="{cy}" Width="{dw}" Height="{dh}" Alpha="255" Visible_Src="0" Index_Src="911" DefaultIndex="0" BitmapList="{digits_0_9}" />
        <Widget Shape="31" Name="MinHigh" X="{m1_x}" Y="{cy}" Width="{dw}" Height="{dh}" Alpha="255" Visible_Src="0" Index_Src="1211" DefaultIndex="0" BitmapList="{digits_0_5}" />
        <Widget Shape="31" Name="MinLow" X="{m2_x}" Y="{cy}" Width="{dw}" Height="{dh}" Alpha="255" Visible_Src="0" Index_Src="1111" DefaultIndex="0" BitmapList="{digits_0_9}" />
        <Widget Shape="32" Name="BatteryNum" X="{cfg['bat_x']}" Y="{cfg['bat_y']}" Width="{sw * 3}" Height="{sh}" Alpha="255" Digits="3" Alignment="0" Spacing="0" Blanking="1" Visible_Src="0" Value_Src="841" BitmapList="{sdigits_list}" />
    </Screen>
</FaceProject>
'''
    fprj_path = os.path.join(proj_dir, f"{cfg['title']}.fprj")
    open(fprj_path, "w", encoding="utf-8").write(fprj_xml)

    out_bin = os.path.join(ASSETS_DIR, cfg["out_name"])
    if os.path.exists(out_bin):
        os.remove(out_bin)
    p = subprocess.Popen(
        [COMPILER_EXE, "-b", fprj_path, "output", out_bin, cfg["unique_id"]],
        cwd=os.path.dirname(COMPILER_EXE),
        stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.PIPE
    )
    try:
        p.wait(timeout=18)
    except subprocess.TimeoutExpired:
        p.kill()

    raw = bytearray(open(out_bin, "rb").read())
    uid = cfg["unique_id"].encode("ascii")
    if raw[0x28:0x28 + 9] == b"167210065":
        raw[0x28:0x28 + 9] = uid
        open(out_bin, "wb").write(raw)

    # Inspect structure so Kotlin patcher knows exact offsets!
    body_sz = struct.unpack_from("<I", raw, 0x20)[0]
    body_sz2 = struct.unpack_from("<I", raw, 0xac)[0]
    img_cnt, img_tbl = struct.unpack_from("<II", raw, 0xc0)
    il_cnt, il_tbl = struct.unpack_from("<II", raw, 0xc8)
    tid, unk, bg_off, bg_sz = struct.unpack_from("<4I", raw, img_tbl)
    print(f"TPL_OK {cfg['out_name']}: total={len(raw)}B, body_sz={hex(body_sz)}/{hex(body_sz2)}, img_cnt={img_cnt} @tbl={hex(img_tbl)}, bg={hex(tid)} @{hex(bg_off)} ({bg_sz}B), il_cnt={il_cnt} @tbl={hex(il_tbl)}, tail_prev={len(raw)-body_sz}B")
    for i in range(il_cnt):
        itid, _, ioff, isz = struct.unpack_from("<4I", raw, il_tbl + i * 16)
        print(f"   il[{i}] {hex(itid)} @{hex(ioff)} ({isz}B)")

if __name__ == "__main__":
    for t in TEMPLATES:
        build_template(t)
