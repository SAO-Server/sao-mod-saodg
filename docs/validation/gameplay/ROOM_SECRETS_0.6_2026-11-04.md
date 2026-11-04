# 0.6 房间秘密机制

基线：Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17 / Gradle 8.8。版本号 `0.6`，协议29；玩法说明见[房间秘密](../../gameplay/ROOM_SECRETS.md)。

## 实现范围

- 首次铭文解读者和普通藏物已读提示随本局记录保存，移除服务层内存作为线索唯一来源。旧记录没有新增字段时按未读加载；校验索引格式、房间存在、成员身份和重复记录。
- `/saodg secrets` 仅回顾当前已发现房间本队已读文本及秘密发现数，不显示未读内容、隐藏坐标或其他实例信息。
- 读铭文本身不产生贡献；铭文藏物被找到后才为首次解读者和发现者记去重参与。普通藏物提示没有协助贡献。找齐本房秘密时通知全队。
- 首次读取先存盘再显示，保存失败撤回新读者；重复阅读/回顾/调查不增加评分。服务器重启仍按现有规则终止未完成副本，不增加断点续局。
- `gradle.properties`、README 和当前开发文档使用 `0.6`；历史版本记录保留。
- 增加三种清房随机事件：速度I、抗性I、秘密提示。适用房间35%概率，每局至多三次；未触发也保存。使用 SplittableRandom 按本局种子/房间确定结果，避免重回房间重抽。仅为本房有效成员施加短时增益，跳过已有同类效果；低语不产生物理解读或贡献事实。

## 验证过程

- 首次运行夹具编译发现清理方法参数缺失，补齐成员参数。
- 随后两次服务器启动在测试执行前发生 HotSpot 原生崩溃，分别为 G1 并发 GC 与 RuntimeStub 访问冲突，不能视为测试结果。日志 `logs/secret-06-runtime-final.log`、`logs/secret-06-runtime-retry.log`；JVM 报告在隔离目录 `run/secret06Test`。
- 解释执行 + SerialGC 的旧夹具启动较慢；新增事件改变验证范围后，确认该测试 JVM 身份并终止，重编译最终夹具。后续固定 SerialGC + C1；一次重混淆工具的 C2 崩溃日志位于 `build/reobfJar/hs_err_pid17844.log`。
- 夹具问题：遗漏测试命名空间的空结构模板；普通藏物没有现成生产场景，改为在隔离快照中构造 CACHE 变体；单房布局无法建立主路，修正为真实生成的完整布局。失败日志保留于 `logs/secret-event-06-runtime.log`、`logs/secret-event-06-runtime-fixture.log`、`logs/secret-event-06-c1.log`、`logs/secret-event-06-diagnostic.log`。没有为绕过失败改变生产主路或准入检查。
- 定向 JUnit：`test --tests 'cn.saodg.domain.exploration.*' --tests 'cn.saodg.domain.run.*'`，35项通过，零失败/跳过；包括事件可达性、固定种子可重复、每局三次上限和已存结果不重抽。最终 RNG 版本的结果在 `logs/secret-event-06-c1.log` 的 test 阶段，该次打包成功、旧单房夹具失败，不能称为整条命令通过。
- `runGameTestServer -PgameTestNamespaces=saodg_secrets -PgameTestRunDirectory=run/secret06Test`：3项实体交互夹具通过。分别验证铭文协作、CACHE提示无协助、速度/抗性真实施加与清除、保留既有增益、旧记录兼容、非成员读者与重复事件记录拒绝。日志 `logs/secret-event-06-full-layout.log`。普通藏物使用隔离快照变体，没有增加生产房间/模板。
- 最终 `gradlew.bat "-Dorg.gradle.jvmargs=-Xmx512m -Dfile.encoding=UTF-8" --max-workers=1 build -x test runGameTestServer -PgameTestNamespaces=saodg_secrets -PgameTestRunDirectory=run/secret06Test`：成功，5项必需GameTest全部通过（另含生产标记四向旋转和未注册角色交互/回顾拒绝），耗时1分22秒。`JAVA_TOOL_OPTIONS=-Xmx768m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -XX:TieredStopAtLevel=1`。日志 `logs/secret-event-06-final.log`。最终产物 `build/libs/saodg-0.6.jar`。本次跳过JUnit，不称为无过滤全量构建通过。
- 内容审计通过：80个活动房间、5个受保护非活动房间、340个模板，无错误。文档审计通过；JAR内 `META-INF/mods.toml` 版本为 `0.6`，包含 RoomEventService 和最终 RNG 实现。未执行0.6无过滤全量JUnit，不复用此前版本的全量统计。

所有运行夹具在隔离 GameTest 世界执行，未修改整合包服务器、人物和生产世界。自动化测试不等于真人多人和完整整合包验收。
