# 与 gameplay-fixes 2.3.3 共存的职业治疗检查

完整整合包实际加载证明，原治疗 Redirect 与 ExpansionBalanceMixin 的三个 Redirect 争抢同一调用；不能用提高优先级覆盖现有补丁，因为那会丢失其治疗比例、预算与职业平衡计算。
0.41.3 把无补丁时的原生治疗钩子独立为 SaoProfessionHealingMixin，分别捕获 tick/shaman/heal 的完整原方法参数。
只有精确匹配 ExpansionBalanceMixin 原始 class SHA-256 `a2e95a6721488dd0574f4a776fd59f5cb9964a1a1e28c1b7eabf058827e7ceb3` 时跳过这个原生 Redirect，并在原平衡补丁已经合并的自疗、萨满被动与队伍治疗方法前增加权限条件。
匹配同时要求三个处理方法的完整签名、静态属性及 MixinMerged 所有者均与已检查版本一致；先全部验证再写入，不接受只保护一部分。未知或不完整布局不记录应用成功。
补丁原方法体不替换、不改数值，合法目标继续执行原方法；拒绝的目标在调用治疗/预算逻辑前返回。队伍治疗从第三个参数读取实际施法者，自疗和被动以自身为来源。
新增 profession-balanced-healing 健康状态，成功安装仍标为 GUARDS_APPLIED_UNVERIFIED；没有人物与实际疗效证据时不升级为兼容认证。

首轮源码 build 和三个新 ASM 边界检查通过；最后的未打补丁原生参数捕获调整将随干净源码包重新构建。真实整合包加载、导出方法体及实际疗效验收尚待执行。
此前已验证的其它技能、击杀 XP、钱包和任务所有权不因此自动通过；正式开本与奖励保持关闭。
