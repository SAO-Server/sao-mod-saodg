# 首领传送门注视警告：0.41.19

源码提交 `aedd34b34935d44579d2d5844c20c0cca0a91e28`。

设计要求进入首领前说明探索将结束。原实现已有血房完成聊天广播和目标说明，但碰撞射线无法看见无碰撞的传送门，因此新增门前注视提示：距门 6 格内看向本局实际血房传送门时，HUD 焦点与每秒刷新的动作栏显示“踏入即全队转场，结束探索”。没有增加确认或等待，仍由真实门体接触即时触发全队转场。

专用 OUTLINE 射线识别无碰撞门面，沿途实体方块仍阻挡；普通门、秘密和谜题继续使用原有碰撞射线。注视提示与实际入门共用服务端门体身份判断：本局 BOSS_READY、已完成血房、真实门块和原声明出口位置。提示不修改阶段、修订、钥匙或探索状态。只向本局实际在线、可行动且处于合法已发现血房位置的玩家发送动作栏；没有新增广播地图位置或请求字段。协议 20、世界格式及正式入场门禁不变。

## 实际验证

在全新提交导出 `.gradle/source-release-aedd34b34935-20261029-044103-2d07ca63` 中仅运行：

```powershell
.\gradlew.bat '-Dnet.minecraftforge.gradle.check.certs=false' runGameTestServer --offline --console=plain -x downloadAssets -x downloadMCMeta '-PgameTestNamespaces=saodg_combat' '-PgameTestRunDirectory=run/gameTestServer-portal-warning-04119-20261029'
```

复用上轮已下载、id 为 1.20.1 的 Minecraft 元数据，避免上一轮已遇到的远端元数据超时；没有跳过编译或 GameTest。

1 项完整通关夹具通过，78 秒正常退出。夹具现有三个谜题种子／首领阶段／传送／结算／清理路径继续运行，新增门前真实人物瞄准、放置遮挡再移除的快照检查：非碰撞门可见警告，石砖遮挡时不可见，注视前后仍为 BOSS_READY、原修订和 1 把钥匙。随后实际接触门，保留原全队传送、一次消费和重复接触去重断言。

日志 `logs/portal-warning-04119-20261029.log`，SHA256 `9efce987780dd7a440c4499869b6fa4addb831c4773cf2eacd27710812c33cef`。仅验证服务端焦点投影与完整服务流程，未验证真实客户端动作栏的可见效果或提示阅读时间；没有运行原生整合包、其他命名空间或全量 JUnit。

## 开发包

`build/verified/0.41.19-dev-aedd34b34935-20261029-044103-2d07ca63/saodg-0.41.19-dev.jar`

SHA256 `94607a2ad5d1abea18bc42ef1d4b0525320df00541c6d719b376a0757bf55bd6`。独立打包检查 41 个结构、482 个语言键、映射/refmap 和 beta 排除通过。打包工具为 package-only，运行检查随后在同一导出单独执行。

包含上一版队友生命展示；没有替换或重启用户客户端、整合包或原服，没有改变私有原生测试服。真实联机、客户端视觉、完整兼容与故障矩阵仍未完成。
