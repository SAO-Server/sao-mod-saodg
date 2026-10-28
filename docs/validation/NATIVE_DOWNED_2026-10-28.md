# 原生倒地与救援状态读取

2026-10-28，仅在已授权私有整合包中使用两名临时人物。复用 ProfilePartyProbe，新增显式 JVM 开关 `-Dsaodg.packDownedAcceptance=true`，原有目录/无人/无运行实例约束保留。没有编辑原生 downed/rescue 计数来伪造状态；通过实际 SocialSystem.tryDown 和其原生 tickDowned 处理器驱动。

日志 `logs/pack-native-downed-20261028.log`，结果 `profile-party-probe-c38be827-b373-4b9f-81d3-cedd5f43ffd1.json`，passed=true，无清理错误。人物 `264f15cb-74cd-4210-be94-0e3aa4be4d48` 和 `b90438ff-4bc3-4022-b1f8-005ab8054ffc` 经原生邀请/接受入队，改为生存模式、同世界相距一格，救援者潜行。

- 原生 tryDown 接受后，实际人物生命为 1、仍存活；SaoProviders 立即读取 KNOWN/true，不把倒地当最终死亡。
- 再次 tryDown 返回 false，不重复重置已存在的倒地状态。
- 原生救援处理器连续调用 60 次后，人物恢复 6/20 生命，仍存活，适配器读取 false；没有写入替代的地牢复活状态。
- 完成后原生退队、移除临时人物、关闭连接，记录保留用于审计。

这是在同一个服务器调用中加速执行原生处理器的有限状态验证，不是经过 60 个真实 tick 的救援输入测试。没有验证倒计时、中断/最后一 tick/救援者更换、超时最终死亡、死亡取消、跨实例候选筛选或贡献去重，不能勾选整个救援验收条目。

本轮仅 packTestJar/reobf 编译及一次原生运行；运行时仍为已安装的 0.41.7-dev，夹具版本 0.41.8-dev，适配器实现未变。未部署前轮资产/FTB 修复、未全量回归；原服和正式入口/奖励配置不改。

最后状态无副本/大厅/回程/票据、全维度保存完成、正常退出，端口释放；夹具移入 validation-history。
