# 服务端配置与管理员界面

当前工作区 `0.5.4-neoforge-dev`，Minecraft 1.20.1 / NeoForge 47.1.106 / Java17，协议29，69项服务端管理配置。生成相关的新键和超时语义见[当前生成说明](../gameplay/DIFFICULTY_AND_PREPARATION.md#分批生成优化2026-11-03当前第五步)。下文早期配置表只覆盖当时项目；[迁移验证](../validation/releases/NEOFORGE_MIGRATION_2026-10-31.md)。客户端与服务端需要同时更新；历史 Forge 发布标签不变。

## 打开与保存

### 誓约剧情与旧装备开放层数（2026-11-17，Agent 辅助生成）

整合包的 `sao_story_progression.js` 由 ViScriptQuests 的连续真实通关状态派生
`sao_oath_open_floor_v1:2` 至 `:11` 玩家标签；第一层以 `F1-M3-06` 完成为准，随后逐层核对。
`StoryFloorAccess` / `SaoStoryFloorAccessMixin` 在旧 `WeaponAccess.unlocked(Player)` 返回处合并读取，
保留更高的合法旧准入值。不修改 FTB 完成、任务目标、领奖或钱包记录；重复、非法标签不抬高准入。

Java 桥需更新 SAODG JAR 并重启，脚本独自重载不构成安装。兼容插件只允许已核对的
`WeaponAccess.class` SHA-256：旧 Forge `00592ad7fdcb2396add188db54bd5b77f92e304d4847571a7fb0e10d9b76b815`，
现服 NeoForge `22b42251fd82cd527d6b9705ff829839d87f5d472325714f2632e42ece1123c1`；
两个版本的 `unlocked(Player)` 均按旧 FTB 通关记录计算整数开放层数，追加的 RETURN 钩子不改写该流程。
二进制变动后须重新验证，不自动沿用旧指纹。Mixin 诊断在实际调用后记录 `HOOKS_OBSERVED`。
本项已通过 `mise run test:story-access` 的三项聚焦测试（包括实际参考 JAR 边界）和 `jar/reobfJar`，
不是全量测试或正式整合包联测结果。可选 `SAODG_GAMEPLAY_REFERENCE_JAR` 指向本机已安装兼容 JAR；
不设置时二进制测试跳过，逻辑测试仍运行，JAR 不进入仓库。真实客户端/服务器替换仍需单独验收。

### 管理员配置界面

- OP等级至少2：输入 `/saodg admin config`，或从副本菜单右上角进入「服务器配置」。普通玩家没有管理入口，伪造网络请求仍由服务器拒绝。
- 六类配置支持滚轮浏览。悬停标签或输入框查看含义、范围、默认值和生效时机。编辑暂存，切换分类、滚动和缩放会保留修改。
- 「默认」只重置单项，「本分类默认值」只重置当前分类；仍需点击「保存修改」才提交。无效输入标红并禁用保存。
- 保存整批校验；一项越界、未知或受限就整批拒绝。其他管理员或文件更新导致快照过期时，必须重新加载后核对。关闭或重新加载时有暂存修改，需要再点一次确认放弃。
- 保存位置为当前世界 `<存档>/serverconfig/saodg-server.toml`。不写入客户端本地配置，不自动修改 `defaultconfigs/`。已有存档显式配置值保留，缺少的新键由加载器补齐；新版默认值以源码为准。

停服或退出单人存档后，可以直接编辑该文件的 `[dungeon]` 节。修改已有键，保存并重新启动世界。

```toml
[dungeon]
maxConcurrentRuns = 2
adminWatchEnabled = true
backgroundPregeneration = true
```

并发上限为 1～4 局。开启后台预生成时，备用局会预留维度和槽位。将 `backgroundPregeneration` 设为 `false`，可让地牢仅在玩家开局时生成。已有存档的共享地牢会完成原有回收流程，新局使用递增编号的 `saodg:dungeon1`、`saodg:dungeon2` 等临时维度。

开发版的槽位池按需从 4 个扩展到 10000 个。分配器优先复用已确认清空的槽位，保留旧档中待回收和隔离的记录。后台生成备用局时，给玩家保留两倍并发上限的空位，供开局及异常后重新组队使用。默认并发为 2，剩余 4 个空位时停止新增备用局。槽位上限不代表服务器能同时运行同等数量的维度。

新局结束后，服务端核对玩家回程和资产，卸载并删除该局专属维度。旧局可能共用 `saodg:dungeon`，删除目录不会清除 `state.nbt` 中的隔离记录。遇到 `cleanup_unrecognized_asset` 时，按局 ID 查找日志中的 `ForeignContentException`，先核实并处理遗留资产，再按局重试清理。升级前停服并完整备份世界，扩容后回退旧版需恢复同一批备份。

## 旁观活动地牢

- OP 等级至少 2，从游戏内执行 `/saodg admin watch <在线玩家>`，传到目标附近并切换为旁观模式。
- 执行 `/saodg admin unwatch`，或等待该局结束，自动恢复观战前位置和游戏模式。离线旁观者下次上线时返程。
- `/saodg admin member <在线玩家>` 显示实例 UUID、当前阶段和维度。回收遇到待归还资产或存储错误时，该局保留以供恢复。

控制台省略斜线，使用 `list` / `set`，与GUI共享权限、校验和保存规则：

```text
/saodg admin config list
/saodg admin config set dungeon.blockChangesPerTick 4096
/saodg admin config set rewards.mathBonusXp 45
/saodg admin config set safeReturn.hubDimension minecraft:overworld
```

## 生效规则

- **立即生效**：生成/回收预算、自动同步间隔、部分交互和提示设置。
- **空闲时可保存**：必须没有组队大厅、运行/待回收实例或建筑预览。每局人数和并发实例硬上限均为 4。
- **仅新开局生效**：奖励开关、材料档案和旧击杀任务策略沿用既有开局快照；五项经验参数新增持久化快照，不重算已开的局或已生成奖励。
- **下一次结算场景生效**：已有结算期限不变。
- **新生成实体生效**：星标怪生成时记录发光期限，已有实体不重算。

20游戏刻约1秒。公共回城维度必须已加载且不能为副本维度；返还时仍检查安全地板与空间。不修改既有资产、实例隔离、准入验证或钱包所有权；不自动启用开本/奖励设置。原生SAO经验、物品掉落表、房间池仍由既有适配和数据包管理。

## 配置清单（早期部分字段）

本表不是69项的完整导出；当前键、范围和生效时机以 [SaodgConfig](../../src/main/java/cn/saodg/platform/forge/SaodgConfig.java) 和 [AdminConfigCatalog](../../src/main/java/cn/saodg/platform/forge/AdminConfigCatalog.java) 为准。后台开关、三份缓存、3/1 ms耗时预算和无进展超时语义见[当前生成说明](../gameplay/DIFFICULTY_AND_PREPARATION.md)。

### 实例运行

| 配置键 | 名称 | 默认值 | 范围 | 生效时机 |
| --- | --- | --- | --- | --- |
| `dungeon.unrestrictedDevelopmentEntry` | 放宽开发准入 | `true` | 开 / 关 | 服务器空闲时可保存 |
| `dungeon.enableDevelopmentRuns` | 独立开发入口 | `false` | 开 / 关 | 服务器空闲时可保存 |
| `dungeon.maxPlayers` | 每局人数上限 | `4` | 1 ～ 4 | 服务器空闲时可保存 |
| `dungeon.maxConcurrentRuns` | 并发实例上限 | `2` | 1 ～ 4 | 服务器空闲时可保存 |
| `dungeon.adminWatchEnabled` | 允许管理员开始旁观 | `true` | 开 / 关 | 对新发起的旁观立即生效 |
| `dungeon.lobbyTimeoutTicks` | 组队大厅有效期（刻） | `2400` | 20 ～ 72000 | 服务器空闲时可保存 |
| `dungeon.reconnectWindowTicks` | 断线重连窗口（刻） | `2400` | 20 ～ 72000 | 服务器空闲时可保存 |
| `dungeon.settlementStayTicks` | 通关结算停留（刻） | `2400` | 20 ～ 72000 | 下一次结算场景生效 |
| `dungeon.developmentVanillaEnemies` | 开发原版怪物池 | `true` | 开 / 关 | 服务器空闲时可保存 |
| `dungeon.customEncounterSkills` | 自制敌人技能 | `false` | 开 / 关 | 服务器空闲时可保存 |
| `dungeon.nativeEncounterMobs` | SAO / 灾变原生阵容 | `true` | 开 / 关 | 服务器空闲时可保存 |

### 生成性能

| 配置键 | 名称 | 默认值 | 范围 | 生效时机 |
| --- | --- | --- | --- | --- |
| `dungeon.generationTimeoutTicks` | 生成超时基线（刻） | `600` | 20 ～ 72000 | 服务器空闲时可保存 |
| `dungeon.blockChangesPerTick` | 生成方块预算 / 刻 | `2048` | 128 ～ 8192 | 立即生效 |
| `dungeon.cleanupBlockChangesPerTick` | 回收方块预算 / 刻 | `0` | 0 ～ 8192 | 立即生效 |
| `presentation.uiSyncIntervalTicks` | 界面同步间隔（刻） | `10` | 2 ～ 100 | 立即生效 |

### 交互提示

| 配置键 | 名称 | 默认值 | 范围 | 生效时机 |
| --- | --- | --- | --- | --- |
| `presentation.roomDiscoveryMessages` | 发现房间聊天提示 | `true` | 开 / 关 | 立即生效 |
| `presentation.enemyGlowDelayTicks` | 星标怪发光延迟（刻） | `200` | 0 ～ 2400 | 新生成实体生效 |
| `interaction.keyAutoPickupTicks` | 钥匙自动收取延迟（刻） | `100` | 0 ～ 1200 | 立即生效 |
| `interaction.keyPickupRadius` | 钥匙靠近收取距离（格） | `2.0` | .5 ～ 6 | 立即生效 |
| `interaction.mathTalkCooldownTicks` | 答题对话间隔（刻） | `5` | 1 ～ 100 | 立即生效 |
| `interaction.mathInteractionDistance` | 答题交互距离（格） | `6.0` | 2 ～ 8 | 立即生效 |
| `presentation.waypointDurationTicks` | 寻路提示持续时间（刻） | `100` | 20 ～ 1200 | 立即生效 |

### 奖励经验

| 配置键 | 名称 | 默认值 | 范围 | 生效时机 |
| --- | --- | --- | --- | --- |
| `dungeon.enableDevelopmentRewards` | 开发通关奖励 | `false` | 开 / 关 | 仅新开局生效 |
| `dungeon.developmentMaterialRewards` | 开发材料奖励档案 | `false` | 开 / 关 | 仅新开局生效 |
| `rewards.trialMaximumXp` | 试炼基础经验上限 | `120` | 0 ～ 100000 | 仅新开局生效 |
| `rewards.standardMaximumXp` | 标准基础经验上限 | `240` | 0 ～ 100000 | 仅新开局生效 |
| `rewards.eliteMaximumXp` | 精英基础经验上限 | `420` | 0 ～ 100000 | 仅新开局生效 |
| `rewards.circuitBonusXp` | 继电机追加通关经验 | `60` | 0 ～ 100000 | 仅新开局生效 |
| `rewards.mathBonusXp` | 数学额外题经验 / 题 | `30` | 0 ～ 100000 | 仅新开局生效 |

### 安全回城

| 配置键 | 名称 | 默认值 | 范围 | 生效时机 |
| --- | --- | --- | --- | --- |
| `safeReturn.hubEnabled` | 公共回城点后备 | `false` | 开 / 关 | 服务器空闲时可保存 |
| `safeReturn.hubDimension` | 公共回城维度 | `minecraft:overworld` | 已加载的非副本维度 ID | 服务器空闲时可保存 |
| `safeReturn.hubX` | 公共回城 X | `0.5` | -29999900 ～ 29999900 | 服务器空闲时可保存 |
| `safeReturn.hubY` | 公共回城 Y | `64.0` | -2048 ～ 2048 | 服务器空闲时可保存 |
| `safeReturn.hubZ` | 公共回城 Z | `0.5` | -29999900 ～ 29999900 | 服务器空闲时可保存 |

### 兼容接入

| 配置键 | 名称 | 默认值 | 范围 | 生效时机 |
| --- | --- | --- | --- | --- |
| `dungeon.preset` | 运行预设 | `STANDALONE` | 独立运行 / SAO 整合服 | 服务器空闲时可保存 |
| `dungeon.allowLegacyKillObjectives` | 旧版击杀任务计数 | `false` | 开 / 关 | 仅新开局生效 |
| `integration.requireExternalAssetFenceWithKubeJs` | 外部资产归属检查 | `true` | 开 / 关 | 服务器空闲时可保存 |

## 存档与验证

新增可选运行记录 `reward_tuning`，格式版本1，保存三档基础副本经验上限和两种追加经验。旧记录缺省时使用历史120/240/420与60/30。默认奖励指纹保持兼容，自定义参数进入结算指纹，改变参数重放会被拒绝。进程重启继续中止未完成副本，不新增战斗恢复，不保证降级读写。

实际验证和界面截图入口见[本轮记录](../validation/operations/ADMIN_CONFIGURATION_2026-10-31.md)。独立运行测试和预览不代表真人联机、完整整合包或生产经济验收。
