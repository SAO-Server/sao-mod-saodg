"""Generate an isolated Rhino admission-policy fixture from the exact current script. Never install it."""
from pathlib import Path
import hashlib

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / "compat/kubejs/server_scripts/sao_dungeon_admission.js").read_text(encoding="utf-8")
template = (ROOT / "compat/tests/native_admission_probe.js.in").read_text(encoding="utf-8")
assert template.count("/* SAODG_ADMISSION_SOURCE */") == 1
output = ROOT / "build/compat-validation/native_admission_probe.js"
output.parent.mkdir(parents=True, exist_ok=True)
encoded = template.replace("/* SAODG_ADMISSION_SOURCE */", source)
output.write_text(encoded, encoding="utf-8", newline="\n")
print("Source SHA256:", hashlib.sha256(source.encode("utf-8")).hexdigest())
print("Generated:", output)
print("Not installed. Copy only to an authorized private test server; configuration and registration are local to the fixture.")
