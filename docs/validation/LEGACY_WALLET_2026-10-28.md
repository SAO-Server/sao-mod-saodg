# 原钱包事务与持久数据命名空间

目标为已授权私有副本 `run/pack-acceptance-20261028-081137-fd148a65`，原 `SAO-server-0.7` 目录只读。原钱包源码 SHA-256 为 `56aa8354328d6a87a008b7dcc1f037a7944b826b140f52b0661bcb91c8a3f04a`，不能套用较新整合包的钱包/市场补丁。

## 实现

新增确切旧版补丁 `compat/patches/saodg-wallet-sao-server-0.7.patch` 和清单 profile。`python tools/verify_compat_patches.py <原服务端目录> --profile sao-server-0.7` 只校验散列、精确合并并语法检查，输出到忽略的 build 目录，不安装。原有较新 profile 仍独立验证。

补丁为原钱包提供当前代际事务端口；护甲强化、普通提交、战斗入账、旧币存入、商店、任务发款、任务补领七个写入口先检查资产冻结。普通交易拒绝地牢专属材料，并在库存提交前比较完整绑定材料快照；不迁移余额，也不为旧钱包新增市场状态豁免。

## 实际失败与修复

初次日志 `logs/pack-native-wallet-20261028.log`：端口已登记，但真实回调中的 `player.getUUID()` 不存在。改用原钱包已有的 `player.uuid`，库存写入使用原脚本的 `inventory.setStackInSlot`。修复同步到较新钱包补丁及共享扩展。

随后日志 `logs/pack-native-wallet-fixed-20261028.log`、`pack-native-wallet-baseline-20261028.log`、`pack-native-wallet-extra-20261028.log`：无回执基线检查拒绝，未继续应用。只读记录确认 UUID、库存和原持久字段相同，但回调余额为 0、错误读盘余额为 500。

实际 KubeJS 2001.6.5-build.26 的 `core.mixin.common.EntityMixin` 字节码表明，Rhino 的 `getPersistentData()` 映射到 `kjs$getPersistentData`，另存为玩家文件顶层 `KubeJSPersistentData`；Java/Forge 的同名方法使用 `ForgeData`。因此原脚本钱包保持在 `KubeJSPersistentData.PlayerPersisted.sao_kol_balance`，不应迁移到 ForgeData。旧扩展读错了磁盘路径，且把地牢回执也放进了脚本钱包命名空间。

0.41.7 修正所有钱包扩展的读盘路径。钱包所有者仍负责余额和库存内存应用；`PackWalletTransactionPort` 协调器在同一应用回调返回后、任何保存之前，将原生地牢状态明确写入 `ForgeData.PlayerPersisted.saodg`。脚本不再把地牢状态写进 KubeJSPersistentData。仍使用原钱包保存方法，并由 Java 独立回读同一人物文件确认库存、余额、经验和回执；不以公共保存方法正常返回作为成功证据。

新增 packTest 夹具仅显式 `-Dsaodg.packWalletAcceptance=true` 且目录名精确匹配私有副本、没有真实在线玩家或副本时运行。临时人物通过真实 PlayerList 登录；预留不同值的 Forge 同名字段，避免两个命名空间碰巧相等掩盖错误。夹具直接调用端口，不开放准入、不绕过正式 RewardService 的外部资产门禁；不宣称证明完整世界意图日志或崩溃恢复。

首个命名空间修复包的实际日志 `logs/pack-native-wallet-namespace-fixed-20261028.log` 确认内存/磁盘回调余额均为 500，但应用时又发现 Rhino 无法反射 JDK 17 的非公开 `ImmutableCollections$ListN` 实现。ScriptBridge 在脚本边界传入独立的公开 ArrayList，不改变规则层不可变快照和事务后的资产校验。该失败保留，不作为成功事务证据。

## 验证状态

两个 profile 的源散列、精确补丁及合并后语法检查通过；Node 夹具确认七个冻结入口、缺少材料策略拒绝、材料交易与快照保护和登记元数据。新增 packTest 编译通过。0.41.7 完整回归和实际钱包事务复测待执行，所有失败 JSON/日志保留；正式开本与奖励保持关闭，市场仍为 UNKNOWN，任务事实桥仍关闭。
