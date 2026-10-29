# 0.41.10 开发测试产物

来源提交 3a6ae1a76352fb6fdf78c22089a217b8ab0909c5，使用 git archive 干净导出和 tools/build_verified_release.py --java-home D:/Java/jdk-17 --package-only。14 秒编译/reobf 成功，本次仅 packaging_only，不重复 JUnit、GameTest 或全量 build。

产物 build/verified/0.41.10-dev-3a6ae1a76352-20261029-000144-f4daadcc/saodg-0.41.10-dev.jar，SHA-256 为 3b633a4b7d18e2d8a6c9b7b8a7c09958057dcedd9f8461ac458327cb67dff58e。verification.json、SHA256SUMS.txt 和 build.log 同目录；包内 41 个已提交结构、450 个语言键。排除用户 beta 资源、测试夹具、世界和运行输出。

汇总相对 0.41.8 的修改：原收件人约束、原版僵尸原生经验延后、有界性能命令、仅由血房传送门开启首领战、受信房间重连检查点，以及大厅候选分页/成员滚动/底部按钮布局。实际验证范围分别见相应记录：定向战斗夹具通过不能替代本轮大厅视觉检查；实际原生经验端口仅在私有 0.41.9 做过边界验证，未宣称 0.41.10 整合包全量验收。

本次没有安装原整合包、原服或私有兼容测试服；私有测试服仍为 0.41.9。开发客户端从当前源码单独启动，属于开发运行，不等于使用该干净导出 JAR 的正式安装验收。开发资源目录保留用户未注册 beta 素材，未纳入本产物或活动房间目录。正式入场/经济发布尚未完成。
