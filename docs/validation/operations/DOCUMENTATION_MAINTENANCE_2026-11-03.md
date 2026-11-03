# 文档细分与 Git 维护记录

2026-11-03，分支 `codex/contactor-console-neoforge`，本次仅整理文档与相关引用，不将已有玩法变更混入维护提交。

## 变更范围

- 230 份原平铺文档、HTML 和 JSON 证据按主题迁入子目录；旧路径与新路径完整记录在[路径映射](../../development/documentation_paths.json)。
- docs 分为开发、设计、玩法、制作、集成、运维、参考、归档；validation 按发布、生成、制作、集成、UI、恢复、运维、玩法细分。每类有 README 导航。
- 根 README 改为简明入口；原 README 和原开发长篇记录保留在 archive。当前工作区版本/协议与历史记录明确区分，不修改历史验证结论。配置文档注明旧表是部分字段，新键指向当前说明及源码。
- 更新相对 Markdown/HTML 链接、AGENTS、兼容材料和工具说明、三个建筑导入工具的报告输出位置，以及 SimpleCombatRetirementTest 的 JSON 路径。JSON 证据与 HEAD 比较内容一致，Git 标准化换行后相同，未改动测量内容。
- 增加[文档检查工具](../../../tools/verification/documentation_audit.py)及[维护约定](../../development/DOCUMENTATION_MAINTENANCE.md)。检查本仓库文件链接、退休路径和主题索引覆盖，不扫描忽略的本地工具依赖，不验证外部 URL 或标题锚点。

## 实际检查

- `python tools/verification/documentation_audit.py --check --json logs/docs-audit.json`：本地文件引用和索引检查通过，具体计数以最终输出为准。
- `python -m unittest discover -s tools -t . -p 'test_*.py' -v`：35 项通过；日志 `logs/docs-maintenance-tools-tests.log`。
- 15 份已跟踪 JSON 证据与原路径 HEAD 内容一致，Windows 工作区换行差异不改变证据。
- `git fsck --no-reflogs --connectivity-only --no-dangling`：退出码 0，无连通性错误；未执行 prune 或重写历史。
- Git 已跟踪二进制审查中，JAR 仅原有 Gradle wrapper；新文档维护范围不加入世界、日志、凭据、模组包或本地 NBT 编辑器状态。
- `git ls-remote --heads origin main codex/contactor-console-neoforge` 确认 origin 的 main 为 `c96bdaf8ebe3edb591cf962e99e67461529617fe`，当前分支尚无同名远端分支。只建立本地维护提交，不推送、不变更标签和其他工作树。

本次不运行 Gradle 或 Minecraft 运行测试。Java 测试只修改 JSON 文件路径；玩法代码及其他原有工作区改动保留未提交，不把文档检查当成游戏功能验收。
