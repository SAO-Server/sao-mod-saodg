# 第五步生成优化验证

2026-11-03，Minecraft 1.20.1 / NeoForge 47.1.106 / Java 17 / Gradle 8.8；0.5.4-neoforge-dev，协议仍为 29。

## 最终实现

- 方块数量和协作耗时双预算：立即 `dungeon.generationSliceMs=3.0`，后台 `dungeon.backgroundGenerationSliceMs=1.0`，范围 0.1–20 ms；管理员“性能”分类实时调整。数量预算继续保留。检查阶段每次操作检查时间；写入阶段按扫描操作周期检查，包括目标状态已经匹配的情况。单次原生回调无法被抢占，预算不是硬上限。
- 原生 FULL 区块 future 请求、完成轮询和 getChunkNow，不使用阻塞 getChunk/join；在途最多 8 个，立即/后台每工作刻最多分别请求 4/1 个。出生房相关区块先处理，出生房放置完成后才请求剩余区块。实体索引就绪后仍查外来实体，票据归原实例并在 close 释放，不取消其他使用者共享的区块 future。
- 按 16 立方区段分组检查：当前区段全空、已实例化及待加载方块实体位置均不存在时整组通过，否则逐点检查。全空证明不跨工作刻缓存，检查预算按实际区段证明/逐点操作计费而不是把整段当作数千次假查询。实体检查不被空区段优化绕过。
- 方块写入按区块区段分组，同阶段固体先于流体，保留 setBlock 更新。缓存格式 3 存储去重分组后的清单，读回验证区段连续性和重复坐标，命中时跳过完整哈希去重；兼容格式 2 的通用路径。没有把冷缓存模板解析或缓存写盘改成异步。
- 每实例累计加载/实体检查、方块检查、放置耗时，记录逐点查询、空段快检、实际写入、区块/实体等待、预算让出、最慢工作切片和在途峰值；`/saodg admin metrics` 展示，完成时写日志。等待次数不是阻塞耗时。generationTimeoutTicks 改为连续无检查/写入/区块就绪进展的工作刻上限，后台 20 倍，队列未获工作片不计入。

## 本次验证结果

1. `gradlew.bat build -x test runGameTestServer -PgameTestNamespaces=saodg_generation_slices,saodg_pregen,saodg_blueprints,saodg_config -PgameTestRunDirectory=run/gameTestGenerationSlicesReleaseFixed`：成功，15 项 GameTest 全通过。日志 `logs/generation-slices-final-validation.log`。
2. 最后将写入时间检查从“已更改方块计数”改为“扫描操作计数”，避免大量目标已匹配时遗漏周期检查；`gradlew.bat build -x test runGameTestServer -PgameTestNamespaces=saodg_generation_slices -PgameTestRunDirectory=run/gameTestGenerationSlicesGuard`：成功，4 项核心切片/保护 GameTest 再次通过。日志 `logs/generation-slices-guard-validation.log`。
3. 确定性时钟验证预算让出后所有 4096 个最终方块仍正确写入；全空区段通过 4096 个坐标而逐点查询为 0。末轮该场景 19 个工作刻、让出 16 次（测试时钟值，不是生产耗时）。
4. 验证让出后新增箱子不会被旧全空证明跳过、未知实体仍阻止放置、空方块下待加载方块实体 NBT 不被覆盖。夹具最初因原生区块激活丢弃孤立 NBT 而未命中目标路径，改为在实际检查边界注入；扩展跨区段测试时曾超过副本 0–255 高度，修正后重跑通过。
5. 三份持久化方案读回/上限/失效与格式 3 校验、仅一个实体备用、出生房先入及出口封闭、免伤/暂停计时、完成后开门和安全回收、69 项管理配置及权限回归通过。
6. 中文 JSON 可解析，git diff --check 通过。未改生产建筑或运行 whole-project clean。

## 观测与边界

一份立即生成实例检查 2,120,062 个坐标，其中 2,102,622 个由全空区段证明通过，17,440 个逐点检查，最终写入 979,852 个方块；累计加载/实体检查约 239 ms、方块检查约 5 ms、放置约 884 ms。来自本轮隔离环境随机实例，并非相同种子的前后性能对照。GameTest 加速刻的墙钟耗时不能等同于真人服务器等待时间。

该轮立即最慢切片约 31.7 ms、后台最慢约 233.4 ms，说明区块/原生调用仍可能超出 3/1 ms 预算。只确认代码在可让出的操作边界主动让出，不声称已经保证平稳 TPS 或消除卡顿。大量等待次数来自实体 IO；不据此声称吞吐提升倍数。

本轮 build 均跳过 JUnit，未运行无过滤全量构建、默认全部 GameTest、旧基准命名空间全套、真人双客户端或真实重启验收。原失败种子回归夹具已从固定 600 刻改为检查全部坐标覆盖、最终写入和在途上限，但该旧命名空间本轮只编译未执行。仍采用“出生房先行，其余区域完整预检查后再放置”，未改为任意房间独立流水放置。

安装包：`build/libs/saodg-0.5.4-neoforge-dev.jar`；SHA-256：`6D31CF8C39085F4151A74606FF9FA8D9492594E2FFCE037EE93E9E204753C9FB`。
