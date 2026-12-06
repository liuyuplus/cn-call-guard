#!/usr/bin/env python3
import argparse
import hashlib
import shutil
import sqlite3
import struct
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_SOURCE_DIR = ROOT / "data" / "phone_number_seed"
LEGACY_SOURCE_DIR = ROOT / "app" / "src" / "main" / "res" / "raw"
DEFAULT_OUTPUT = ROOT / "app" / "src" / "main" / "res" / "raw" / "cn_offline_seed.db"
DEFAULT_BUILD_ID_OUTPUT = ROOT / "app" / "src" / "main" / "res" / "raw" / "cn_offline_seed_build_id.txt"
PHONE_RECORD_LENGTH = 9
SCHEMA_VERSION = 2


def provider_name(value):
    return {
        1: "移动",
        2: "联通",
        3: "电信",
        4: "电信虚拟运营商",
        5: "联通虚拟运营商",
        6: "移动虚拟运营商",
        7: "中国广电",
        8: "中国广电虚拟运营商",
    }.get(value, "未知运营商")


def confidence_for_tag(tag):
    if not tag:
        return 70
    if "诈骗" in tag:
        return 90
    if "骚扰" in tag:
        return 82
    if "推销" in tag or "广告" in tag or "中介" in tag:
        return 76
    if "快递" in tag or "外卖" in tag:
        return 45
    return 70


def compact_number(value):
    if value is None:
        return ""
    return "".join(ch for ch in str(value).strip() if ch.isdigit())


def resolve_source_dir(path):
    if path is not None:
        return path
    if DEFAULT_SOURCE_DIR.exists():
        return DEFAULT_SOURCE_DIR
    return LEGACY_SOURCE_DIR


def create_schema(db):
    db.executescript(
        """
        PRAGMA journal_mode = OFF;
        PRAGMA synchronous = OFF;
        PRAGMA temp_store = MEMORY;

        CREATE TABLE metadata (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        );

        CREATE TABLE location (
            _id INTEGER PRIMARY KEY,
            province TEXT NOT NULL,
            city TEXT NOT NULL,
            carrier TEXT NOT NULL,
            UNIQUE(province, city, carrier)
        );

        CREATE TABLE phone_location_prefix (
            prefix INTEGER PRIMARY KEY,
            location_id INTEGER NOT NULL
        );

        CREATE TABLE area_code (
            area_code TEXT PRIMARY KEY,
            location_id INTEGER NOT NULL
        );

        CREATE TABLE number_tag (
            number TEXT PRIMARY KEY,
            label TEXT NOT NULL,
            detail TEXT NOT NULL,
            source TEXT NOT NULL,
            confidence INTEGER NOT NULL,
            marked INTEGER NOT NULL
        );

        CREATE TABLE mvno_prefix (
            prefix TEXT PRIMARY KEY,
            location_id INTEGER NOT NULL
        );
        """
    )


def get_location_id(db, cache, province, city, carrier):
    key = (province or "", city or "", carrier or "")
    if key in cache:
        return cache[key]
    db.execute(
        "INSERT OR IGNORE INTO location(province, city, carrier) VALUES (?, ?, ?)",
        key,
    )
    location_id = db.execute(
        "SELECT _id FROM location WHERE province = ? AND city = ? AND carrier = ?",
        key,
    ).fetchone()[0]
    cache[key] = location_id
    return location_id


def import_phone_dat(db, cache, path):
    data = path.read_bytes()
    first_offset = struct.unpack_from("<I", data, 4)[0]
    count = (len(data) - first_offset) // PHONE_RECORD_LENGTH
    rows = []
    area_codes = {}
    for index in range(count):
        offset = first_offset + index * PHONE_RECORD_LENGTH
        prefix, info_offset, phone_type = struct.unpack_from("<IIB", data, offset)
        end = data.find(b"\0", info_offset)
        if end < 0:
            continue
        parts = data[info_offset:end].decode("utf-8", "replace").split("|")
        if len(parts) < 2:
            continue
        location_id = get_location_id(db, cache, parts[0], parts[1], provider_name(phone_type))
        rows.append((prefix, location_id))
        if len(parts) >= 4:
            area_code = parts[3].strip()
            if area_code.startswith("0") and not area_code.startswith("00"):
                area_codes.setdefault(area_code, get_location_id(db, cache, parts[0], parts[1], ""))

    db.executemany(
        "INSERT OR REPLACE INTO phone_location_prefix(prefix, location_id) VALUES (?, ?)",
        rows,
    )
    db.executemany(
        "INSERT OR REPLACE INTO area_code(area_code, location_id) VALUES (?, ?)",
        sorted(area_codes.items()),
    )
    return len(rows), len(area_codes)


def load_libphonenumber_carriers(path):
    if not path.exists():
        return []
    rules = []
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "|" not in line:
            continue
        code, name = line.split("|", 1)
        if code.startswith("86"):
            rules.append((code[2:], name.replace("中国", "") if name in ("中国移动", "中国联通", "中国电信") else name))
    rules.sort(key=lambda item: len(item[0]), reverse=True)
    return rules


def lookup_carrier(prefix_str, carrier_rules):
    for code, name in carrier_rules:
        if prefix_str.startswith(code):
            return name
    return ""


def split_cn_place(place):
    text = place.strip()
    for muni in ("北京市", "上海市", "天津市", "重庆市"):
        if text.startswith(muni):
            base = muni[:-1]
            return base, base
    for sep in ("省", "自治区", "特别行政区"):
        if sep in text:
            prov, rest = text.split(sep, 1)
            city = rest[:-1] if rest.endswith("市") else rest
            return prov, city
    city = text[:-1] if text.endswith("市") else text
    return city, city


def import_libphonenumber_delta(db, cache, geo_path, carrier_path):
    if not geo_path.exists():
        return 0, 0
    carrier_rules = load_libphonenumber_carriers(carrier_path)
    existing_prefixes = set(r[0] for r in db.execute("SELECT prefix FROM phone_location_prefix"))
    existing_areas = set(r[0] for r in db.execute("SELECT area_code FROM area_code"))
    new_phone_rows = []
    new_area_rows = []

    for raw in geo_path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "|" not in line:
            continue
        code, place = line.split("|", 1)
        if not code.startswith("86"):
            continue
        local = code[2:]
        if not local.isdigit():
            continue
        province, city = split_cn_place(place)
        if local.startswith("1") and 4 <= len(local) <= 7:
            mult = 10 ** (7 - len(local))
            base = int(local) * mult
            carrier = lookup_carrier(local, carrier_rules)
            location_id = get_location_id(db, cache, province, city, carrier)
            for offset in range(mult):
                prefix = base + offset
                if prefix not in existing_prefixes:
                    existing_prefixes.add(prefix)
                    new_phone_rows.append((prefix, location_id))
        elif 2 <= len(local) <= 3 and not local.startswith("1"):
            area = "0" + local
            if area not in existing_areas:
                existing_areas.add(area)
                location_id = get_location_id(db, cache, province, city, "")
                new_area_rows.append((area, location_id))

    if new_phone_rows:
        db.executemany(
            "INSERT OR IGNORE INTO phone_location_prefix(prefix, location_id) VALUES (?, ?)",
            new_phone_rows,
        )
    if new_area_rows:
        db.executemany(
            "INSERT OR IGNORE INTO area_code(area_code, location_id) VALUES (?, ?)",
            new_area_rows,
        )
    return len(new_phone_rows), len(new_area_rows)


def import_marked(db, path):
    source = sqlite3.connect(path)
    try:
        rows = []
        for number, label in source.execute(
            """
            SELECT phone_number.number, type.name
            FROM phone_number
            JOIN type ON type._id = phone_number.type
            """
        ):
            compact = compact_number(number)
            if not compact or not label:
                continue
            rows.append(
                (
                    compact,
                    label,
                    "命中离线骚扰标记库",
                    "PhoneNumber marked.db",
                    confidence_for_tag(label),
                    1,
                )
            )
        db.executemany(
            """
            INSERT OR REPLACE INTO number_tag(
                number, label, detail, source, confidence, marked
            ) VALUES (?, ?, ?, ?, ?, ?)
            """,
            rows,
        )
        return len(rows)
    finally:
        source.close()


def import_common(db, path):
    source = sqlite3.connect(path)
    try:
        rows = []
        for number, name in source.execute("SELECT number, name FROM phone_number"):
            compact = compact_number(number)
            if not compact or not name:
                continue
            rows.append(
                (
                    compact,
                    name,
                    "命中常用号码库，仅展示不拦截",
                    "PhoneNumber common.db",
                    30,
                    0,
                )
            )
        db.executemany(
            """
            INSERT OR IGNORE INTO number_tag(
                number, label, detail, source, confidence, marked
            ) VALUES (?, ?, ?, ?, ?, ?)
            """,
            rows,
        )
        return len(rows)
    finally:
        source.close()


def import_mvno(db, cache, path):
    source = sqlite3.connect(path)
    try:
        rows = []
        for prefix, province, city, provider in source.execute(
            """
            SELECT number.number, province.province, city.city, provider.provider
            FROM number
            JOIN province ON province.province_id = number.province
            JOIN city ON city.city_id = number.city
            JOIN provider ON provider.provider_id = number.provider
            """
        ):
            compact = compact_number(prefix)
            if not compact:
                continue
            location_id = get_location_id(db, cache, province, city, provider)
            rows.append((compact.zfill(5), location_id))
        db.executemany(
            "INSERT OR REPLACE INTO mvno_prefix(prefix, location_id) VALUES (?, ?)",
            rows,
        )
        return len(rows)
    finally:
        source.close()


def write_metadata(db, counts):
    for key, value in counts.items():
        db.execute(
            "INSERT OR REPLACE INTO metadata(key, value) VALUES (?, ?)",
            (key, str(value)),
        )


def build_id(source_dir, required):
    digest = hashlib.sha256()
    digest.update(f"schema={SCHEMA_VERSION}\n".encode("utf-8"))
    for name in sorted(required):
        path = source_dir / name
        digest.update(f"{name}:{path.stat().st_size}\n".encode("utf-8"))
        with path.open("rb") as handle:
            while True:
                chunk = handle.read(1024 * 1024)
                if not chunk:
                    break
                digest.update(chunk)
    return digest.hexdigest()


def main():
    parser = argparse.ArgumentParser(description="Build CN Call Guard unified offline seed DB.")
    parser.add_argument("--source-dir", type=Path, default=None)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--build-id-output", type=Path, default=DEFAULT_BUILD_ID_OUTPUT)
    args = parser.parse_args()

    source_dir = resolve_source_dir(args.source_dir)
    output = args.output
    required = ["phone.dat", "marked.db", "common.db", "mvno.db"]
    optional = ["libphonenumber_86_geo.txt", "libphonenumber_86_carrier.txt"]
    missing = [name for name in required if not (source_dir / name).exists()]
    if missing:
        raise SystemExit(f"Missing seed files in {source_dir}: {', '.join(missing)}")
    hash_files = required + [name for name in optional if (source_dir / name).exists()]
    seed_build_id = build_id(source_dir, hash_files)

    output.parent.mkdir(parents=True, exist_ok=True)
    args.build_id_output.parent.mkdir(parents=True, exist_ok=True)
    temp_dir = ROOT / "build" / "offline_seed"
    temp_dir.mkdir(parents=True, exist_ok=True)
    temp = temp_dir / (output.name + ".tmp")
    temp_journal = Path(str(temp) + "-journal")
    if temp.exists():
        temp.unlink()
    if temp_journal.exists():
        temp_journal.unlink()

    db = sqlite3.connect(temp)
    try:
        create_schema(db)
        cache = {}
        phone_prefix_count, area_code_count = import_phone_dat(db, cache, source_dir / "phone.dat")
        delta_phone, delta_area = import_libphonenumber_delta(
            db,
            cache,
            source_dir / "libphonenumber_86_geo.txt",
            source_dir / "libphonenumber_86_carrier.txt",
        )
        phone_prefix_count += delta_phone
        area_code_count += delta_area
        counts = {
            "schema_version": SCHEMA_VERSION,
            "build_id": seed_build_id,
            "phone_prefix_count": phone_prefix_count,
            "area_code_count": area_code_count,
            "marked_count": import_marked(db, source_dir / "marked.db"),
            "common_count": import_common(db, source_dir / "common.db"),
            "mvno_count": import_mvno(db, cache, source_dir / "mvno.db"),
            "source": "phone.dat: pangongzi/phone + google/libphonenumber; tags/mvno: xdtianyu/PhoneNumber",
        }
        write_metadata(db, counts)
        db.execute(f"PRAGMA user_version = {SCHEMA_VERSION}")
        db.commit()
        db.execute("VACUUM")
    finally:
        db.close()

    shutil.move(str(temp), str(output))
    args.build_id_output.write_text(seed_build_id + "\n", encoding="utf-8")
    print(f"Wrote {output}")
    print(f"Wrote {args.build_id_output}")
    print(f"Source: {source_dir}")
    print(f"Build ID: {seed_build_id}")
    print(f"Size: {output.stat().st_size} bytes")


if __name__ == "__main__":
    main()
