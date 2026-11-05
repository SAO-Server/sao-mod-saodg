# 队伍有效准备活动续时

2026-11-05；0.6 工作区；Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17；协议 30。

原准备期限固定从创建开始，邀请、加入和准备都不续时，默认两分钟可能在正常协作中耗尽。现在实际成功的准备活动重置空闲期限；只读、重复和失败请求不重置。最后 30 秒提醒一次，过期仍清理并清除风险同意；迟到操作不能复活过期队伍。

沿用 `dungeon.lobbyTimeoutTicks` 的键、数值和默认值，语义由创建后的总寿命改为有效活动间的空闲寿命。新期限使用活动当时配置，已有期限不被管理修改立即改写。未新增网络、存档或配置字段，重启不保留大厅。新增对配置/准备的真实在线演员检查，并为 leave 入口补齐相同身份检查；其余入场、实例及回程边界保留。

## 验证

- `gradlew.bat --offline '-Dnet.minecraftforge.gradle.check.certs=false' build test --tests cn.saodg.domain.lobby.LobbyTest --tests cn.saodg.client.PendingUiActionTest runGameTestServer '-PgameTestNamespaces=saodg_lobby,saodg_config,saodg_sync,saodg_combat' -PgameTestRunDirectory=run/gameTestLobbyActivity`：成功；11 项定向 JUnit（LobbyTest 9、PendingUiActionTest 2）和 20 项上述命名空间 GameTest 全部通过。战斗组合场景包含 7 次通关和 2 次故障循环，结束 runs=0、pendingReturns=0。日志 `logs/lobby-activity-validation.log`。该开关仅为沿用已确认的 ForgeGradle 联网预检查绕过，不修改实际 TLS 信任或证书校验，依赖保持锁定并离线读取。
- LobbyActivityGameTest 使用两个嵌入式在线玩家；只调整本夹具大厅期限以模拟接近到期，不跳过业务入口。覆盖有效邀请/加入/难度/准备/取消/移除/离开续时，重复操作、只读快照及伪造玩家不续时，风险同意保留，真实调度发出且不重复 30 秒提醒，真正空闲解散，以及迟到请求不能复活。
- 客户端：`gradlew.bat --offline '-Dnet.minecraftforge.gradle.check.certs=false' runClient -PpartyReadyPreview -PlobbyActivityPreview`。复用隔离 notification-preview 存档，真实建队并准备，等待倒计时减少后点击取消，再检查剩余时间增加且未重新准备。输出 `build/previews/lobby-idle/`，不覆盖前轮截图。成功；日志 `logs/lobby-activity-client.log` 确认真实取消将剩余时间从 2360 刻续为 2400 刻，同时保留未准备状态。人工查看 `ready.png` 和 `canceled.png`，倒计时 01:58 → 02:00，开始按钮保持禁用、风险提示保留，文字无遮挡。

本轮 JUnit 明确过滤，不是无过滤全套通过。此前全量构建在高难布局大样本测试中主动中止的限制保持。嵌入式连接和单客户端本机集成服务器不替代真人双客户端、完整 SAO/KubeJS 整合包、实际延迟或生产验收。

内容审计通过（80 个有效房间、5 个非活动受保护定义、340 个生产模板），文档链接检查和差异格式检查通过。

当前产物 `build/libs/saodg-0.6.jar`，SHA-256：`7f70ee2c443337bc76d56b14c4ff0048bdb55776313367acc47c5abf2ea7f053`。同名文件更新为包含空闲续时的协议 30 快照，前轮哈希不适用于当前文件；未自动安装到外部整合包。
