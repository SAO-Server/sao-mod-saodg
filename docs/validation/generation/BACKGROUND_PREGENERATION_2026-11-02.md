# 后台备用实例与默认门槛验证

2026-11-02，0.5.4-neoforge-dev，Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17 / Gradle 8.8。

## 行为

- 默认开启一个后台备用遗迹实例，初始标准难度，之后跟随最近请求开局的难度。空闲服务器工作刻分批生成，默认 128 方块；普通开局接管同难度、同内容版本的备用槽位，未完成时按原 `blockChangesPerTick`（默认 2048）继续。
- 完成的备用实例保留结构与区块票据，直到队伍接管、配置关闭或内容/目标难度失效。实际入场仍检查资格、在线状态、物品资产、返回记录及存储屏障；后台没有成员、怪物或奖励。
- 显式种子命令不使用备用布局。重启后按未完成实例进入清理，不复用旧备用实例。新增空成员日志只能带 `background=true`；普通空成员日志仍拒绝读取。回退旧版本前需关闭后台并等回收完成。
- 后台每工作刻最多启动一个区块加载；生成时重置维度空闲计时，避免无玩家维度休眠阻塞实体区块 IO。前台生成和回收优先；后台超时预算随低速预算放大。
- 管理配置“性能”增加开关和独立预算；最低 SAO 通关层数默认改为简单/标准/高难/极难 = 0/5/10/15，已有配置不覆盖。

## 本次确认结果

- `gradlew.bat build -x test runGameTestServer -PgameTestNamespaces=saodg_config -PgameTestRunDirectory=run/gameTestPregenerationConfig`：成功，打包与 GameTest/packTest 编译成功，9 项管理配置 GameTest 全部通过。日志 `logs/pregeneration-config-validation.log`。
- `gradlew.bat test --tests '*SlotAllocatorTest' --tests '*ConfigValueRulesTest'`：5 项 JUnit 通过，无跳过。日志 `logs/pregeneration-unit-validation.log`。
- `gradlew.bat runGameTestServer -PgameTestNamespaces=saodg_pregen -PgameTestRunDirectory=run/gameTestPregenerationFinal`：1 项组合场景通过，验证空成员日志读回、普通空成员拒绝、备用不阻塞入场、未完成布局接管与加速、回收释放、自动补充、完整备用实例接管和下一刻入场、四档门槛默认值。
- 上述专项日志中，未完成接管的局经过 324 刻进入；完成的备用局开局时剩余写入 0，1 刻进入。只说明本次隔离环境结果，不代表生产时间承诺。
- 中文 JSON 可解析，`git diff --check` 通过。

初次专项测试因夹具未开启 keepInventory 被现有入场检查拒绝，修正夹具；第二次暴露无玩家维度休眠及后台超时过短，修正后专项通过。管理配置测试原先写死 65 项，随新增两项更新为 67 项并检查新增键，重跑通过。

无过滤 `build` 曾运行至大批量布局 JUnit，但进程中断，未取得最终成功结果，不作为全量通过证据。未复用磁盘旧 JUnit 报告计数。未运行默认全部 GameTest、真人双客户端、真实重启恢复、性能压力及可视化客户端验收。

结构模板解析、布局规划与放置计划构造仍同步执行，曾在隔离测试观察到数秒准备开销；方块预算限制分批放置/检查数量，不保证单刻耗时上限。没有新增异步世界写入。

安装包 `build/libs/saodg-0.5.4-neoforge-dev.jar`，SHA-256：`4C47DD075A97647CAAA2B3AF06F8E2530B1C0622CA2A0DAB070791427E03C090`。
