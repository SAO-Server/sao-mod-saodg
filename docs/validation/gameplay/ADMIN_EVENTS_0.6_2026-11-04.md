# 随机事件管理员配置与完成奖励

0.6，Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17 / Gradle 8.8。协议保持29，两端同步更新。

## 行为

`/saodg admin config` 新增独立“随机事件”分类。12项配置纳入服务端allowlist、权限、修订冲突检测及保存回滚：概率、每局上限、时长和三种事件各自的启用/必做/额外地牢经验。新副本保存完整规则，运行中不读取新设置。没有改动旧存档的自动事件或追发历史奖励。

正常完成战斗/谜题后才抽取事件。必做事件将清房记录、通行钥匙及后续门禁延期至事件完成；可选事件不拦截。疾风/守护在本房入口六格内执行 `/saodg event` 完成，低语在事件触发后发现本房秘密完成。房间页显示必做目标。失败谜题的原有失败通行路径保留，不给失败房间补发事件奖励。

事件额外奖励目前为地牢经验（每种0–100000），仅完成事件的本局记录参与计算。通关时并入合格队员的基础奖励payload与指纹，沿用一次性奖励操作、意图及回执；中途退出或奖励关闭不会独立发奖。默认均为0。与SAO钱包、属性经验和箱子付费选择无关。

## 验证

- 首次检查发现事件服务、中文文件和一个夹具被零字节内容覆盖；语言文件从上一轮已验证JAR恢复，夹具从HEAD恢复并重加配置数量断言，重建事件服务。随后扫描源码/JSON未再发现全零文件。第一次编译失败日志：`logs/events-admin-compile.log`，恢复后编译成功：`logs/events-admin-compile2.log`。
- 首轮 `test --tests 'cn.saodg.domain.exploration.*' --tests 'cn.saodg.domain.reward.*' build runGameTestServer '-PgameTestNamespaces=saodg_secrets,saodg_config' -PgameTestRunDirectory=run/eventsAdminTest`：20项定向JUnit、14项GameTest通过。测试包含实际清房入口的必做拦截、保存回读、完成释放、已存在增益保护、事件额外经验进入单一基础offer及重复准备不增加offer；管理员既有权限、保存、撤销权限及81项allowlist回归通过。日志 `logs/events-admin-validation.log`。
- 真实客户端 `runClient -PadminConfigPreview -PeventsConfigPreview` 成功退出，生成并人工查看 `build/previews/admin-config/admin-config-events.png`、`admin-config-events-more.png`、`admin-config-events-small.png`：12项设置可浏览，1280×800与640×480布局正常。日志 `logs/events-admin-preview-focused.log`。先前通用预览在自动编辑不在视野内的旧设置时失败，改用独立事件预览路径，保留原有通用预览。
- 最终 `build -x test runGameTestServer '-PgameTestNamespaces=saodg_secrets,saodg_config' -PgameTestRunDirectory=run/eventsAdminTest` 成功，15项GameTest通过，包含新增可选事件不拦截清房场景。日志 `logs/events-admin-final.log`。客户端截图后没有再修改布局。
- 最后补强事件领取端点的在线玩家对象身份校验后，重新执行定向JUnit和打包成功：20项JUnit通过、零失败/跳过，耗时18秒。日志 `logs/events-admin-package-final.log`，产物 `build/libs/saodg-0.6.jar`；JAR内中文JSON可解析并包含新分类。内容审计（80活动房间、5非活动定义、340模板）、文档审计及差异格式检查通过。该记录不宣称无过滤全量JUnit、生产整合包或真人多人验收通过。
