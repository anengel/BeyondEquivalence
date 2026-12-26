# 0.9.0 构建

本目录的 jar 已由 Git 忽略。当前分支仅构建超越维度 0.9.0 适配包。除 ProjectE 1.1.0 和下表中的文件外，请按后文准备 Mekanism、AE2 和 RS 的编译依赖。更早版本的依赖清单供维护历史存档时参考。

使用 Java 21 运行 `gradlew build`。Curios 与 Accessories 均只用于编译，开发运行时可用 `-PwithCurios` 以及 `-PwithAccessories` 启用。测试服与示例见[饰链验证](../docs/chain.md)。

| 本地文件名 | 获取方式 |
|---|---|
| curios-neoforge-9.5.1+1.21.1.jar | Curios，佩戴饰链所需 |
| accessories-neoforge-1.1.0-beta.48+1.21.1.jar | Accessories，可从天境 1.5.10 的 META-INF/jarjar 目录取出用于编译 |
| owo-lib-neoforge-0.12.15.5-beta.1+1.21.jar | 运行 Accessories 时需要 |
| beyonddimensions-1.21.1-0.9.0.jar | [超越维度](https://www.curseforge.com/minecraft/mc-mods/beyond-dimensions/files/10371830) |
| compixel-neoforge-1.21.1-0.3.1-release.jar | [CompixelUI 发布包](https://github.com/Frostbite-time/CompixelUI/releases/tag/v0.3.1)，将 1.21.1 包重命名，加上 -release。包含 runtime 1.4.0 |
| kotlinforforge-5.13.0-all.jar | [Kotlin for Forge](https://www.curseforge.com/minecraft/mc-mods/kotlin-for-forge/files/9641139) |
| jei-1.21.1-neoforge-19.76.1.484.jar | [JEI](https://modrinth.com/mod/jei/version/Eynzc0hl)，可选 |
| mezz_config-1.21.1-neoforge-0.7.5-standalone.jar | [MezzConfig](https://modrinth.com/mod/mezzconfig/version/sCHar43R)，上述 JEI 所需 |

不使用本地 jar 时，Gradle 可从 WinterCogs Maven 解析新版超越维度和 CompixelUI（含运行库依赖），其余见 build.gradle。安装脚本仅读取本地 jar。

## 0.7.1 可选化学品联动

编译优先读取本目录的 `Mekanism-1.21.1-10.7.19.85.jar`。缺失时按超越维度使用的 ModMaven 坐标解析，本次验证使用本地 JAR。游玩时仅化学品通道需要安装 Mekanism，普通构建不内嵌该模组。开发环境加 `-PwithMekanism` 可加载它。

## 0.5.0 可选存储联动

编译需要 AE2 与 RS 的 API。优先读取本目录的 appliedenergistics2-19.2.17.jar 和 refinedstorage-neoforge-2.0.9.jar，缺失时使用 Gradle 中指定的 Modrinth NeoForge 版本。两者不会打入模组包，游玩时可以不装。运行存储联动测试还要在本目录放入 guideme-21.1.19.jar。测试使用本地 JAR，未测试从空缓存联网构建。

## 旧版资料

这些文件是**第三方二进制**，已被 `.gitignore` 排除（`libs/*.jar`）。本文件说明如何获取与它们的来源。

| 文件 | modId / 版本 | 用途 |
|---|---|---|
| `beyonddimensions-1.21.1-0.7.30.jar` | `beyonddimensions` / 0.7.30 | 主前置：维度网络、存储系统、我们 Mixin 的目标 |
| `projecte-1.21.1-1.1.0.jar` | `projecte` / 1.1.0 | 主前置：EMC 数值与知识（已学习）体系 |
| `create-1.21.1-6.0.10.jar` | `create` / 6.0.10 | **可选**前置：只用于「蓝图接口」集成（让蓝图大炮能用上物化物品）。**只在测试时需要**，不进 `compileOnly` —— 理由见 `docs/VERSIONS.md` 「Create 集成（可选依赖）的接入方式」 |

## 关于 Create 的 flywheel / ponder

**不需要单独下载它们。** `create-1.21.1-6.0.10.jar` 内部已经带了：

```
META-INF/jarjar/flywheel-neoforge-1.21.1-1.0.6.jar
META-INF/jarjar/ponder-neoforge-1.0.82+mc1.21.1.jar
META-INF/jarjar/Registrate-MC1.21-1.3.0+67.jar
```

NeoForge 的 jarJar 机制会在加载 Create 时自动把它们带上，所以 `build.gradle` 不需要声明它们，
也不需要加 Modrinth Maven 仓库。

## 为什么用本地 jar 而不是远程 Maven

Beyond Dimensions 与 ProjectE 两个模组**都没有发布公共 Maven 构件**：

- Beyond Dimensions 的 `publishing` 块只指向本地 `file://` 目录，CI 只发 CurseForge / Modrinth / GitHub Release。
- ProjectE 的 `publishing` 块连上传目标都没有；Maven Central / BlameJared / ModMaven / TerraformersMC / JitPack 等逐个查过全无。
- ProjectE **不在 Modrinth 上**，因此 Modrinth Maven 也拿不到。

（Create 在 Modrinth 上有构件，但它不需要进 `compileOnly`，所以也不需要那个仓库。）

核实过程见 `docs/development/build-and-deps.md` §2。

## 获取方式

| 模组 | 来源 | 需要的文件 |
|---|---|---|
| Beyond Dimensions 0.7.30 | <https://www.curseforge.com/minecraft/mc-mods/beyond-dimensions/files/8812500> 或 <https://modrinth.com/mod/beyonddimensions> | MC 1.21.1 / NeoForge 版本 |
| ProjectE 1.1.0 | <https://www.curseforge.com/minecraft/mc-mods/projecte/files/6611984> | `ProjectE-1.21.1-PE1.1.0.jar` |
| Create 6.0.10（可选） | <https://modrinth.com/mod/create> 或 <https://www.curseforge.com/minecraft/mc-mods/create> | MC 1.21.1 / NeoForge 版本，文件名 `create-1.21.1-6.0.10.jar` |

## 文件名约定

**必须**使用上表中的 ASCII 文件名。原始下载文件名带中文与方括号（例如 `[超越维度] beyonddimensions-...jar`、`[机械动力] create-...jar`），非 ASCII 文件名在 Gradle + Windows 下是已知的编码踩坑点。

## 许可证

三个模组都是 **MIT**（Beyond Dimensions / ProjectE / Create 的 Modrinth 与 CurseForge 页面均为 MIT）：

- Beyond Dimensions © 2025 Frostbite-time
- ProjectE © 2020 Sin Tachikawa
- Create © simibubi

MIT 允许我们把它们作为编译期依赖使用。**不要把这些 jar 打进本模组的发布产物**（既会与玩家自装的版本冲突，也违反 CurseForge / Modrinth 的再分发规则）—— 本项目不启用 `jarJar`。

## 切换依赖方案

`build.gradle` 里同时给出了 CurseMaven 的写法（已核实坐标）。切换时**必须删掉** `files(...)` 那四行再替换，否则同一个模组会被加载两次。
