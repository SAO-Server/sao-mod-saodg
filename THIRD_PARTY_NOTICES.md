# Third-party material

SAODG 的领域规则、Forge 接线和空白 GameTest 结构均为本项目新写。
`tools/generate_ruins.py` 与其生成的遗迹开发结构、分片和配置也是本项目新写。
开发物品模型暂引用 Minecraft 自带紫水晶碎片/回响碎片纹理，怪物暂用原版僵尸渲染器；
开发试炼凭证引用原版纸张纹理，结构使用原版方块与对应游戏内模型。
不复制或重新分发对应原版纹理文件。这些临时表现不等于最终美术内容。
未复制 `references/` 中三个模组的代码或资源；DimDungeons 继续仅作设计参考。
本文件不授予 SAODG 项目本身额外许可；当前模组元数据保留 `All Rights Reserved`。

`tools/generate_event_sounds.py` 和 `assets/saodg/sounds/events/*.ogg` 为本项目原创程序合成的音效；未使用外部录音、第三方采样或其他模组音频。NumPy 与 FFmpeg 仅作为本地素材生成工具，不打包进模组。

## 可选本地结构预览工具

`tools/structura-render/` 仅记录本项目本地编排脚本、依赖锁文件及下载包散列；上游 `structura-render` / `structura-core` 源码、wheel、虚拟环境和Minecraft资产包均不纳入Git或模组JAR。上游分发包没有随包提供许可声明，使用其工具或再分发前应核对上游条款；本仓库不为该依赖补授许可。本项不改变运行时模组的依赖和许可。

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

## Mixin 构建集成

构建声明引入 `org.spongepowered:mixingradle:0.7-20230803.124500-15` 和 `org.spongepowered:mixin:0.8.5:processor`，
用于本项目自行编写的服务端资产入口 hook 与 refmap，不复制或内嵌这两个依赖的源码/JAR。
配置方式参考 [MixinGradle 官方文档](https://github.com/SpongePowered/MixinGradle)，
依赖从 SpongePowered/Forge Maven 解析。新增三份 Mixin 的游戏逻辑均为本项目自行编写。

## 字体

`assets/saodg/typeface/rounded-menu.bin` 是界面文字用的字形文件，由 `tools/typeface/build_typeface.py` 生成：汉字、假名、标点来自 Resource Han Rounded Medium 的子集（Cyano Hao；部分 © Adobe，保留字体名称 Source），西文来自同一字体的 CN Medium v0.990 官方发布包（`RHR-CN-0.990.7z`，SHA-256 `e7005f7b4a7a0b8352d32c4a1358ff47564eb73be7fdb2db00d9f792755e9dc7`）。
该文件按 SIL Open Font License 1.1 分发，许可全文与版权声明见同目录的 `OFL-resource-han-rounded.txt`。文件名不含保留字体名称，符合 OFL 第 3 条；它不单独出售，也不改变 SAODG 本身的许可。

`assets/saodg/typeface/saoui.sdf` 是界面西文和数字用的 SAO 字形，3,417,340 字节，SHA-256 `0ad506b4d6f35a39f64e401639b431c47901743ba2174244def4190d75770f05`，原样复制自 SAO Interface 的 `assets/sao/typeface/saoui.sdf`。它是 SAOUITT-Regular.ttf（SAO UI TT，作者 Darkblackswords）字形轮廓的有符号距离场（每 em 192 个采样，16 位），带各字形的直线笔干和横杠数据，由 SAO Interface 的 `tools/build_font_master.py` 生成。TTF 本身不随 JAR 分发。

来源：
- https://github.com/SAO-UI/sao-assets
- https://www.deviantart.com/darkblackswords/art/Sword-Art-Online-Font-Download-426603647

**此文件没有明确许可。** SAO UI 字体完全没有许可声明：字体名称表里没有版权或许可记录，下载包里也没有许可文件；同一下载包里的 GGO 和 ALO 字体是 SIL OFL，这几款没有标注。因此 TTF/OTF 的再分发权未确立。距离场是派生数据，不是字体文件本身，但同样适用这条未解决的许可说明。这里不主张任何许可，也不代表获得过作者授权；打包此文件是项目维护者 James 知情后的决定。SAODG 本身的许可不覆盖此文件。

读取它的 `cn.saodg.client.ui.type.SdfFace` 改写自 James 的 SAO Interface 代码（`SharpText`），不依赖该 mod。

## 可选集成

KubeJS `2001.6.5-build.26` 声明为可选编译依赖，不内嵌到发布 JAR。
本轮只读本地 KubeJS 与 SAO r234 的公开成员声明，用于编写隔离的查询和注册桥接，未复制或再分发这些模组的代码/二进制。
`compat/patches/SOURCE_MANIFEST.json` 记录生成兼容补丁时的本地脚本文件散列；补丁尚未应用到外部整合包仓库。
