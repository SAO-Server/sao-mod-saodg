# 开发与构建

当前工作区为 `0.5.4-neoforge-dev`，Minecraft 1.20.1 / NeoForge 47.1.106 / ForgeGradle 6.0.54 / Gradle 8.8 / Java 17，网络协议29。NeoForge 1.20.1 继续使用 `net.minecraftforge.*`、`META-INF/mods.toml` 和运行时 `forge` ID。

## 标准命令

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-17' # 按实际位置调整。
.\gradlew.bat build
.\gradlew.bat test
.\gradlew.bat runGameTestServer
.\gradlew.bat runClient
.\gradlew.bat runServer
python -m unittest discover -s tools -t . -p 'test_*.py' -v
python tools/verification/documentation_audit.py --check
```

`build` 执行 JUnit 并编译 GameTest/packTest 夹具，运行时测试需要显式运行 `runGameTestServer`。`build -x test` 不能表示完整套件通过。任务与版本基线见 [AGENTS](../../AGENTS.md) 和 [CI/CD](CI_CD.md)。不要在未保护 `build/` 内创作模型的情况下运行全项目 clean。

## 当前验证入口

- [生成切片与缓存专项](../validation/generation/GENERATION_SLICES_2026-11-03.md)。
- [出生房先入与持久化方案](../validation/generation/BLUEPRINT_CACHE_AND_EARLY_ENTRY_2026-11-03.md)。
- [饮食与出生房回拉](../validation/gameplay/DUNGEON_NUTRITION_2026-11-02.md)。
- [远距高亮](../validation/ui/ENEMY_HIGHLIGHTS_2026-11-03.md)。
- [NeoForge 迁移](../validation/releases/NEOFORGE_MIGRATION_2026-10-31.md)。

这些记录只证明各自声明的命令和环境，不互相拼成一次全量验收；真人多人、完整整合包和生产环境按[验收计划](../design/ACCEPTANCE_PLAN.md)另行确认。

## 结构及维护

Java 源码在 `src/main/java`，资源与模板在 `src/main/resources`；JUnit 在 `src/test/java`，运行时夹具在 `src/gameTest`。客户端、SAO/KubeJS 适配与副本规则保持隔离。工具统一放分类的 `tools/`，见[工具目录](../../tools/README.md)及[迁移映射](TOOLS_MIGRATION_2026-10-31.md)。

[文档与 Git 维护](DOCUMENTATION_MAINTENANCE.md) · [实现状态](IMPLEMENTATION_STATUS.md) · [历史开发记录](../archive/DEVELOPMENT_HISTORY.md)。旧版命令、产物和测试数量完整留在历史记录，执行旧快照应检出对应版本。
