# 工具目录

统一使用 `tools/`，原 `tool/` 已合并；从仓库根目录运行命令。通用 Python 工具与测试使用 Python 3.12，最低共同版本为3.11（兼容准备工具使用标准库 `tomllib`）。

当前为 NeoForge 1.20.1 迁移分支。`compat/prepare_pack_validation.py` 和私有整合包启动/部署入口仍针对原 Forge 环境，保留原目标校验，不作为 NeoForge 安装工具；[迁移范围与验证](../docs/validation/releases/NEOFORGE_MIGRATION_2026-10-31.md)。

| 分类 | 入口与用途 |
| --- | --- |
| `structures/` | NBT/超平坦双向转换、分层和人工标记、只读NBT解码、精选/精修/首领导入，以及[独立结构工作台](structures/workbench/README.md)；[说明](structures/README.md) |
| `layout/` | 实际Java布局导出 `ExportLayoutSamples.java`、`render_layout_samples.py`；不另造一套布局规则 |
| `structura-render/` | 已有渲染器编排、联系表和图册；本地下载的渲染环境与上游源码仍忽略、不挪动 |
| `textures/` | 传送门漩涡与亮边贴图生成 `portal_swirl.py`（NumPy、Pillow，输出固定可复现） |
| `audio/` | 原创事件声音生成 `generate_event_sounds.py`（NumPy、FFmpeg，支持 `--only`） |
| `compat/` | 兼容补丁、隔离整合包准备、分阶段安装与回滚；操作目标由显式参数和原安全检查决定 |
| `verification/` | 指标导出、独立进程恢复验证、只读生产内容引用审计 |
| `release/` | 从已提交Git源码构建开发包，不使用工作区临时资产 |
| `ci/` | 标签/版本校验、主JAR与校验和准备、CI资源限制；[CI/CD说明](../docs/development/CI_CD.md) |
| `legacy/` | 历史原型生成器，仅供复盘；输出到忽略的 `build/legacy_room_fixtures` 等位置，不属于生产内容导入入口 |
| `launch/` | 本机Windows开发客户端启动器，保留原私有整合包路径校验 |

```powershell
python -m pip install -r tools/requirements.txt
python -m unittest discover -s tools -t . -p 'test_*.py' -v
python tools/verification/content_audit.py --check
python tools/structures/structure_world.py --help
python tools/structures/room_markers.py --legend
```

也可使用模块方式，例如 `python -m tools.structures.structure_world --help`。需要渲染/音频时按分类安装额外依赖；默认单测不要求FFmpeg、Minecraft客户端、私有模组或渲染环境。

主要迁移：`tool/*` → `tools/structures/*`，其中依赖清单改到 `tools/requirements.txt`；原根层 `tools/import_*.py` 与标记工具 → `structures/`，`tools/*install*.py`/兼容准备 → `compat/`，发布构建 → `release/`，指标/进程恢复 → `verification/`。仓库当前操作文档已更新；`docs/validation/` 中历史命令按当时版本保留，执行旧快照时应检出对应Git版本，不能直接把旧路径当作当前入口。

导入器默认的本地 `build/选择` 是旧审阅副本目录。本轮清理了其中已证明与保留原件字节相同的NBT，不能在缺少这些副本时盲目重跑导入；已选生产资源和作者原件都保留，恢复所需原件映射见本机清理清单。工具不会自动重建或覆盖作者原件。

任务生成脚本、临时世界、导出和缓存继续放入忽略的 `build/nbt_models/<任务>/`、`run/` 等目录；不要将它们重新塞回工具源码目录。历史生成器中针对旧原型的审阅步骤需要其历史输入，不能用它们恢复已退役的生产房间。

文档目录与链接检查：`python tools/verification/documentation_audit.py --check`；[维护约定](../docs/development/DOCUMENTATION_MAINTENANCE.md)。
