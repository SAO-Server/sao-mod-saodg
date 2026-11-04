# 蓝图缓存身份与损坏恢复

环境：0.5.4-neoforge-dev，Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17 / Gradle 8.8。缓存格式仍为 3，继续兼容格式 2；不修改存档、配置或网络协议。

## 修复

原先缓存建立索引后，读取只验证内容哈希。如果文件在此期间被其他蓝图替换，相同内容版本的不同副本、难度或种子可能被当作原条目使用。现在读取时核对完整索引身份（内容哈希、副本、难度、种子），不匹配则跳过。

原先首个缓存文件损坏或丢失会抛出异常，使调用方无法在本次请求使用后续健康蓝图。现在逐个尝试，全部无效时返回空结果，由现有调用方重新生成。初始化同时处理 NBT 解析的运行时异常。无效文件保留至后续缓存补充覆盖，不修改世界方块或实例所有权。

新增运行时夹具 `changedAndCorruptPlansFallBackWithoutWorldWrites`，覆盖索引建立后三种身份字段变化、压缩文件损坏、文件丢失、健康条目消费和全失效回退；保留既有持久化、三份上限及槽位平移夹具。

## 验证

- `python tools/verification/content_audit.py --check`：通过，80 个活动房间、5 个受保护非活动房间、340 个引用模板，无错误。
- `python -m unittest discover -s tools -t . -p 'test_*.py' -v`：35 项通过。日志：`logs/tools-bugfix-2026-11-04.log`。
- 首次与全量构建并行启动蓝图专项 GameTest，JVM 原生内存分配失败，未形成测试通过证据。日志：`logs/blueprint-recovery-2026-11-04.log`。
- 修改前启动的无过滤 `gradlew.bat build`：成功，JUnit 287 项，285 项通过、2 项可选原生二进制用例跳过，失败及错误均为 0；包含三档难度各 10000 个布局种子检查，耗时 18 分 38 秒。该次打包先于缓存修复，不将其视为最终修复产物的构建结果。
- 最终修复产物：`gradlew.bat "-Dorg.gradle.jvmargs=-Xmx512m -Dfile.encoding=UTF-8" --max-workers=1 build -x test runGameTestServer -PgameTestNamespaces=saodg_blueprints -PgameTestRunDirectory=run/blueprintRecoveryTest` 成功，2 项必需 GameTest 全通过，耗时 1 分 43 秒。环境变量 `JAVA_TOOL_OPTIONS=-Xmx1024m -XX:ActiveProcessorCount=2`，顺序重跑未再出现内存分配失败。此次跳过 JUnit，不将其声称为最终修改后的无过滤全量构建。日志：`logs/blueprint-recovery-final-2026-11-04.log`。
- `python tools/verification/documentation_audit.py --check` 与 `git diff --check`：通过。

本记录不代表真人多人、完整整合包或生产环境验收。
