# 文档与 Git 日常维护

文档目录在 2026-11-03 按主题整理；[总目录](../README.md)和[旧路径映射](documentation_paths.json)是查找入口。

## 放在哪里

- 开发、CI、状态：`development/`；完整设计与验收计划：`design/`。
- 玩家规则与房间玩法：`gameplay/`；建筑及 NBT 制作：`authoring/`。
- 外部模组与脚本接口：`integration/`；配置、性能与安装回滚：`operations/`。
- 上游引用：`reference/`；明确失效或替代的旧方案：`archive/`。
- 有日期/版本的测试报告和 JSON 证据：`validation/<主题>/`。原始 JSON 不因移动而改写测量内容。

新增文件后更新所属目录的 README；移动文件时同步根 README、AGENTS、源码测试和工具输出路径。使用相对 Markdown 链接；避免把本机绝对路径作为唯一证据入口。

## 检查

```powershell
python tools/verification/documentation_audit.py --check
python tools/verification/documentation_audit.py --check --json logs/docs-audit.json
python -m unittest discover -s tools -t . -p 'test_*.py' -v
git diff --check
git status --short
```

文档检查覆盖本仓库跟踪/待加入的文档文件链接、旧完整路径引用及主题索引覆盖；不爬取外部 URL，也不验证 Markdown 标题锚点。生成物和外部本地文件引用单独报告，不能把忽略的依赖包文档当成本仓库维护对象。

## Git 范围

使用聚焦的 Conventional Commit；只暂存本轮核对过的文件。已有未提交玩法代码、描述文案和本地忽略规则不能随文档整理盲目 `git add .`。不提交日志、世界、玩家数据、模组 JAR、依赖包或参考仓库；Gradle wrapper JAR 是已有例外。

工作区说明不等同于已发布状态；历史验证不能当作当前全量通过。推送、发布、创建或重写标签需有对应明确任务；本次只建立本地文档维护提交，不改变远端分支、历史标签或正在使用的工作树。
