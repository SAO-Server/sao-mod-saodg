# KubeJS 冷启动与重载绑定

仅在已授权的私有整合包中复制 compat/kubejs 的 6 个新增脚本、4 个默认配置，未套用针对另一脚本版本的钱包/市场补丁，也未改变旧钱包、任务或 NPC 脚本。
新增文件列表及 SHA-256 保留在私有目录 bridge-installation-20261028.json。准入配置 enabled=false，任务桥 enabled=false，资产 owner=market 仍要求真实所有者；缺少市场接口时应 UNKNOWN，不通过改 none 宣称安全。

## 实际缺陷与修复

首次 `logs/pack-kube-bridge-20261028-081137-fd148a65.log`：6 个新增脚本均加载，但冷启动没有 saodg 绑定，随后 reload 虽有对象却每秒 stale_binding。
通过实际 KubeJS 2001.6.5-build.26 字节码确认：冷启动资源脚本求值时 ServerScriptManager.server 尚可为 null；onServerReload 回调在新脚本求值之后触发，而不是之前。旧实现漏绑初次启动，又在 reload 结束时撤销了刚发出的新 facade。
0.41.6 始终向服务端脚本提供 facade，冷启动只允许读取 API/epoch 元数据，实际服务器可用且在主线程进行登记时才附着。禁止 pending facade 覆盖已登记或查询中的所有者；替换空占位状态时保留外部资产所有者期望，并撤销原状态代际。
每次注册新脚本绑定前先使旧 facade 失效，已知服务器提前 beginReload；onServerReload 不再撤销刚生成的代际。移除服务端注册时同步撤销该状态，防止旧 closure 被复用。
新增独立批次夹具覆盖冷启动未准备、正常附着、竞争 facade 拒绝、reload 旧对象拒绝、新对象有效、停服移除与废弃 pending 对象拒绝。
构建/默认套件与实际整合包冷启动/reload 复测尚待执行；钱包、市场、FTB 事实持久化仍未验收，正式开本和奖励继续关闭。
