# 首领转场停留确认与探索提醒

2026-11-05；工作区 0.6；Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17。

任意队员碰门即全队转场改为连续停留 60 个服务端刻；操作栏显示秒数，离开或潜行取消。开始确认时提醒本局队伍未完成的战斗房、谜题与秘密数量，同局提醒间隔至少 100 刻。确认按运行与玩家隔离，不修改存档或协议，不提前消耗钥匙或结束探索。

## 验证

- 首次无过滤 `gradlew.bat build` 在既有高难一万种种子回归中持续运行，15 分钟时主动停止测试工作进程，Gradle 返回失败；此轮不记为完整构建或全套 JUnit 通过。日志：`logs/portal-charge-build.log`。
- `gradlew.bat build test --tests cn.saodg.domain.run.PortalEntryChargeTest runGameTestServer -PgameTestNamespaces=saodg_combat -PgameTestRunDirectory=run/gameTestPortalConfirmation`：专项构建/打包及 3 项 JUnit 通过，但运行夹具未通过，不能把该组合命令记为成功。日志：`logs/portal-charge-runtime.log`。
- 运行夹具修订：嵌入式连接没有真实移动包，需显式驱动方块接触；完整 `doTick` 会引入残余移动，已改用零距离 `Entity.move` 触发真实碰门回调。原战斗脚本每 5 刻操作一次，会使连续接触重置，现仅确认阶段改为逐刻操作（确认后恢复原频率）。早期失败记录保留在 `logs/portal-charge-runtime-retry.log`、`logs/portal-charge-runtime-final.log`。
- 最终运行命令：`gradlew.bat runGameTestServer -PgameTestNamespaces=saodg_combat -PgameTestRunDirectory=run/gameTestPortalConfirmationContinuous`：成功，1 项组合 GameTest 完成 7 次成功通关及 2 次故障循环；最终 runs=0、pendingReturns=0。首轮使用两个嵌入式在线玩家验证离开重置、潜行取消、双人同时确认、全队转场、单次扣钥匙与首领去重。日志：`logs/portal-charge-runtime-continuous.log`。
- 内容检查通过：80 个有效房间、5 个受保护非活动定义、340 个生产模板；文档链接检查与 `git diff --check` 通过。

新增 PortalEntryChargeTest 覆盖重复方块回调、连续计时、中断与玩家隔离。CombatGameTest 扩展实际联机对象的离开与潜行取消、重新计时、全队转场、单次扣钥匙及首领去重检查。

未做真人双客户端、完整 SAO/KubeJS 整合包及真实网络重连验收。未修改 HUD 或菜单绘制；新提示复用原版操作栏与实例消息。测试连接不能替代真实客户端显示验收。

产物：`build/libs/saodg-0.6.jar`；包含本轮服务端逻辑与本地化，未自动安装到任何外部游戏目录。

SHA-256：`d7da1946393e852078abfcd05f91a4b13b18102e9aeeedca5e32eb9739ff8fb5`。
