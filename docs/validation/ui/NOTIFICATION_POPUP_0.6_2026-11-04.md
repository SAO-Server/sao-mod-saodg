# 0.6 地牢弹窗显示修复

Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17。客户端配置 `display.showHud=true`，因此不能将问题直接归因于关闭 HUD。

## 修复内容

- 新增随机事件（触发、完成、旧版自动事件）及本房秘密集齐通知策略，使用可见卡片并保留聊天中的操作说明。
- `DungeonNotice` 专用包先在客户端直接应用弹窗策略，再将需保留的文本送入系统聊天。聊天事件不再是该专用包唯一的弹窗入口。这样整合包聊天订阅者取消消息时，弹窗仍可入队。
- 转发期间通过 `try/finally` 维护重入状态，SAODG 聊天订阅者不重复处理本条已应用策略的消息。普通系统聊天和谜题消息继续使用既有入口；HUD关闭或F1隐藏时仍不强制弹出。
- 操作邀请、奖励恢复等消息仍保留原聊天行为，没有放宽任意消息转弹窗的白名单。通知仍以实例UUID作为上下文，跨局清除旧通知。

## 验证

- `test --tests 'cn.saodg.client.notice.*' build`：成功，14项定向JUnit通过，零失败/跳过。日志 `logs/notification-popup-fix.log`。此命令过滤JUnit，不称为无过滤全量构建通过。
- `runClient -PnotificationPreview`：成功。独立客户端夹具模拟HIGHEST优先级聊天取消，真实调用 `DungeonNotice` 的客户端接收入口（不冒充网络传输验收），检查队列仍有一条通知、没有重复排队、转发状态恢复及两刻后渲染帧仍存在。日志 `logs/notification-popup-preview.log` 包含两条 `popup verified despite chat cancellation`；截图 `build/previews/notifications/event-popup.png`、`secret-popup.png` 已查看，卡片在游戏画面中正常出现。当前默认缩放和位置沿用原HUD规则，没有更改UI样式。
- 最终 `build -x test` 打包成功，耗时13秒，日志 `logs/notification-popup-package.log`；产物 `build/libs/saodg-0.6.jar`。此轮跳过JUnit，定向14项结果见上文。文档审计和差异格式检查通过，源码/JSON未发现全零文件。未自动安装至用户整合包，未提交或推送。

测试使用复制的 GameTest 世界 `run/client-notification-preview/saves/notification-preview`，不使用或修改用户整合包存档。尚未证明用户实际整合包中的拦截者身份，当前修复针对代码中确认存在的链路依赖及缺失策略。
