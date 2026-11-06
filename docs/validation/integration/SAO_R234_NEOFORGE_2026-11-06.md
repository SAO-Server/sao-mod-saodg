# SAO r234 NeoForge 原生阵容兼容（2026-11-06）

## 原因与范围

用户端 `SAO OATH0.8` 使用 `mod_1cab0b39_1cab0b39-1.2.0-r234-neoforge.jar`，原先只有旧 Forge r234 的 `SaoEvents` 类指纹，导致 `nativeEncounterMobs` 开局前检查拒绝。Mixin 插件也独立拒绝该类，所以仅修改实体准入不足以修复。

对照本地 `SAO-server-0.7/mods/mod_1cab0b39_1cab0b39-1.2.0-r234.jar`，通过 `javap -p -c -s` 及 ASM 规范化类重写检查：唯一方法变化是 `rightClick(RightClickItem)` 从锻造锤右键处理变成直接返回。移除该方法后，两类在去除调试信息并重建常量池后字节完全一致。死亡 XP/额外掉落、冰弓命中、状态读取及玩家 tick 的原始方法均保持。

| 二进制 | SHA-256 |
| --- | --- |
| 旧 r234 JAR | `4d6ff00c069ecacbab4353311bccf8fcb0abfc528ccd2f47fe10594113888d9b` |
| NeoForge r234 JAR | `d951db01777c30802b7f0fe48aa9cbba29ebe2b26024814687d3a26b5ceba421` |
| 旧 SaoEvents.class | `6daf0eb184452b7520d54b1624c063cb06e14edcedc3223b88edc05d59164691` |
| NeoForge SaoEvents.class | `fface51f512479922f659c10c3b692e8e379c9dbf986d001da8a94749995a704` |

`SaoEventsBinary` 共用上述两个精确类指纹，供实体准入和 Mixin 插件读取；其他类仍保留原有精确检查。没有复制上游实现或资产，没有开放整个版本号或命名空间。安装包内 SaoMonster 及灾变 3.31 四个相关类均与原适配指纹一致。

## 验证

- JDK 17 / Gradle 8.8 / NeoForge 47.1.106 / ForgeGradle 6.0.54。
- `SaoEventsBinaryTest` 两项和 `NativeMobBinaryTest` 一项实测通过，零跳过，使用以上两个实际 JAR。测试检查未知指纹拒绝、NeoForge 右键方法为空、其他类内容规范化后完全相同，以及受支持怪物的 ID/尺寸/模型资源。
- 独立任务命令：`gradlew.bat -I build/compat-r234-neoforge/focused.gradle compatR234Test`，设置 `SAODG_LEGACY_SAO_JAR` 和 `SAODG_NATIVE_MOB_JAR` 指向上述原件。init 脚本仅用于本地独立报告目录，未纳入源码。
- 编译、GameTest 夹具编译、重混淆和打包已完成。完整测试重跑观察到试炼、标准各一万种子通过；随后工具运行环境刷新，原进程不再存在，独立报告目录未生成最终 XML，不能宣称完整 build 或全量测试通过。没有运行 `runGameTestServer`。
- 留存产物：`build/verified/sao-r234-neoforge-20261106/saodg-0.6beta.jar`，SHA-256 `0ffb809938377531574c7de882e2b8a1b1a8630e2846d9b837f2c5bf2392b3ee`。
- 首次聚焦测试编译发现新增测试中的括号笔误，已修正；首次完整 build 的测试阶段被并行构建占用的报告文件阻断，改独立报告目录重跑。

本轮不证明实际 Mixin 变换后的游戏内开局、自然 AI、原生经验写入、多队隔离或真人多人验收；没有修改用户整合包、配置或存档。工作区已有其他未提交功能修改，本轮未撤销或覆盖；当前构建包包含工作区现状。
