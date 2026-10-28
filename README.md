# SAODG

面向 Minecraft 1.20.1 / Forge / Java 17 的独立多人地牢模组，参考 Hypixel SkyBlock 地牢的探索、清房、秘密、Boss 和评分领奖循环，接入现有 SAO 核心与服务器 KubeJS。

当前源码版本 `0.34.0-dev`。完整构建、81 项 JUnit 和隔离世界的 37 项 Forge GameTest 通过；新增失败/中止/主动结束复盘与个人历史命令，保留地标秘密、守门者组合动作、成长/奖励和六页界面。正式开本默认关闭，整合包、实战多人和客户端视觉仍待验收。详见[实现状态](docs/IMPLEMENTATION_STATUS.md)和[复盘验证范围](docs/validation/RUN_REVIEWS_2026-10-28.md)。

## 开发

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-17' # 调整为实际的 JDK 17 路径。
.\gradlew.bat build
.\gradlew.bat test
.\gradlew.bat runGameTestServer
.\gradlew.bat runClient
.\gradlew.bat runServer
```

Minecraft 1.20.1 / Forge 47.4.10 / Java 17。当前 build 与 runGameTestServer 已实际执行通过，普通客户端和目标整合包仍待验收。
开发产物版本为 `saodg-0.34.0-dev.jar`，尚未部署；仅源码快照构建的路径和散列见[复盘验证记录](docs/validation/RUN_REVIEWS_2026-10-28.md)。详见[开发说明](docs/DEVELOPMENT.md)、[内容清单](docs/CONTENT_CATALOG.md)、[集成实现说明](docs/INTEGRATION_IMPLEMENTATION.md)与[待安装兼容材料](compat/README.md)。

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
