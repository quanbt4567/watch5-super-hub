"""
Watch5 Super Hub CLI - One-line bridge for Muse, AI Agents, Browser Automation, & Windows Scripts.
Zero external dependencies (uses Python stdlib urllib/json/subprocess).

Examples:
  python tools/watch_cli.py hud "Muse: Dang quet Gmail" "3 mail moi" --ttl 60
  python tools/watch_cli.py notify "Muse Bao Tin" "Da dien xong form dang ky!" --priority high
  python tools/watch_cli.py pages "Muse Summary" "Noi dung bai tom tat rat dai..." --notify
  python tools/watch_cli.py ask "Duyet gui email cho Thay?" --left Huy --center Xem --right DUYET --timeout 120
  python tools/watch_cli.py wait-proc chrome.exe --then-screen-off
"""

import argparse
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request

DEFAULT_HOST = "http://localhost:3456"


def post_json(url, payload, timeout=15):
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json"}, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.URLError as e:
        print(json.dumps({"ok": False, "error": f"Khong ket noi duoc Watch5 Hub ({url}): {e}"}))
        sys.exit(1)


def is_process_running(proc_name):
    res = subprocess.run(
        ["tasklist", "/FI", f"IMAGENAME eq {proc_name}"],
        capture_output=True, text=True
    )
    return proc_name.lower() in res.stdout.lower()


def main():
    parser = argparse.ArgumentParser(description="Watch5 Hub CLI for Muse / AI Agents / Scripts")
    parser.add_argument("--host", default=DEFAULT_HOST, help="Watch5 Hub URL (default http://localhost:3456)")
    sub = parser.add_subparsers(dest="cmd", required=True)

    # 1. hud
    p_hud = sub.add_parser("hud", help="Day 2 dong chu im lang len man hinh Nhac cua dong ho")
    p_hud.add_argument("title")
    p_hud.add_argument("artist", nargs="?", default="Watch5 Automation")
    p_hud.add_argument("--ttl", type=int, default=60)

    # 2. notify
    p_not = sub.add_parser("notify", help="Gui thong bao RUNG dong ho (qua ntfy + SSE)")
    p_not.add_argument("title")
    p_not.add_argument("message")
    p_not.add_argument("--priority", default="default", choices=["min", "low", "default", "high", "urgent"])
    p_not.add_argument("--tags", default="bell")
    p_not.add_argument("--topic", default="")

    # 3. pages
    p_pg = sub.add_parser("pages", help="Day bai tom tat/bao cao dai cat thanh nhieu trang doc tren dong ho")
    p_pg.add_argument("source")
    p_pg.add_argument("text")
    p_pg.add_argument("--notify", action="store_true")

    # 4. ask (2-way Wrist Approval!)
    p_ask = sub.add_parser("ask", help="Hoi duyet 3 nut tren dong ho va cho ket qua tra ve")
    p_ask.add_argument("question")
    p_ask.add_argument("--left", default="Huy")
    p_ask.add_argument("--center", default="Xem")
    p_ask.add_argument("--right", default="DUYET")
    p_ask.add_argument("--detail", default="")
    p_ask.add_argument("--timeout", type=int, default=90)
    p_ask.add_argument("--no-notify", action="store_true")

    # 5. wait-proc (Notify watch when a PC process finishes!)
    p_wp = sub.add_parser("wait-proc", help="Cho 1 tien trinh Windows (render/download/build) xong roi bao rung dong ho")
    p_wp.add_argument("process_name", help="VD: ffmpeg.exe, python.exe, setup.exe")
    p_wp.add_argument("--interval", type=int, default=5)
    p_wp.add_argument("--then-screen-off", action="store_true", help="Tu dong tat man hinh PC sau khi xong")

    args = parser.parse_args()
    host = args.host.rstrip("/")

    if args.cmd == "hud":
        out = post_json(f"{host}/api/hud", {"title": args.title, "artist": args.artist, "ttl": args.ttl})
        print(json.dumps(out, ensure_ascii=False))

    elif args.cmd == "notify":
        out = post_json(f"{host}/api/notify", {
            "title": args.title,
            "message": args.message,
            "priority": args.priority,
            "tags": args.tags,
            "topic": args.topic,
        })
        print(json.dumps(out, ensure_ascii=False))

    elif args.cmd == "pages":
        out = post_json(f"{host}/api/push-pages", {
            "source": args.source,
            "text": args.text,
            "notify": args.notify,
        })
        print(json.dumps(out, ensure_ascii=False))

    elif args.cmd == "ask":
        out = post_json(f"{host}/api/ask-watch", {
            "question": args.question,
            "left": args.left,
            "center": args.center,
            "right": args.right,
            "detail": args.detail,
            "timeout": args.timeout,
            "notify": not args.no_notify,
        }, timeout=args.timeout + 15)
        print(json.dumps(out, ensure_ascii=False))
        # Exit code 0 if right (approved), 2 if left (rejected), 3 if center, 4 if timeout
        if not out.get("ok"):
            sys.exit(4)
        choice = out.get("choice")
        sys.exit(0 if choice == "right" else (2 if choice == "left" else 3))

    elif args.cmd == "wait-proc":
        print(f"Dang theo doi tien trinh '{args.process_name}'...")
        while is_process_running(args.process_name):
            time.sleep(args.interval)
        out = post_json(f"{host}/api/notify", {
            "title": f"Xong: {args.process_name}",
            "message": f"Tien trinh {args.process_name} tren PC da hoan tat!",
            "priority": "high",
            "tags": "white_check_mark",
        })
        if args.then_screen_off:
            post_json(f"{host}/api/macro", {"macro": "screen_off"})
        print(json.dumps(out, ensure_ascii=False))


if __name__ == "__main__":
    main()
