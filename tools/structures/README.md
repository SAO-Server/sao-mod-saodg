# NBT 与超平坦制作世界

管理模组房间池、生产NBT引用和作者结构库，使用独立的[结构工作台](workbench/README.md)，可双击 `tools/启动结构工作台.cmd`。原skill的 `启动网页细节控制台.cmd` 继续用于建筑细节编辑。

此处是可提交的可复用工具；任务生成器和生成文件按 [存放规范与操作说明](../../docs/authoring/NBT_AUTHORING.md) 放入 `build/nbt_models/<任务名>/`。工具目录与迁移映射见 [总目录](../README.md)。

Agent 原生选面挤出、内缩、轮廓偏移与缩放/弯曲/扭转/锥化使用 [shape_edit.py 接口说明](SHAPE_EDIT.md)。它通过本地工作区 Skill 发现冻结引擎，编译到现有预览、保护、预算和显式新版本导出流程；`mise exec -- python -B tools/structures/shape_edit.py capabilities` 返回参数契约。

结构转换依赖 Python 3.10+；运行全部仓库工具与测试统一使用 Python 3.12：

```powershell
python -m pip install -r tools/requirements.txt
python tools/structures/structure_world.py create --layout tools/structures/examples/structure_layout.json --output build/nbt_models/flat_example/world
python tools/structures/structure_world.py export --world build/nbt_models/flat_example/world --output build/nbt_models/flat_example/exports/r01
python -m unittest discover -s tools -t . -p 'test_*.py' -v
```

`create` 写 Java 1.20.1 `level.dat`、Anvil `region/*.mca` 和 `structure_map.json`；`export` 按映射回导完整 NBT 与适用的主体/墙层。所有输出目录必须尚不存在。编辑前将制作世界复制到客户端 `saves/`，退出世界后回导实际编辑的那份存档。脚本自身不安装存档或更新生产资源。

大型展览用 `create --max-chunks 32768` 显式提高区块预算；生成过程按区域加载来源。修改后可用 `export --structure b001` 只回导一座建筑（ID 从实际映射读取，可重复指定）。

`dimension_bundle.py --world <展示存档> --output <新目录>` 可生成服务器新维度增量包，默认 `saodg_gallery:registered_buildings`。停服后把包内 `datapacks/`、`dimensions/` 合并到实际存档根目录，完整重启；不会打包 `level.dat` 或主世界区块。修改后用 `structure_world.py export --world <完整存档根目录> --dimension saodg_gallery:registered_buildings` 从该维度回导。详见上述操作说明。
