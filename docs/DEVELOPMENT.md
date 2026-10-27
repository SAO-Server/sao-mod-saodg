# 开发与构建

当前实现：`0.1.0-dev`，M0 工程基线与少量 M1 纯规则；详细证据见
[首轮验证记录](validation/M0_BASELINE_2026-10-27.md)。设计中的副本流程尚未对玩家开放。

## 环境

- 64 位 JDK 17。默认系统 Java 25 不适用于此工程，请在当前 PowerShell 中指定 Java 17。
- Gradle Wrapper 8.8，ForgeGradle 6.0.54，Minecraft 1.20.1 官方映射，Forge 47.4.10。
- 本机 `SAO-0.76` 客户端 JSON 和 `SAO-server-0.7` 的 Forge libraries/启动脚本均为 47.4.10，故锁定此版本。
- 初次构建需要联网访问 Gradle 分发、Forge Maven、Maven Central 和 Mojang 下载服务。
- 不需要全局安装 Gradle，不需要安装 SAO、KubeJS 或任何参考模组即可构建和运行基础测试。

在工程根目录执行：

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-17' # 调整为实际的 JDK 17 路径。
.\gradlew.bat build             # 编译、JUnit、编译 GameTest、重混淆打包。
.\gradlew.bat test              # 单独运行 JUnit 纯规则测试。
.\gradlew.bat runGameTestServer # 运行独立 Forge GameTest 专服，测试结束后退出。
.\gradlew.bat runClient         # 启动开发客户端。
.\gradlew.bat runServer         # 启动普通开发专服，无图形管理界面。
```

以上任务均已通过 `tasks --all` 核实存在。`build` 和 `runGameTestServer` 已实际通过；
`runClient` 与普通 `runServer` 尚未执行，不等于目标整合包已兼容。
普通专服首次启动会要求开服者自行阅读并接受 Minecraft EULA 后再启动。

产物：`build/libs/saodg-0.1.0-dev.jar`。开发运行目录按配置隔离：
`run/client`、`run/server`、`run/gameTestServer`，均不应纳入版本控制。
测试使用独立生成的世界，不指向现有客户端存档或实际服务器目录。

JUnit 报告位于 `build/reports/tests/test/index.html`。
GameTest 结果位于 `run/gameTestServer/logs/latest.log`；可保存 Gradle 标准输出到 `logs/`。
`build` 只编译 GameTest，执行运行时测试需要另跑 `runGameTestServer`。

## 当前入口与配置

- `/saodg`：说明当前工程状态。
- `/saodg admin status`：OP 2，显示版本、协议、预设、人数/并发上限和开本阻断原因。
- 网络通道：`saodg:main`，协议 `1`，要求两端都安装兼容版本；当前没有玩法消息。
- 配置：各世界 `serverconfig/saodg-server.toml`，默认 `STANDALONE`。
- 可配置人数 1～4、并发 1～2、大厅/生成超时和重连窗口；当前只定义参数，实例调度尚未消费它们。
- `SAO_SERVER` 额外要求资料、濒死、队伍、钱包和死亡资产能力；当前适配器尚未实现，始终阻断开本。

客户端玩家文案统一位于 `assets/saodg/lang/zh_cn.json`。
专服控制台未加载客户端中文语言资源时可能显示翻译键；启动日志同时提供可检索的诊断键。

## 源码边界

| 路径 | 当前职责 |
| --- | --- |
| `bootstrap` | 模组入口、配置/事件装配、启动健康日志 |
| `domain/lobby` | 不可变大厅、房主权限、名单/难度/内容版本变更清除准备、固定名单快照 |
| `domain/run` | 完整阶段转换守卫、修订号、紧邻重复转换识别、战斗阶段失败出口 |
| `application` | 当前能力阻断诊断；后续装配开本、回程等用例 |
| `platform/forge` | Forge 配置、命令、协议握手 |
| `src/test` | JUnit；领域代码不引用 Minecraft、SAO、KubeJS |
| `src/gameTest` | 独立运行时夹具与自制空结构，不进入发布 JAR |

`Lobby.freeze` 只是不可变快照，尚不是可重入的开本服务；后续服务必须在主线程原子消费大厅，
重新检查在线/濒死/占用/适配器状态，再持久预约槽位。
`RunLifecycle` 只决定转换是否允许，不提供保存屏障、不触发清房或发奖，不能把它的重放识别当作奖励事务。

## 下一步 M1

1. 固定 `saodg:dungeon` 空白维度，持久化槽位预约/占用/清理/隔离状态与玩家索引。
2. 将大厅规则接入服务端命令、入场复检和固定地图生成队列，加入区块票据生命周期。
3. 实现并保存返回点、落点校验、进场部分失败回滚、退出与重启后登录回程。
4. 实测两队隔离、断线/重启与 50 轮开关回收；达到验收出口后才开放管理员原型开本。

奖励、经济写入、SAO 内部类和 KubeJS 脚本改动均留在后续对应里程碑。
