# SAODG

面向 Minecraft 1.20.1 / Forge / Java 17 的独立多人地牢模组，参考 Hypixel SkyBlock 地牢的探索、清房、秘密、Boss 和评分领奖循环，接入现有 SAO 核心与服务器 KubeJS。

当前阶段：内容优先开发，源码版本 `0.33.0-dev`。已加入地标秘密/协作铭文、守门者逐步冲锋/连招与定点冲击、绑定材料与独立实验奖池、普通商店/玩家交易/AH/BZ 材料限制及市场资产互斥的待安装补丁、原生击杀经验确认日志、奖励事务、地牢成长与难度解锁、六页玩家面板与房内谜题交互、三类预警敌人与自制模型、数据驱动内容、SAO 查询、宠物/灵宠与职业/呼吸法效果过滤、投射物隔离、原物品托管归还及发射扣除凭证、KubeJS/钱包/FTB 桥接、房间预览和首领石像表现；新增部分按要求暂不构建验收。正式开本默认关闭。详见[实现状态](docs/IMPLEMENTATION_STATUS.md)。

## 开发

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-17' # 调整为实际的 JDK 17 路径。
.\gradlew.bat build
.\gradlew.bat test
.\gradlew.bat runGameTestServer
.\gradlew.bat runClient
.\gradlew.bat runServer
```

Minecraft 1.20.1 / Forge 47.4.10 / Java 17。以上任务名与部分构建/GameTest 结果来自历史版本，目前暂停运行；客户端及普通专服尚未执行。
尚无与 `0.33.0-dev` 当前源码对应的构建产物；已有开发 JAR 不包含本轮新增内容。详见[开发说明](docs/DEVELOPMENT.md)、[内容清单](docs/CONTENT_CATALOG.md)、[集成实现说明](docs/INTEGRATION_IMPLEMENTATION.md)与[待安装兼容材料](compat/README.md)。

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
