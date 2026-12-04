# SAODG 文档总目录

[返回仓库首页](../README.md)

## 维护范围

SAODG 维护多人副本、房间和奖励结算接口。当前源码以 Minecraft 1.20.1、NeoForge 47.1.106 和 Java 17 为基线，网络协议为 `30`。部署时让客户端和服务端使用一致协议。源码版本见 [Gradle 配置](../gradle.properties)，已发布版本见[变更记录](../CHANGELOG.md)。

## 开发与验证

从仓库根目录运行 `mise run build`、`mise run test` 或 `mise run game-test`。涉及完整整合包、真人多人和生产运行的改动，按验收计划记录条件与结果。[开发说明](development/DEVELOPMENT.md) · [验收计划](design/ACCEPTANCE_PLAN.md) · [验证记录](validation/README.md)

## 交接记录

交接给 OATH 时记录 SAODG 源码提交、JAR 的 SHA-256、协议号、联测整合包版本和使用的奖励数据包。注明已跑的构建、JUnit、GameTest 分组及实际联机验收，列出已知失败或跳过项。版本锁由整合维护者在对应索引核对，适配改动按本仓库集成契约验证。 [仓库职责](../README.md#职责与交接) · [集成入口](integration/README.md) · [CI/CD](development/CI_CD.md)

## 专题资料

按玩法、运维、建筑或集成入口查找说明。需要回看性能和联机结论时，按测试记录的版本与日期核对。

## 从这里开始

| 目的 | 入口 |
|---|---|
| 玩家组队、难度和房间玩法 | [玩法与队伍](gameplay/README.md) |
| 构建、开发状态、CI 与仓库维护 | [开发](development/README.md) |
| 完整设计、内容清单和验收计划 | [设计](design/README.md) |
| 建筑尺寸、NBT、样例和图解 | [建筑制作](authoring/README.md) |
| SAO/KubeJS 接口与兼容边界 | [集成](integration/README.md) |
| 管理员配置、性能诊断、安装回滚 | [运维](operations/README.md) |
| 上游源码和许可 | [参考资料](reference/README.md) |
| 按主题查看实际测试证据 | [验证记录](validation/README.md) |
| 旧界面设计及原 README 历史内容 | [历史快照](archive/README.md) |

## 最近功能及证据

- [队伍准备与难度](gameplay/DIFFICULTY_AND_PREPARATION.md)：包含生成配置、出生房先行、饮食与远距定位的当前说明。
- [生成切片优化](validation/generation/GENERATION_SLICES_2026-11-03.md)：毫秒预算、区段快检、区块 IO 和本轮实际验证范围。
- [三份缓存与出生房先行](validation/generation/BLUEPRINT_CACHE_AND_EARLY_ENTRY_2026-11-03.md)。
- [副本食物与出生房回拉](validation/gameplay/DUNGEON_NUTRITION_2026-11-02.md)。
- [星标怪远距定位](validation/ui/ENEMY_HIGHLIGHTS_2026-11-03.md)。

## 文档维护约定

当前行为说明放主题目录；日期/版本相关的命令、结果、日志及验收限制放 `validation/<主题>/`。归档资料需明确历史口径，不能用旧版测试计数替代当前证据。JSON 配套证据与所属主题同行，不修改原始测量内容。

文档移动必须更新根 README、AGENTS、工具和相对链接；[旧路径映射](development/documentation_paths.json)供检索和脚本迁移使用。从仓库根目录运行 `mise exec -- python -B tools/verification/documentation_audit.py --check` 检查文件链接与主题索引覆盖。生成物、世界、日志、模组 JAR 和本地编辑器状态保持忽略。
