# 未提交功能复核、拆分提交与远端推送

2026-11-03，分支 `codex/contactor-console-neoforge`。本轮在文档维护提交 `b148334` 之后，按用户授权检查余下工作区、拆分功能并推送当前分支；此前“未提交/未推送”记录是上一轮维护时的状态。

## 本地功能提交

| 提交 | 范围 |
|---|---|
| `76422a3` | 默认入场楼层改为 0/5/10/15，调整权威楼层检查夹具与攻略基线文案 |
| `7d19dc0` | 持续满饱食/饱和度、满饱食进食与饮品，保留资产冻结和地形保护；饮食运行夹具独立批次 |
| `5a63374` | 三份持久化清单、单个实体备用、出生房先入、数量/耗时预算、异步区块轮询、快检与统计；含紧密耦合的配置、日志和生成夹具 |
| `5273350` | 同实例远距星标怪定位及协议29，服务端观测与客户端绘制、运行夹具 |
| `1109bf5` | 中文玩法提示与模组描述；保持语言键和格式占位符，修正极难默认门槛15层 |
| `1eb25c1` | 忽略本地 `.nbtcreator` 状态，不加入其内容 |

共享文件按功能选择暂存：InstanceEvents 中饮食和生成等待免伤分别提交；UiSyncService 中开局入口与高亮投影分别提交；SaodgConfig 中楼层默认值先独立提交；语言键按功能加入，最后才提交现有中文润色。没有使用全工作区盲目 add。

## 实际检查与复测

- `gradlew.bat build -x test` 编译、GameTest/packTest 编译及重映射打包通过（本轮首次组合命令显式排除了 test，不计作 JUnit 结果）。
- `gradlew.bat test --tests '*SlotAllocatorTest' --tests '*ConfigValueRulesTest' --tests '*SimpleCombatRetirementTest'`：6项通过，0失败、0错误、0跳过。日志 `logs/feature-review-junit.log`。同时确认文档迁移后的测试 JSON 路径可用。
- `gradlew.bat runGameTestServer -PgameTestNamespaces=saodg_generation_slices,saodg_pregen,saodg_blueprints,saodg_config,saodg_nutrition,saodg_highlights -PgameTestRunDirectory=run/gameTestFeatureReviewFinal`：17项全部通过。日志 `logs/feature-review-runtime-final.log`。
- 组合测试初次发现饮食与预生成夹具共享目标难度、预生成夹具硬编码“标准”假设。分别设置独立批次后，进一步修正预生成夹具使用实际备用难度（服务记住上次开局难度）；不修改生产匹配规则。前两次失败不计为通过，最终重跑成功。
- `python tools/verification/content_audit.py --check`：80活动房、5个保留的未启用功能定义、340生产/引用模板，错误为0。日志 `logs/feature-review-content.log`。
- `python tools/verification/documentation_audit.py --check`、JSON解析、语言键重复和占位符签名检查、`git diff --check` 均通过。
- 暂存内容审查未加入日志、世界、玩家数据、模组JAR或凭据；已跟踪JAR仅原Gradle wrapper。

本次没有运行无过滤全量 JUnit/默认全部 GameTest，没有真人双客户端、完整整合包、真实重启或远距定位画面验收；不把专项结果表述为全量通过。

## Git 边界

所有提交追加到原分支，不 amend/rebase/force，不变更已有标签，不合并或推送 main。远端在本轮开始时尚无同名分支；最终以 `git push -u origin HEAD` 建立并设置该分支的 upstream，并用 ls-remote 核对远端提交与本地HEAD。远端CI结果不属于本地验证结论。
