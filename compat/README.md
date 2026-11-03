# 待安装兼容材料

运行端已在停服状态从审核暂存同步：服务器本体和SAO-0.8客户端均安装0.41.45与各自兼容脚本，客户端0.41.15移出并备份。新增 `tools/install_staged_pack.py` 支持默认计划、精确散列安装和冲突保护回滚，不启动游戏或改世界；正式经济配置仍disabled。独立服已验证重卫实际预警伤害、两队遗迹冠军/最终Boss/回程，新安装运行端的冷启动和客户端画面仍待检查。[实际安装与回执](../docs/validation/integration/NATIVE_TACTICS_AND_INSTALL_0.41.45_2026-10-30.md)。

三端旧收益/钱包补丁已按各自版本准备：`SOURCE_MANIFEST.json.pack_runtime_profiles`含开发9份、旧服6份、客户端6份及前后散列。开发源码已在2081609实际合入，客户端/服务器本体仍未部署；最终暂存为 `build/integration/0.41.45-ready-20261030`。客户端保留竞技场、楼层与双人交易API，并补模块分号/双方资产锁；开发旧币拒绝绑定材料。`prepare_pack_rollout.py`只读核对并暂存，已应用目标按明确散列识别，不覆盖手改版本。[验证与回滚范围](../docs/validation/integration/PACK_RUNTIME_COMPAT_2026-10-30.md)。

2026-10-30开始三端接入：开发源码 `Saomodpackdevidkwhy` 已本地提交optional桥与disabled配置；服务器 `SAO-server-0.7` 和用户确认的客户端 `SAO-0.8` 使用不同精确脚本基线。客户端保留竞技场排除，独立缩放补丁见 `saodg-sao-client-0.8-mob-scaling.patch`。`tools/prepare_pack_rollout.py` 只暂存角色专用文件和清单，不安装/启动；钱包及旧收益保护仍需逐端合并。[证据、路径和部署状态](../docs/validation/integration/VANILLA_TACTICS_AND_PACK_ROLLOUT_0.41.44_2026-10-30.md)。

普通怪维度缩放另有独立补丁：`sao_souls_difficulty.js` 对受管实体先退出，避免将副本已经应用的人数生命倍率再乘维度倍率；非受管怪、可选桥未安装时保留原逻辑。两份精确源见 `SOURCE_MANIFEST.json` 的 `managed_mob_scaling`，不混入既有六文件安装事务。先执行 `python tools/verify_compat_patches.py <源目录> --profile sao-server-0.7 --mob-scaling-only` 校验；新版源使用默认 `current`。私有验收副本可用 `python tools/compat_profile_install.py --target <私有目录> --scope mob-scaling --mode apply` 单独安装，回滚仍使用该次回执。真实多人运行结果另记验收文档，语法检查不等同运行通过。

旧服 NPC 缺失 UI 基础依赖另有[单文件补入／回滚工具](../docs/integration/LEGACY_UI_DEPENDENCY.md)。它与下面的六文件补丁安装器独立，补入现有项目的真实提供器，不导入新版商城/市场。

旧服六个既有脚本可用[受控安装／回滚工具](../docs/operations/COMPAT_INSTALL_ROLLBACK.md)处理，仅支持项目内已准备的私有验收副本，默认仅计划，不支持原服或强制覆盖已修改基线。

旧服 profile 现含钱包及五个实体/历史脚本，均只在私有副本接入；七个回调的顺序夹具和实际旧计数/收益对照通过。[验证范围](../docs/validation/integration/LEGACY_KILLS_2026-10-28.md)。

私有副本另启用本工程无奖励 FTB 章节，已实际验证两人事实去重、冻结队伍和正常重启；准入脚本在六个隔离 Rhino 场景通过，真实入场仍关闭。[记录](../docs/validation/integration/FTB_FACTS_2026-10-28.md)。

源码版本 `0.41.7-dev`，2026-10-28。100 项 JUnit / 43 项默认 GameTest 通过。本目录的 6 个新增脚本、4 个默认配置仅复制到已授权的私有整合包测试副本，实际冷启动与重载绑定检查通过；原整合包未部署。另为旧钱包新增独立的 sao-server-0.7 精确补丁，仅在同一私有副本安装，已通过一次真实事务与读盘检查；市场补丁未安装，外部资产 UNKNOWN 不放行。[钱包记录](../docs/validation/integration/LEGACY_WALLET_2026-10-28.md)。[证据与限制](../docs/validation/integration/KUBE_BINDING_2026-10-28.md)。
两份策略夹具、6 份独立脚本语法及 5 份实际源散列/补丁上下文/合并后语法检查通过；Rhino 绑定生命周期已有限实测，钱包/市场/FTB 完整运行验收仍未完成。
正式 `SAO_SERVER` 开本仍阻断，奖励/准入默认关闭，外部资产检查默认要求保留。不要把语法或基础测试通过当作兼容能力认证。
实测范围见[恢复验证记录](../docs/validation/releases/BUILD_RESUMED_2026-10-28.md)。下文分批开发的“未构建/未执行”是当时状态。

## 文件与目标

| 本工程材料 | 测试服接入目标与职责 |
| --- | --- |
| `kubejs/server_scripts/sao_dungeon_bridge.js` | 同名服务端脚本；受管实体、资产锁与当前注册代际装配 |
| `kubejs/server_scripts/sao_dungeon_materials.js` | 同名服务端脚本，priority 97；材料普通流通限制与完整 NBT 保全检查 |
| `kubejs/config/sao_dungeon_materials_zh_cn.json` | 同路径；材料交易拒绝提示的简体中文文本 |
| `kubejs/server_scripts/sao_dungeon_asset_fence.js` | 同名服务端脚本；注册当前代际外部资产所有者检查 |
| `kubejs/config/sao_dungeon_asset_fence.json` | 同路径；默认 owner=market，不能靠脚本缺失推断为没有市场 |
| `kubejs/server_scripts/sao_dungeon_admission.js` | 同名服务端脚本；实际等级/迷宫区/难度和可选任务条件 |
| `kubejs/server_scripts/sao_dungeon_wallet.js` | 同名服务端脚本；钱包所有者回调与事务端口装配 |
| `kubejs/server_scripts/sao_dungeon_quests.js` | 同名服务端脚本；FTB 事实接收器与前置条件装配 |
| `kubejs/config/sao_dungeon.json` | 同路径；默认关闭，最低 SAO 等级必须来自实际开放方案 |
| `kubejs/config/sao_dungeon_quests.json` | 同路径；默认关闭，只引用本工程新增任务 |
| `config/ftbquests/quests/chapters/saodg_dungeons.snbt` | 同路径新增章节；无物品、珂尔或经验奖励 |
| `FTB_CONTENT_IDS.json` | 本工程新增 chapter/quest/task ID 清单；保持稳定，不用现有 ID 替换 |
| `patches/saodg-managed-entities.patch` | 合并到四个旧脚本；受管迷宫区怪跳过重复调血/狂暴/额外收益 |
| `patches/saodg-wallet-freeze.patch` | 合并到钱包所有者脚本；保存待确认时阻止其他钱包写入 |
| `patches/saodg-wallet-transaction.patch` | 合并到同一钱包脚本；新增由钱包所有者负责的事务参与者 |
| `patches/sao_wallet_dungeon_extension.js.inc` | 上一补丁的源码；须处于钱包模块作用域内，不能另存独立脚本 |
| `patches/saodg-wallet-integrated.patch` | 原始钱包上的完整合并补丁，包含资产锁、材料限制和事务扩展；替代上述两个旧钱包补丁 |
| `patches/saodg-assets-materials.patch` | 共享资产模块：禁止材料 take/add/交易选择，普通库存写入保留材料完整 NBT 与总量 |
| `patches/saodg-ui-data-materials.patch` | 市场持久意图前检查及恢复边界；资产锁待确认时暂停该人物的市场写入 |
| `patches/sao_market_asset_fence.js.inc` | 上一补丁内的只读查询源码，必须处于市场模块作用域；不要另存独立脚本或重复追加 |
| `patches/saodg-commerce-materials.patch` | AH/BZ 入口限制；异常材料订单不自动到期结算，保留原记录 |
| `patches/SOURCE_MANIFEST.json` | 补丁所针对的源文件散列与 `applied=false` 状态 |

新增接入使用 `saodg-wallet-integrated.patch`，不要再叠加 `saodg-wallet-freeze.patch`、`saodg-wallet-transaction.patch` 或重复追加 `.inc`。
已接入旧钱包补丁时，只人工合并新增差异；保留既有商城、主线奖励、钱包字段和事务扩展的唯一注册。
不要用本工程片段覆盖整份钱包模块。旧文件已经变化时先人工对照差异，不能忽略源版本硬套补丁。
`python tools/generate_compat_patches.py <源整合包目录>` 只在本工程生成钱包/材料市场/历史击杀补丁和来源信息，
全部源定位通过后才开始写生成物；不会修改传入的源目录，也不启动游戏或执行验证。
`python tools/verify_compat_patches.py <源整合包目录>` 校验当前清单散列与精确补丁上下文，只把合并结果写到忽略的 `build/compat-validation` 后执行 Node 语法检查，不安装或改动源目录。
旧 `SAO-server-0.7` 钱包必须显式选择 `python tools/verify_compat_patches.py <旧服目录> --profile sao-server-0.7`，输出到 `build/compat-validation/sao-server-0.7`；再用 `node compat/tests/legacy_wallet_policy_test.cjs <输出的 sao_wallet.js>` 验证冻结与材料保护。此工具仍只校验和生成，不安装、不修改源目录。不同 profile 不能混套。
当前材料补丁来源为本机 `Saomodpackdevidkwhy` 的脚本，源散列见 `material_trade_patches`；
`SAO-server-0.7` 的旧钱包没有同一套回购/市场入口，不能直接套用此补丁。

## 注册与保存

钱包扩展在本轮脚本代际注册余额读取、额度、资产应用、存档余额读取和保存回调。
Java 端预检完整物品/成长/余额方案，世界意图落盘后再调用所有者，回读玩家文件确认物品、成长、余额和同一操作回执。
没有以旧 `saoWalletTransact` 或 NPC 领取标记冒充迷宫区回执；所有余额仍由旧钱包持有。
未确认保存期间不回滚、不重发，原生资产入口和旧钱包入口需共同遵守资产锁。
市场及其他直接写入背包/余额的脚本仍需继续接入，当前补丁不宣称覆盖它们。

原生救援钩子位于模组源码的可选 Mixin 中，散列与来源记录在 `SOURCE_MANIFEST.json` 的 `native_hooks`。
它只作用于匹配的 r234 类文件，保留原生救援计时/状态与收益，在真实成功分支后等待存活确认。
不同二进制、缺依赖、开发重映射资源或钩子未观察到时不声明可用；详见[集成实现说明](../docs/integration/INTEGRATION_IMPLEMENTATION.md)。
新增 `global.saoDungeonCanSupport` 只提供隔离过滤，其他原生技能不会自动因此得到补丁。

持久宠物租约由模组源码适配 `PetLedger`，保留原生台账/Owner/成长，台账保存回读成功前保留本局租约与资产锁。
原生宠物菜单的资产守卫也使用限定 r234 二进制的可选 Mixin；它不封锁原生死亡存储/自动恢复。
临时灵宠使用独立出生调用、nonce 与原生结束记录，不能因一个 Owner 标签就获准；既有坐骑和未知第三方宠物仍不自动接管。
`SaoMount`、`SpiritPets` 和 `PetSkills` 也限定已读取的 r234 类散列，新增出生、到期和逐目标效果过滤均尚未运行验收。

基础剑技与 TACZ 1.1.8-hotfix 的可选钩子也已写入源码。枪械连发/换弹/拉栓来源、Lua 回调/NBT 写入和弹丸/爆炸限制见[实现说明](../docs/integration/INTEGRATION_IMPLEMENTATION.md)；全部未构建/运行，不是已安装兼容包。第三方直接 Java 资产写入与枪包重载仍待审计，本机 20 份数据端 Lua 的哈希仅记录于[来源清单](tacz/SOURCE_SCRIPT_MANIFEST.json)。
`global.saoDungeonCanCast` / `global.saoDungeonCanHarm` 提供给其他脚本接入。职业/呼吸法新增实际效果与位移钩子、持续施法/火球/图腾来源绑定；其余剑技、目标枪械及市场直接写入仍需后续处理。
原版投射物新增真实 setOwner 来源、对象/nonce 和命中/拾取隔离；可回收原物品新增独立托管、发射扣除凭证与固定回执归还。
这些路径未构建/运行验收，不应据此宣布资产恢复通过；未知数据和旧扣除凭证缺失仍保留实体。

四项 FTB 目标只能由合格的服务端通关事实推进。同队同局合并计数，S+ 要求至少 290 分。
任务接收器冻结结算时团队与任务路由，先保存自己的事实，再设置目标进度并通过原生入口保存团队数据。
只有实际团队文件回读确认后才返回 ACK；重复投递继续计算相同目标，不能再次发奖。
前置任务 `required_tasks` 默认为空，若后续使用既有任务，需要填真实已存在的任务 ID。

资料未知时默认 `unknown_audience=keep_pending`，不把旧事实追记到玩家后来加入的队伍。
明确选择 `personal_only` 可结束未知团队事实的投递，仅保留个人记录；它不为团队补算。
改变迷宫区、章节或目标 ID 会触发路由不一致并停止接收，必须先制定显式迁移。
日志容量均有上限，不自动删回执腾位；临近上限会拒绝新开局，待处理奖励继续保留。

## 后续统一验收范围

内容完成后，在独立测试服验证可选依赖缺失、脚本首次加载/重载、离线团队、同局四人去重、换队与解散、
背包满、额度溢出、保存异常、世界 ACK 丢失和重复投递。再审计 SAO 技能、原生击杀经验、FTB KillTask、
市场直接资产写入、救援归属和召唤物边界。上述工作完成前保持正式开本关闭。

旧击杀目标可用 `dungeon.allowLegacyKillObjectives` 按新局冻结，默认 false；原生 SAO XP 保持。新生成的 `patches/saodg-quest-kill-history.patch` 仍未安装，须与原版统计/FTB KillTask 源码钩子一起验收。补丁方法探测支持未安装模组或旧 API 的原行为，未改动相邻脚本仓库。


原生击杀经验引用记录见 `native_xp/SOURCE_REFERENCE.json`。这是本机实际 JAR/类散列和静态引用清单，不是安装脚本或运行验收。
新适配位于 SAODG 源码内，构建并更新两端后才可能加载；本轮未构建、未部署。额外 KubeJS XP/珂尔跳过补丁仍须单独安装和验收。
0.27 世界主日志升级 schema 2，不能用旧版本直接打开新数据；升级/回滚需同时保存主日志、原生 XP 分片、物品归还与人物文件的一致副本，不单独删回执或改版本字段。


0.29 增加自有材料绑定与 payload schema 2。常规凭证模式不变，实验表需明确启用 developmentMaterialRewards，既有活动局与固定方案不改。
原生继承奖励端口保留完整物品 NBT；自定义 RewardTransactionPort 需明确支持 supportsBoundMaterials，否则含绑定的记录等待，不改发无绑定物品。
KubeJS 服务端绑定新增 isBoundMaterial(item)、mayUseBoundMaterial(player,item)，只作原模块权限/事务之外的额外约束；未知包装的 mayUse 不返回允许，实际包装仍待运行确认。
普通商店/回购不得以材料变现，不能把“归属者可使用”理解成允许任何交易；后续批准的专用兑换才可在原保存事务中校验 owner 并消费完整栈。
核心配方/村民/菜单钩子没有覆盖所有脚本、机器、ItemHandler 或直接 Recipe.matches；0.30 新增下述待安装脚本补丁，本轮未修改或部署现有整合包商店。正式预设继续关闭。
当前两端要求协议 7（包含秘密线索/计数、绑定材料与首领移动/休整表现）；旧无绑定载荷保持散列兼容，含绑定载荷不可由旧代码直接读取/回退。

## 0.30 材料普通流通限制（仅待安装源码）

完整接入集合是材料脚本、简体中文文本、资产桥、合并钱包补丁，以及 assets/ui-data/commerce 三份补丁。
材料策略不提供关闭开关，不发奖、不认领、不删除，也不以归属者检查代替交易用途授权；只限制两个自有材料 ID。
新脚本不依赖 SAODG 类链接，完整原始 SNBT 的 id 检查早于 ItemStack 解码，避免缺模组把旧托管材料先解为空气。

钱包在自动存币、扣款、强化或记录每日额度/主线领取之前拒绝材料商品/输入；回购读取后、扣钱和修改原回购 NBT 之前拒绝材料记录。
共享 take/add 约束覆盖当前源码中玩家直交易与旧 AH 入口；交易选择不再展示材料，但真实提交仍独立检查。
普通库存提交按单位完整 SNBT（含 owner、标签、ForgeCaps）比较总量，允许材料原样重排/拆分，不允许新增、减少、换归属或改标签。
未知归属/旧无绑定材料只原样保留，不因此获得流通或自动认领资格。该检查只针对既有主背包 36 槽事务边界。

市场在写新 transaction 意图前检查实际人物资产锁、材料库存与受保护订单/托管；恢复前也检查材料托管变更，实际写槽前再次检查材料库存。
已有异常材料订单不能成交、出价、撤销或改成托管/货币；自动到期跳过这些订单，其他正常订单可继续处理。
领取遇到受限栈保留待领，未把材料记录标成已领取。异常历史必须另做可审计的原归属恢复，当前没有自动修复命令。
安装前已确认转移、已经应用/带人物回执的旧市场意图不能由这些补丁追溯证明安全；需要一致备份与人工核对，不能删回执/重置旧意图试发。

0.30 的补丁还没有迷宫区向市场查询的反向约束；0.31 源码与当前重新生成补丁增加下述检查。原市场的所有存盘故障模型和联合恢复仍未验收。
材料之外的其他直接库存写入、机器/ItemHandler、原生菜单仍需审计，不能据此宣称整合包经济隔离完成。
`compat/tests/material_policy_test.cjs` 只写入未执行；它使用假的 Tag/Stack 检查策略逻辑，不证明真实 SNBT、Rhino 重映射、回购、市场保存或联机行为。

## 0.31 外部资产事务检查（源码，未安装/运行）

新配置 `integration.requireExternalAssetFenceWithKubeJs=true`：KubeJS 存在时，三种迷宫区资产事务都要求当前代际的外部检查。
SAO_SERVER 无条件要求；人物持有 `sao_market_receipt_v2` 时也要求，即使 KubeJS 被移除。不要把移除依赖/配置改 false 当作恢复方法。
纯独立、无 KubeJS 且无市场人物回执可照旧处理原生免费奖励。注册钱包参与者也要求外部检查；注册过钱包/外部所有者后，本次服务器会话内重载仍保持要求，不能清空注册后自动放行。

`owner=market` 要求当前钱包参与者的 busy 查询及市场 assetFenceStatus 方法；缺任一补丁/注册/代际未知都不返回 CLEAR。
查询检查临时 building/busy，再读取两个市场文件；缺失、解析失败、结构无效或副本不同都返回 UNKNOWN，不采用旧主文件推断没有事务。
两个有效一致副本内，本人物仍出现在 transaction.accounts 就返回 BUSY，即使 saved=true；无本人物未完成意图才可继续。
全新市场尚未建立两份有效副本时保持 UNKNOWN；由原市场所有者通过其正常流程建立/确认基线，检查脚本不自动创建空账本。
`owner=none` 只供明确没有钱包/市场的独立开发存档，仍检查没有 saoMarket 和 saoWalletTransact；它不是市场损坏/缺脚本的回退模式。

0.41.16 另提供显式 `owner=legacy_wallet`，仅供已核对无市场模块的精确旧 SAO 0.7 钱包包体。它检查当前代际的钱包标记、真实锁、已知市场文件与人物历史回执；默认仍为 market，不自动回退。配套材料及限制见 [旧钱包模式](legacy-wallet/README.md)。

迷宫区在检查后持有自己的玩家锁，期间市场拒绝写入该人物；准备、应用、人物保存确认及世界 ACK 前检查注册代际。
一次查询后使用代际校验，避免每个边界重复解析整份市场文件；市场临时构建和恢复阻止嵌套迷宫区基线捕获，钱包参与者公开原锁的只读 busy 状态。
普通市场提交还核对开始时的真实库存完整 SNBT/余额，准备期间被其他回调改动则在持久意图前拒绝，不覆盖新资产。
这些检查不为异常重叠旧意图选择赢家；双方已有未确认日志时保留日志/回执并等待一致备份核对，不能删锁、删回执或反复试发。

新旧补丁不能重复应用；更新合并钱包和 ui-data 补丁、参与者片段、资产桥与新增脚本/配置须作为同一批安装材料。
本轮只生成本工程文本补丁。新增 ExternalAssetFenceGameTest、奖励预检锁断言及 `compat/tests/asset_fence_test.cjs` 均未执行；
不证明真实脚本生命周期、两端/双队、原市场保存、断电、升级/回滚或第三方直接写入已通过，正式开本继续关闭。
