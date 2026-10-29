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


def replace_once(source: str, anchor: str, replacement: str) -> str:
    if source.count(anchor) != 1:
        raise ValueError(f"unsupported source; inspect changed anchor: {anchor!r}")
    return source.replace(anchor, replacement, 1)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pack", type=Path, help="read-only source pack directory")
    args = parser.parse_args()
    outputs = {}
    relative = "kubejs/server_scripts/sao_wallet.js"
    source = args.pack.resolve() / relative
    original_bytes = source.read_bytes()
    original = original_bytes.decode("utf-8").replace("\r\n", "\n")
    if "function saoWalletDungeonMaterials()" in original or "saoWalletDungeonAccessRegistration" in original:
        raise ValueError("The source wallet already has SAODG integration; use a pristine pinned baseline, never stack generated patches")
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
    outputs["saodg-wallet-freeze.patch"] = patch(relative, original, after)
    extension = (PATCHES / "sao_wallet_dungeon_extension.js.inc").read_text(encoding="utf-8")
    outputs["saodg-wallet-transaction.patch"] = patch(relative, original, original + "\n" + extension)
    material_helper = """function saoWalletDungeonMaterials() {
  var policy=global.saoDungeonMaterials;
  if(!policy||policy.schema!==1)throw Error('saodg.material.policy_missing');
  return policy;
}
function saoWalletDungeonRule(rule) {
  var policy=saoWalletDungeonMaterials();
  (rule.inputs||[]).concat(rule.outputs||[]).forEach(function(item){
    policy.assertTradeId(item.id);
  });
  policy.assertTradeId(rule.armor);
}
"""
    integrated_wallet = replace_once(after, "function saoWalletMatches(stack, input) {\n",
        material_helper + "function saoWalletMatches(stack, input) {\n  if(saoWalletDungeonMaterials().restricted(stack))return false;\n")
    integrated_wallet = replace_once(integrated_wallet, "function saoWalletCoin(stack) {\n",
        "function saoWalletCoin(stack) {\n  if(saoWalletDungeonMaterials().restricted(stack))return 0;\n")
    for signature in ("function saoWalletArmorTransact(player,rule) {", "function saoWalletTransact(player, rule) {"):
        integrated_wallet = replace_once(integrated_wallet, signature + "\n" + reject,
            signature + "\n" + reject + "  saoWalletDungeonRule(rule);\n")
    integrated_wallet = replace_once(integrated_wallet, "function saoWalletCommit(player, slots, balance) {\n" + reject,
        "function saoWalletCommit(player, slots, balance) {\n" + reject +
        "  if(slots)saoWalletDungeonMaterials().assertPreserved(global.saoAssets.snapshot(player),slots);\n")
    integrated_wallet = replace_once(integrated_wallet, "    if(!entry)throw Error('回购记录已失效');\n",
        "    if(!entry)throw Error('回购记录已失效');\n    entry.stacks.forEach(saoWalletDungeonMaterials().assertOrdinarySerialized);\n")
    # Cover the shared/armor boundaries; other source entrypoints already check the market before committing metadata.
    for signature in (
        "function saoWalletArmorTransact(player,rule) {", "function saoWalletCommit(player, slots, balance) {",
    ):
        integrated_wallet = replace_once(integrated_wallet, signature + "\n" + reject,
            signature + "\n" + reject + "  saoWalletMarketReady();\n")
    # One patch from the original replaces both older wallet patches. Never apply all three.
    outputs["saodg-wallet-integrated.patch"] = patch(relative, original, integrated_wallet + "\n" + extension)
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
    outputs["saodg-quest-kill-history.patch"] = patch(history_path, history, patched_history)
    manifest["files"] = [entry for entry in manifest["files"] if entry["file"] != history_path]
    manifest["files"].append({"file": history_path, "sha256": hashlib.sha256(history_bytes).hexdigest(),
                              "purpose": "Apply the run-frozen legacy kill policy before scheduling/history credit; retain original stats migration and reward claims."})
    manifest["legacy_kill_history_patch"] = {"patch": "saodg-quest-kill-history.patch", "applied": False,
                                           "purpose": "No writes to the source pack. Pair with the core statistics and optional FTB KillTask guards."}
    material_sources = []
    for filename in ("sao_assets.js", "sao_ui_data.js", "sao_commerce.js"):
        source_relative = "kubejs/server_scripts/" + filename
        raw = (args.pack.resolve() / source_relative).read_bytes()
        before = raw.decode("utf-8").replace("\r\n", "\n")
        changed = before
        if filename == "sao_assets.js":
            helper = """  function dungeonMaterials() {
    var policy = global.saoDungeonMaterials;
    if (!policy || policy.schema !== 1) throw Error('saodg.material.policy_missing');
    return policy;
  }
"""
            changed = replace_once(changed, "  function pack(stack)", helper + "  function pack(stack)")
            changed = replace_once(changed, "  function take(slots, template, amount) {\n",
                "  function take(slots, template, amount) {\n    dungeonMaterials().assertOrdinary(template);\n")
            changed = replace_once(changed, "  function add(slots, serialized) {\n",
                "  function add(slots, serialized) {\n    dungeonMaterials().assertOrdinarySerialized(serialized);\n")
            changed = replace_once(changed, "    if (slots.length !== 36) throw Error('背包快照无效');\n",
                "    if (slots.length !== 36) throw Error('背包快照无效');\n    dungeonMaterials().assertPreserved(snapshot(player), slots);\n")
            changed = replace_once(changed, "      if (stack.isEmpty()) return;\n",
                "      if (stack.isEmpty() || dungeonMaterials().restricted(stack)) return;\n")
        elif filename == "sao_ui_data.js":
            changed = replace_once(changed, "var RECEIPT = 'sao_market_receipt_v2', busy = false, ticks = 0;",
                "var RECEIPT = 'sao_market_receipt_v2', busy = false, building = false, ticks = 0;")
            helper = """  function dungeonMaterials() {
    var policy = global.saoDungeonMaterials;
    if (!policy || policy.schema !== 1) throw Error('saodg.material.policy_missing');
    return policy;
  }
  function dungeonAssetReady(player) {
    if (typeof global.saoDungeonAssetFrozen !== 'function') dungeonMaterials().fail('saodg.material.bridge_missing');
    if (global.saoDungeonAssetFrozen(player)) dungeonMaterials().fail('saodg.material.assets_frozen');
  }
"""
            changed = replace_once(changed, "  function validate(a)", helper + "  function validate(a)")
            changed = replace_once(changed, "    var s = load(), tx = s.transaction; if (!tx) return;\n",
                "    var s = load(), tx = s.transaction; if (!tx) return;\n    dungeonMaterials().assertMarketPreserved(s, tx.next);\n")
            changed = replace_once(changed, "        var pd = data(p);\n", "        dungeonAssetReady(p);\n        var pd = data(p);\n")
            changed = replace_once(changed, "    var next = { orders: clone(s.orders), pending: clone(s.pending) };\n",
                "    var baselines = accounts.map(function (a) { return { balance: a.balance, slots: a.slots.map(global.saoAssets.pack) }; });\n" +
                "    var next = { orders: clone(s.orders), pending: clone(s.pending) };\n")
            changed = replace_once(changed, "  function transact(players, mutate) {\n",
                "  function transact(players, mutate) {\n    if (building) dungeonMaterials().fail('saodg.external_assets.pending');\n" +
                "    building = true;\n    try {\n    players.forEach(dungeonAssetReady);\n")
            changed = replace_once(changed, "    mutate(next, accounts); accounts.forEach(validate);\n",
                "    mutate(next, accounts); accounts.forEach(validate);\n" +
                "    dungeonMaterials().assertMarketPreserved(s, next);\n" +
                "    accounts.forEach(function (a, i) {\n      dungeonAssetReady(players[i]);\n" +
                "      if (Number(data(players[i]).getInt('sao_kol_balance')) !== baselines[i].balance ||\n" +
                "          canonical(global.saoAssets.snapshot(players[i]).map(global.saoAssets.pack)) !== canonical(baselines[i].slots)) dungeonMaterials().fail('saodg.external_assets.changed');\n" +
                "      dungeonMaterials().assertPreserved(global.saoAssets.snapshot(players[i]), a.slots);\n    });\n")
            changed = replace_once(changed, "    if (load().transaction) throw Error('结算已记录，等待保存恢复，请勿重复操作');\n  }\n",
                "    if (load().transaction) throw Error('结算已记录，等待保存恢复，请勿重复操作');\n    } finally { building = false; }\n  }\n")
            fence = (PATCHES / "sao_market_asset_fence.js.inc").read_text(encoding="utf-8")
            changed = replace_once(changed, "  global.saoMarket = {\n", fence + "  global.saoMarket = {\n")
            changed = replace_once(changed, "    transact: transact, pending: pending, recover: recover,\n",
                "    transact: transact, pending: pending, recover: recover, assetFenceStatus: assetFenceStatus,\n")
            changed = replace_once(changed, "recovering: !!s.transaction", "recovering: building || busy || !!s.transaction")
        else:
            changed = replace_once(changed, "  function ordinary(stack) { return assets().same(stack, Item.of(String(stack.id))); }\n",
                "  function ordinary(stack) { return !global.saoDungeonMaterials.restricted(stack) && assets().same(stack, Item.of(String(stack.id))); }\n")
            changed = replace_once(changed, "  function product(id) { if (!products[id])",
                "  function product(id) { global.saoDungeonMaterials.assertTradeId(id); if (!products[id])")
            changed = replace_once(changed, "    if (item.isEmpty()) throw Error('不能拍卖空物品');\n",
                "    if (item.isEmpty()) throw Error('不能拍卖空物品');\n    global.saoDungeonMaterials.assertOrdinary(item);\n")
            changed = replace_once(changed, "      if (!o.channel || !o.expires || o.expires > now) return;\n",
                "      if (!o.channel || !o.expires || o.expires > now) return;\n" +
                "      if (global.saoDungeonMaterials.restrictedOrder(o)) return; // Preserve anomalous escrow; settle other orders normally.\n")
        patch_name = "saodg-" + filename.removeprefix("sao_").removesuffix(".js").replace("_", "-") + "-materials.patch"
        outputs[patch_name] = patch(source_relative, before, changed)
        material_sources.append({"file": source_relative, "sha256": hashlib.sha256(raw).hexdigest(), "patch": patch_name})
    manifest["material_trade_patches"] = {
        "applied": False, "runtime_verified": False, "policy": "kubejs/server_scripts/sao_dungeon_materials.js",
        "wallet_patch": "saodg-wallet-integrated.patch", "wallet_source_sha256": source_hash,
        "replaces_wallet_patches": ["saodg-wallet-freeze.patch", "saodg-wallet-transaction.patch"],
        "sources": material_sources,
        "purpose": "Keep bound materials unchanged in ordinary wallet/market inventories; reject sale, trade, buyback, AH/BZ and protected escrow mutations before intent. Preserve anomalous records; no deployment or runtime certification."
    }
    manifest["external_asset_fence"] = {
        "applied": False, "runtime_verified": False,
        "script": "kubejs/server_scripts/sao_dungeon_asset_fence.js", "config": "kubejs/config/sao_dungeon_asset_fence.json",
        "source_fragment": "sao_market_asset_fence.js.inc", "market_patch": "saodg-ui-data-materials.patch",
        "wallet_patch": "saodg-wallet-integrated.patch",
        "purpose": "Read-only same-epoch fence for dungeon rewards, item returns and native XP. Require matching readable market replicas and no participant intent; block transient market/wallet writers. No repair, acknowledgement, fallback to older data or deployment."
    }
    # Finish all source matching before writing any generated files. The supplied pack remains read-only.
    for name, content in outputs.items():
        (PATCHES / name).write_text(content, encoding="utf-8", newline="\n")
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=4) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
