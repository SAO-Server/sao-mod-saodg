# 副本进食、满饱和度及出生房回拉验证

2026-11-02；0.5.4-neoforge-dev；Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17。

> **已回退（2026-11-10）**：`7d19dc0` 已被撤销，副本不再每刻补满饱食度/饱和度，满饱食进食 Mixin（`DungeonEatingMixin`）、`DungeonNutrition` 与 `saodg_nutrition` GameTest 命名空间一并移除。当前副本内饮食回归原版规则：饥饿值不自动维持，满饱食时 `canEat` 照常返回 false，食物与饮品右键仍放行，朝向受保护方块时保留原版使用回退。下面内容仅作历史记录，不代表当前实现；出生房回拉部分仍然有效。

## 变更

副本有效成员在探索、首领准备/战斗和结算期间，每个服务端玩家刻末恢复饱食度 20、饱和度 20、消耗值 0。原右键白名单误将普通食物一并拒绝，现放行可食用物品及饮品；朝向受保护方块时保留普通食物使用回退。Player.canEat 的副本范围 Mixin 允许满饱食时进食，两端需更新。

食物仍正常消耗和触发既有食物效果，不增加额外固定回血。自然回血遵守 naturalRegeneration；倒地/淘汰/旁观、资产冻结及非有效实例成员不放行。出副本后恢复普通进食规则；没有新增存档或协议字段。

出生房怪物“消失”是已有 EncounterService.inspectRequired 的房间边界回拉：移动同一实体回所属房间的出生点，清除目标和速度，保留血量；不确认死亡，不清房，不发奖。本次未修改这条规则。

## 验证

`gradlew.bat build -x test runGameTestServer -PgameTestNamespaces=saodg_nutrition -PgameTestRunDirectory=run/gameTestNutrition` 成功。

- Java 与 GameTest/packTest 编译、重映射打包成功。
- 1 项组合运行场景通过：实际队伍入场、从低饱食/饱和度按玩家刻恢复、满饱食普通苹果开始使用并完整消费一枚、原版回血、饮品白名单、保护方块 PASS 回退、TNT 仍被拒绝、资产锁拒绝进食、退出后恢复原版满饱食限制。
- 同场景生成真实必杀怪，降低其血量后移入出生房；确认同一实体仍存活、血量不变、已回所属房间，无确认死亡及清房进度。中止后安全回收槽位。
- 嵌入式测试连接不提供真实网络玩家刻，因此夹具显式驱动 ServerPlayer.doTick，以执行真实食物、使用物品及 Forge 玩家刻逻辑。初始夹具的创造模式和缺失玩家刻问题均已修正后重跑。
- `git diff --check` 通过。日志：`logs/nutrition-validation.log`。

此处 build 跳过了 JUnit；本次未跑无过滤全量构建或全 GameTest，不复用旧套件计数。未进行真人双客户端、带 SAO/KubeJS 食物效果的整合包或真实重连验收。出生房解释基于代码和隔离运行验证；若实际出现原房间也无实体或直接清房，需要另查运行日志。

安装包：`build/libs/saodg-0.5.4-neoforge-dev.jar`，SHA-256：`10745F254765BB4EB11657F5600CD3DB2DB7C27E1E7B2CCA777BFFC145747E95`。
