"""Write unapplied, source-pinned patches. Never modify the supplied pack directory."""
from __future__ import annotations

import argparse
import difflib
import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PATCHES = ROOT / "compat" / "patches"


def patch(path: str, before: str, after: str) -> str:
    return "".join(difflib.unified_diff(before.splitlines(keepends=True), after.splitlines(keepends=True),
                                        fromfile=f"a/{path}", tofile=f"b/{path}"))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pack", type=Path, help="read-only source pack directory")
    args = parser.parse_args()
    relative = "kubejs/server_scripts/sao_wallet.js"
    source = args.pack.resolve() / relative
    original_bytes = source.read_bytes()
    original = original_bytes.decode("utf-8").replace("\r\n", "\n")
    if not original.endswith("\n"):
        original += "\n"
    after = original
    reject = "  if(global.saoDungeonAssetFrozen && global.saoDungeonAssetFrozen(player))throw Error('资产保存待确认，操作保持待处理');\n"
    # Reject before callers set claim/daily metadata; the shared commit guard is defense in depth.
    for signature in (
        "function saoWalletArmorTransact(player,rule) {",
        "function saoWalletCommit(player, slots, balance) {",
        "function saoWalletBuyback(player,id){",
        "global.saoWalletCreditCombat = function(player, amount) {",
        "function saoWalletDeposit(player, notify) {",
        "function saoWalletTransact(player, rule) {",
        "function saoWalletGrant(player, amount, receiptId, claimTime) {",
        "function saoWalletRecover(player) {",
    ):
        if original.count(signature) != 1:
            raise ValueError(f"unsupported source wallet; inspect changed signature: {signature}")
        after = after.replace(signature + "\n", signature + "\n" + reject, 1)
    (PATCHES / "saodg-wallet-freeze.patch").write_text(patch(relative, original, after), encoding="utf-8", newline="\n")
    extension = (PATCHES / "sao_wallet_dungeon_extension.js.inc").read_text(encoding="utf-8")
    (PATCHES / "saodg-wallet-transaction.patch").write_text(patch(relative, original, original + "\n" + extension), encoding="utf-8", newline="\n")
    manifest_path = PATCHES / "SOURCE_MANIFEST.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    source_hash = hashlib.sha256(original_bytes).hexdigest()
    for entry in manifest["files"]:
        if entry["file"] == relative:
            entry["sha256"] = source_hash
            entry["purpose"] = "Reject all wallet-owned commits, shops, armor, buyback, combat credit, deposits, grants and recovery while dungeon assets are frozen."
    manifest["wallet_transaction_extension"] = {
        "file": relative, "source_sha256": source_hash, "patch": "saodg-wallet-transaction.patch", "applied": False,
        "purpose": "Wallet owner supplies balance, one player-asset application and save callbacks; SAODG verifies the whole player-file receipt."
    }
    history_path = "kubejs/server_scripts/sao_quest_kill_history.js"
    history_bytes = (args.pack.resolve() / history_path).read_bytes()
    history = history_bytes.decode("utf-8").replace("\r\n", "\n")
    helper = """var saoHistoryDungeonApi = null
try { saoHistoryDungeonApi = Java.loadClass('cn.saodg.api.SaodgApi'); saoHistoryDungeonApi.countsForLegacyKills(null) }
catch (ignored) { saoHistoryDungeonApi = null }
function saoHistoryLegacyKillAllowed(victim) {
  if (!saoHistoryDungeonApi || !victim) return true
  try { return Boolean(saoHistoryDungeonApi.countsForLegacyKills(victim)) } catch (ignored) {}
  try { return Boolean(saoHistoryDungeonApi.countsForLegacyKills(victim.getMinecraftEntity())) }
  catch (err) { saoHistoryError(err); return false }
}
"""
    signature = "global.saoQuestRecordKill = function(player, victim, companion, statBefore) {\n"
    event_line = "    var player = event.source.actual || event.source.immediate, victim = event.entity\n"
    if history.count(signature) != 1 or history.count(event_line) != 1:
        raise ValueError("unsupported kill history source; inspect current entry points")
    helper_anchor = "var saoHistoryFile = "
    if history.count(helper_anchor) != 1:
        raise ValueError("unsupported kill history helper anchor")
    patched_history = history.replace(helper_anchor, helper + helper_anchor, 1)
    patched_history = patched_history.replace(signature, signature + "  if (!saoHistoryLegacyKillAllowed(victim)) return\n", 1)
    patched_history = patched_history.replace(event_line, event_line + "    if (!saoHistoryLegacyKillAllowed(victim)) return\n", 1)
    (PATCHES / "saodg-quest-kill-history.patch").write_text(patch(history_path, history, patched_history), encoding="utf-8", newline="\n")
    manifest["files"] = [entry for entry in manifest["files"] if entry["file"] != history_path]
    manifest["files"].append({"file": history_path, "sha256": hashlib.sha256(history_bytes).hexdigest(),
                              "purpose": "Apply the run-frozen legacy kill policy before scheduling/history credit; retain original stats migration and reward claims."})
    manifest["legacy_kill_history_patch"] = {"patch": "saodg-quest-kill-history.patch", "applied": False,
                                           "purpose": "No writes to the source pack. Pair with the core statistics and optional FTB KillTask guards."}
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=4) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
