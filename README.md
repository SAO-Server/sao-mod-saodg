# SAODG

当前源码版本为 **`0.41.64-dev`**，面向 Minecraft 1.20.1 / Forge 47.4.10 / Java 17，网络协议21。接入现有 SAO 与 KubeJS，不使用归档的 SAO rewrite。

本版仅移除15间最初的简易普通战斗房及24份独立结构模板，保留旧精修房、未选房和全部功能房，活动房池为76间。同步移除生成器对旧四门原型的依赖；[删除清单与验证范围](docs/validation/SIMPLE_COMBAT_RETIREMENT_0.41.64_2026-10-30.md)。

本版11项定向JUnit、1536个布局种子及4项必需GameTest通过，包含64个几何/朝向检查、房间高度/回收和完整战斗/故障循环；包内旧定义与模板均已核对清除。

- 53座精选建筑通过检查，保留来源、中文名称、图册编号及形状/主题分类。
- 三套2×2 Boss场地以传送入场；鸟居神社固定为安全房，终誓符文厅固定为血房，入口始终正对旋转后的尖拱传送门。
- 保留随机怪物池、可见队伍钥匙及三档个人奖励箱，服务端决定进度和奖励。

前版0.41.63-dev通过30,000个布局种子、144个固定房型种子、64个几何/朝向检查，以及3场完整战斗和2场故障恢复；本版结果单独记录。构建使用 `build -x test`，专项测试单独执行；默认全套JUnit仍有已记录的钱包隔离失败项，不能称全部测试通过。真人双客户端与完整SAO/灾变整合包仍待验收。

[版本变更](CHANGELOG.md) · [房间与传送验收](docs/validation/BOSS_SHRINE_RUNE_0.41.63_2026-10-30.md) · [精选房间目录](docs/validation/SELECTED_ROOM_IMPORT_2026-10-30.md) · [奖励箱与怪物阵容](docs/validation/ROOM_REWARDS_0.41.62_2026-10-30.md)

## 历史验证记录

以下记录属于对应历史版本，不代替当前版本的完整验收。

`0.41.8-dev` 修复可选门禁下遗漏 KubeJS 市场回执的问题，当时仅相关两项定向测试通过，未部署。[修复范围](docs/validation/ASSET_HISTORY_2026-10-28.md)。

自有战术敌人的原生插入/严格注册时序验证通过，AI 与完整标签对照均支持现有即时注册；生产逻辑未改。[证据与夹具问题记录](docs/validation/SPAWN_PUBLICATION_2026-10-28.md)。

同版补齐旧服五份受管实体/历史精确补丁，实际验证旧击杀策略 false/true、受管收益隔离与野外伪造标记对照。[证据与边界](docs/validation/LEGACY_KILLS_2026-10-28.md)；正式开本仍关闭。

同版另完成真实 FTB 两人队伍事实投递、重复/同局去重、换队冻结与正常重启重放；修复准入脚本的不可变列表互操作。正式入口和奖励保持关闭。[范围与限制](docs/validation/FTB_FACTS_2026-10-28.md)。

0.41.7 修复钱包脚本的持久数据命名空间和 Rhino 列表互操作，已在私有整合包中实际验证一次扣款、物品/经验发放、文件回读与重复应用拒绝；正式奖励仍关闭。[实测范围与限制](docs/validation/LEGACY_WALLET_2026-10-28.md)。

0.41.6 修复 KubeJS 冷启动漏绑和重载撤销新接口的问题，已在授权整合包副本中验证旧接口失效、新接口有效且入场仍关闭；100 项 JUnit / 43 项 GameTest 通过。[证据与剩余限制](docs/validation/KUBE_BINDING_2026-10-28.md)。

0.41.5 的实际原生行为与 FTB 专服登录修复见[本轮记录](docs/validation/NATIVE_OWNER_BEHAVIOR_2026-10-28.md)，仍为开发验收阶段。

0.41.4 的历史干净源码构建与实际整合包加载证据见[伤害兼容记录](docs/validation/PATCHED_DAMAGE_2026-10-28.md)。此前仅已提交源码的 0.41.1 开发测试包及校验和见[产物验证](docs/validation/VERIFIED_ARTIFACT_2026-10-28.md)，不包含工作区未注册 beta 素材；这不是正式服务器发布。

0.41.1 修复个人奖励页返回/翻页按钮重叠，详情支持裁剪和滚动；见[本轮记录](docs/validation/REWARD_UI_2026-10-28.md)。

0.41 首领房奖励箱与两分钟结算停留，未领奖励可在外界通过 `/saodg rewards` 打开个人奖励页；见[本轮记录](docs/validation/SETTLEMENT_2026-10-28.md)。

0.40.2 修复自有敌人入场注册顺序，新增四名服务端人物的双实例隔离/槽位复用验收；见[本轮证据与限制](docs/validation/CONCURRENT_INSTANCES_2026-10-28.md)。

0.40.1 安全房入口开放，钥匙门改在安全房到下一间房的出口，仍使用前一战斗房的清房钥匙；见[验证记录](docs/validation/SAFE_EXIT_2026-10-28.md)。

0.40 首领场地移出探索网格独立生成，血房传送门将全队送入；实际实现与验证见[本轮记录](docs/validation/DETACHED_BOSS_2026-10-28.md)。

0.39.1 按最新要求保留血房多轮：普通房固定一批，精英房和血房分轮生成；规则与验证见[本轮记录](docs/validation/BLOOD_WAVES_2026-10-28.md)。

0.38 多格房间地图和血房全队传送门的实际验证见[本轮记录](docs/validation/MAP_PORTAL_2026-10-28.md)。

0.37.1 最新主路规划、原版敌人、石砖封墙/煤炭门与实际试玩结果见[本轮记录](docs/validation/SPINE_VANILLA_2026-10-28.md)。

面向 Minecraft 1.20.1 / Forge / Java 17 的独立多人地牢模组，参考 Hypixel SkyBlock 地牢的探索、清房、秘密、Boss 和评分领奖循环，接入现有 SAO 核心与服务器 KubeJS。

0.41.7 的完整构建、100 项 JUnit 和隔离世界的 43 项 Forge GameTest 通过；固定起点、通往血房的主路清房钥匙门、自由支路与煤炭实体门已接入，正在进行客户端人工复测。正式开本默认关闭，整合包、实战多人和其余视觉仍待验收。详见[实现状态](docs/IMPLEMENTATION_STATUS.md)和[主路与实体门记录](docs/validation/BLOOD_ROUTE_2026-10-28.md)。

## 开发

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-17' # 调整为实际的 JDK 17 路径。
.\gradlew.bat build
.\gradlew.bat test
.\gradlew.bat runGameTestServer
.\gradlew.bat runClient
.\gradlew.bat runServer
```

Minecraft 1.20.1 / Forge 47.4.10 / Java 17。上述为标准任务入口；0.41.63-dev实际执行范围及已知失败见顶部版本说明和验收记录。
个人奖励页按钮重叠已由用户在 0.41.8 人工复测确认未再发现；独立整合包专服已有限验证 0.41.8，其余客户端与多人范围仍待验收。上一轮仅源码快照的 0.34 开发产物路径和散列保留在[复盘验证记录](docs/validation/RUN_REVIEWS_2026-10-28.md)，不包含本轮修复。详见[开发说明](docs/DEVELOPMENT.md)、[内容清单](docs/CONTENT_CATALOG.md)、[集成实现说明](docs/INTEGRATION_IMPLEMENTATION.md)与[待安装兼容材料](compat/README.md)。

## 开发文档

- [完整方案](docs/DUNGEON_DESIGN.md)：玩法、架构、数据、生成、运行与开发阶段。
- [房间制作指南](docs/ROOM_BUILDING_GUIDE.md)：尺寸、门口、结构方块导出与L形/多格分片。
- [可视化简明指南](docs/structure-guide.html)：一页图解房间尺寸、留门和结构方块保存。
- [SAO / KubeJS 集成契约](docs/INTEGRATION_SPEC.md)：现有接口、兼容边界与领奖事务。
- [验收与故障测试](docs/ACCEPTANCE_PLAN.md)：各阶段出口、联机和故障恢复检查。
- [参考源码索引](docs/REFERENCE_GUIDE.md)：三个上游仓库的固定提交、阅读入口及许可记录。
- [贡献指南](AGENTS.md)。
- [第三方来源与声明](THIRD_PARTY_NOTICES.md)。

`references/` 为本地参考仓库，已忽略，不作为运行时依赖或 SAODG 发布内容。
