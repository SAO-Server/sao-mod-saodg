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
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=4) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
