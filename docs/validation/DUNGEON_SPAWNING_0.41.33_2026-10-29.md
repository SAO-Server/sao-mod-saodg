# 副本自然刷怪扫描：0.41.33

源码 `3cd243e694e306f46d784cd4a5740951b60c7663`。仅在副本维度每次服务端 level tick 开始时关闭区块自然刷怪标志，避免强加载区块继续执行自然刷怪候选搜索；普通维度与 `doMobSpawning` 游戏规则不变。难度更新会重设标志，因此每 tick 重新应用。显式生成的副本敌人不依赖该标志，但本版尚未重跑原生整合包完整通关。

独立源码导出打包成功，41 个结构、496 个中文键，未包含 beta。随后在同一导出运行 `runGameTestServer packTestJar --offline --console=plain -x downloadAssets -x downloadMCMeta -PgameTestNamespaces=saodg_spawn -PgameTestRunDirectory=run/gameTestServer-spawn-04133`：1 项必要 GameTest 通过，Gradle 正常退出，43 秒。验证真实 level tick 关闭副本标志、普通维度及游戏规则保持，以及同难度强制刷新标志后再次应用。没有重跑 JUnit 或完整套件，也未替换用户客户端或原服。

日志 `logs/dungeon-spawn-04133-20261029.log`，SHA256 `94e484280e50be6fbebc458dafe8ddb0a405b23cc9fc6143cf05d482a8570a15`。

开发包 `build/verified/0.41.33-dev-3cd243e694e3-20261029-075710-0ee47e44/saodg-0.41.33-dev.jar`，SHA256 `0167436130aa956398bae9cf14b1c375c959597c2d3342bb0ea26b255680de84`。包含此前的 `door_y` 和默认开放实例生成/启动设置，详见 [门高与入场配置](ROOM_HEIGHT_ENTRY_0.41.21_2026-10-29.md)。

修改前另对 0.41.32 在已授权私有测试服采集 JFR：原生双人主线再次通过，17 个死亡/经验确认、合计 440 XP，回程/清理成功。进程正常停服，夹具归档，217 份既有人物相关文件保持，配置未变；保全记录 `logs/native-trial-profile-preservation-20261029.json`。本次未复现此前约 19 秒延迟，不能宣称已定位或解决。控制台秒级试炼窗口内记录的 GC 最长约 27ms、主线程等待最长约 73ms；这些是采样/阈值事件记录，不代表所有耗时上限。原记录 `logs/native-trial-profile-20261029.jfr`，摘要 `logs/native-trial-profile-summary-20261029.json`。
