# 领奖计划执行前复检

0.41.8-dev 修复 NativeRewardTransactionPort 的两处执行前缺口，共用该协调器的钱包端口同样适用：

- 原来 prepare 检查容器/光标，Plan.apply 只重查物品使用。现在 apply 也要求当前为自身库存菜单、光标为空；拒绝时不改动光标物品，不扣/发任何资产。
- 原来提交前只比较库存、成长和额外钱包的经济指纹，以及本操作回执是否缺失。另一笔零物品/零经验/零货币事务可以在经济状态不变时增加回执；旧计划会用旧 afterDungeon 覆盖它。现在还要求完整当前地牢子树与 prepare 时快照一致，任何其他回执或地牢状态变化都返回 conflict，保留新状态。

新增隔离命名空间 saodg_reward_boundary 的 RewardBoundaryGameTest，使用真实 ServerPlayer、库存菜单、ChestMenu、光标栈和物品使用状态，不使用正式账号或存档。测试以已初始化 0 经验/1 级基线构造两笔经济状态相同的计划，证明第二笔不擦除第一笔回执；也验证关闭短暂交互后未过期计划可以正常提交。保存适配器会在意外访问时直接抛错，因此拒绝阶段不能保存/读盘。

实际执行：

```powershell
.\gradlew.bat runGameTestServer -PgameTestNamespaces=saodg_reward_boundary -PgameTestRunDirectory=run/gameTestServer-reward-boundary-20261028 --offline --console=plain
```

日志 `logs/reward-boundary-targeted-20261028.log`：实际只注册并运行 1 项必需测试，全部通过，正常退出 0，53 秒。没有重跑其余 43 项，也没有运行整合包或重新部署产物。默认未传 namespace 时会同时包含原 saodg 和新奖励边界命名空间，保证后续全量回归不会漏掉它；本轮不声称默认完整套件已重新通过。

未改变回执/存档格式或内容版本。实际网络并发、跨模组钱包保存失败与完整崩溃矩阵仍需相应验收；正式入场和奖励继续关闭。
