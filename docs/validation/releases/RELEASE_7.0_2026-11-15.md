# 7.0 完稿房间与新安全房发布

目标版本 `7.0`、注解标签 `v7.0`；Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17 / 网络协议 30。由 Agent 辅助生成，发布目标为 [GitHub Release v7.0](https://github.com/Try2findwhoasked/SAODG/releases/tag/v7.0)。不包含作者工作区、个人存档、参考模组或验收附加包。

普通房池改为 57 间已检查的完稿结构，安全房为「春汐种舟驿」（`saodg:finalized/r036`）。总活动房池 74 间；新增 208 份分层模板，总生产模板 548 份，包含保留的非活动房资源。旧普通房及鸟居安全房仅移出活动池，定义与模板保留。完整源文件、排除原因、两个入口的最小适配与原生碰撞结果见 [接入记录](../authoring/FINALIZED_ROOM_IMPORT_2026-11-15.md)。

## 验证范围

版号调整前，同一房池及玩法源码在 6.3-beta 工作区通过未过滤构建：330 项 JUnit 中 326 通过、4 跳过；试炼/标准/精英各 10,000 个布局种子通过，固定房型覆盖四难度各 512 个种子。另有 7 项定向 GameTest 通过，包括 281 个房间旋转通路案例（新房 232 个）、四难度共 128 个布局种子及全部 232 个新房旋转的封墙落点检查。这些是 [当时的实际验证](../authoring/FINALIZED_ROOM_IMPORT_2026-11-15.md)，不能代替 7.0 标签的 CI 结果。

7.0 沿用既有标签发布流程：先核对注解标签、提交与 `mod_version=7.0` 一致，再对不可变提交运行全部 Python 工具检查、未过滤 Gradle 构建与 JUnit、默认 core 及 features 两套 GameTest。全部成功后才从本次 CI 下载唯一主 JAR，并校验来源提交、版号和 SHA256，然后公开 Release。流程及产物校验见 [CI/CD](../../development/CI_CD.md)；最终状态以 [Actions](https://github.com/Try2findwhoasked/SAODG/actions) 和 Release 附件 `verification.json` 为准。

发布包含 `saodg-7.0.jar`、`SHA256SUMS.txt`、`verification.json`。不会发布 `*-pack-acceptance.jar`，也不会自动安装到正在运行的游戏或服务器。

## 兼容与未验收事项

- 未新增运行依赖或更改网络协议、存档格式；Gradle 仅增加默认封墙锚点测试命名空间。
- 内容版本 `ruins-finalized-20261115`；旧预生成方案可能因内容哈希变化而失效。未验收进行中旧局的升级恢复，更新应安排在副本结束后，并同步客户端与服务端。
- 真人多人、完整整合包、生产经济与实际玩家通行仍需另行验收。稳定版本标签不表示这些项目已经通过。
