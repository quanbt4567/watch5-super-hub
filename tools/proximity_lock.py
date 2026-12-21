"""
Bluetooth Proximity Auto-Lock for Windows + Redmi Watch 5 Active.
Monitors nearby BLE advertisements (if `bleak` is installed) OR queries Windows Bluetooth device presence.
Always test with --dry-run first to tune RSSI / timeout safely!

Usage:
  python proximity_lock.py --scan                  # List nearby BLE devices & RSSI
  python proximity_lock.py --name "Redmi Watch" --rssi -82 --miss 3 --dry-run
  python proximity_lock.py --name "Redmi Watch" --rssi -82 --miss 3
"""

import argparse
import asyncio
import ctypes
import subprocess
import sys
import time


def lock_windows(dry_run=False):
    ts = time.strftime("%H:%M:%S")
    if dry_run:
        print(f"[{ts}] [DRY-RUN] Se khoa man hinh Windows (LockWorkStation) ngay bay gio!")
    else:
        print(f"[{ts}] Dang khoa man hinh Windows...")
        ctypes.windll.user32.LockWorkStation()


async def run_bleak_monitor(args):
    from bleak import BleakScanner

    if args.scan:
        print("Dang quet thiet bi BLE xung quanh trong 6 giay...")
        devices = await BleakScanner.discover(timeout=6.0, return_adv=True)
        ranked = sorted(devices.values(), key=lambda x: x[1].rssi, reverse=True)
        for dev, adv in ranked:
            name = dev.name or adv.local_name or "(Khong ten)"
            print(f"  {dev.address}  | RSSI: {adv.rssi:>4} dBm | {name}")
        return

    target_mac = (args.mac or "").lower().strip()
    target_name = (args.name or "Redmi Watch").lower().strip()
    misses = 0
    locked_recently = False

    print(f"Bat dau giam sat BLE: target='{target_mac or target_name}', nguong RSSI={args.rssi} dBm, miss={args.miss}, dry_run={args.dry_run}")
    print("Nhan Ctrl+C de dung.\n")

    while True:
        devices = await BleakScanner.discover(timeout=args.interval, return_adv=True)
        found = None
        for dev, adv in devices.values():
            name = (dev.name or adv.local_name or "").lower()
            addr = (dev.address or "").lower()
            if (target_mac and addr == target_mac) or (not target_mac and target_name in name):
                found = (dev.address, dev.name or adv.local_name or "Watch", adv.rssi)
                break

        ts = time.strftime("%H:%M:%S")
        if found:
            addr, name, rssi = found
            if rssi >= args.rssi:
                misses = 0
                locked_recently = False
                print(f"[{ts}] GAN BAN  | {name} ({addr}) | RSSI={rssi} dBm [OK]")
            else:
                misses += 1
                print(f"[{ts}] TIN HIEU YEU | {name} | RSSI={rssi} dBm < {args.rssi} ({misses}/{args.miss})")
        else:
            misses += 1
            print(f"[{ts}] KHONG THAY DONG HO ({misses}/{args.miss})")

        if misses >= args.miss and not locked_recently:
            lock_windows(dry_run=args.dry_run)
            locked_recently = True


def check_windows_pnp_bluetooth(name_filter):
    ps = (
        f"$d = Get-PnpDevice -Class Bluetooth -ErrorAction SilentlyContinue | "
        f"Where-Object {{ $_.FriendlyName -like '*{name_filter}*' -and $_.Status -eq 'OK' }}; "
        f"if ($d) {{ ($d | Select-Object -ExpandProperty FriendlyName) -join ', ' }}"
    )
    res = subprocess.run(
        ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps],
        capture_output=True, text=True, timeout=6
    )
    return res.stdout.strip()


def run_fallback_monitor(args):
    print("Luu y: Chua cai thu vien `bleak` (de do khoang cach RSSI BLE chuan nhat, chay: pip install bleak).")
    print("Dang chay che do du phong (kiem tra trang thai thiet bi Bluetooth ghep doi tren Windows).")
    print("Hoac ban co the dung tinh nang 'Tu dong khoa theo nhip tim dien thoai' ngay trong Watch5 Hub Web!\n")

    if args.scan:
        ps = "Get-PnpDevice -Class Bluetooth -ErrorAction SilentlyContinue | Select-Object Status, FriendlyName | Format-Table -AutoSize"
        subprocess.run(["powershell.exe", "-NoProfile", "-Command", ps])
        return

    misses = 0
    locked_recently = False
    while True:
        found = check_windows_pnp_bluetooth(args.name)
        ts = time.strftime("%H:%M:%S")
        if found:
            misses = 0
            locked_recently = False
            print(f"[{ts}] OK | Thay thiet bi Bluetooth: {found}")
        else:
            misses += 1
            print(f"[{ts}] KHONG THAY '{args.name}' ({misses}/{args.miss})")

        if misses >= args.miss and not locked_recently:
            lock_windows(dry_run=args.dry_run)
            locked_recently = True
        time.sleep(args.interval)


def main():
    parser = argparse.ArgumentParser(description="Windows Bluetooth Proximity Auto-Lock for Redmi Watch 5 Active")
    parser.add_argument("--scan", action="store_true", help="Quet thiet bi Bluetooth/BLE xung quanh")
    parser.add_argument("--name", default="Redmi Watch", help="Ten thiet bi can theo doi")
    parser.add_argument("--mac", default="", help="Dia chi MAC BLE cua dong ho (neu biet)")
    parser.add_argument("--rssi", type=int, default=-82, help="Nguong RSSI (dBm) de coi la roi ban")
    parser.add_argument("--miss", type=int, default=3, help="So lan quet lien tiep mat/yeu tin hieu truoc khi khoa")
    parser.add_argument("--interval", type=float, default=4.0, help="Chu ky quet (giay)")
    parser.add_argument("--dry-run", action="store_true", help="Chi in thong bao, khong khoa may that")
    args = parser.parse_args()

    try:
        import bleak  # noqa: F401
        asyncio.run(run_bleak_monitor(args))
    except ImportError:
        run_fallback_monitor(args)
    except KeyboardInterrupt:
        print("\nDa dung Proximity Auto-Lock.")


if __name__ == "__main__":
    main()
