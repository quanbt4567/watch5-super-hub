"""
Gadgetbridge SQLite Health Analyzer for Redmi Watch 5 Active (Xiaomi protobuf) & compatible bands.
Zero external dependencies (uses Python stdlib sqlite3).
Usage:
  python parse_gadgetbridge_db.py --demo
  python parse_gadgetbridge_db.py --db path/to/Gadgetbridge.db
"""

import argparse
import datetime
import json
import math
import random
import sqlite3
import sys


def generate_demo_data(days=30):
    rng = random.Random(42)
    today = datetime.date.today()
    daily = []
    for i in range(days - 1, -1, -1):
        d = today - datetime.timedelta(days=i)
        is_weekend = d.weekday() >= 5
        base_steps = 9200 if is_weekend else 6400
        steps = max(1200, int(base_steps + rng.gauss(0, 2400)))
        sleep_h = round(max(4.5, min(9.5, 6.8 + (0.6 if is_weekend else 0.0) + rng.gauss(0, 0.75))), 2)
        deep_h = round(sleep_h * rng.uniform(0.20, 0.33), 2)
        light_h = round(max(0.5, sleep_h - deep_h), 2)
        # Resting HR slightly better on days with more sleep
        rhr = int(round(max(52, min(86, 70 - (sleep_h - 6.5) * 2.3 + rng.gauss(0, 2.8)))))
        avg_hr = int(round(rhr + rng.uniform(8, 17)))
        max_hr = int(round(avg_hr + rng.uniform(25, 58)))
        daily.append({
            "date": d.isoformat(),
            "steps": steps,
            "avgHr": avg_hr,
            "minHr": rhr,
            "maxHr": max_hr,
            "sleepHours": sleep_h,
            "deepHours": deep_h,
            "lightHours": light_h,
        })
    return summarize_days(daily, source="Demo 30 ngay (Du lieu mau)")


def summarize_days(daily, source="Gadgetbridge.db"):
    if not daily:
        return {
            "ok": False,
            "error": "Khong tim thay ban ghi buoc chan / nhip tim trong co so du lieu.",
        }

    daily.sort(key=lambda x: x["date"])
    recent = daily[-30:]

    total_steps = sum(d["steps"] for d in recent)
    avg_steps = int(round(total_steps / len(recent)))
    best_day = max(recent, key=lambda d: d["steps"])

    hr_days = [d for d in recent if d["minHr"] and d["minHr"] > 30]
    avg_rhr = int(round(sum(d["minHr"] for d in hr_days) / len(hr_days))) if hr_days else 0
    avg_hr = int(round(sum(d["avgHr"] for d in hr_days) / len(hr_days))) if hr_days else 0

    sleep_days = [d for d in recent if d["sleepHours"] and d["sleepHours"] > 0]
    avg_sleep = round(sum(d["sleepHours"] for d in sleep_days) / len(sleep_days), 2) if sleep_days else 0
    avg_deep = round(sum(d["deepHours"] for d in sleep_days) / len(sleep_days), 2) if sleep_days else 0

    # Streak >= 6000 steps
    streak = 0
    best_streak = 0
    for d in recent:
        if d["steps"] >= 6000:
            streak += 1
            best_streak = max(best_streak, streak)
        else:
            streak = 0

    # Pearson correlation between Sleep Hours and Resting HR
    corr = None
    pairs = [(d["sleepHours"], d["minHr"]) for d in recent if d["sleepHours"] > 0 and d["minHr"] > 30]
    if len(pairs) >= 5:
        mx = sum(p[0] for p in pairs) / len(pairs)
        my = sum(p[1] for p in pairs) / len(pairs)
        num = sum((x - mx) * (y - my) for x, y in pairs)
        den_x = math.sqrt(sum((x - mx) ** 2 for x, _ in pairs))
        den_y = math.sqrt(sum((y - my) ** 2 for _, y in pairs))
        if den_x > 0 and den_y > 0:
            corr = round(num / (den_x * den_y), 2)

    insights = []
    insights.append(f"Trung binh {avg_steps:,} buoc/ngay trong {len(recent)} ngay gan nhat (ky luc: {best_day['steps']:,} buoc ngay {best_day['date']}).")
    if avg_sleep > 0:
        deep_pct = int(round((avg_deep / avg_sleep) * 100)) if avg_sleep else 0
        insights.append(f"Giac ngu trung binh {avg_sleep} gio/dem (ngu sau ~{avg_deep}h, chiem {deep_pct}%).")
    if corr is not None:
        if corr <= -0.25:
            insights.append(f"Tuong quan Ngu vs Nhip tim nghi (r={corr}): Nhung dem ngu du giup nhip tim nghi ngoi giam ro ret.")
        elif corr >= 0.25:
            insights.append(f"Tuong quan Ngu vs Nhip tim nghi (r={corr}): Can kiem tra chat luong giac ngu hoac tap luyen muon.")
        else:
            insights.append(f"Tuong quan Ngu vs Nhip tim nghi on dinh (r={corr}).")

    return {
        "ok": True,
        "source": source,
        "daysCount": len(recent),
        "summary": {
            "totalSteps": total_steps,
            "avgSteps": avg_steps,
            "bestDay": best_day,
            "avgRestingHr": avg_rhr,
            "avgHr": avg_hr,
            "avgSleepHours": avg_sleep,
            "avgDeepHours": avg_deep,
            "bestStreak6k": best_streak,
            "sleepHrCorr": corr,
        },
        "insights": insights,
        "daily": recent,
    }


def parse_sqlite(db_path):
    conn = sqlite3.connect(db_path)
    cur = conn.cursor()
    cur.execute("SELECT name FROM sqlite_master WHERE type='table'")
    tables = {row[0] for row in cur.fetchall()}

    candidate_tables = [
        "XIAOMI_ACTIVITY_SAMPLE",
        "MI_BAND_ACTIVITY_SAMPLE",
        "HUAMI_EXTENDED_ACTIVITY_SAMPLE",
        "PEBBLE_HEALTH_ACTIVITY_SAMPLE",
    ]
    found_table = next((t for t in candidate_tables if t in tables), None)
    if not found_table:
        # Fallback: find any table containing ACTIVITY_SAMPLE
        found_table = next((t for t in tables if "ACTIVITY_SAMPLE" in t.upper()), None)

    if not found_table:
        conn.close()
        return {
            "ok": False,
            "error": f"Khong tim thay bang du lieu hoat dong trong SQLite (cac bang hien co: {', '.join(sorted(list(tables))[:8])})",
        }

    cur.execute(f"PRAGMA table_info({found_table})")
    cols = {row[1].upper() for row in cur.fetchall()}

    ts_col = "TIMESTAMP" if "TIMESTAMP" in cols else None
    steps_col = "STEPS" if "STEPS" in cols else None
    hr_col = "HEART_RATE" if "HEART_RATE" in cols else None
    kind_col = "RAW_KIND" if "RAW_KIND" in cols else None

    if not ts_col:
        conn.close()
        return {"ok": False, "error": f"Bang {found_table} khong co cot TIMESTAMP"}

    select_parts = [ts_col]
    select_parts.append(steps_col if steps_col else "0")
    select_parts.append(hr_col if hr_col else "0")
    select_parts.append(kind_col if kind_col else "0")

    query = f"SELECT {', '.join(select_parts)} FROM {found_table} ORDER BY {ts_col} DESC LIMIT 120000"
    cur.execute(query)

    by_day = {}
    for ts, steps, hr, raw_kind in cur.fetchall():
        if not ts:
            continue
        # Handle seconds vs milliseconds
        ts_sec = ts / 1000.0 if ts > 10_000_000_000 else float(ts)
        try:
            dt = datetime.datetime.fromtimestamp(ts_sec)
        except (OSError, OverflowError, ValueError):
            continue
        day_key = dt.date().isoformat()
        bucket = by_day.setdefault(day_key, {"steps": 0, "hrs": [], "sleep_min": 0, "deep_min": 0})

        if steps and 0 < steps < 50000:
            bucket["steps"] += int(steps)
        if hr and 35 <= hr <= 220:
            bucket["hrs"].append(int(hr))

        # Common Gadgetbridge Xiaomi/MiBand sleep raw_kind heuristics (112/121/122/123 or low sleep flags)
        if raw_kind in (112, 121, 122, 123, 2, 3, 4):
            bucket["sleep_min"] += 1
            if raw_kind in (122, 4):
                bucket["deep_min"] += 1

    # Also check Xiaomi sleep session table if available
    sleep_tables = [t for t in tables if "SLEEP" in t.upper() and "SESSION" in t.upper()]
    for st in sleep_tables:
        try:
            cur.execute(f"PRAGMA table_info({st})")
            scols = {row[1].upper() for row in cur.fetchall()}
            if "TIMESTAMP" in scols and ("DEEP_SLEEP_DURATION" in scols or "LIGHT_SLEEP_DURATION" in scols):
                d_col = "DEEP_SLEEP_DURATION" if "DEEP_SLEEP_DURATION" in scols else "0"
                l_col = "LIGHT_SLEEP_DURATION" if "LIGHT_SLEEP_DURATION" in scols else "0"
                r_col = "REM_SLEEP_DURATION" if "REM_SLEEP_DURATION" in scols else "0"
                cur.execute(f"SELECT TIMESTAMP, {d_col}, {l_col}, {r_col} FROM {st} ORDER BY TIMESTAMP DESC LIMIT 180")
                for ts, deep_s, light_s, rem_s in cur.fetchall():
                    if not ts:
                        continue
                    ts_sec = ts / 1000.0 if ts > 10_000_000_000 else float(ts)
                    day_key = datetime.datetime.fromtimestamp(ts_sec).date().isoformat()
                    bucket = by_day.setdefault(day_key, {"steps": 0, "hrs": [], "sleep_min": 0, "deep_min": 0})
                    # Duration could be seconds or minutes
                    deep_m = (deep_s or 0) / 60.0 if (deep_s or 0) > 600 else (deep_s or 0)
                    light_m = (light_s or 0) / 60.0 if (light_s or 0) > 600 else (light_s or 0)
                    rem_m = (rem_s or 0) / 60.0 if (rem_s or 0) > 600 else (rem_s or 0)
                    bucket["deep_min"] = max(bucket["deep_min"], deep_m)
                    bucket["sleep_min"] = max(bucket["sleep_min"], deep_m + light_m + rem_m)
        except sqlite3.Error:
            pass

    conn.close()

    daily = []
    for day_key, b in by_day.items():
        hrs = b["hrs"]
        sleep_h = round(b["sleep_min"] / 60.0, 2)
        deep_h = round(b["deep_min"] / 60.0, 2)
        light_h = round(max(0.0, sleep_h - deep_h), 2)
        daily.append({
            "date": day_key,
            "steps": b["steps"],
            "avgHr": int(round(sum(hrs) / len(hrs))) if hrs else 0,
            "minHr": min(hrs) if hrs else 0,
            "maxHr": max(hrs) if hrs else 0,
            "sleepHours": sleep_h,
            "deepHours": deep_h,
            "lightHours": light_h,
        })

    return summarize_days(daily, source=f"SQLite ({found_table})")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--demo", action="store_true")
    parser.add_argument("--db", type=str, default="")
    args = parser.parse_args()

    if args.demo or not args.db:
        out = generate_demo_data(30)
    else:
        out = parse_sqlite(args.db)

    print(json.dumps(out, ensure_ascii=False))


if __name__ == "__main__":
    main()
