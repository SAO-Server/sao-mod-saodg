# 房间事件菜单与领取指引

2026-11-05；0.6 工作区；Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17；协议 30。

随机事件原先只提供命令领取。现在房间详情显示可选/必做事件，疾风/守护可点击“领取房间回响”，六格之外禁用并提示靠近入口。低语按钮仅显示真实发现要求，不解锁秘密。完成后不再提供领取按钮，进入首领战后拒绝探索事件领取。

RoomEventService.rejection 是命令、菜单投影和实际交互共用的非变更检查。ROOM_ACTION 增加 event 选项，仍经过运行 ID、运行修订、实际房间与人物资格验证；没有新动作枚举、资源模板、协议、存档或配置字段。完成/奖励仍复用原有事务，不改变经验和货币所有权。

## 验证

- 首次在线构建卡在 ForgeGradle EnvironmentChecks.testServerConnection 的 TLS 握手；在开始编译前停止该任务，保留 `logs/event-menu-validation.log`。改用现有完整缓存离线运行，没有关闭 TLS 验证或更改依赖版本。
- `gradlew.bat --offline build test --tests 'cn.saodg.domain.exploration.*' --tests cn.saodg.client.ui.RoomColumnTest runGameTestServer '-PgameTestNamespaces=saodg_secrets,saodg_sync' -PgameTestRunDirectory=run/gameTestEventMenu`：成功；9 项定向 JUnit（RoomColumnTest 4、RoomEventTest 2、SecretProgressTest 3）和 9 项所选命名空间 GameTest 全部通过。日志 `logs/event-menu-offline-validation.log`。
- 扩展 SecretJournalGameTest 的铭文低语、藏物疾风、守护及可选事件场景：验证实际房间事件投影、跨运行请求拒绝、远距禁用与服务端拒绝、入口附近完成、低语按钮不产生秘密/解读/完成记录、完成后无按钮、重复请求无额外经验/贡献，以及首领阶段不可领取。原有保存回读、秘密协作、效果所有权和基础奖励去重继续运行。
- 客户端投影渲染预览：`gradlew.bat --offline '-Dnet.minecraftforge.gradle.check.certs=false' runClient -PpuzzlePreview -PeventMenuPreview`；仅用公开投影构造截图，不创建真实副本、不声称验证网络交互。四种状态：疾风可领取、守护距离不足、低语、640×480已清房可选事件。输出 `build/previews/room-events/`，不覆盖既有谜题截图。首次预览成功，日志 `logs/event-menu-preview-offline.log`。四种按钮状态断言通过，已查看四张截图；小窗口顶部导航遮挡标题的问题已据图修复，导航宽度随窗口缩短，正常窗口不变。最终打包与复拍命令为 `gradlew.bat --offline '-Dnet.minecraftforge.gradle.check.certs=false' jar runClient -PpuzzlePreview -PeventMenuPreview`，成功；四种按钮状态断言及复拍通过，人工复查 640×480 图中标题不再被覆盖。日志 `logs/event-menu-final-preview.log`。另一次仅带 --offline 的客户端启动也卡在同一预检查，保留 `logs/event-menu-preview.log`。本地检查 ForgeGradle 6.0.54 的 EnvironmentChecks.checkEnvironment 后确认该命令行开关只跳过 testServerConnection 预检查；没有改动实际 HTTPS 的信任管理器、协议或证书验证，也没有写入全局 Gradle 配置。

这是定向构建与运行验证，不是无过滤全套通过。此前无过滤构建在高难布局大样本测试中主动中止的限制保持；真实双客户端、完整 SAO/KubeJS 整合包、实际延迟及生产验收未完成。客户端预览只验证绘制，实际交互由运行夹具中的服务端入口验证。

定向运行之后只调整了玩家提示文本和窄窗口顶部导航按钮宽度；最终命令重新编译、重映射打包并验证客户端绘制，没有把该次 jar 任务当作新的全量构建或测试套件运行。

最终产物 `build/libs/saodg-0.6.jar`，SHA-256：`73c55eea96f0cc3898cadb34ef05117157fbe1062d20158a2419718a4a1cfce0`。同名文件更新为包含事件菜单的协议 30 快照，前轮哈希不能验证当前文件；未自动安装到外部整合包。内容审计通过（80 个有效房间、5 个非活动受保护定义、340 个生产模板），文档检查与差异格式检查通过。
