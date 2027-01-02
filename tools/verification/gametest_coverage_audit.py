"""Audit that every @GameTest namespace is scheduled in Gradle/CI or explicitly opt-in."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]

# Opt-in harnesses that require special multi-process or long-running directories and
# therefore cannot be included in the standard single-process GameTest batches.
OPT_IN_EXCLUSIONS: dict[str, str] = {
    "saodg_recovery": (
        "Two-process abrupt-halt (Runtime.halt(73)) crash/restart experiment; "
        "run via tools/verification/verify_process_recovery.py in gameTestServer-recovery-*"
    ),
    "saodg_endurance": (
        "120,000-tick 50-run stress fixture requiring a fresh dedicated "
        "gameTestServer-endurance-* directory"
    ),
}

_HOLDER_RE = re.compile(r"@GameTestHolder\s*\(\s*([^)]+)\)")
_GAMETEST_RE = re.compile(
    r"@GameTest\b(?:\s*\(([^)]*)\))?\s*(?:@[A-Za-z0-9_]+(?:\([^)]*\))?\s*)*"
    r"(?:public|private|protected)?\s*(?:static\s+)?void\s+([A-Za-z0-9_]+)"
)
_TEMPLATE_NS_RE = re.compile(r'templateNamespace\s*=\s*"([^"]+)"')
_TEMPLATE_RE = re.compile(r'template\s*=\s*"([^"]+)"')
_DEFAULT_NS_RE = re.compile(r'def\s+defaultTestNamespaces\s*=\s*"([^"]+)"')
_DEFAULT_APPEND_RE = re.compile(r"defaultTestNamespaces\s*\+=\s*'([^']+)'")
_CI_NS_RE = re.compile(r"-PgameTestNamespaces=([A-Za-z0-9_,]+)")


def _normalize_holder(raw: str) -> str:
    value = raw.strip()
    if value in ("Saodg.MOD_ID", '"saodg"'):
        return "saodg"
    if len(value) >= 2 and value[0] == '"' and value[-1] == '"':
        return value[1:-1]
    return value


def discover_gametests(root: Path) -> tuple[dict[str, list[dict[str, str]]], list[str]]:
    """Return mapping of namespace -> list of test descriptors, plus discovery errors."""
    gt_root = root / "src/gameTest/java"
    namespaces: dict[str, list[dict[str, str]]] = {}
    errors: list[str] = []
    if not gt_root.is_dir():
        return namespaces, [f"Missing GameTest source directory: {gt_root}"]

    for java_file in sorted(gt_root.rglob("*.java")):
        source = java_file.read_text(encoding="utf-8-sig")
        holder_match = _HOLDER_RE.search(source)
        holder_ns = _normalize_holder(holder_match.group(1)) if holder_match else None
        rel = java_file.relative_to(root).as_posix()
        found_test = False
        for match in _GAMETEST_RE.finditer(source):
            found_test = True
            attrs = match.group(1) or ""
            method = match.group(2)
            ns_override = _TEMPLATE_NS_RE.search(attrs)
            template_match = _TEMPLATE_RE.search(attrs)
            ns = ns_override.group(1) if ns_override else holder_ns
            if not ns:
                errors.append(f"{rel}:{method}: @GameTest has neither @GameTestHolder nor templateNamespace")
                continue
            namespaces.setdefault(ns, []).append(
                {
                    "file": rel,
                    "method": method,
                    "template": template_match.group(1) if template_match else "",
                }
            )
        if holder_ns and not found_test:
            errors.append(f"{rel}: @GameTestHolder(\"{holder_ns}\") declares no @GameTest methods")
    return namespaces, errors


def parse_build_gradle_namespaces(root: Path) -> tuple[list[str], list[str], list[str]]:
    """Return (core_default, conditional_default, errors) from build.gradle."""
    build_gradle = root / "build.gradle"
    errors: list[str] = []
    if not build_gradle.is_file():
        return [], [], ["Missing build.gradle"]
    text = build_gradle.read_text(encoding="utf-8-sig")
    default_match = _DEFAULT_NS_RE.search(text)
    if not default_match:
        return [], [], ["Could not locate defaultTestNamespaces in build.gradle"]
    core = [
        item.strip().replace("${mod_id}", "saodg")
        for item in default_match.group(1).split(",")
        if item.strip()
    ]
    conditional: list[str] = []
    for extra in _DEFAULT_APPEND_RE.findall(text):
        for item in extra.split(","):
            item = item.strip()
            if item:
                conditional.append(item)
    return core, conditional, errors


def parse_ci_namespaces(root: Path) -> tuple[list[str], list[str]]:
    """Return (explicit_ci_namespaces, errors) from .github/workflows/ci.yml."""
    ci_file = root / ".github/workflows/ci.yml"
    if not ci_file.is_file():
        return [], ["Missing .github/workflows/ci.yml"]
    text = ci_file.read_text(encoding="utf-8-sig")
    found: list[str] = []
    for group in _CI_NS_RE.findall(text):
        for item in group.split(","):
            item = item.strip()
            if item:
                found.append(item)
    return found, []


def _duplicates(items: list[str]) -> list[str]:
    seen: set[str] = set()
    dupes: list[str] = []
    for item in items:
        if item in seen and item not in dupes:
            dupes.append(item)
        seen.add(item)
    return sorted(dupes)


def audit(root: Path = ROOT, opt_in_exclusions: dict[str, str] | None = None) -> dict:
    exclusions = OPT_IN_EXCLUSIONS if opt_in_exclusions is None else opt_in_exclusions
    discovered, errors = discover_gametests(root)
    core_list, conditional_list, build_errors = parse_build_gradle_namespaces(root)
    ci_list, ci_errors = parse_ci_namespaces(root)
    errors.extend(build_errors)
    errors.extend(ci_errors)

    for dupe in _duplicates(core_list + conditional_list):
        errors.append(f"Duplicate namespace in build.gradle defaultTestNamespaces: {dupe}")
    for dupe in _duplicates(ci_list):
        errors.append(f"Duplicate namespace in .github/workflows/ci.yml: {dupe}")

    scheduled_core = set(core_list)
    scheduled_ci = scheduled_core | set(ci_list)
    all_configured = scheduled_ci | set(conditional_list)
    discovered_set = set(discovered.keys())
    excluded_set = set(exclusions.keys())

    # Check for silently skipped namespaces
    unscheduled = sorted(discovered_set - scheduled_ci - excluded_set)
    for ns in unscheduled:
        methods = [entry["method"] for entry in discovered[ns]]
        errors.append(f"Unscheduled GameTest namespace {ns} ({len(methods)} methods: {', '.join(methods)})")

    # Check for unknown/phantom namespaces in build.gradle or ci.yml
    for ns in sorted(all_configured - discovered_set):
        errors.append(f"Configured GameTest namespace does not exist in src/gameTest/java: {ns}")

    # Check for stale opt-in exclusions
    for ns in sorted(excluded_set - discovered_set):
        errors.append(f"Stale opt-in exclusion namespace does not exist in src/gameTest/java: {ns}")

    # Check overlap between scheduled and excluded
    for ns in sorted(scheduled_ci & excluded_set):
        errors.append(f"Opt-in excluded namespace should not be in standard CI suites: {ns}")

    # Verify required structure templates exist
    resources_data = root / "src/gameTest/resources/data"
    for ns, tests in sorted(discovered.items()):
        for test in tests:
            template = test["template"]
            if template:
                template_path = resources_data / ns / "structures" / f"{template}.nbt"
                if not template_path.is_file():
                    errors.append(
                        f"Missing GameTest template for {ns}:{test['method']} ({template_path.relative_to(root).as_posix()})"
                    )

    total_methods = sum(len(tests) for tests in discovered.values())
    scheduled_methods = sum(len(discovered[ns]) for ns in discovered_set & scheduled_ci)
    excluded_methods = sum(len(discovered[ns]) for ns in discovered_set & excluded_set)

    return {
        "discovered_namespaces": len(discovered_set),
        "discovered_methods": total_methods,
        "scheduled_namespaces": len(discovered_set & scheduled_ci),
        "scheduled_methods": scheduled_methods,
        "opt_in_excluded_namespaces": sorted(excluded_set),
        "opt_in_excluded_methods": excluded_methods,
        "unscheduled_namespaces": unscheduled,
        "errors": errors,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Exit nonzero on any unscheduled or invalid GameTest namespace")
    parser.add_argument("--output", type=Path, help="Optional JSON report path")
    args = parser.parse_args()
    report = audit(ROOT)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False))
    if args.check and (report["errors"] or report["discovered_namespaces"] == 0):
        parser.exit(1, "GameTest namespace coverage audit failed\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
