"""Decode 13 PCL, PCL XL and PostScript quality cases in a completed regression run."""
import argparse
from pathlib import Path
import json
import subprocess
import sys

root = Path(__file__).resolve().parent
quality = root.parent / "print-quality"
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("run", type=Path)
parser.add_argument("--ghost-pcl", type=Path, required=True)
parser.add_argument("--output", type=Path, required=True)
parser.add_argument("--ghost-ps", type=Path, help="Use Ghostscript instead of the Node WASM renderer")
args = parser.parse_args()
args.output.mkdir(parents=True, exist_ok=True)
summary = []
for item in json.loads((root / "regression.json").read_bytes()):
    tag = item["name"]
    if not tag.startswith(("pcl-", "ps-", "brother-xl-")):
        continue
    folder = args.run / tag
    rows = (folder / "results.jsonl").read_bytes().splitlines()
    for i, line in enumerate(rows, 1):
        rec = json.loads(line)
        ps = tag.startswith("ps-")
        tool = quality / ("check_ps_color.py" if ps else "check_quality.py")
        dest = args.output / f"{tag}-{i}.json"
        job = folder / (rec["hash"] + ".prn")
        cmd = [sys.executable, "-B", tool, root / item["pdf"], job, "--output", dest]
        if ps:
            cmd.extend(["--mode", "color" if i == 1 else "gray"])
            cmd.extend(["--ghost", args.ghost_ps] if args.ghost_ps else ["--wasm", quality / "render_ps.cjs"])
        else:
            cmd.extend(["--ghost", args.ghost_pcl])
        result = subprocess.run(cmd)
        if result.returncode not in (0, 1) or not dest.exists():
            raise SystemExit(f"Decoder failed for {tag} {i}")
        detail = json.loads(dest.read_bytes())
        summary.append(dict(case=tag, index=i, route=rec["route"], job_sha256=rec["hash"],
                            pages=len(detail["pages"]), passed=result.returncode == 0 and detail["passed"],
                            failures=[p["failures"] for p in detail["pages"]]))
(args.output / "summary.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
print("Quality checks", len(summary), "passed", sum(x["passed"] for x in summary))
if len(summary) != 13 or not all(x["passed"] for x in summary):
    raise SystemExit(1)
