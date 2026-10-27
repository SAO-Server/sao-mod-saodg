# 待安装兼容材料

源码版本 `0.12.0-dev`，2026-10-28。此目录没有部署到既有整合包，也未进行构建或运行验收。
正式 `SAO_SERVER` 开本仍阻断，所有新增配置默认关闭。不要把这些文件的存在当作能力认证。

## 文件与目标

| 本工程材料 | 测试服接入目标与职责 |
| --- | --- |
| `kubejs/server_scripts/sao_dungeon_bridge.js` | 同名服务端脚本；受管实体、资产锁与当前注册代际装配 |
| `kubejs/server_scripts/sao_dungeon_admission.js` | 同名服务端脚本；实际等级/地牢/难度和可选任务条件 |
| `kubejs/server_scripts/sao_dungeon_wallet.js` | 同名服务端脚本；钱包所有者回调与事务端口装配 |
| `kubejs/server_scripts/sao_dungeon_quests.js` | 同名服务端脚本；FTB 事实接收器与前置条件装配 |
| `kubejs/config/sao_dungeon.json` | 同路径；默认关闭，最低 SAO 等级必须来自实际开放方案 |
| `kubejs/config/sao_dungeon_quests.json` | 同路径；默认关闭，只引用本工程新增任务 |
| `config/ftbquests/quests/chapters/saodg_dungeons.snbt` | 同路径新增章节；无物品、珂尔或经验奖励 |
| `FTB_CONTENT_IDS.json` | 本工程新增 chapter/quest/task ID 清单；保持稳定，不用现有 ID 替换 |
| `patches/saodg-managed-entities.patch` | 合并到四个旧脚本；受管地牢怪跳过重复调血/狂暴/额外收益 |
| `patches/saodg-wallet-freeze.patch` | 合并到钱包所有者脚本；保存待确认时阻止其他钱包写入 |
| `patches/saodg-wallet-transaction.patch` | 合并到同一钱包脚本；新增由钱包所有者负责的事务参与者 |
| `patches/sao_wallet_dungeon_extension.js.inc` | 上一补丁的源码；须处于钱包模块作用域内，不能另存独立脚本 |
| `patches/SOURCE_MANIFEST.json` | 补丁所针对的源文件散列与 `applied=false` 状态 |

两个钱包补丁基于同一原始文件，接入时合并两组修改并保留既有商城、主线奖励和钱包字段。
不要用本工程片段覆盖整份钱包模块。旧文件已经变化时先人工对照差异，不能忽略源版本硬套补丁。
`python tools/generate_compat_patches.py <源整合包目录>` 只在本工程重新生成两份钱包补丁与来源信息，
不会修改传入的源目录，也不启动游戏或执行验证。

## 注册与保存

钱包扩展在本轮脚本代际注册余额读取、额度、资产应用、存档余额读取和保存回调。
Java 端预检完整物品/成长/余额方案，世界意图落盘后再调用所有者，回读玩家文件确认物品、成长、余额和同一操作回执。
没有以旧 `saoWalletTransact` 或 NPC 领取标记冒充地牢回执；所有余额仍由旧钱包持有。
未确认保存期间不回滚、不重发，原生资产入口和旧钱包入口需共同遵守资产锁。
市场及其他直接写入背包/余额的脚本仍需继续接入，当前补丁不宣称覆盖它们。

原生救援钩子位于模组源码的可选 Mixin 中，散列与来源记录在 `SOURCE_MANIFEST.json` 的 `native_hooks`。
它只作用于匹配的 r234 类文件，保留原生救援计时/状态与收益，在真实成功分支后等待存活确认。
不同二进制、缺依赖、开发重映射资源或钩子未观察到时不声明可用；详见[集成实现说明](../docs/INTEGRATION_IMPLEMENTATION.md)。
新增 `global.saoDungeonCanSupport` 只提供隔离过滤，其他原生技能不会自动因此得到补丁。

持久宠物租约由模组源码适配 `PetLedger`，保留原生台账/Owner/成长，台账保存回读成功前保留本局租约与资产锁。
原生宠物菜单的资产守卫也使用限定 r234 二进制的可选 Mixin；它不封锁原生死亡存储/自动恢复。
临时灵宠使用独立出生调用、nonce 与原生结束记录，不能因一个 Owner 标签就获准；既有坐骑和未知第三方宠物仍不自动接管。
`SaoMount`、`SpiritPets` 和 `PetSkills` 也限定已读取的 r234 类散列，新增出生、到期和逐目标效果过滤均尚未运行验收。

基础剑技与 TACZ 1.1.8-hotfix 的可选钩子也已写入源码。枪械连发/换弹/拉栓来源、Lua 回调/NBT 写入和弹丸/爆炸限制见[实现说明](../docs/INTEGRATION_IMPLEMENTATION.md)；全部未构建/运行，不是已安装兼容包。第三方直接 Java 资产写入与枪包重载仍待审计，本机 20 份数据端 Lua 的哈希仅记录于[来源清单](tacz/SOURCE_SCRIPT_MANIFEST.json)。
`global.saoDungeonCanCast` / `global.saoDungeonCanHarm` 提供给其他脚本接入。职业/呼吸法新增实际效果与位移钩子、持续施法/火球/图腾来源绑定；其余剑技、目标枪械及市场直接写入仍需后续处理。
原版投射物新增真实 setOwner 来源、对象/nonce 和命中/拾取隔离；可回收原物品新增独立托管、发射扣除凭证与固定回执归还。
这些路径未构建/运行验收，不应据此宣布资产恢复通过；未知数据和旧扣除凭证缺失仍保留实体。

四项 FTB 目标只能由合格的服务端通关事实推进。同队同局合并计数，S+ 要求至少 290 分。
任务接收器冻结结算时团队与任务路由，先保存自己的事实，再设置目标进度并通过原生入口保存团队数据。
只有实际团队文件回读确认后才返回 ACK；重复投递继续计算相同目标，不能再次发奖。
前置任务 `required_tasks` 默认为空，若后续使用既有任务，需要填真实已存在的任务 ID。

资料未知时默认 `unknown_audience=keep_pending`，不把旧事实追记到玩家后来加入的队伍。
明确选择 `personal_only` 可结束未知团队事实的投递，仅保留个人记录；它不为团队补算。
改变地牢、章节或目标 ID 会触发路由不一致并停止接收，必须先制定显式迁移。
日志容量均有上限，不自动删回执腾位；临近上限会拒绝新开局，待处理奖励继续保留。

## 后续统一验收范围

内容完成后，在独立测试服验证可选依赖缺失、脚本首次加载/重载、离线团队、同局四人去重、换队与解散、
背包满、额度溢出、保存异常、世界 ACK 丢失和重复投递。再审计 SAO 技能、原生击杀经验、FTB KillTask、
市场直接资产写入、救援归属和召唤物边界。上述工作完成前保持正式开本关闭。

旧击杀目标可用 `dungeon.allowLegacyKillObjectives` 按新局冻结，默认 false；原生 SAO XP 保持。新生成的 `patches/saodg-quest-kill-history.patch` 仍未安装，须与原版统计/FTB KillTask 源码钩子一起验收。补丁方法探测支持未安装模组或旧 API 的原行为，未改动相邻脚本仓库。


原生击杀经验引用记录见 `native_xp/SOURCE_REFERENCE.json`。这是本机实际 JAR/类散列和静态引用清单，不是安装脚本或运行验收。
新适配位于 SAODG 源码内，构建并更新两端后才可能加载；本轮未构建、未部署。额外 KubeJS XP/珂尔跳过补丁仍须单独安装和验收。
0.27 世界主日志升级 schema 2，不能用旧版本直接打开新数据；升级/回滚需同时保存主日志、原生 XP 分片、物品归还与人物文件的一致副本，不单独删回执或改版本字段。


0.29 增加自有材料绑定与 payload schema 2。常规凭证模式不变，实验表需明确启用 developmentMaterialRewards，既有活动局与固定方案不改。
原生继承奖励端口保留完整物品 NBT；自定义 RewardTransactionPort 需明确支持 supportsBoundMaterials，否则含绑定的记录等待，不改发无绑定物品。
KubeJS 服务端绑定新增 isBoundMaterial(item)、mayUseBoundMaterial(player,item)，只作原模块权限/事务之外的额外约束；未知包装的 mayUse 不返回允许，实际包装仍待运行确认。
普通商店/回购不得以材料变现，不能把“归属者可使用”理解成允许任何交易；后续批准的专用兑换才可在原保存事务中校验 owner 并消费完整栈。
核心配方/村民/菜单钩子没有覆盖所有脚本、机器、ItemHandler 或直接 Recipe.matches；本轮未修改或部署现有整合包商店。正式预设继续关闭。
新绑定物品/预览要求协议 5，两端需更新；旧无绑定载荷保持散列兼容，含绑定载荷不可由旧代码直接读取/回退。
