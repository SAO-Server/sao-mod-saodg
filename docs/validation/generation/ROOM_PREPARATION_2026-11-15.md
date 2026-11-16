# 房间生成：开局同步准备耗时对照

基于 7.0 工作区，Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17。本次只缩短放置计划的准备阶段：出生房仍在预检、放置并封门后才允许玩家进入，其余区域完成后才开门。完整备用实例由队伍直接接管，本来就不用重新准备。

## 同种子对照

从仓库根目录运行 `mise run game-test -PgameTestNamespaces=saodg_eating -PgameTestRunDirectory=run/<新目录>`。该夹具以固定种子 88413 开启试炼，绕过备用实例和磁盘蓝图，每次使用独立的新世界和服务进程。读取 `SAODG generation plan` 的 `preparationMs`，不含区块加载、实际放置、传送或客户端耗时。

| 工作区实现 | 同步准备 | 检查坐标 | 最终非空气写入计划 |
| --- | ---: | ---: | ---: |
| 修改前 | 5,970 ms | 1,447,702 | 749,567 |
| 仅优化出生房分组与区块索引 | 5,016 ms | 1,447,702 | 749,567 |
| 加上紧凑模板快照 | 1,999 ms | 1,447,702 | 749,567 |

每种实现各测一次。本机这一局的同步准备少约 3.97 秒；这不是多种子分位数、整合包 TPS 或从点击到开门的提速比例。三个运行的本地控制台日志分别为 `logs/entrance-timing-before-a.log`、`logs/entrance-timing-after-a.log`、`logs/entrance-timing-after-b.log`。

## 实现

- 加载资源时，将已通过校验的模板坐标和调色板索引按原顺序压成整数数组，同元数据一起压缩。生成计划解压数组，无须为每个方块重建 NBT 对象。需要原始 NBT 的调用仍可读取独立副本；含额外方块字段的模板保留原始表示。磁盘建筑、蓝图格式和内容哈希算法不变。
- 出生房只计算一次旋转后的占地；把已有区段顺序稳定地分为出生房与其余区域，保留各自的固体、流体顺序。按区段建立区块清单。空气坐标、外来实体与方块实体检查照旧。

## 从开始放置到开门

固定种子修改前后实际写入均为 749,567 块、持有 212 张区块票据；从预约到进入探索分别为 932 和 931 个测试刻。最终版本中，放置阶段累计用时约 709 ms，实体数据尚未就绪而让出 677 次。前者是工作切片内累计的阶段耗时，后者是轮询次数，都不能换算成玩家墙钟等待。夹具给前台每工作刻 8,192 块；生产默认上限为 2,048 块，另有 3 ms 协作预算。仅按方块数计算，相同写入量在默认配置下至少需要 367 个放置工作刻（20 TPS 时约 18.4 秒），还未计加载与预检。

核对当前构建实际使用的 1.20.1 类：`StructureTemplate.placeInWorld` 遍历方块并调用 `ServerLevelAccessor.setBlock`；换成一次模板调用仍是逐块写。真正的批量写入需要自行处理区段（16×16×16）。候选仅限已完整预检、且拟修改的整个区段都属于本局的普通静态建筑；跨房间边界、流体、方块实体和有放置回调的方块应走现有路径。`LevelChunk.setBlockState` 还负责高度图、光照状态和方块实体生命周期，直接换调色板不会自动完成这些工作。若另做区段批写，应以逐块路径为对照，比较最终状态、光照、客户端同步、存盘重载和最慢工作刻；本次未启用此路径。

## 验证结果

- 最终对照：`mise exec -- .\gradlew.bat test --tests '*TemplatePartTest' runGameTestServer -PgameTestNamespaces=saodg_eating -PgameTestRunDirectory=run/entranceTimingAfterB`。2 项 JUnit 和 1 项固定种子入场、探索与回收 GameTest 通过。
- 保护检查：`mise run game-test '-PgameTestNamespaces=saodg_pregen,saodg_blueprints,saodg_generation_slices,saodg_height' -PgameTestRunDirectory=run/roomPreparationGuardsB`。8 项 GameTest 全部通过，覆盖蓝图、分片、外来内容、房间高度与备用实例；完整备用实例接管时剩余写入为 0，下一刻进入探索。日志：`logs/room-preparation-guards-b.log`。
- 首次保护检查中备用实例未启动：GameTestServer 的 `isDedicatedServer()` 返回 false，而夹具只开了总开关。已在该测试中显式开启并在结束时恢复非专用服务器开关，重跑通过；未更改正式配置默认值。
- 未进行无过滤全量构建、真实客户端、多人整合包或生产环境计时。
