"""Validate reference records or the files received by a fresh, offline USB replay."""
import argparse
from collections import Counter
import csv
import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent


def read(path):
    return json.loads(path.read_bytes())


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def check(plan_name, run=None, apk=None):
    reference = read(ROOT / "results/summary.json")
    catalogue = plan_name == "plan"
    table = "catalogue" if catalogue else "regression"
    with (ROOT / f"results/{table}.csv").open(encoding="utf-8", newline="") as source:
        rows = list(csv.DictReader(source))
    lookup = {(r["batch"], int(r["index"])): r for r in rows}
    assert len(lookup) == len(rows)
    seen, models, matched, devices, jobs = set(), set(), set(), set(), set()
    counts = Counter()
    for t in read(ROOT / (plan_name + ".json")):
        tag = t["name"]
        defs = read(ROOT / t["fixtures"])
        assert digest(ROOT / t["pdf"]) == t["sha256"], tag
        if run:
            folder = run / tag
            start, end = read(folder / "setup.json"), read(folder / "guest-final.json")
            assert start["apk_sha256"] == digest(apk) and start["clean_install"]
            assert start["default_network"] == end["default_network"] == "none"
            assert not end["download_cache"]
            assert not start["extra_apps_installed"] and not end["extra_apps_installed"]
            assert read(folder / "inputs.json") == defs
            assert digest(folder / "source.pdf") == t["sha256"]
            actual = [json.loads(line) for line in (folder / "results.jsonl").read_bytes().splitlines()]
            assert len(actual) == len(defs) == end["completed_fixtures"]
        for i, f in enumerate(defs, 1):
            key = tag, i
            assert key not in seen
            seen.add(key)
            row = lookup[key]
            outcome = "expected_usb_failure" if f.get("transport_fail_at") else f.get("want", "submitted")
            assert row["outcome"] == outcome and row["model"] == f["model"], key
            assert row["route"] == f.get("probe_route", f["expected"]), key
            expected = row["sha256"]
            size = int(row["bytes"])
            counts[outcome] += 1
            if catalogue:
                model = (f["brand"], f.get("model_key", f["model"]))
                models.add(model)
                devices.add((f["vid"], f["pid"], f["device_id"]))
                if outcome == "submitted":
                    matched.add(model)
            if outcome == "submitted":
                assert size > 0 and len(bytes.fromhex(expected)) == 32
                assert int(row["writes"]) > 0 and t.get("expected", expected) == expected
                jobs.add(expected)
            elif outcome == "unmatched":
                assert size == int(row["writes"]) == 0 and not expected
            else:
                assert outcome == "expected_usb_failure" and size == 8192 and not expected
            if not run:
                continue
            r = actual[i - 1]
            assert r["index"] == i and r["cases"] == f["cases"] and r["reads"] > 0, key
            assert r["route"] == row["route"] and r["outcome"] == outcome, key
            assert r.get("bytes", 0) == size and r["writes"] == int(row["writes"]), key
            if outcome == "unmatched":
                assert not r.get("hash")
                continue
            assert not r["open"] and r["claims"] == r["releases"]
            if outcome == "expected_usb_failure":
                assert r["failed"] and r["writes"] == 2
                continue
            assert not r["failed"] and r["hash"] == expected, key
            job = folder / (expected + ".prn")
            assert job.stat().st_size == size and digest(job) == expected, key
            if r["route"] == "PDF":
                assert expected == t["sha256"]
    if plan_name != "hp-plan":
        assert seen == set(lookup) and counts == reference[table]["counts"]
    if catalogue:
        assert len(devices) == 3143 and len(jobs) == 68
        assert len(matched) == 2247 and len(models) == 2289
    print("Fresh USB jobs verified" if run else "Reference records verified", plan_name, dict(counts))


if __name__ == "__main__":
    if not __debug__:
        raise SystemExit("Run Python without -O.")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--plan", choices=["plan", "regression", "hp-plan"], default="regression")
    parser.add_argument("--run", type=Path)
    parser.add_argument("--apk", type=Path)
    args = parser.parse_args()
    if bool(args.run) != bool(args.apk):
        parser.error("Supply both --run and --apk.")
    check(args.plan, args.run, args.apk)
