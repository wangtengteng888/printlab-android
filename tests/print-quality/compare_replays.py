"""Run the synthetic PDF quality gate against matching Android replay evidence."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parent
CASES = ("quality-a4", "quality-letter", "quality-mixed")

def verify_tree(path, ghost, output):
    if not all((path / name / "guest-final.json").is_file() for name in CASES):
        raise ValueError(f"Replay is incomplete in {path}")
    output.mkdir(parents=True, exist_ok=True)
    result = []
    for case in CASES:
        evidence = path / case
        fixture = ROOT / (case + ".pdf")
        assert (evidence / "source.pdf").read_bytes() == fixture.read_bytes(), case
        setup = json.loads((evidence / "setup.json").read_text())
        guest = json.loads((evidence / "guest-final.json").read_text())
        assert setup["clean_install"] and guest["download_cache"] is False
        assert setup["default_network"] == guest["default_network"] == "none"
        rows = [json.loads(line) for line in (evidence / "results.jsonl").read_text().splitlines()]
        assert sorted(row["route"] for row in rows) == ["PCL", "PCL5"], rows
        for row in rows:
            assert row["outcome"] == "submitted" and row["writes"] > 0
            route = row["route"]
            job = evidence / (row["hash"] + ".prn")
            raw = job.read_bytes()
            assert sha256(raw).hexdigest() == row["hash"] and len(raw) == row["bytes"]
            record = output / f"{case}-{route}.json"
            run = subprocess.run(
                [sys.executable, "-B", str(ROOT / "check_quality.py"), str(fixture), str(job),
                 "--ghost", str(ghost), "--output", str(record)], capture_output=True, text=True
            )
            if run.returncode not in (0, 1) or not record.is_file():
                raise RuntimeError(run.stderr)
            detail = json.loads(record.read_text())
            result.append({
                "case": case, "route": route, "apk_sha256": setup["apk_sha256"],
                "pages": [p["paper"] for p in detail["pages"]],
                "failures": [p["failures"] for p in detail["pages"]],
                "result_file": record.name, "passed": detail["passed"],
            })
    serialized = json.dumps(result, indent=2)
    (output / "summary.json").write_text(serialized + "\n")
    print(serialized)
    return 0 if all(row["passed"] for row in result) else 1

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("replay", type=Path)
    parser.add_argument("--ghost", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    raise SystemExit(verify_tree(args.replay, args.ghost, args.output))