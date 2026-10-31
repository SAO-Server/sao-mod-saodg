# NBT 与超平坦制作世界

此处是可提交的可复用工具；任务生成器和生成文件按 [存放规范与操作说明](../../docs/NBT_AUTHORING.md) 放入 `build/nbt_models/<任务名>/`。工具目录与迁移映射见 [总目录](../README.md)。

结构转换依赖 Python 3.10+；运行全部仓库工具与测试统一使用 Python 3.12：

```powershell
python -m pip install -r tools/requirements.txt
python tools/structures/structure_world.py create --layout tools/structures/examples/structure_layout.json --output build/nbt_models/flat_example/world
python tools/structures/structure_world.py export --world build/nbt_models/flat_example/world --output build/nbt_models/flat_example/exports/r01
python -m unittest discover -s tools -t . -p 'test_*.py' -v
```

`create` 写 Java 1.20.1 `level.dat`、Anvil `region/*.mca` 和 `structure_map.json`；`export` 按映射回导完整 NBT 与适用的主体/墙层。所有输出目录必须尚不存在。编辑前将制作世界复制到客户端 `saves/`，退出世界后回导实际编辑的那份存档。脚本自身不安装存档或更新生产资源。

大型展览用 `create --max-chunks 32768` 显式提高区块预算；生成过程按区域加载来源。修改后可用 `export --structure b001` 只回导一座建筑（ID 从实际映射读取，可重复指定）。
