# 房间人工标记工具

在建筑副本中用专用彩色混凝土标记特殊位置，再保存 Java 结构 NBT。这些颜色必须专用于标记，扫描会把同种方块的装饰也识别为标记。原建筑请单独保留。

```powershell
python -m pip install nbtlib==2.0.4
python tools/structures/room_markers.py --legend
python tools/structures/room_markers.py build/manual/room.nbt --output build/marked_room_audit
python tools/structures/room_markers.py build/manual/room.nbt --output build/marked_room_export --replace
```

分类、中文名称、标记方块和最终材质统一在 `tools/structures/room_markers.json` 修改，也可通过 `--config` 指定另一份配置。`--legend` 输出分类说明和游戏内领取命令。无需安装额外游戏模组。

| 分类 | 方块 | 人工放置方法 | 导出后 |
| --- | --- | --- | --- |
| 普通刷怪点 | 红色混凝土 | 怪物脚部位置，头顶留空 | 空气与 `spawns` 坐标 |
| 精英刷怪点 | 橙色混凝土 | 怪物脚部位置 | 空气与独立坐标清单 |
| 首领刷怪点 | 紫色混凝土 | 怪物脚部位置 | 空气与独立坐标清单 |
| 道具可破坏墙 | 黄色混凝土 | 墙面每个可破坏方块均放置 | 裂纹石砖与逐块坐标清单 |
| 秘密交互点 | 黄绿色混凝土 | 实际交互方块位置 | 石砖与 `secrets` 坐标 |
| 机关控制点 | 青色混凝土 | 实际交互方块位置 | 石砖与 `controls` 坐标 |
| 玩家落点 | 蓝色混凝土 | 玩家脚部位置，仅一个 | 空气与 `arrival` 坐标 |

默认仅输出 `markers.json`；加 `--replace` 才额外输出 `cleaned.nbt`，保留其余 NBT 数据。输出目录必须不存在，源文件不会被覆盖。脚本不会自动修改生产资源或房间定义。

分片可分别运行并使用 `--offset X Y Z` 指定该片相对完整逻辑房间的偏移，作者偏移按48格网格，勿填运行时49格间距。清单坐标已加偏移，清理后 NBT 仍保持分片本地坐标。合并多个清单时人工核对全房仅有一个落点。

`room_fields` 是供审阅合并的现有房间字段片段，刷怪点仍需核对落脚碰撞、净空和可达性；实体、箱子等其他模板数据仍须经过现有导入验收。脚本不替代房间验收。

精英/首领分类不会自动配置 encounter。可破坏墙的 `required_item: TODO` 是待填写的设计字段，目前只记录位置与材质，尚未接入服务端的道具判定、破坏权限和实例状态恢复；替换成裂纹石砖不会自动获得特殊破坏行为。后续接入时应使用该清单，逐项补齐规则后再发布。
