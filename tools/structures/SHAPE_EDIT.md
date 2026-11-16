# Agent 选面编辑与区域变形

由 Agent 辅助生成。`shape_edit.py` 将结构化意图编译为冻结引擎原生的 `paste_component` 候选操作，不修改冻结引擎，不写模型或批准。正式修改仍走原有看图、验证与显式新版本导出流程。

## 入口与依赖

从仓库根目录执行。需要已同步的 `.agents/skills/nbtcreator-workspace/nbt.py` 和它返回的运行时；不硬编码应用安装位置。模型读写、碰撞和预览复用运行时依赖（NumPy、Pillow、nbtlib），安装方法沿用该运行时 `requirements.txt`。纯能力查询不需要本地引擎或第三方依赖。

```powershell
mise exec -- python -B tools/structures/shape_edit.py capabilities
mise exec -- python -B tools/structures/shape_edit.py surface-context --request nbt_models/_workspaces/face-query.json
mise exec -- python -B tools/structures/shape_edit.py edit-compile --request nbt_models/_workspaces/shape-request.json --output nbt_models/_workspaces/shape-v01
mise exec -- python -B tools/structures/shape_edit.py edit-run --compiled nbt_models/_workspaces/shape-v01 --stage preview --output nbt_models/_workspaces/shape-v01-preview
mise exec -- python -B tools/structures/shape_edit.py edit-run --compiled nbt_models/_workspaces/shape-v01 --stage validate --snapshot nbt_models/_workspaces/shape-v01-preview/after.json --output nbt_models/_workspaces/shape-v01-check
mise exec -- python -B tools/structures/shape_edit.py edit-run --compiled nbt_models/_workspaces/shape-v01 --stage plan --output nbt_models/_workspaces/shape-v01-plan
```

`capabilities.operation_parameters` 提供七项操作的 JSON Schema。当前本机 Skill 的扩展入口 `scripts/modelling.py` 也转接这些命令；仓库入口是可提交的实现，Skill 重新同步后仍可直接使用。

## 坐标、选择与请求绑定

全部 XYZ 为完整主模型的全局坐标。`lo/hi` 是含边界的整数方块索引；`pivot` 是连续坐标，方块中心为索引加 `0.5`，须位于模型的连续边界内。

先读取真实表面。`face-query.json` 格式：

```json
{
  "source": "nbt_models/example/v01/master/whole.snbt",
  "source_sha256": "源文件实际SHA256",
  "face": {
    "lo": [4, 2, 4], "hi": [12, 8, 12],
    "seed": [8, 8, 8], "normal": "up", "match": "solid"
  }
}
```

种子必须是指定方向上暴露于真实空气或模型外的完整方块。选择仅在种子所在平面内按四邻接扩展；方向为 `east/west/up/down/south/north`。`match=state`（默认）限定精确状态；`solid` 可连接不同材质的合格完整块。选区外的真实实体仍会遮挡面，不把选区边界当作空气。

返回逐格状态、源主模型墙归属、选面数量、连续面坐标和 `face_sha256`。后续可把该哈希放入 `face` 锁定选择；源变化必定要重读。多步序列按前一步的候选重新选面，第二步若修改了选择则不能沿用第一步的面哈希。NBT 文件没有附带墙 mask 时，查询仅显示文件本身的归属；编译以真实主模型或坐标配置中的显式 `wall_positions` 为准。

`shape-request.json` 是完整请求，不接收代码：

```json
{
  "source": "nbt_models/example/v01/master/whole.snbt",
  "source_sha256": "源文件实际SHA256",
  "context": "nbt_models/example/v01/coordinates.json",
  "context_sha256": "坐标配置实际SHA256",
  "max_changed_blocks": 2048,
  "operations": [
    {
      "kind": "face_extrude", "label": "向上延长平台两格",
      "face": {
        "lo": [4, 2, 4], "hi": [12, 8, 12],
        "seed": [8, 8, 8], "normal": "up", "match": "solid"
      },
      "distance": 2,
      "write_bounds": {"lo": [4, 2, 4], "hi": [12, 10, 12]},
      "max_writes": 256, "overwrite": false
    }
  ]
}
```

可选 `cameras` 与 `cameras_sha256` 必须成对提供。哈希为文件实际字节的 SHA256；主模型支持原引擎的 SNBT、NBT 和完整 master JSON.GZ。上下文沿用 `coordinates.json`，包含真实 `start`、非空 `targets`、`interior_probes` 及适用的开口、保护、有效占地和相机；不因新工具放宽接入规范。

## 七项操作

所有步骤必填 `kind`、`label`、`write_bounds:{lo,hi}`。可选 `max_writes` 默认 4096，计几何和墙层归属变化的并集；`overwrite` 默认 false，只允许显式覆盖源选择之外的目标实体，不能越过保护或预算。墙层由每个输出体素的采样源继承，不能用请求字段统一改成主体；删除则移除归属。

| kind | 额外参数 | 精确定义 |
| --- | --- | --- |
| `face_extrude` | `face`, `distance` | 非零整数 ±1～32。正值沿外法向复制每个面格，保留原面；负值从原面开始向内逐层挖除，沿途必须有合格完整块。 |
| `face_inset` | `face`, `amount`, `depth` | amount/depth 为 1～32。以四邻接向内收缩轮廓 amount 格，保留边框，再将核心向内挖 depth 格。此处是体素内缩凹槽；没有网格拓扑的“零深度插入边线”。 |
| `face_offset` | `face`, `amount` | ±1～32，在原面平面内膨胀/收缩轮廓，采用曼哈顿距离。只修改这一层，保留孔洞边界的形态学语义；外扩材质/墙归属取曼哈顿最近原面格，等距按坐标排序。收缩移除边缘。 |
| `region_scale` | `lo`, `hi`, `pivot`, `factors:[sx,sy,sz]` | 相对锚点缩放已有区域；各比例 0.125～8，不支持负比例镜像。 |
| `region_bend` | `lo`, `hi`, `pivot`, `axis`, `bend_axis`, `angle_degrees` | axis 沿源区域长度，bend_axis 是不同的横向轴；角度绝对值 0.1～150°，避免近零曲率的数值抵消。正值向 bend_axis 负方向弯、负值向正方向弯；源轴起点固定在 lo[axis]。pivot 横向坐标决定中性轴。拒绝越过曲率中心的折叠。 |
| `region_twist` | `lo`, `hi`, `pivot`, `axis`, `angle_degrees` | 沿源 axis 从 lo 处 0°线性增加到 hi+1 处的非零 ±360°以内；绕 pivot 的横截面中心扭转。正角在剩余坐标按 XYZ 顺序组成的二维平面中，从第一坐标朝第二坐标旋转。 |
| `region_taper` | `lo`, `hi`, `pivot`, `axis`, `scales:[start,end]` | 沿源 axis 线性改变两个横向轴的比例；起止比例均 0.125～8，轴向长度保持，横向以 pivot 为中心。 |

四个区域变形采用**逆映射取样**：遍历目标方块中心，映射回源连续空间，取所处源方块的状态和墙归属；原区域实体被新的采样结果替代，源空气不主动清除未选中的外部实体。变形不是复制，原区域未被输出覆盖的实体会清除。

例：将上面的一项操作替换为以下请求，即可制作弯曲柱体；需要源区域确实存在模型且留有足够空间：

```json
{
  "kind": "region_bend", "label": "将柱体弯曲45度",
  "lo": [10, 8, 10], "hi": [13, 15, 13],
  "pivot": [12, 8, 12], "axis": "y", "bend_axis": "x",
  "angle_degrees": 45,
  "write_bounds": {"lo": [0, 0, 0], "hi": [31, 31, 31]},
  "max_writes": 512
}
```

缩放换成 `region_scale` 与 `factors:[2,1,1]`；扭转换成 `region_twist`、`axis:"y"`、`angle_degrees:90`；锥化换成 `region_taper`、`axis:"y"`、`scales:[1,0.5]`。只提交对应 Schema 的参数，不保留其他种类字段。

## 预览、保护、预算与显式导出

编译读取绑定源和上下文，在内存候选中按顺序模拟。保护同时检查源清除、目标写入和仅墙归属变化；目标覆盖必须明确启用。`write_bounds` 不能扩大模型边界，变形连续域的保守包围范围超界时直接拒绝，绝不静默裁剪。每步和整段序列都检查实际变化预算。

输出新目录只有 `edit-request.json`、`control-request.json`、`compilation.json`。原生操作按最终差异分主体/墙层；每包最多 65536 格，最多128包。`compilation.json` 保留逐步统计、采样遗漏数量、绑定哈希和未验收声明。`edit-run` 检查源、上下文、相机和编译后参数未变，再调用现有 preview/plan/validate；修改参数应重编译，不改已生成候选。

`preview` 只保存快照与差异。`validate` 重算快照并检查原上下文中的保护、预算、密闭、开口、静态通路与占地；读取它的 `passed`，不能把编译成功或 planned 当成验证通过。必须实际查看预览图或用现有 render 对该快照出图。

正式导出沿用现有命令与真实看图确认，编译器不新增 approve/apply。使用生成的 `control-request.json`，通过 `nbt.py control prepare --request <control-request.json> --output <新审阅目录>` 创建审阅；展示真实图像并满足当前 Skill 的确认条件后，按原 `refine approve` 记录真实确认，再 `nbt.py control apply --request <control-request.json> --bundle <计划目录/bundle.json> --review <匹配审阅目录> --output <新版本目录>`。导出前仍须候选验证和看图；prepare/approve/apply 的参数用各命令 `--help` 查询。新版本保持完整主模型、差异、对照图和原有机械切片回读。不得将合成测试的确认记录用于实际模型。

首版限制：选面为轴对齐的共面完整块表面；内缩/偏移使用离散曼哈顿轮廓。区域变形只接受碰撞库已知的完整立方体，并拒绝带方向字段的状态（例如原木 axis、雕刻南瓜 facing），不猜测楼梯、门、半砖的任意角状态。缩小和扭曲会有体素采样损失，报告提供数量；不保证薄杆、壳厚、连接和通路保留，须验证和看图。SAODG 总高度仍不超过48格。

复杂度限制：最多32步；单个选择/写入域最多200万格，写入域体积总和最多1600万；轮廓处理另检查工作量。不会自动抬高用户预算。冻版引擎缺失时明确报错，不静默绕过它。

## 验证

```powershell
mise exec -- python -B -m unittest tools.structures.test_shape_edit -v
mise exec -- python -B -m unittest discover -s .agents/skills/nbtcreator-workspace/scripts -p test_modelling.py -v
```

第一组包括六方向选面、孔洞、内缩/轮廓、四种变形、逐格材质与墙归属、保护与预算、过期请求拦截，以及合成密闭模型从 CLI 编译到预览、候选验证和批准门禁后的 NBT 导出/回读。测试中的批准仅用于临时合成夹具，不接触作者资产。没有本地引擎时，引擎相关用例明确 skip；不能将其计为执行通过。未做游戏运行验收。
