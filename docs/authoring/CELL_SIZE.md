# 8.0 房间尺寸契约

地牢 JSON 的 layout.cell_size 允许 32 或 48，缺省 48。同一 room_pool 全部同规格，包含入口、特殊房、精英和 Boss。旧房池保留独立 ID。以下均为合并到现有 schema 的字段示例。

```json
{"layout":{"grid":[6,6],"cell_size":32,"attempt_limit":32,"room_pool":["saodg:compact/entrance_01","saodg:compact/boss_01"]}}
```

房间 schema 5 用 size 与 footprint 推导格宽。以下为双格片段，完整房间仍需类型、身份、交互等字段。

```json
{"footprint":[2,1],"size":[64,28,32],"rotations":[0,90,180,270],"door_y":2,
 "ports":[{"id":"north","facing":"north","min":[13,2,0],"max":[18,6,0]},
          {"id":"east","facing":"east","min":[63,2,13],"max":[63,6,18]}],
 "parts":[{"body_template":"saodg:compact/elite/p00_body","wall_template":"saodg:compact/elite/p00_walls","offset":[0,0,0]},
          {"body_template":"saodg:compact/elite/p10_body","wall_template":"saodg:compact/elite/p10_walls","offset":[32,0,0]}]}
```

每个占用格推荐一对 32×H×32 分层 NBT，按 32 倍数偏移，分片无重叠、无遗漏。跨格内部边缘留通路，勿在模板内增加缝。旋转后引擎按 33 步长补缝。每格外沿 0/31，门切向 13..18，纵向 door_y..door_y+4，世界 Y=66..70。旧规格外沿 0/47，切向 21..26，步长 49。旧存档缺 stride 时沿用 48。槽位间隔仍为 1024。

在仓库根目录执行以下检查。首条可替换为待验房间 JSON，检查门位和尺寸。第二条遍历生产房池和模板引用。第三条由 NeoForge 加载测试资源中的双格房间并检查四向旋转后的实际放置计划。

```powershell
mise exec -- python tools/verification/content_audit.py --room src/gameTest/resources/data/saodg/compact_test.json --cell-size 32
mise exec -- python tools/verification/content_audit.py --check
mise exec -- .\gradlew.bat runGameTestServer -PgameTestNamespaces=saodg_boss_arena -PgameTestRunDirectory=build/compact-runtime
```

测试房间使用独立 NBT，未加入生产房池。旧的 48 格专用美术生成器继续输出原规格。

## 隔离副本验证

以下命令生成只含入口、战斗、双格精英、据点和四格首领房的 32 格测试数据包，位于 build/compact-pack-runtime/world/datapacks/compact_fixture。重新生成会更新该目录下的测试文件。此包用来检查加载、通路、存档和预生成缓存，不能用于正式玩法。

```powershell
mise exec -- python tools/verification/compact_fixture.py
mise exec -- .\gradlew.bat runGameTestServer '-PgameTestNamespaces=saodg_compact,saodg_boss_arena,saodg_spacing,saodg_map,saodg_wall_fill' -PgameTestRunDirectory=build/compact-pack-runtime
```
