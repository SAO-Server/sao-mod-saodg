# 操作超时后的刷新恢复

2026-11-05；0.6 工作区；Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17；协议 30。

原 `UiSyncService.action` 对 SNAPSHOT 更新请求序号后直接返回，没有更新 `action_ack`。当某次操作未到服务端、下一次刷新已到时，旧请求被序号检查永久拒绝，而客户端的 PendingUiAction 永远等不到确认，导致按钮一直禁用。

现在新刷新与普通请求一样推进确认序号，再安排完整快照。该确认只表示此前请求已经处理或被新序号排除，结果仍以服务端投影为准。迟到旧请求被原序号检查拒绝，刷新不重新提交任何操作，也不写奖励、货币、角色进度或副本日志。未新增协议、存档或配置字段；当前协议仍为 30。

## 验证

- 修复前：新增 UiRefreshRecoveryGameTest 后，`gradlew.bat runGameTestServer -PgameTestNamespaces=saodg_sync -PgameTestRunDirectory=run/gameTestRefreshBefore` 在“完整刷新应解除未抵达请求的等待”断言处失败。另两项既有同步测试通过。日志 `logs/ui-refresh-before.log` 保留原始复现。
- 修复后：`gradlew.bat build test --tests cn.saodg.client.PendingUiActionTest --tests cn.saodg.domain.lobby.LobbyTest --tests cn.saodg.domain.run.PortalEntryChargeTest runGameTestServer '-PgameTestNamespaces=saodg_lobby,saodg_config,saodg_sync' -PgameTestRunDirectory=run/gameTestRefreshRecovery`。成功；14 项定向 JUnit（PendingUiActionTest 2、LobbyTest 9、PortalEntryChargeTest 3）和 18 项上述命名空间 GameTest 全部通过。日志 `logs/ui-refresh-validation.log`。
- 新运行场景覆盖未抵达请求的刷新恢复、已执行但回应丢失的刷新恢复、刷新不代为取消准备、迟到旧操作拒绝、恢复后新的显式操作可执行、旧刷新不能回退确认序号。服务端确认字段通过只读反射观察，嵌入式连接不伪装成真实 UI 网络客户端。
- 实际客户端故障注入预览：`gradlew.bat runClient -PpartyReadyPreview -PrefreshRecoveryPreview`，复用隔离 notification-preview 存档。仅测试夹具分配一个不发送的取消准备请求，并将等待起点提前到超时；之后使用真实刷新按钮与网络请求恢复。再发送迟到旧包并执行新的显式取消，检查状态。截图写入 `build/previews/ui-refresh/`，不覆盖前轮取消准备截图。成功，日志 `logs/ui-refresh-client.log` 记录 timeout released、late packet rejected、new explicit cancellation succeeded。已人工检查 `timeout.png` 和 `recovered.png`：超时警告、按钮禁用和恢复正确，文字无重叠；`canceled.png` 记录之后的新显式取消完成。

本轮构建过滤 JUnit，不记为无过滤全套通过；之前无过滤构建在高难布局大样本测试中主动中止的限制保持。嵌入式连接及单客户端集成服务器不替代真人双客户端、实际不良网络、完整 SAO/KubeJS 整合包或生产验收。未修改奖励事务路径，也未据此宣称所有支付故障场景通过。

内容审计通过：80 个有效房间、5 个非活动受保护定义、340 个生产模板；文档检查与 `git diff --check` 通过。

本轮产物 `build/libs/saodg-0.6.jar`，SHA-256：`0d34576da74098daaf2fb3f971e2deedaac7949031ef454f89ee0cceafb7b715`。同名文件更新为包含刷新恢复的协议 30 快照，前轮哈希不适用于当前文件；未自动部署到外部整合包。
