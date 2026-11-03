# 模组优化与配置扩展验收清单

目标：完善SAODG、优化怪物生成、增加可配置项，并完成本轮明确提出的门洞与房间墙体融合。基线为Minecraft 1.20.1 / NeoForge 47.1.106 / ForgeGradle 6.0.54 / Java 17，开发版本 `0.5.4-neoforge-dev`，网络协议27。

## 要求、实现与证据

| 要求 | 当前实现与检查 | 证据 |
|---|---|---|
| 优化怪物类型及生成数量 | AUTO按已核验原生普通/小首领池分开抽取；明确指定类型与关闭支援兵种仍优先；保留星标、每波16、实例64、全服160及可选幸存者预算 | `EncounterProfileTest`、`EncounterTuningTest`；功能组实际小首领及人口用例；见[原生阵容与生成优化](../integration/NATIVE_ROSTER_GENERATION_2026-11-02.md) |
| 分散、安全的房间落点 | 每波一次地面调查，优先低占用单元及实体间距；完整碰撞、地面、归属与已加载区块检查；大型实体放不下时走已有小型后备路线，不改建筑 | `RoomSpawnPlacement`、`EncounterService`；功能组所有生产战斗房人口检查、巨像高度夹具；见[位置策略验证](../gameplay/SPAWN_PLACEMENT_POLICY_2026-11-02.md) |
| 可调整怪物与难度 | 四档JSON支持角色、实体、布局房间属性覆盖、权重、密度和深度成长；管理员界面支持数量、类型、属性倍率，以及额外间距、玩家避让半径、弓手高台偏好；本机显示指令独立 | `EncounterProfiles`、`SaodgConfig`、`AdminConfigCatalog`及客户端注册；[配置使用说明](../../gameplay/DIFFICULTY_JSON.md)；真实独立客户端截图 `build/previews/admin-config/` |
| 新配置可以保存并按本局规则使用 | 开局在预约槽位前校验JSON；本局完整快照写入运行记录；版本3保留位置策略，版本1/2沿用历史行为；后续修改不重写旧局策略 | `InstanceService`开局链路、`EncounterTuningCodec`；配置运行夹具的完整RunRecord回读与旧版本/损坏数据拒绝检查 |
| 管理员配置有权限和事务边界 | OP、实际在线身份、固定白名单、字段范围、版本冲突和忙碌状态检查保留；保存实际服务器TOML；不允许客户端选任意路径 | `AdminConfigGameTest`与配置网络边界测试；当前配置白名单65项 |
| 门洞与房间墙体共同封堵、衔接材质 | 未连接出口按高度与左右墙面取材，延续连续墙厚，保留已有完整块；向内最多8格，左右探测3格；仅取安全完整材质，缺样本回退；四向旋转及自定义门高生效 | `DoorwayWallFillGameTest`四项、门高放置/清理、门禁及通路测试；见[门洞墙体填充](../authoring/DOORWAY_WALL_FILL_2026-11-02.md)及[房间制作说明](../../authoring/ROOM_BUILDING_GUIDE.md) |
| 配置写入不会与解析重载同时改表 | 在固定NightConfig同步文件锁上保护SAODG通过ForgeConfigSpec的读写；加载与重载均接入，不关闭原监听 | 原实现双线程必现重复表、加锁后同调度通过；真实文件编辑、128次写入及恢复重载九项运行检查通过；见[同步修复验证](../operations/CONFIG_RELOAD_SYNCHRONIZATION_2026-11-02.md) |
| 保留工程边界及生产资源 | 保留`net.minecraftforge.*`、`mods.toml`和`forge`运行依赖；不引用归档SAO重写，不改上游参考仓库、不清理制作资产；保留准入、资产和实例隔离检查 | 基线文件、源码差异、完整构建与运行检查；内容审计80个活动房间、5个非活动定义、340份引用模板；JAR模板集合及逐字节校验 |

## 最终快照验证结果

- 未过滤完整构建通过，JUnit194项：192通过、2项可选原生弓二进制用例因缺少参考JAR跳过，无失败/错误；XML归档 `logs/config-reload-unit-verified-20261102/`。
- 同步修复后的CI功能组17项通过，日志 `logs/config-reload-features-20261102.log`。
- 真实配置文件监听所在的范围运行组9项通过，日志 `logs/config-reload-watcher-single-write-20261102.log`。
- 最新默认运行组86项全部通过，日志 `logs/config-reload-core-retry-20261102.log`，耗时10分21秒，重复表和ConfigLoadingException均未再出现。含前述全部默认运行安全检查及新增真实配置监听夹具。
- 最终Python共享工具35项通过，日志 `logs/final-goal-tools-20261102.log`；内容审计无错误。
- 生产JAR完整性、340份模板逐字节对照、中文/默认语言一致、包含新运行类且不包含GameTest类检查通过，记录 `logs/config-reload-artifact-20261102.json`。

## 已知限制及交付边界

NightConfig 3.6.4会忽略某些合并文件修改事件，本次同步修复不改变这一上游行为；不承诺任意外部编辑器保存方式均会自动重载TOML。游戏内管理员保存直接生效，遭遇JSON在新开局主动重读，均有独立验证。玩家避让半径是安全候选排序偏好，狭窄房间无半径外候选时仍使用最远安全点。

本清单记录开发实现和当前测试证据，不等同于生产开放或全系统正式验收。真实SAO/Cataclysm整合包技能、真人多客户端、端到端网络界面操作、实际进程中断/重启及实战平衡未由本次独立开发测试覆盖。未部署、推送或发布；既有准入与所有权门禁仍保留。

已完成上述开发验收并交付的开发包为 `build/libs/saodg-0.5.4-neoforge-dev.jar`，当前4,112,548字节，SHA-256 `920c51fd13e65f9301b0f7cb64906a330fbdf3c33fbb29ca5469651cac5ab01a`。

## 审计结论

本轮怪物生成优化、配置扩展、门洞墙体融合及其回归修复均已有对应源码、构建、运行或界面证据，开发交付完成。没有通过删除测试、跳过默认套件、降低异物/资产/权限/碰撞检查或覆盖旧快照来取得通过。正式部署与上述真人整合包验收属于仍未证明的范围，不在本清单中冒充完成。
