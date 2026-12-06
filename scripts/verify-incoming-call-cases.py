#!/usr/bin/env python3
from pathlib import Path
import sqlite3
import sys

ROOT = Path(__file__).resolve().parents[1]
CASES = ROOT / "data" / "emulator_incoming_calls.tsv"
DB = ROOT / "app" / "src" / "main" / "res" / "raw" / "cn_offline_seed.db"


def city_suffix(value: str) -> str:
    if not value or value.endswith(("市", "自治州", "盟", "地区", "特别行政区")):
        return value
    return value + "市"


def province_suffix(value: str) -> str:
    mapping = {
        "北京": "北京市",
        "上海": "上海市",
        "天津": "天津市",
        "重庆": "重庆市",
        "内蒙古": "内蒙古自治区",
        "西藏": "西藏自治区",
        "广西": "广西壮族自治区",
        "宁夏": "宁夏回族自治区",
        "新疆": "新疆维吾尔自治区",
        "香港": "香港特别行政区",
        "澳门": "澳门特别行政区",
    }
    if value in mapping:
        return mapping[value]
    if value.endswith(("省", "市", "自治区", "特别行政区")):
        return value
    return value + "省"


def app_label(province: str, city: str) -> str:
    if province in {"北京", "上海", "天津", "重庆"} and city_suffix(province) == city_suffix(city):
        return province_suffix(province)
    return province_suffix(province) + city_suffix(city)


def carrier_ok(db_carrier: str, expected: str) -> bool:
    short = {
        "移动": "中国移动",
        "联通": "中国联通",
        "电信": "中国电信",
        "广电": "中国广电",
        "中国广电": "中国广电",
    }.get(db_carrier, db_carrier)
    return short == expected or expected.endswith(db_carrier) or db_carrier.endswith(expected.replace("中国", ""))


def main() -> int:
    if not CASES.exists():
        print(f"missing {CASES}", file=sys.stderr)
        return 1
    if not DB.exists():
        print(f"missing {DB}", file=sys.stderr)
        return 1

    conn = sqlite3.connect(DB)
    failures = 0
    rows = CASES.read_text(encoding="utf-8").splitlines()[1:]
    print(f"checking {len(rows)} incoming-call cases against {DB.name}")
    for line in rows:
        seq, number, province, city, carrier, _muse, expected_label = line.split("\t")
        prefix = int(number[:7])
        rec = conn.execute(
            """
            SELECT location.province, location.city, location.carrier
            FROM phone_location_prefix
            JOIN location ON location._id = phone_location_prefix.location_id
            WHERE phone_location_prefix.prefix = ?
            """,
            (prefix,),
        ).fetchone()
        if rec is None:
            print(f"FAIL {seq} {number} missing prefix {prefix}")
            failures += 1
            continue
        db_province, db_city, db_carrier = rec
        label = app_label(db_province, db_city)
        problems = []
        if (db_province, db_city) != (province, city):
            problems.append(f"place {db_province}/{db_city} != {province}/{city}")
        if not carrier_ok(db_carrier, carrier):
            problems.append(f"carrier {db_carrier} != {carrier}")
        if label != expected_label:
            problems.append(f"label {label} != {expected_label}")
        if problems:
            print(f"FAIL {seq} {number}: " + "; ".join(problems))
            failures += 1
        else:
            print(f"OK   {seq} {number} {label} {db_carrier}")

    if failures:
        print(f"{failures} case(s) failed")
        return 1
    print("all incoming-call cases match the offline seed database")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
