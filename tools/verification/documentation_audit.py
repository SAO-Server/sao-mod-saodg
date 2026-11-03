"""Check repository documentation file links, retired paths and topic-index coverage.

Only local file targets are checked; URL availability and Markdown heading anchors are outside scope.
Generated/ignored artifact targets are reported separately because they are not portable source docs.
"""
from __future__ import annotations
import argparse
import json
import re
import subprocess
from pathlib import Path
from urllib.parse import unquote

ROOT = Path(__file__).resolve().parents[2]
LINK = re.compile(r"!?\[[^\]\n]*\]\((<[^>]+>|[^\s)]+)(?:\s+['\"][^'\"]*['\"])?\)")
HTML = re.compile(r"(?:href|src)=[\"']([^\"']+)[\"']")


def audit(root: Path = ROOT) -> dict:
    docs = root / "docs"
    files = sorted({*docs.rglob("*.md"), *docs.rglob("*.html"), *root.glob("*.md"),
                    *(root / "tools").rglob("*.md"), *(root / "compat").rglob("*.md")})
    versioned = set(subprocess.check_output(["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z"],
                                           cwd=root).decode("utf-8").split("\0"))
    files = [p for p in files if p.relative_to(root).as_posix() in versioned]
    errors, artifacts = [], []
    mapping_path = docs / "development/documentation_paths.json"
    mapping = json.loads(mapping_path.read_text(encoding="utf-8")) if mapping_path.exists() else {}
    links = 0
    for file in files:
        text = file.read_text(encoding="utf-8")
        targets = [m[1].strip("<>") for m in LINK.finditer(text)]
        if file.suffix == ".html":
            targets += HTML.findall(text)
        for target in targets:
            if re.match(r"^[A-Za-z][\w+.-]*:", target) or target.startswith(("#", "//")):
                continue
            path = unquote(target.split("#", 1)[0].split("?", 1)[0])
            if not path:
                continue
            resolved = (root / path.lstrip("/")) if path.startswith("/") else (file.parent / path)
            resolved = resolved.resolve()
            links += 1
            if resolved.exists():
                continue
            try:
                rel = resolved.relative_to(root).as_posix()
            except ValueError:
                artifacts.append(f"{file.relative_to(root)}: external local artifact {target}")
                continue
            if rel.startswith(("build/", "run/", "logs/", "references/", "nbt_models/", "libs/")):
                artifacts.append(f"{file.relative_to(root)}: generated artifact {target}")
            else:
                errors.append(f"{file.relative_to(root)}: missing file {target}")
        for old in mapping:
            if old in text:
                errors.append(f"{file.relative_to(root)}: retired path {old}")
    # Every document/evidence file in a topic must be reachable from its local index.
    for path in docs.rglob("*"):
        if not path.is_file() or path.name == "README.md" or path.suffix not in (".md", ".html", ".json"):
            continue
        if path.name == "documentation_paths.json":
            continue
        index = path.parent / "README.md"
        if not index.exists() or path.name not in index.read_text(encoding="utf-8"):
            errors.append(f"{path.relative_to(root)}: absent from topic README")
    return {"documents": len(files), "local_links": links, "errors": sorted(set(errors)),
            "generated_or_external_artifacts": sorted(set(artifacts))}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Exit nonzero on broken local documentation links or missing indexes")
    parser.add_argument("--json", type=Path, help="Write full audit details to this path")
    args = parser.parse_args()
    report = audit()
    if args.json:
        args.json.parent.mkdir(parents=True, exist_ok=True)
        args.json.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Documentation audit: {report['documents']} documents, {report['local_links']} local links, "
          f"{len(report['errors'])} errors, {len(report['generated_or_external_artifacts'])} artifact references")
    for error in report["errors"]:
        print(error)
    return 1 if args.check and report["errors"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
