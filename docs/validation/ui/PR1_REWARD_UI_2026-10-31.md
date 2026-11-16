# PR #1 奖励箱与界面修复验证

> 2026-11-16 工作树整合说明（由 Agent 辅助生成）：下文保留旧分支 `174ea11` / `6958f54` 的历史验证与截图，不代表当前 NeoForge 7.0 工作区的行为或验收结果。经用户确认，当前交互保持不变，包括跳过动画时直接开启；未合入旧分支强制长按、移除再开入口和旧 HUD 布局的实现。此次仅恢复独立的 `RewardChestClaimGameTest`、对应模板与本记录，并将 `saodg_reward_chest` 加入默认运行时测试命名空间；旧实现仍由合并历史保留。下方旧客户端夹具及构建命令仅适用于原始分支。

2026-10-31。基于 PR `0a838e8`，先合入 `main@c96bdaf`，保留 Minecraft 1.20.1 / Forge 47.4.10 / Java 17、协议25和现有保存格式。

## 行为

- 删除结果页的重复开箱入口、确认框、专用状态机、前后两箱交接动画及其文案、测试和预览演示。生产客户端不再查询 `repeatable` 或构造下一箱请求。
- 两种动画模式都先选择档位，再长按宝箱一秒确认；提前松开、返回和关闭不会提交领奖。跳过动画只使已确认成功的领奖直接展示结果。进行中的选择使用选择时保存的动画偏好。
- 服务端继续由 `RewardService` 为同一玩家同一局创建唯一 CHEST 操作；不新增奖励记录、不更改钱包归属或去重协议。
- 通知布局接收实际 HUD 的位置和尺寸，先寻找主停靠区内的空位；小窗口使用护甲栏与快捷栏之间的下方空隙，再回退到其他屏内位置。极端自定义放大、完全占满窗口而无法同时摆放时，仅在通知存续期间省略该 HUD。
- 结果页和已提交的开箱画布每帧适配当前窗口；绘制、悬停和点击共用同一坐标映射。窗口变化不会重发领奖或重置已确认奖励；未提交的暂存选择仍返回选档页。

## 实际验证

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-17'
.\gradlew.bat test --tests 'cn.saodg.client.*' --tests 'cn.saodg.domain.reward.*' build --offline --console=plain
.\gradlew.bat build --offline --console=plain
.\gradlew.bat runGameTestServer -PgameTestNamespaces=saodg_reward_chest -PgameTestRunDirectory=run/pr1-reward-chest --offline --console=plain
.\gradlew.bat runClient -PrewardUiRegressionPreview --offline --console=plain
python tools/verification/content_audit.py --check
go run github.com/rhysd/actionlint/cmd/actionlint@v1.7.12 .github/workflows/ci.yml .github/workflows/release.yml
```

- 定向构建成功：85项 JUnit 全部通过，无跳过。覆盖两种动画模式下选择与取消不提交、长按至1000ms只提交一次；覆盖 GUI 2/3/4、多种分辨率、地图开关、0/4名队友和自定义 HUD 锚点的通知避让，以及窗口缩小后的结果边界和点击映射。
- 独立 Forge GameTest：1项通过。实际创建服务器人物，通过原生物品事务及真实人物文件回执领取宝箱；10次同档重试不增发，换档请求拒绝，重复完成回调不产生第二条 CHEST 操作。重新从磁盘载入奖励账本后仍保持原操作、原档位和原物品数。已加入 CI 的 features 命名空间列表。
- 独立真实客户端夹具通过并正常退出：两种模式的选择和取消、成功回执后的首次动画／直接结果、1280×720到854×480的窗口变化、GUI偏好变化后的结果边界和勾选框点击，以及 HUD 与通知分离。夹具使用注入的服务端投影展示奖励，**不作为端到端服务器发奖或真人输入的证据**。
- 生产内容审计通过：80间活动房、5间保留的非活动功能定义、340份生产模板，零引用错误。
- 固定版本 actionlint 对两份工作流检查通过；Go代理首次下载超时，临时使用 `GOPROXY=direct` 后退出0，无诊断输出。没有修改机器的持久代理或Go配置。
- 成品 JAR 检查通过：包含 `RewardViewport`，不存在 `ReopenGate`、重复开箱确认框／交接类型和相应语言键；两种新增夹具均未进入主JAR。
- 完整未过滤 `build --offline --console=plain` 成功，耗时30分08秒：231项 JUnit，229通过、2跳过、0失败、0错误。trial / standard / elite 各10,000个布局种子检查全部通过。跳过项为 `SaoRangedItemsTest` 中的两项可选原生职业弓参考二进制检查，不作为该原生组件的兼容验收。此轮完整结果取自本次新生成的XML，不复用历史发布计数。

客户端复验默认在独立的 `run/client-pr1-reward-ui` 下运行，不打开玩家存档。最终截图轮次为避免与完整构建共用输出目录，使用临时 Gradle init 将其 build目录指向 `build/pr1-preview-validation`、项目缓存指向 `.gradle/pr1-preview`；被测源码和夹具不变。

保留排错过程：首次清理误删两个绘制方法的参数，编译报错后恢复；首次客户端夹具的补偿时间早于卡片就绪时间，修正夹具时钟后通过；新增的联合布局检查发现通知滑入边缘压到护甲栏，补足滑入余量后85项定向测试通过。未通过删除回归断言消除这些失败。已删除的测试仅对应本次移除的重复开箱及无确认直开功能。

## 截图

以下为独立开发客户端的实际截图；通知样例使用生产绘制器和布局计算，不加载完整 SAO 界面包。完整包默认面板边界另外由布局断言和 Java2D 预览核对。

选择后的长按确认：

![长按确认](../images/pr1-reward-ui/staged-confirmation.png)

缩小窗口后的结果页：

![缩小后的结果](../images/pr1-reward-ui/result-resized.png)

跳过动画后的已领取结果：

![跳过动画结果](../images/pr1-reward-ui/skip-result.png)

小窗口中的通知与 HUD：

![通知避让](../images/pr1-reward-ui/hud-notice-small.png)

## 验证边界

不代表正式开本或真实整合包验收。未做真人双客户端联机、远程网络重试、进程重启、SAO原生钱包支付或完整 SAO 界面包实机验收。服务端测试中的账本重新载入不等同进程重启。没有部署到用户客户端或原服。
