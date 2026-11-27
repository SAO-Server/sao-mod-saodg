# 遗迹宝箱奖励

已实现 schema 3 权重池，实际配置见 `serverpacks/saodg_rewards/data/saodg/reward_profiles/ruins_01.json`，部署见同目录数据包 README。

奖励池仅包含 Apotheosis 材料、宝石和原有代币。试炼、标准、精锐、极限分别使用各自的权重，每次总权重 1000。标准沿用原权重，较高难度逐步提高稀有材料和稀有宝石的概率。五档宝箱按评分解锁，分别有放回地抽取 2～6 次。具体权重见[奖励数据包说明](../../serverpacks/saodg_rewards/README.md)。

代码与配置已接入，整合包实机领取仍需验收。
