"""Run an explicitly isolated crash/restart experiment, retaining every file and log."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import subprocess
import uuid

ROOT = Path(__file__).resolve().parents[1]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java-home", type=Path, required=True)
    parser.add_argument("--checkpoint", choices=("entrance", "generation", "transfer", "cleanup", "settlement", "reward_receipt", "reward_intent", "reward_unsaved", "reward_response"), default="entrance")
    args = parser.parse_args()
    java_home = args.java_home.resolve(strict=True)
    if not (java_home / "bin/java.exe").is_file():
        raise SystemExit("A Windows JDK 17 home is required")
    identity = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:8]
    relative = Path("run") / ("gameTestServer-recovery-" + identity)
    directory = ROOT / relative
    # No existing world may be selected, replaced, removed, or silently reused.
    directory.mkdir(parents=True, exist_ok=False)
    logs = ROOT / "logs"
    logs.mkdir(exist_ok=True)
    environment = os.environ.copy()
    environment["JAVA_HOME"] = str(java_home)
    environment["GRADLE_USER_HOME"] = os.environ.get("GRADLE_USER_HOME", str(ROOT / ".gradle/user-home"))
    environment["TEMP"] = environment["TMP"] = str(ROOT / ".gradle/tmp")
    Path(environment["TEMP"]).mkdir(parents=True, exist_ok=True)
    print(f"Private experiment: {directory}", flush=True)
    for stage in ("crash", "recover"):
        log = logs / f"process-recovery-{identity}-{stage}.log"
        command = ["cmd.exe", "/d", "/c", str(ROOT / "gradlew.bat"), "-Dnet.minecraftforge.gradle.check.certs=false", "runGameTestServer", "-x", "downloadAssets", "--offline", "--console=plain",
                   "-PgameTestNamespaces=saodg_recovery", f"-PgameTestRunDirectory={relative.as_posix()}", f"-PrecoveryStage={stage}"]
        command.append(f"-PrecoveryCheckpoint={args.checkpoint}")
        print(f"Starting {stage}; log: {log}", flush=True)
        with log.open("w", encoding="utf-8") as output:
            result = subprocess.run(command, cwd=ROOT, env=environment, stdout=output, stderr=subprocess.STDOUT, check=False)
        content = log.read_text(encoding="utf-8", errors="replace")
        if stage == "crash":
            if result.returncode == 0 or "SAODG_RECOVERY_CRASH_READY " not in content or "non-zero exit value 73" not in content:
                raise SystemExit(f"Crash was not confirmed (exit {result.returncode}); retained evidence: {log}")
            if not (directory / "recovery-fixture.nbt").is_file():
                raise SystemExit(f"Durable crash fixture is missing; retained experiment: {directory}")
            print("Confirmed abrupt JVM exit 73 after durable active-run and player-file checkpoints", flush=True)
        else:
            if result.returncode != 0 or "All 1 required tests passed" not in content:
                raise SystemExit(f"Recovery did not pass (exit {result.returncode}); retained evidence: {log}")
            prepared = json.loads((directory / "recovery-prepared.json").read_text())
            verified = json.loads((directory / "recovery-passed.json").read_text())
            identity_keys = ["run", "player"]
            if "members" in prepared: identity_keys.append("members")
            if "operation" in prepared: identity_keys.append("operation")
            if verified.get("passed") is not True or any(verified.get(key) != prepared.get(key) for key in identity_keys):
                raise SystemExit("Recovery result does not refer to the original interrupted run/player")
            report = {"checkpoint": args.checkpoint, "directory": str(directory), "prepared": prepared, "recovered": verified, "log": str(log)}
            report_path = logs / f"process-recovery-{identity}-result.json"
            report_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
            print(f"PASS: same run/member recovered and cleaned; report: {report_path}", flush=True)


if __name__ == "__main__":
    main()
