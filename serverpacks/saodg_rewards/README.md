# 部署

需使用本次支持 reward_profiles schema 3 的 SAODG JAR，以及 Apotheosis 1.20.1 7.4.8。
将 saodg_rewards.zip 放入服务器世界 datapacks 文件夹，更新服务器 JAR 后重启。客户端保留相同模组版本；本次没有新增网络包。
仅覆盖正常奖励表 saodg:ruins_01；若开启 developmentMaterialRewards，仍走开发材料表，需关闭该开关。
开新副本验证，已有副本及待领奖励不更新。未在整合包运行时验证。

每次抽取总权重1000：普通材料400、罕见250、稀有150、史诗50、神话15；普通宝石75、罕见45、稀有15。
每档抽2/3/4/5/6次，有放回，保留原代币。宝石从 ballast、guardian、lightning 等权选取，使用已核对7.4.8字节码的gem和affix_data.rarity标签。
不含任何原版杂物。抽取发生于服务端通关结算，展开结果沿用奖励日志持久化和防重复领取流程。
