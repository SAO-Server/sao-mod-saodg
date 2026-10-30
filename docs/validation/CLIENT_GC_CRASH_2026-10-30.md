# 0.41.58 启动期间 JVM 垃圾回收线程崩溃

用户报告启动后闪退。当前新报告为客户端 `hs_err_pid46176.log`：Temurin 17.0.20.1+1，`EXCEPTION_ACCESS_VIOLATION`，当前线程 `GC Thread#1`，故障帧位于 `jvm.dll+0x30c049`，VM 正处于 safepoint。Minecraft 没有生成新的普通崩溃报告，末尾仍是模型/资源加载；没有发现本次新增 PointsOrb Mixin 的注入失败记录。此证据说明退出发生在 JVM 原生层，不能仅据此断言底层问题的唯一根因。

先切换到本机已有的 `D:/Java/jdk-17`（Oracle Java 17.0.12），它已完成本工程构建及同一原生属性点测试服检查。保留原 Temurin 安装、模组 0.41.58、JVM 单方法编译绕过和存档。没有以回退副本代码掩盖待验证的回收问题。

`tools/start_sao_client.ps1` 增加 Java 17 路径参数，默认使用上述本机路径。CheckOnly 不修改任何文件；实际启动时只在 PCL 自己的 LatestLaunch.bat 中替换唯一的 Java 可执行文件 token，并用独占文件访问检测缓存并发变化。账号参数仍留在原启动缓存，不复制进仓库或备份日志；日志只记录原/新 Java 路径。PCL 再次生成缓存后，通过本脚本启动仍会重新选择此 Java。手动在 PCL 启动时使用哪个 Java，取决于启动器自己的选择设置。

本次 CheckOnly 通过，实际进程 39356 的 ExecutablePath 已核实为 `D:/Java/jdk-17/bin/java.exe`。启动、存档载入及旧实例回收仍须依据后续运行结果确认；一次成功启动也不构成对 JVM 长期稳定性的保证。
