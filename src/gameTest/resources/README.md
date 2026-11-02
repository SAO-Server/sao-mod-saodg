# GameTest fixture

`data/saodg/structures/empty.nbt` 是本项目自行生成的 3×3×3 空结构，
使用 gzip 压缩的原版结构 NBT，未复制任何参考仓库内容。
等价 SNBT（空列表的元素类型为 compound）：

```snbt
{DataVersion:3465,size:[3,3,3],palette:[{Name:"minecraft:air"}],blocks:[],entities:[]}
```

此资源仅进入 gameTest 源集，不进入发布 JAR。

`data/saodg_wall_fill/structures/empty.nbt` 是同一空结构的命名空间副本，供门洞墙体填充测试使用。
