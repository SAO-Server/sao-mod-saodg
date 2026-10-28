# 与原平衡补丁共存的剑技/职业伤害权限

0.41.3 实际整合包类加载暴露两个伤害 Redirect 冲突：SaoCombatMixin 与 SwordLevelDamageMixin，SaoProfessionsMixin 与 ProfessionProgressionMixin。
原补丁根据实际 DamageSource 的玩家来源计算攻略等级倍率或职业成长，并可能转换 SoulDamage；不能用提高优先级抢占它们。
0.41.4 把没有这些补丁时的原生伤害钩子分离为两个独立 Mixin，完整捕获原 strike/hit 参数。仅在相应原补丁 class 散列精确匹配时跳过它们，在原补丁合并后的处理方法前添加布尔权限检查。
SwordLevelDamageMixin class SHA-256：`405d1a603800a0d1388111652a5cca329ebd51f931867c8a4c1cf8b3e40857f9`；ProfessionProgressionMixin：`f8deb932d12cbdd67b102eb5879fe9c74dc8a823a77d9ed9191a713303657763`。
处理方法同时验证 MixinMerged 所有者、完整签名、静态属性与唯一性；未知或重复方法不做部分写入。

权限从 DamageSource 的实际来源读取，不按附近玩家补造施法者；若直接来源是投射物，则经过已登记租约和原路径检查。受管目标遇到未知来源拒绝，外部未受管场景继续原行为。
拒绝返回 false，不进入原伤害计算；合法来源进入原方法体，不改倍率、SoulDamage 或原 hurt 返回值。健康状态仍为 GUARDS_APPLIED_UNVERIFIED，不能当作实际技能效果认证。

## 验证进度

正在执行完整构建与默认 GameTest。新增三个 ASM 边界测试验证前置 false 返回、原体保留、所有者/签名不匹配及重复方法拒绝；双实例实际人物夹具增加同局来源放行、跨实例与未知来源拒绝检查。
待干净源码构建后在同一授权私有整合包复测，并检查实际导出的方法体是否保留原平衡计算。正式开本和奖励保持关闭，原服务端和玩家数据不改动。
