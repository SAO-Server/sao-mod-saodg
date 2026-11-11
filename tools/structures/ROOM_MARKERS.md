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
| 秘密交互点 | 黄绿色混凝土 | 实际交互方块位置 | 磁石与 `secrets` 坐标（运行时显示秘密宝箱） |
| 机关控制点 | 青色混凝土 | 实际交互方块位置 | 石砖与 `controls` 坐标 |
| 玩家落点 | 蓝色混凝土 | 玩家脚部位置，仅一个 | 空气与 `arrival` 坐标 |

默认仅输出 `markers.json`；加 `--replace` 才额外输出 `cleaned.nbt`，保留其余 NBT 数据。输出目录必须不存在，源文件不会被覆盖。脚本不会自动修改生产资源或房间定义。

分片可分别运行并使用 `--offset X Y Z` 指定该片相对完整逻辑房间的偏移，作者偏移按48格网格，勿填运行时49格间距。清单坐标已加偏移，清理后 NBT 仍保持分片本地坐标。合并多个清单时人工核对全房仅有一个落点。

`room_fields` 是供审阅合并的现有房间字段片段，刷怪点仍需核对落脚碰撞、净空和可达性；实体、箱子等其他模板数据仍须经过现有导入验收。脚本不替代房间验收。

精英/首领分类不会自动配置 encounter。可破坏墙的 `required_item: TODO` 是待填写的设计字段，目前只记录位置与材质，尚未接入服务端的道具判定、破坏权限和实例状态恢复；替换成裂纹石砖不会自动获得特殊破坏行为。后续接入时应使用该清单，逐项补齐规则后再发布。

## 游戏内放置物品与战利品

本次扩展由 Agent 辅助生成。在建筑用创造模式世界中领取专用物品，例如：

```mcfunction
/give @s saodg:marker_spawn 64
/give @s saodg:marker_elite 64
/give @s saodg:marker_boss 64
/give @s saodg:marker_secret 64
/give @s saodg:marker_control 64
/give @s saodg:marker_arrival 64
/give @s saodg:marker_clue 64
/give @s saodg:marker_loot 64
```

物品有中文名称和对应颜色，放置后为原版混凝土；仅允许创造模式且不能在运行中的地牢维度放置。不要将对应颜色用于普通装饰。
粉色表示秘密铭文提示，导出还原镶金黑石并输出 `secret_clues` 坐标，需手动绑定秘密索引、类型和提示文本；棕色表示战利品箱，导出为携带 `saodg:chests/secret` 战利品表的箱子并输出 `loot_chests` 坐标。

在仓库根目录运行 `mise exec -- python tools/structures/room_markers.py <结构.nbt> --output build/<新目录> --replace`，取回 `cleaned.nbt` 与 `markers.json`。源文件保持原样。坐标清单须审阅后合并到房间定义，工具不会自动发布或覆盖生产结构。

地牢内秘密磁石会转换为宝箱，机关、谜题提示和重置点增加不同自建模型的悬浮实体标识；底层交互方块仍负责碰撞与规则判定。门、传送门和谜题反馈方块继续保留。实体右键经过原有距离、遮挡和房间权限检查。

箱子为队伍共享库存，首次开启生成面包、箭、火把和少量铁锭；战利品表可在 `src/main/resources/data/saodg/loot_tables/chests/secret.json` 调整。铭文秘密仍需先解读。持久化开箱记录禁止重建实例时再次生成战利品；若世界库存丢失，不补发已生成物品。首次开箱记录与世界库存不是跨文件原子事务，崩溃窗口可能损失战利品，尚需运行时重启验收。
