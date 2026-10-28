# 原生映射的治疗/伤害行为探针

新增独立 packTest 源集与测试专用附加模组，不打入 SAODG 主 JAR。已实际确认 Gradle 提供 packTestJar/reobfPackTestJar 并重混淆成功；默认 build 只编译该源集，生成附加 JAR 需显式任务。
附加模组只在用户已授权的固定私有目录及 `-Dsaodg.packAcceptance=true` 下创建临时人物；没有真实玩家或活动实例才运行，不启用副本或奖励。计划调用实际合并的自疗/伤害方法，记录健康值与 Forge 伤害事件，未登记地牢对象作为拒绝对照。

## 首轮实际发现

`logs/pack-native-owner-behavior-20261028-081137-fd148a65.log` 显示人物尚在 PlayerLoggedInEvent 时即失败：FTB Teams TeamManagerImpl.syncToAll → ClientTeamManagerImpl.forSyncing 引出 LocalPlayer 的专服类加载异常。此时未调用任何治疗或伤害，不记录为行为通过。
当前目标 JAR 的 ClientTeamManagerImpl 原始 class SHA-256 为 `91d42c27d520148452bc335b29b47f58b47bc84d6933b87417c087e0250c8277`，其中存在私有 `saoConnectedPlayerId(Minecraft)` 方法体，直接读取 LocalPlayer。只根据本机实际二进制做判断，不把该问题归因于全部 FTB 上游版本。
初版探针登录异常发生在 Actor 返回前，可能留在线测试人物；已将构造与正式登录分开，在 finally 保留并清理部分登录对象，清理失败会明确记录。报告改成每次唯一文件，未观察到的攻击用字符串表达，不因 NaN 丢失失败证据。

## 专服兼容修复

0.41.5 对精确匹配的上述 class 且仅 DEDICATED_SERVER 生效，把仅供客户端使用的私有 UUID 辅助方法改为显式不可用，移除其 LocalPlayer 访问和帧/调试局部信息。共享队伍同步/序列化方法不修改；客户端环境原逻辑保留，未替换或改写第三方 JAR。
新增检查覆盖同步方法体保留、未知签名/缺少预期访问/重复 helper 不做部分修改。原生登录及行为探针复测尚待执行；不能把源码修复或单测当成实际专服登录/治疗已通过。
