# 星标怪远距定位验证

2026-11-03，Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17，0.5.4-neoforge-dev，协议 29。

## 行为

保留原版近距发光；原高亮时间到达后，在现有同实例 UI 快照中增加存活必杀怪 UUID、客户端实体 ID 和包围盒坐标（最多 64 个）。客户端在 AFTER_PARTICLES 使用无深度遮挡的金色线框绘制远距位置，即使实体没有被客户端追踪或所在区块不在客户端加载范围也不依赖其模型。近处仍可正常渲染的发光实体不再重复画框；客户端调低实体渲染距离时允许框接替。远距方框使用最小角度宽度避免亚像素消失，沿视线缩放摄像机相对坐标以避免远裁剪。远框是定位包围框，并非原版怪物模型剪影。

没有增加全局实体追踪范围、额外实体或区块加载。只发送本实例有效成员的数据；普通怪、未到高亮时间、死亡/确认死亡、返回阶段、已淘汰/旁观及其他实例的观看者均不提供数据。客户端换维度、退出、隐藏 HUD 或快照超过 3 秒未更新时不绘制。位置刷新沿用 uiSyncIntervalTicks。

## 验证结果

- `gradlew.bat build -x test runGameTestServer -PgameTestNamespaces=saodg_highlights -PgameTestRunDirectory=run/gameTestHighlights` 成功：1 项组合 GameTest 通过，验证超过 500 格的实际已登记必杀怪仍发送位置、揭示延迟、非所属玩家隔离、淘汰、确认死亡、真实死亡及返回阶段清除。日志 `logs/enemy-highlights-validation.log`。
- 客户端增加低实体渲染距离的兜底判断后，`gradlew.bat build -x test` 成功；日志 `logs/enemy-highlights-package.log`。该补充仅影响客户端渲染选择，服务端专项逻辑没有再修改。
- Java/GameTest/packTest 编译、重映射打包和 `git diff --check` 通过。两次 build 都跳过 JUnit，未运行默认全量套件。
- 尚未启动真实客户端截图或双客户端验收，因此穿墙线框的实际画面、着色器兼容及远距视觉效果仍待验收，不将服务端坐标测试等同于视觉验收。

安装包 `build/libs/saodg-0.5.4-neoforge-dev.jar`，SHA-256：`71BCE84D6EE63D4C8E161111B33FEC45CE73E3A234FF25F92B333EFF5BFF792C`。协议从 28 升为 29，两端必须更新。
