# SAODG

Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17 的独立多人迷宫区模组，接入现有 SAO 与 KubeJS，不使用归档的 SAO rewrite。

已发布版本 **7.3**。开发版本见 [Gradle 配置](gradle.properties)。当前网络协议 **30**，客户端和服务端需同步更新。版本内容见 [7.3 变更记录](CHANGELOG.md#73--2026-11-28)，模组和可选奖励数据包见 [7.3 发布页](https://github.com/Try2findwhoasked/SAODG/releases/tag/v7.3)。

## 从这里开始

- 查玩法、配置、建筑制作或版本变更，见[文档总目录](docs/README.md)和[变更记录](CHANGELOG.md)。
- 构建与测试见[开发](#开发)、[开发说明](docs/development/DEVELOPMENT.md)及 [CI/CD](docs/development/CI_CD.md)。建筑、校验和发布工具按[工具索引](tools/README.md)查找。
- OATH 整合包侧的奖励配置和安装方式见[整合包奖励说明](https://github.com/SAO-Server/sao-pack-oath/blob/main/docs/06-systems/SAODG_REWARDS.md)。

## 职责与交接

| 环节 | 维护方与交接内容 |
| --- | --- |
| 迷宫区规则 | SAODG 负责实例、房间、遭遇、评分、资格与奖励结算。玩法和模板变更提交到本仓库，客户端显示遵循服务器结果。 [文档总目录](docs/README.md) |
| OATH 适配 | OATH 整合包负责部署配置和选用的奖励数据包。SAO 原生模组保有队伍、职业、钱包和经验等系统的状态，SAODG 通过兼容适配器读取或提交流程需要的数据。 [集成契约](docs/integration/INTEGRATION_SPEC.md) · [整合包奖励说明](https://github.com/SAO-Server/sao-pack-oath/blob/main/docs/06-systems/SAODG_REWARDS.md) |
| 构建与联装 | 以 Gradle 声明的源码版本、本次构建的 JAR 及协议号交接。部署前核对 OATH 候选记录，客户端和服务端使用相同的 SAODG JAR，再按验收计划跑整合包和真人多人流程。 [源码版本](gradle.properties) · [验收计划](docs/design/ACCEPTANCE_PLAN.md) |

## 模组功能

- 随机房间、主路钥匙门、谜题、独立首领场地、评分和个人奖励结算。
- 当前活动房池 74 间；生产资源共 548 份模板，含保留的非活动房资源。建筑制作资料与生产内容分开管理。
- 后台三份持久化方案、最多一个实体备用实例，出生房先入后等待开门；生成和回收由服务器管理。
- 生成支持数量/耗时双预算、空区段快检及分阶段指标；同实例星标怪提供远距定位。
- 管理员使用 `/saodg admin config` 配置，`/saodg admin metrics` 查看指标；81 项服务端管理配置以源码 allowlist 为准。

## OATH 0.8.4 伙伴兼容

要复现 0.8.4 本机的存储版本，请在独立的干净 v7.3 检出中执行 `git apply --check <补丁路径>` 和 `git apply <补丁路径>`，使用本分支的 [v7.3 专用补丁](compat/patches/oath-084-v73.patch)。本分支开发版源码已经包含相应逻辑，切勿再套用补丁。

- 保留既有 r234 支持，按确切二进制签名识别配套的宠物系统、技能和属性经验。与 Core 伙伴成长补丁一起更新客户端和服务端。协议仍为 30。
- 队员在来源世界或迷宫未开启死亡不掉落时，必须各自确认风险。开局和入场都检查保护状态，规则在等待中改变会拒绝未确认的入场。仅在本局成员所在副本内，原生复活或濒死处理未取消的最终战败才转为淘汰并安排安全返回。不会切换世界规则或复制背包。
- 进入迷宫收回宠物前通知 Core 保存本局培养对象。通关资格与次数仍由 SAODG 认证，未达参与要求不发伙伴奖励。
- 清理只接收已知版本、归属本队且带合法点数的原生经验球。允许空的测试附件、空传送门标记和消失计时字段，其余未知数据仍需保留。沿用持久化支付回执。旧隔离槽位需经管理员检查后按原有流程重试，不自动解除隔离。
- 本地 7.3 兼容包从 v7.3 构建，带入分支的伙伴修复和 Combat 经验兼容适配器，保留 7.3 原有存储格式。开发分支的存储升级仍按其自身版本流程发布。

## 世界数据与备份

地牢每 200 tick 检查一次存档。没有运行中或后台生成的副本、没有待归还记录、四个槽位全部空闲时，如果完整状态与上次确认的存档一致，且两代清单齐全、无需轮换历史分片或继续回收，就跳过这次写盘。跳过时不递增 `revision`，也不确认新的奖励或复盘记录。启动恢复、入场、结算和回城等显式保存仍执行原有的强制写盘与回读校验。

升级后，`world/data/saodg/state.nbt` 和可选 FTB 接收器的 `quest_facts.nbt` 是分片清单，历史记录保存在同目录的 `state-shards/` 和 `quest_facts-shards/`。旧单文件存档可自动读取，并在下一次持久化时升级；分片缺失或校验失败时会拒绝加载。请在服务器停服后完整备份世界目录及其玩家数据，保留清单、`.previous` 上一代清单、所有分片和其他 SAODG 资产日志作为同一批次；不要单独复制清单或手工删除未引用分片。系统仅在新清单确认后有界清理曾被更早清单引用且不再被两代清单引用的分片，未知文件和链接不会作为清理目标。升级后的数据不能由旧版直接读取，回退旧版时需恢复升级前的完整一致备份。

## 开发

在仓库根目录运行 `mise install`。`mise.toml` 为本地与 CI 声明 Java 17 和 Python 3.12，Gradle 通过仓库自带的 Wrapper 执行。`mise run check` 跑完整构建及 JUnit，包含耗时较长的地图种子回归。

```powershell
mise run check
mise run test:story-access
mise run game-test
mise exec -- .\gradlew.bat runClient
mise exec -- .\gradlew.bat runServer
```

请先阅读 [AGENTS.md](AGENTS.md)；不要在未保护 `build/` 内创作资产的情况下执行全项目 clean。`references/`、世界、日志、JAR 和本地 NBT 工具状态不提交。

## 验证边界

生成性能分阶段验证：[开局同步准备对照](docs/validation/generation/ROOM_PREPARATION_2026-11-15.md)记录同种子测试耗时，[生成切片验证](docs/validation/generation/GENERATION_SLICES_2026-11-03.md)记录区块加载和方块放置预算。真人多人、完整整合包及生产环境仍需按 [验收计划](docs/design/ACCEPTANCE_PLAN.md) 验收。

完整版本沿革、旧验证结果和旧玩法表述保留在 [README 历史快照](docs/archive/README_HISTORY.md)；按主题查阅 [全部验证记录](docs/validation/README.md)。

[第三方声明](THIRD_PARTY_NOTICES.md) · [参考源码](docs/reference/REFERENCE_GUIDE.md) · [建筑制作](docs/authoring/README.md) · [配置与运维](docs/operations/README.md)

## 秘密探索

有秘密的区域会在线索位置显示带粒子的蓝色小立方体，可右键读取并将线索加入队伍笔记；使用 `/saodg secrets` 回顾当前房间已读线索。

- 藏物（CACHE）：按地标寻找并右键秘密宝箱，可直接发现；线索方块是可选提示。
- 6.3-beta 起取消铭文封印，旧 `inscription` 建筑数据自动按普通藏物载入；阅读线索不再产生协助记录。
- 发现进度全队共享，重复调查不再计分；单独阅读不发放物品或额外货币。
- 交互限本实例的存活、可行动队员，在已发现房间探索阶段完成；首领战阶段不可调查。

本次入口引导调整由 Agent 辅助生成。实体外观、实际入口位置及多人交互需在游戏内验收。

建筑标记物品、共享箱子战利品及导出转换方法见 [人工标记工具](tools/structures/ROOM_MARKERS.md)。

战斗显示调整（Agent 辅助）：结算倒计时位于 actionbar 上方，清房通知转入地牢通知卡。悬浮标记采用专用 `saodg:dungeon_marker` 实体类型，使用独立非生物实体、专用几何模型与纹理渲染。默认怪物数量按有效格数以 `ceil(16 × 1.6^(格数−1))` 增长，单波仍封顶64，并受实例384/全服1024活怪预算及显式数量配置限制；按整条路线分摊可选怪预算，避免只清星标后残留怪占满容量；容量暂不足时延迟下一波而非中止副本。精英房首次与后续波次准备时间最多1秒。实际刷怪仍受安全落点限制，需多人和大房运行验收。

6.2-beta 容量修复（Agent 辅助）：可选残留怪路线预算由96提高到256，管理配置每波敌人数支持0至64。容量不足时保持波次并等待重试，不增加星标击杀、钥匙或奖励；首领转场先检查容量。保留旧存档，尚未解除日志中的旧槽位隔离，也未删除未知箭或旧盔甲架。高密度与多实例性能仍需实机验收。

6.3-beta 房间引导与地图 HUD（Agent 辅助）：房间引导只保留在出生点主路门口和谜题房入口，右键显示玩法、当前进度和下一步；普通战斗、精英、安全与封印大厅不再生成房间引导。秘密线索拆为独立蓝色小立方体。地图大小成为独立设置 `display.mapScale`（75%–125%），默认 100%，只缩放地图框和地图内容，不缩放 HUD 文字或队伍条。模型外观和实体落点仍需游戏内验收；客户端与服务端需同步更新。

SAO 风格窗口与 HUD 已默认接入；界面工厂失败时回退原生绘制。新增客户端主题配置 `display.theme` 默认跟随整合包，保留已有 HUD 设置。开发入口及实测范围见 [UI 接入说明](docs/integration/UI_BACKEND_0.6.md) 和 [6.2-beta UI 验证](docs/validation/ui/SAO_UI_INTEGRATION_6.2_BETA_2026-11-11.md)。
