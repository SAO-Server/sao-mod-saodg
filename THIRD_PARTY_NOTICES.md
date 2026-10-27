# Third-party material

SAODG 的领域规则、Forge 接线和空白 GameTest 结构均为本项目新写。
未复制 `references/` 中三个模组的代码或资源；DimDungeons 继续仅作设计参考。
本文件不授予 SAODG 项目本身额外许可；当前模组元数据保留 `All Rights Reserved`。

## Gradle Wrapper

- 来源：Forge 官方 `1.20.1-47.4.10` MDK 分发的 Gradle 8.8 Wrapper。
- 分发地址：<https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-mdk.zip>
- MDK SHA-256：`73e0122becd05e39b47eced54e030380d66411850ed86786a2d58ecd886b0451`。
- 原样保留文件：`gradlew`、`gradlew.bat`、`gradle/wrapper/gradle-wrapper.jar`。
- Wrapper JAR SHA-256：`ed2c26eba7cfb93cc2b7785d05e534f07b5b48b5e7fc941921cd098628abca58`。
- 许可：Apache License 2.0；脚本保留原头部，完整许可见 `gradle/wrapper/LICENSE.txt`。
- 许可来源：<https://github.com/gradle/gradle/blob/v8.8.0/LICENSE>。
- Wrapper properties 自行写入，固定 Gradle 8.8 与官方分发 SHA-256。

构建脚本参考官方 MDK 的 ForgeGradle 配置方式后按本项目源集重写。
未使用 MDK 示例模组代码、资源或其示例模组标识。
Minecraft、Forge、ForgeGradle、JUnit 由 Gradle 解析，不打包进 SAODG JAR。
