"""Replay the USB ordinary-print workflow in the isolated Android test guest."""
import argparse
import base64
from collections import Counter
import hashlib
import json
from pathlib import Path
import subprocess
import time
import uuid
from zipfile import ZipFile

import frida


HERE = Path(__file__).resolve().parent
FIXTURE = HERE / "usb_api_fixture.js"
PACKAGE = "org.localprint.mobile"
REMOTE = f"/sdcard/Android/data/{PACKAGE}/files/offline-audit.prn"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def save(path, payload):
    path.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def prepare(fixtures):
    rows = json.loads(fixtures.read_bytes())
    assert rows and all({"device_id", "cases", "expected"} <= row.keys() for row in rows), fixtures
    return rows


def run(args):
    assert args.serial.startswith("emulator-")
    assert sha(args.apk.read_bytes()) == args.apk_sha256
    with ZipFile(args.apk) as apk:
        assets = set(apk.namelist())
    assert "assets/m329-pcl5.properties" in assets
    assert not assets.intersection({"assets/pcl-source.properties", "assets/pcl-test-ca.crt"})
    adb = [args.adb, "-s", args.serial]

    def shell(*command):
        return subprocess.check_output([*adb, *command], encoding="utf-8", timeout=40).strip()

    assert shell("emu", "avd", "name").splitlines()[0] == args.avd
    sdk = shell("shell", "getprop", "ro.build.version.sdk")
    assert "Active default network: none" in shell("shell", "dumpsys", "connectivity")
    preloaded = set(shell("shell", "pm", "list", "packages", "-3").splitlines())
    assert not shell("shell", "pm", "list", "packages", PACKAGE), "PrintLab is already installed"
    stock_examples = {
        "package:com.android.gesture.builder", "package:com.android.smoketest",
        "package:com.android.smoketest.tests", "package:com.android.widgetpreview",
        "package:com.example.android.apis", "package:com.example.android.livecubes",
        "package:com.example.android.softkeyboard",
    }
    assert preloaded <= stock_examples, f"Unexpected additional apps: {preloaded - stock_examples}"
    args.output.mkdir(parents=True)
    assert "Success" in shell("install", str(args.apk))
    installed = shell("shell", "pm", "path", PACKAGE).removeprefix("package:")
    installed_bytes = subprocess.check_output([*adb, "exec-out", "su", "0", "cat", installed], timeout=40)
    assert sha(installed_bytes) == args.apk_sha256
    save(args.output / "setup.json", dict(apk_sha256=args.apk_sha256, clean_install=True,
        default_network="none", extra_apps_installed=False, avd=args.avd, api_level=sdk))
    rows = prepare(args.fixtures)
    if args.case:
        rows = [row for row in rows if args.case in row["cases"]]
        assert len(rows) == 1
    elif args.limit is not None:
        assert 1 <= args.limit <= len(rows)
        rows = rows[:args.limit]
    save(args.output / "inputs.json", rows)
    pdf = args.pdf.read_bytes()
    (args.output / "source.pdf").write_bytes(pdf)
    encoded = base64.b64encode(pdf).decode()
    device = frida.get_device_manager().add_remote_device(args.frida)
    pid = device.spawn([PACKAGE])
    hashes = set()
    started = time.monotonic()
    try:
        session = device.attach(pid)
        script = session.create_script(FIXTURE.read_text(encoding="utf-8") + "\n"
                                       + (HERE / "batch_ui.js").read_text(encoding="utf-8"))
        script.on("message", lambda message, data: print(message, flush=True))
        script.load()
        device.resume(pid)
        for _ in range(100):
            if shell("shell", f"pidof {PACKAGE} || true"):
                time.sleep(0.4)
                break
            time.sleep(0.1)
        else:
            raise RuntimeError(f"{PACKAGE} did not start in the test emulator")
        count = Counter()
        with (args.output / "results.jsonl").open("w", encoding="utf-8", newline="\n") as stream:
            for i, row in enumerate(rows, 1):
                fixture = dict(model=row["model"], vid=row["vid"] or 0x1209, pid=row["pid"] or (0x5120 + i % 130),
                    serial=str(uuid.uuid4()), device_id=row["device_id"], output="offline-audit.prn", maxWrite=4096, failAt=row.get('transport_fail_at',0), caps=row['caps'], replyJob=row['replyJob'], altMismatch=row.get('altMismatch',False))
                try:
                    result = script.exports_sync.auditcase(fixture, encoded)
                except Exception as error:
                    result = dict(outcome="failed", error=str(error))
                if row.get("altMismatch"):
                    assert result["outcome"] == "failed" and result["route"]=="image/urf", result
                    assert result["writes"]==result["bytes"]==0 and not result["open"], result
                    assert result["claims"]==result["releases"]==result["closes"]==2, result
                    assert "未确认提交" in result["result"] and "设备返回 0" in result["result"], result
                    result["outcome"]="expected_alt_mismatch"
                elif row.get("transport_fail_at"):
                    assert result["outcome"] == "failed", result
                    assert result["failed"] and not result["open"], result
                    assert result["writes"] == 2 and result["bytes"] > 0, result
                    assert result["claims"] == result["releases"] == result["closes"] == 2, result
                    assert "USB 已写入" not in result["result"], result
                    result["outcome"] = "expected_usb_failure"
                elif row.get("want") and result["outcome"] != row["want"]:
                    raise RuntimeError(f"Unexpected outcome: {result}")
                if i <= 10 and result["outcome"] == "failed":
                    raise RuntimeError(f"Early test failure for {row['model']}: {result}")
                if result["outcome"] == "submitted" and result["hash"] not in hashes:
                    path = args.output / (result["hash"] + ".prn")
                    assert "pulled" in shell("pull", REMOTE, str(path)) or path.is_file()
                    assert path.stat().st_size == result["bytes"] and sha(path.read_bytes()) == result["hash"]
                    hashes.add(result["hash"])
                item = dict(index=i, cases=row["cases"], expected=row["expected"],
                            fixture_vid=fixture["vid"], fixture_pid=fixture["pid"], **result)
                stream.write(json.dumps(item, ensure_ascii=False) + "\n")
                stream.flush()
                count[result["outcome"]] += 1
                if i <= 7 or i % 100 == 0:
                    print(f"{i}/{len(rows)} {dict(count)} {time.monotonic()-started:.1f}s",
                          result if i <= 7 else "", flush=True)
        assert "Active default network: none" in shell("shell", "dumpsys", "connectivity")
        absent = shell("shell", "su 0 sh -c 'test ! -e /data/data/org.localprint.mobile/files/m329-pcl5.properties && echo absent'")
        assert absent == "absent"
        installed_apps = set(shell("shell", "pm", "list", "packages", "-3").splitlines())
        assert installed_apps == preloaded | {f"package:{PACKAGE}"}, installed_apps
        save(args.output / "guest-final.json", dict(default_network="none", download_cache=False,
            extra_apps_installed=False, completed_fixtures=sum(count.values())))
        print(f"Completed {sum(count.values())} cases: {dict(count)}, {len(hashes)} distinct USB jobs", flush=True)
    finally:
        shell("shell", "am", "force-stop", PACKAGE)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("fixtures", type=Path)
    parser.add_argument("apk", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--pdf", required=True, type=Path)
    parser.add_argument("--adb", required=True)
    parser.add_argument("--avd", required=True)
    parser.add_argument("--apk-sha256", required=True, type=str.lower)
    parser.add_argument("--serial", default="emulator-5596")
    parser.add_argument("--frida", default="127.0.0.1:27046")
    selection = parser.add_mutually_exclusive_group()
    selection.add_argument("--limit", type=int)
    selection.add_argument("--case", help="Replay one exact fixture case for a targeted check")
    run(parser.parse_args())
