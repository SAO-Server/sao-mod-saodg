# SAO 地牢怪物池扩充

2026-11-04，0.5.4-neoforge-dev；Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17 / Gradle 8.8。

## 内容与兼容性

普通原生池从 8 种扩充至 14 种，新增荒野哥布林、射手哥布林、人形野猪战士、深渊哥布林、骷髅弓手、骷髅法师。小首领池从 2 种扩充至 4 种，新增强化野猪战将和石甲巨兽。最终 Boss 仍独立。各 ID 与四档权重、旧配置追加方式见[配置说明](../../gameplay/DIFFICULTY_JSON.md)。

选择依据是 SAO 原生类已有的近战/普通箭矢行为、实际碰撞尺寸与现有适配边界。没有加入其他灾变实体、任意工厂或召唤/爆炸类怪物。所有新增实体使用同一份已固定哈希的 `SaoMonster` 实现，既有原生装备指纹、箭矢租约及大体型无法放下时的后备逻辑继续适用；没有修改原生攻击实现。该版骷髅法师实际也是普通箭矢攻击。

默认 JSON 增加八项按难度加权条目，简单档偏向低阶近战，高难档增加重型/远程出现权重；这些是待实战校准的默认值。独立运行的原版/自制后备池保持原配置。已有管理员 JSON 保留，需按配置说明选择性追加；新建配置使用新的默认文件。活动副本仍使用开局快照，文件格式与协议均不变。回退旧版本不能读取包含新增实体 ID 的配置或运行记录。

## 实际验证

- 本地只读检查 `mod_1cab0b39_1cab0b39-1.2.0-r234.jar`，`SaoMonster.class` SHA256 为 `5b0356fc643c342560027431d94b32385ad18ba633bfd89a982beace18ee63cb`，与生产适配固定值一致。没有修改整合包、人物或世界文件，也未复制其源码或资源。
- 新增 `NativeMobBinaryTest` 从实际二进制提取字面常量数组，校验原生 ID、模型纹理和碰撞尺寸。仅执行映射到 Object 子类的静态常量初始化，不启动原生游戏逻辑；环境变量 `SAODG_NATIVE_MOB_JAR` 未设置时该可选测试跳过。本次已设置并通过。
- 首轮尺寸验证失败：候选 `end_strider` 宽 3.11 格，超过普通怪 3 格筛选范围，最终替换为宽 0.95 格的 `abyss_goblin`。小首领允许宽至 4 格，沿用已有哥布林酋长宽 3.89 格的空间回退边界。保留首轮日志 `logs/expanded-roster-junit-2026-11-04.log` 和尺寸审计日志 `logs/expanded-roster-binary-audit-2026-11-04.log`。
- `gradlew.bat test --tests 'cn.saodg.domain.encounter.*' --tests 'cn.saodg.integration.sao.NativeMobBinaryTest'`：28 项通过，无失败、无跳过。验证四档完整怪物池可达、固定种子可重现、普通/小首领分组、不把原生怪混入后备池，以及未知实体与最终 Boss 仍拒绝进入 JSON 随机池。日志 `logs/expanded-roster-junit-final-2026-11-04.log`。
- `gradlew.bat "-Dorg.gradle.jvmargs=-Xmx512m -Dfile.encoding=UTF-8" --max-workers=1 build -x test runGameTestServer -PgameTestNamespaces=saodg_config -PgameTestRunDirectory=run/expandedRosterTest`：成功，9 项必需 GameTest 全通过，耗时 1 分 34 秒。`JAVA_TOOL_OPTIONS=-Xmx1024m -XX:ActiveProcessorCount=2`。其中扩展了保存读取夹具，验证全部 18 个普通/小首领 ID 及出生装备指纹往返一致，关闭存档中的原生策略仍拒绝读取。日志 `logs/expanded-roster-runtime-2026-11-04.log`。本轮不宣称无过滤全量 JUnit 通过。
- 内容审计通过：80 个活动房间、5 个受保护非活动房间、340 个模板，无错误。文档链接审计及 `git diff --check` 通过。

没有运行新增原生实体的真实整合包 AI、多人战斗或全房型通行验收；二进制检查、抽签和保存读取验证不能替代上述验收。
