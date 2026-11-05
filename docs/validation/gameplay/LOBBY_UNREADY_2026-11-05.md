# 取消个人准备与风险确认撤销

2026-11-05；0.6 工作区；Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17；协议 30。

队伍页已准备按钮改为“取消准备”，命令为 `/saodg unready` 或 `/saodg party unready`。服务端仅移除操作者准备及风险同意；配置修订号、队伍和其他成员确认不变。重新准备仍需当前入场/进度及明确风险确认。UNREADY 作为独立网络动作追加，协议 30 强制两端同步；没有存档或配置迁移。

## 验证

- `gradlew.bat build test --tests cn.saodg.domain.lobby.LobbyTest --tests cn.saodg.domain.run.PortalEntryChargeTest runGameTestServer '-PgameTestNamespaces=saodg_lobby,saodg_config,saodg_sync' -PgameTestRunDirectory=run/gameTestUnready` 成功。日志：`logs/unready-validation.log`。
- **12 项定向 JUnit**：9 项 LobbyTest（含撤销阻止 freeze、保留他人准备、幂等、陌生人/过期修订拒绝）与 3 项上一轮 PortalEntryChargeTest。
- **17 项 GameTest**：上述三个命名空间全部通过。新增场景使用两个嵌入式在线玩家，验证 UI 请求取消、队长 start 明确报 waiting_ready、仅本人遗失风险同意撤销、普通 ready 不能复用旧同意、旧取消包重放不能撤销后来准备、非 OP 命令、伪造玩家和旧配置修订拒绝。沿用大厅、管理员规则和状态同步回归。
- 客户端：`gradlew.bat runClient -PpartyReadyPreview`；在既有隔离 `notification-preview` 存档中创建真实本机大厅、确认准备、通过按钮请求取消并截图。成功；日志 `logs/unready-client-preview.log` 记录真实取消请求已获确认、出发被阻止。已人工查看 `build/previews/party-ready/ready.png` 与 `build/previews/party-ready/canceled.png`：按钮与成员状态正确，开始按钮随取消禁用，文字无重叠。

本轮构建明确过滤 JUnit，未执行或声称无过滤全套通过。上一轮无过滤 build 在既有高难布局大样本测试中主动中止的限制保持。嵌入式连接及单客户端集成服务器不代表真人双客户端、完整 SAO/KubeJS 整合包或生产验收通过。先前首领转场验证属于协议 29 快照，本轮保留其源码并定向复验纯计时测试，不将两轮计数拼成全量结果。

文档链接检查、内容审计、`git diff --check` 通过；80 个有效房间、5 个非活动受保护定义、340 个生产模板保持完整。

当前产物 `build/libs/saodg-0.6.jar`，SHA-256：`cdf747fe73bc8bf2cd9879d678c0e6af66479b9233cfedaf270233b5f163e52c`。同名文件已更新为协议 30 快照，不能用上一轮协议 29 产物的哈希验证它；未自动安装到外部整合包目录。
