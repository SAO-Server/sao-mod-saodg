# 根 README 历史快照

整理于 2026-11-03。以下原文保留当时的版本、玩法及验证叙述，不是当前状态；请以[文档总目录](../README.md)和[版本变更](../../CHANGELOG.md)为入口。

# SAODG

[持续集成](https://github.com/Try2findwhoasked/SAODG/actions/workflows/ci.yml) · [CI/CD说明](../development/CI_CD.md) · [工具分类](../../tools/README.md)

当前分支为 **`codex/contactor-console-neoforge`**，开发版本 **`0.5.3-neoforge-dev`**，面向 Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17，网络协议 **26**。接触器控制台的[玩家说明](../gameplay/CONTACTOR_ROOM.md)与[定向验证](../validation/gameplay/CONTACTOR_CONSOLE_2026-11-01.md)。迁移范围与验证见 [NeoForge迁移记录](../validation/releases/NEOFORGE_MIGRATION_2026-10-31.md)。客户端与服务端需使用一致的加载器环境；接入现有 SAO 与 KubeJS，不使用归档的 SAO rewrite。历史 Forge 发布标签 **`v0.5.1beta`** 保持不变，本分支尚未发布。

当前活动房池 **80 间**，引用 **340 份**生产模板：替换入口、精英与旧谜题房，新增配平、分流、星三角接线及数学挑战；保留精选/精修建筑和功能房。制作文件、超平坦展览世界与转换工具独立于生产房池。

- 53座精选建筑通过检查，保留来源、中文名称、图册编号及形状/主题分类。
- 三套2×2 Boss场地以传送入场；鸟居神社固定为安全房，终誓符文厅固定为封印大厅，入口始终正对旋转后的尖拱传送门。
- 房间内分散布点、高点弓手和大型怪保留；怪物使用原生数值，玩家不附加副本等级伤害/承伤倍率。
- 中央奖励箱为三倍等比实体，右键仍进入个人事务；通关经验、奖励防重和钥匙归属由服务端决定。
- 继电机房接成 Y 形即清房，可选启动电动机改接 Δ，每房通关额外 60 副本经验；追加失败保留清房结果。
- 数学挑战房右键神比，在聊天中随机答题；三道基础题清房，两道可选题各奖励 30 副本经验，随个人通关奖励结算。[玩法与兼容](../gameplay/CHALLENGE_MATH_MASTER.md)。
- 符文门首次开启带安全的落雷表现、电弧和风啸，只发送给附近本局成员。
- 普通聊天与迷宫区通知按当前准入实例隔离，回程或更换实例清除旧提示，控制台公告保持原路径。
- OP使用 `/saodg admin config` 或副本菜单的「服务器配置」，管理六类36项服务端配置；新增生成/回收、交互提示、结算时间和经验参数，奖励在开局冻结。[配置清单与操作](../operations/SERVER_CONFIGURATION.md)。

迁移前 Forge 发布检查见[0.5.1beta记录](../validation/releases/RELEASE_0.5.1beta_2026-10-31.md)。管理员配置的定向检查和界面预览见[验证记录](../validation/operations/ADMIN_CONFIGURATION_2026-10-31.md)，不沿用旧版全套通过统计。上个发布版的维护和验证见[0.5beta 发布记录](../validation/releases/RELEASE_0.5beta_2026-10-31.md)。此前消息隔离合并见[合并记录](../validation/releases/MESSAGE_ISOLATION_MERGE_0.41.66_2026-10-31.md)。真人双客户端、完整 SAO/灾变整合包及生产经济仍待验收。

[版本变更](../../CHANGELOG.md) · [房间替换](../validation/authoring/SPECIAL_ROOMS_INTEGRATION_2026-10-31.md) · [实体奖励箱](../validation/gameplay/REWARD_CHEST_ENTITY_2026-10-31.md) · [原生怪物数值](../validation/integration/NATIVE_COMBAT_STATS_2026-10-31.md)

## 历史验证记录

以下记录属于对应历史版本，不代替当前版本的完整验收。

`0.41.64-dev` 仅移除15间简易普通原型及24份独占模板，房池当时为76间；11项定向JUnit、1536个布局种子及4项必需GameTest通过。[删除清单与验证范围](../validation/authoring/SIMPLE_COMBAT_RETIREMENT_0.41.64_2026-10-30.md)。

`0.41.63-dev` 的30,000个布局种子、144个固定房型种子、64个几何/朝向检查和战斗/恢复结果见对应记录。当时默认JUnit仍有钱包隔离失败；这既不是当前套件的结果，也不改变其历史失败记录。

`0.41.8-dev` 修复可选门禁下遗漏 KubeJS 市场回执的问题，当时仅相关两项定向测试通过，未部署。[修复范围](../validation/integration/ASSET_HISTORY_2026-10-28.md)。

自有战术敌人的原生插入/严格注册时序验证通过，AI 与完整标签对照均支持现有即时注册；生产逻辑未改。[证据与夹具问题记录](../validation/gameplay/SPAWN_PUBLICATION_2026-10-28.md)。

同版补齐旧服五份受管实体/历史精确补丁，实际验证旧击杀策略 false/true、受管收益隔离与野外伪造标记对照。[证据与边界](../validation/integration/LEGACY_KILLS_2026-10-28.md)；正式开本仍关闭。

同版另完成真实 FTB 两人队伍事实投递、重复/同局去重、换队冻结与正常重启重放；修复准入脚本的不可变列表互操作。正式入口和奖励保持关闭。[范围与限制](../validation/integration/FTB_FACTS_2026-10-28.md)。

0.41.7 修复钱包脚本的持久数据命名空间和 Rhino 列表互操作，已在私有整合包中实际验证一次扣款、物品/经验发放、文件回读与重复应用拒绝；正式奖励仍关闭。[实测范围与限制](../validation/integration/LEGACY_WALLET_2026-10-28.md)。

0.41.6 修复 KubeJS 冷启动漏绑和重载撤销新接口的问题，已在授权整合包副本中验证旧接口失效、新接口有效且入场仍关闭；100 项 JUnit / 43 项 GameTest 通过。[证据与剩余限制](../validation/integration/KUBE_BINDING_2026-10-28.md)。

0.41.5 的实际原生行为与 FTB 专服登录修复见[本轮记录](../validation/integration/NATIVE_OWNER_BEHAVIOR_2026-10-28.md)，仍为开发验收阶段。

0.41.4 的历史干净源码构建与实际整合包加载证据见[伤害兼容记录](../validation/integration/PATCHED_DAMAGE_2026-10-28.md)。此前仅已提交源码的 0.41.1 开发测试包及校验和见[产物验证](../validation/releases/VERIFIED_ARTIFACT_2026-10-28.md)，不包含工作区未注册 beta 素材；这不是正式服务器发布。

0.41.1 修复个人奖励页返回/翻页按钮重叠，详情支持裁剪和滚动；见[本轮记录](../validation/gameplay/REWARD_UI_2026-10-28.md)。

0.41 首领房奖励箱与两分钟结算停留，未领奖励可在外界通过 `/saodg rewards` 打开个人奖励页；见[本轮记录](../validation/gameplay/SETTLEMENT_2026-10-28.md)。

0.40.2 修复自有敌人入场注册顺序，新增四名服务端人物的双实例隔离/槽位复用验收；见[本轮证据与限制](../validation/generation/CONCURRENT_INSTANCES_2026-10-28.md)。

0.40.1 安全房入口开放，钥匙门改在安全房到下一间房的出口，仍使用前一战斗房的清房钥匙；见[验证记录](../validation/generation/SAFE_EXIT_2026-10-28.md)。

0.40 首领场地移出探索网格独立生成，封印大厅传送门将全队送入；实际实现与验证见[本轮记录](../validation/generation/DETACHED_BOSS_2026-10-28.md)。

0.39.1 按最新要求保留封印大厅多轮：普通房固定一批，精英房和封印大厅分轮生成；规则与验证见[本轮记录](../validation/gameplay/BLOOD_WAVES_2026-10-28.md)。

0.38 多格房间地图和封印大厅全队传送门的实际验证见[本轮记录](../validation/ui/MAP_PORTAL_2026-10-28.md)。

0.37.1 最新主路规划、原版敌人、石砖封墙/煤炭门与实际试玩结果见[本轮记录](../validation/generation/SPINE_VANILLA_2026-10-28.md)。

面向 Minecraft 1.20.1 / NeoForge / Java 17 的独立多人迷宫区模组，参考 Hypixel SkyBlock 迷宫区的探索、清房、秘密、Boss 和评分领奖循环，接入现有 SAO 核心与服务器 KubeJS。

0.41.7 的完整构建、100 项 JUnit 和隔离世界的 43 项 Forge GameTest 通过；固定起点、通往封印大厅的主路清房钥匙门、自由支路与煤炭实体门已接入，正在进行客户端人工复测。正式开本默认关闭，整合包、实战多人和其余视觉仍待验收。详见[实现状态](../development/IMPLEMENTATION_STATUS.md)和[主路与实体门记录](../validation/gameplay/BLOOD_ROUTE_2026-10-28.md)。

## 开发

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-17' # 调整为实际的 JDK 17 路径。
.\gradlew.bat build
.\gradlew.bat test
.\gradlew.bat runGameTestServer
.\gradlew.bat runClient
.\gradlew.bat runServer
```

Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17。上述为标准任务入口；本分支实际验证范围见顶部迁移记录，历史 Forge 验证不代替本轮结果。
个人奖励页按钮重叠已由用户在 0.41.8 人工复测确认未再发现；独立整合包专服已有限验证 0.41.8，其余客户端与多人范围仍待验收。上一轮仅源码快照的 0.34 开发产物路径和散列保留在[复盘验证记录](../validation/gameplay/RUN_REVIEWS_2026-10-28.md)，不包含本轮修复。详见[开发说明](../development/DEVELOPMENT.md)、[内容清单](../design/CONTENT_CATALOG.md)、[集成实现说明](../integration/INTEGRATION_IMPLEMENTATION.md)与[待安装兼容材料](../../compat/README.md)。

## 开发文档

- [完整方案](../design/DUNGEON_DESIGN.md)：玩法、架构、数据、生成、运行与开发阶段。
- [房间制作指南](../authoring/ROOM_BUILDING_GUIDE.md)：尺寸、门口、结构方块导出与L形/多格分片。
- [NBT 制作文件与超平坦世界](../authoring/NBT_AUTHORING.md)：生成物存放规范、世界坐标映射与结构 NBT 双向转换工具。
- [可视化简明指南](../authoring/structure-guide.html)：一页图解房间尺寸、留门和结构方块保存。
- [SAO / KubeJS 集成契约](../integration/INTEGRATION_SPEC.md)：现有接口、兼容边界与领奖事务。
- [验收与故障测试](../design/ACCEPTANCE_PLAN.md)：各阶段出口、联机和故障恢复检查。
- [参考源码索引](../reference/REFERENCE_GUIDE.md)：三个上游仓库的固定提交、阅读入口及许可记录。
- [贡献指南](../../AGENTS.md)。
- [第三方来源与声明](../../THIRD_PARTY_NOTICES.md)。

`references/` 为本地参考仓库，已忽略，不作为运行时依赖或 SAODG 发布内容。
