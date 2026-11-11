# SAODG 6.3-beta 地图 HUD、房间引导与秘密直取验证（2026-11-11）

## 范围

本记录验证当前工作树的以下改动：

- 地图大小使用独立客户端设置 `display.mapScale`，默认100%，范围75%–125%。
- 房间引导仅生成于出生点主路门口和谜题房入口。
- 秘密线索使用独立蓝色小立方体和专用 `saodg:dungeon_marker` 几何模型。
- 取消铭文封印，秘密可直接调查；旧 `inscription` 内容按 cache 兼容载入。
- 本局私有的悬浮标记在清理前被识别并移除，不隔离复用槽位。
- 版本号更新为 `6.3-beta`。

## 自动验证

```powershell
mise run test
```

82个测试套件完成：330项测试，326项通过，4项依赖本机可选模组二进制的测试跳过，0失败。其中包含三难度各10,000个实际内容布局种子。

```powershell
mise run game-test -- -PgameTestRunDirectory=build/gameTestRun63 '-PgameTestNamespaces=saodg_secrets,saodg_concurrent,saodg_reconnect,saodg_messages'
```

在新运行目录中，`saodg_secrets`、`saodg_concurrent`、`saodg_reconnect` 和 `saodg_messages` 共14项GameTest全部通过。运行日志确认首领重连、秘密和并发实例的悬浮标记均随实例清理，所有槽位正常释放。

```powershell
mise exec -- python tools/verification/content_audit.py --check
```

内容审计通过：80个活动房间、5个受保护非活动定义、340份生产模板，340份均被引用，0错误。

```powershell
mise run build -- -x test
```

构建通过，JUnit 已在此前单独通过，因此本次构建跳过重复测试但不跳过编译、PackTest、GameTest编译、打包和校验。

## 产物

- `build/libs/saodg-6.3-beta.jar`
- 大小：11,394,213字节
- SHA-256：`4427CF9F566368DB9336D0D7A5E3E4D71BFFEBDC89C6CC144DD3AD35DC8CDF04`
- Pack验收辅助产物：`build/libs/saodg-6.3-beta-pack-acceptance.jar`
- Pack验收辅助产物 SHA-256：`0F82CDC5CD5CF7DACF86C1B2284F0C11E6E46F4F51751328574627DE35688FBE`

## 未覆盖

地图滑块的最终视觉效果、引导实体在整合包客户端中的模型/粒子表现、实际多人交互距离及不同队伍并发下的画面拥挤度仍需游戏内客户端验收。自动测试不能替代真实客户端、完整SAO整合包或生产服务器验证。
