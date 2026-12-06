#!/usr/bin/env python3
import argparse
import sqlite3
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_DB = ROOT / "app" / "src" / "main" / "res" / "raw" / "cn_offline_seed.db"
DEFAULT_BUILD_ID = ROOT / "app" / "src" / "main" / "res" / "raw" / "cn_offline_seed_build_id.txt"
EXPECTED_SCHEMA_VERSION = 2


MIN_EXPECTED_COUNTS = {
    "phone_prefix_count": ("phone_location_prefix", 517259),
    "area_code_count": ("area_code", 321),
    "marked_count": ("number_tag WHERE marked = 1", 25547),
    "common_count": ("number_tag WHERE marked = 0", 2067),
    "mvno_count": ("mvno_prefix", 7141),
}


def scalar(db, sql, params=()):
    row = db.execute(sql, params).fetchone()
    if row is None:
        return None
    return row[0]


def metadata_int(db, key):
    value = scalar(db, "SELECT value FROM metadata WHERE key = ?", (key,))
    if value is None:
        raise AssertionError(f"Missing metadata key: {key}")
    return int(value)


def metadata_text(db, key):
    value = scalar(db, "SELECT value FROM metadata WHERE key = ?", (key,))
    if value is None:
        raise AssertionError(f"Missing metadata key: {key}")
    return value


def assert_equal(actual, expected, label):
    if actual != expected:
        raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")


def verify_counts(db):
    assert_equal(scalar(db, "PRAGMA integrity_check"), "ok", "sqlite integrity")
    assert_equal(metadata_int(db, "schema_version"), EXPECTED_SCHEMA_VERSION, "schema_version")
    for metadata_key, (table_expression, minimum) in MIN_EXPECTED_COUNTS.items():
        metadata_value = metadata_int(db, metadata_key)
        actual = scalar(db, f"SELECT COUNT(*) FROM {table_expression}")
        assert_equal(metadata_value, actual, f"{metadata_key} matches actual count")
        if actual < minimum:
            raise AssertionError(f"{table_expression}: expected >= {minimum}, got {actual}")


def verify_samples(db):
    phone = db.execute(
        """
        SELECT location.province, location.city, location.carrier
        FROM phone_location_prefix
        JOIN location ON location._id = phone_location_prefix.location_id
        WHERE phone_location_prefix.prefix = 1380013
        """
    ).fetchone()
    assert_equal(phone, ("北京", "北京", "移动"), "phone prefix 1380013")

    jining = db.execute(
        """
        SELECT location.province, location.city, location.carrier
        FROM phone_location_prefix
        JOIN location ON location._id = phone_location_prefix.location_id
        WHERE phone_location_prefix.prefix = 1785373
        """
    ).fetchone()
    assert_equal(jining, ("山东", "济宁", "移动"), "phone prefix 1785373")

    alipay = db.execute(
        "SELECT label, marked FROM number_tag WHERE number = ?",
        ("95188",),
    ).fetchone()
    assert_equal(alipay, ("支付宝", 0), "common number 95188")

    marked = db.execute(
        "SELECT label, marked FROM number_tag WHERE number = ?",
        ("01050876506",),
    ).fetchone()
    assert_equal(marked, ("诈骗", 1), "marked number 01050876506")

    area_code = db.execute(
        """
        SELECT location.province, location.city, location.carrier
        FROM area_code
        JOIN location ON location._id = area_code.location_id
        WHERE area_code.area_code = ?
        """,
        ("0755",),
    ).fetchone()
    assert_equal(area_code, ("广东", "深圳", ""), "area code 0755")

    mvno = db.execute(
        """
        SELECT location.province, location.city, location.carrier
        FROM mvno_prefix
        JOIN location ON location._id = mvno_prefix.location_id
        WHERE mvno_prefix.prefix = ?
        """,
        ("00000",),
    ).fetchone()
    assert_equal(mvno, ("北京", "", "海航移动"), "mvno prefix 00000")


def main():
    parser = argparse.ArgumentParser(description="Verify CN Call Guard offline seed DB.")
    parser.add_argument("--db", type=Path, default=DEFAULT_DB)
    parser.add_argument("--build-id", type=Path, default=DEFAULT_BUILD_ID)
    args = parser.parse_args()

    if not args.db.exists():
        raise SystemExit(f"Missing offline seed database: {args.db}")
    if not args.build_id.exists():
        raise SystemExit(f"Missing offline seed build id file: {args.build_id}")

    db = sqlite3.connect(args.db)
    try:
        verify_counts(db)
        verify_samples(db)
        assert_equal(
            metadata_text(db, "build_id"),
            args.build_id.read_text(encoding="utf-8").strip(),
            "build id resource",
        )
    finally:
        db.close()

    print(f"Offline seed DB verified: {args.db}")


if __name__ == "__main__":
    main()
