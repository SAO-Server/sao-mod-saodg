# SAODG

Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17 的独立多人迷宫区模组，接入现有 SAO 与 KubeJS，不使用归档的 SAO rewrite。

当前工作区开发版本 **0.5.4-neoforge-dev**，网络协议 **29**，分支 `codex/contactor-console-neoforge`。客户端和服务端需同步更新。开发分支及工作区验证不等于正式发布或生产验收。

[文档总目录](docs/README.md) · [版本变更](CHANGELOG.md) · [开发说明](docs/development/DEVELOPMENT.md) · [CI/CD](docs/development/CI_CD.md) · [工具分类](tools/README.md)

- 随机房间、主路钥匙门、谜题、独立首领场地、评分和个人奖励结算。
- 当前活动房池 80 间、引用 340 份生产模板；建筑制作资料与生产内容分开管理。
- 后台三份持久化方案、最多一个实体备用实例，出生房先入后等待开门；生成和回收由服务器管理。
- 生成支持数量/耗时双预算、空区段快检及分阶段指标；同实例星标怪提供远距定位。
- 管理员使用 `/saodg admin config` 配置，`/saodg admin metrics` 查看指标；69 项服务端管理配置以源码 allowlist 为准。

## 开发

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-17' # 按实际安装位置调整。
.\gradlew.bat build
.\gradlew.bat test
.\gradlew.bat runGameTestServer
.\gradlew.bat runClient
.\gradlew.bat runServer
```

请先阅读 [AGENTS.md](AGENTS.md)；不要在未保护 `build/` 内创作资产的情况下执行全项目 clean。`references/`、世界、日志、JAR 和本地 NBT 工具状态不提交。

## 验证边界

[当前生成优化记录](docs/validation/generation/GENERATION_SLICES_2026-11-03.md)注明实际命令、专项范围及未验收事项；不把 `build -x test` 说成全量构建通过。真人多人、完整整合包及生产环境仍需按 [验收计划](docs/design/ACCEPTANCE_PLAN.md) 验收。

完整版本沿革、旧验证结果和旧玩法表述保留在 [README 历史快照](docs/archive/README_HISTORY.md)；按主题查阅 [全部验证记录](docs/validation/README.md)。

[第三方声明](THIRD_PARTY_NOTICES.md) · [参考源码](docs/reference/REFERENCE_GUIDE.md) · [建筑制作](docs/authoring/README.md) · [配置与运维](docs/operations/README.md)
