# Beyond EMC 0.3.3 兼容性与验证记录

核查日期为 2026-12-18。仅比较 Minecraft 1.21.1、NeoForge 平台的版本。两个构建均使用 JDK 21 和 NeoForge 21.1.249。

## 如何选包

| 已安装的超越维度 | 应使用的文件 | 额外必需前置 |
|---|---|---|
| 0.7.30 | `beyondemc-1.21.1-neoforge-bd0.7.30-0.3.3.jar` | 无 |
| 0.9.0 | `beyondemc-1.21.1-neoforge-bd0.9.0-0.3.3.jar` | [CompixelUI 0.3.1](https://github.com/Frostbite-time/CompixelUI/releases/tag/v0.3.1) 的 NeoForge 1.21.1 发布包和 [Kotlin for Forge 5.13.0](https://www.curseforge.com/minecraft/mc-mods/kotlin-for-forge/files/9641139) |

两组都需要 ProjectE。客户端和服务端各装对应的同一个版本，移除旧版 Beyond EMC。仅想优化现有整合包时，选第一行即可。要升级超越维度，先复制世界和配置，在副本中核对余额、学习列表、合成格和自动化，再决定是否切换主存档。不要直接用旧版打开已升级的世界。

## 依赖核查

| 组件 | 原开发版本 | 本次查到的版本 | 处理 |
|---|---|---|---|
| [Beyond Dimensions](https://www.curseforge.com/minecraft/mc-mods/beyond-dimensions/files/10371830) | 0.7.30 | 0.9.0 | 分别编译并限定精确版本，未覆盖中间版本 |
| [ProjectE](https://www.curseforge.com/minecraft/mc-mods/projecte/files/6611984) | 1.1.0 | 1.1.0 | 两版沿用 |
| [Create](https://www.curseforge.com/minecraft/mc-mods/create/files/all) | 6.0.10 | 6.0.10 | 可选，两组都用此版本测试 |
| [JEI](https://modrinth.com/mod/jei/version/Eynzc0hl) | 19.44.0.401 | 19.76.1.484 | 可选，新版组合增加 [MezzConfig 0.7.5](https://modrinth.com/mod/mezzconfig/version/sCHar43R)（Beta） |
| [NeoForge](https://maven.neoforged.net/releases/net/neoforged/neoforge/) | 21.1.249 | 21.1.268 | 加载器保留原环境，未验证 21.1.268 |

超越维度 [0.8.0 的变更记录](https://www.curseforge.com/minecraft/mc-mods/beyond-dimensions/files/9224058) 确认旧版存取钩子和界面被移除。原 0.3.2 的依赖范围没有上限，加载器无法提前拦截不兼容组合。新版构建通过 UnifiedStorageRules 和 SlotInteractions 适配存入与点击，配方填充改在 RecipeFillPlan.Pool 统计材料时补上可兑换量。两个版本共用存档键、折算与扣费逻辑。

## 优化结果

- 原版通过 server.execute 延迟刷新，在服务端主线程可能当场执行，读到入库前的余额。改为在 ServerTickEvent.Post 按网络对象处理待刷新集合，保留打开菜单和 EMC 重映射时的立即刷新。
- 刷新只读取 EMC 物化资源桶。先检查价格和余额，买不起时跳过真实库存查询。客户端完整更新时只注入一次虚拟列表。
- 模拟存入不学习、不广播、不计入折算统计。抽取直接使用该次调用的模拟参数。清空知识会标记存档、撤销待刷新请求、移除物化条目并通知正在查看的玩家。

## 验证范围

两组均启动了独立开发客户端和本地专用测试服。旧版搭配 JEI 19.44.0.401，新版搭配 JEI 19.76.1.484 与 MezzConfig 0.7.5。客户端完成启动界面、渲染器初始化及 14 个基础目标和 5 个可选目标的检查。两组都确认 JEI 和 Create 的 Mixin 已应用。

1. 在测试服运行 `reload` 加载 ProjectE 价格，再运行 `beyondemc selftest`。两组启动和重载后的 Beyond EMC 自检均未报告 FAIL。64 颗钻石按每颗 8192 折算为 524288 EMC。
2. 测试用临时网络中，同一 tick 模拟存入 1000 次后余额为零且未学习。实际存入 1000 次后仅刷新一次，已取消的另一个网络没有刷新。物品接口模拟取出 32 颗没有扣费，实际取出后剩余 968 颗对应的 7929856 EMC，下一 tick 的物化数量为 968。此处测的是刷新次数，没有测量 FPS 或 TPS 增幅。
3. 0.9.0 构建读取了 0.7.30 构建保存的测试网络 NBT，余额、钻石知识和物化数量一致。两个构建都为 Beyond EMC 0.3.3，未对真实整合包世界做迁移或降级测试。
4. 分别向两个临时目录运行安装脚本，检查版本组合、模组清单与 jar 内容。第三方模组和临时测试探针均未打入发布包。

仍需实机确认网络界面的鼠标操作、JEI 实际填充、蓝图大炮施工和多人同步。测试服日志中有超越维度未安装联动模组的战利品表报错，以及 ProjectE 的外部网络检查超时。两组均完成自检和正常停服。

## 本地复现

```powershell
.\tools\gradlew-here.cmd build
.\tools\gradlew-here.cmd build -Pmodern
.\tools\gradlew-here.cmd runClient -Pisolated -PwithJei -PwithCreate
.\tools\gradlew-here.cmd runClient -Pisolated -Pmodern -PwithJei -PwithCreate "-Pjei_version=19.76.1.484"
```

构建产物在 `build/libs/`。开发用 jar 文件名见 [libs/README.md](../libs/README.md)。运行任务加 `-Pisolated` 后使用 `runs/` 下的独立目录。安装脚本默认选择 0.7.30，加 `-Modern` 选择 0.9.0。安装脚本会替换目标目录内同 modId 的旧文件，整合包用户优先手动替换 Beyond EMC 并单独核对前置。
