# 探索重连的房间检查点

0.41.10-dev 修正探索中的短线重连总是回入口的问题。原 rejoined 除首领战外固定选择房间 0，没有使用已经存在的服务端 lastRoom 记录。

现在探索/血房准备阶段从当前 runId + memberUUID 对应的 lastRoom 选择已发现、仍在冻结布局中的非首领房间，以该模板的 arrival 为落点；缺少有效记录才回入口。首领战仍固定首领入口。选择不读取玩家坐标或持久 NBT，且不改变钥匙、完成进度或阶段；实际传送仍经过原 teleportToRoom 的名单/安全落点校验。lastRoom 在实例清理时删除，世界重启仍中止活动局，没有新增存档格式或跨重启续战。

既有 CombatGameTest 补充同进程回调断言：已完成非入口房间的实际成员建立受信位置后调用 loggedOut/loggedIn，必须回到同房间的声明落点并保留钥匙/修订。此夹具保持同一在线对象，不是实际网络断线/新身体测试。

本轮仅 compileJava gameTestClasses 编译通过，日志 logs/reconnect-checkpoint-compile-20261029.log；新增回归未执行，也未重复完整套件、启动游戏服、打包或部署。真实两队断线/重登、濒死和完整窗口边界仍待相应验收。
