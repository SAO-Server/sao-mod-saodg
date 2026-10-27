# SAODG

面向 Minecraft 1.20.1 / Forge / Java 17 的独立多人地牢模组，参考 Hypixel SkyBlock 地牢的探索、清房、秘密、Boss 和评分领奖循环，接入现有 SAO 核心与服务器 KubeJS。

当前阶段：M0 工程基线已实现，已生成开发 JAR。副本、地图、回程和奖励尚未开放；目标整合包与真实多人仍待验证。

## 开发

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-17' # 调整为实际的 JDK 17 路径。
.\gradlew.bat build
.\gradlew.bat test
.\gradlew.bat runGameTestServer
.\gradlew.bat runClient
.\gradlew.bat runServer
```

Minecraft 1.20.1 / Forge 47.4.10 / Java 17。命令任务已核实存在；`build` 和 GameTest 专服已执行通过，客户端及普通专服尚未执行。
产物为 `build/libs/saodg-0.1.0-dev.jar`，仅供开发验证。详见[开发说明](docs/DEVELOPMENT.md)和[首轮验证记录](docs/validation/M0_BASELINE_2026-10-27.md)。

## 开发文档

- [完整方案](docs/DUNGEON_DESIGN.md)：玩法、架构、数据、生成、运行与开发阶段。
- [房间制作指南](docs/ROOM_BUILDING_GUIDE.md)：尺寸、门口、结构方块导出与L形/多格分片。
- [SAO / KubeJS 集成契约](docs/INTEGRATION_SPEC.md)：现有接口、兼容边界与领奖事务。
- [验收与故障测试](docs/ACCEPTANCE_PLAN.md)：各阶段出口、联机和故障恢复检查。
- [参考源码索引](docs/REFERENCE_GUIDE.md)：三个上游仓库的固定提交、阅读入口及许可记录。
- [贡献指南](AGENTS.md)。
- [第三方来源与声明](THIRD_PARTY_NOTICES.md)。

`references/` 为本地参考仓库，已忽略，不作为运行时依赖或 SAODG 发布内容。
