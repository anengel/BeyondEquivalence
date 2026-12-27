<img src="src/main/resources/beyondemc.png" width="96" align="right" alt="Beyond Equivalence">

# 超越等价 · Beyond Equivalence

**让维度网络替你常备一组漏斗。** 有铁锭和木板时，网络会先做箱子，再做漏斗。铁锭不够时，它还能用共享的 ProjectE EMC 补差额。接上维度物流站和物流管，就能把成品送到指定的箱子。

[English](README.en.md) · [图文教程](docs/play.md) · [下载 0.9.3](https://github.com/anengel/BeyondEquivalence/releases/tag/v0.9.3) · [更新记录](CHANGELOG.md) · [反馈问题](https://github.com/anengel/BeyondEquivalence/issues)

![合成树显示一个漏斗所需的库存、兑换和制作步骤](docs/images/craft.png)

图中只有 3 个铁锭。网络用 512 EMC 换出另外 2 个，再用 2 个原木做出木板和箱子。**最后一步一定按配方制作**，即使网络已学过漏斗。

## 0.9.3 · 一根管道同时供料和回收

用一条主管给模拟室送预测矩阵，同时把产物送回物流站。只需配置设备端口，中间的直管、弯管、分叉和环路都能双向传输。收发分别限速，两个方向仍共用整线额度。

[配置双向物流站和模拟室](docs/play.md#pipe)

## 0.9.2 · 背包取样与自动匹配白名单

从背包或快捷栏往物流站、管道的名单里拖入物品即可取样。物流站每页 27 格，点「+」继续添加。给每台机器设置送入白名单，再把来源管道切到「跟随送入」，同线同色的机器就能各取所需。共享物流站可选「跟随·实物」或「跟随+EMC」。

[查看背包取样与自动抽取教程](docs/play.md#pipe)

## 0.9.1 · 管道端口与物流站共享设置

右击设备旁的管臂就能设置该端口，右击管芯或两根管之间的管臂查看整线。新接的物流站可直接共享对应站面的规则。已有管线保留原配置，在站端点「共享」并确认即可切换。模拟室没电时，FE 送入端会提示供电站暂停或缺少同色电源。

[查看接线与供电排障步骤](docs/play.md#pipe)

## 0.9.0 · 维度饰链

从这一版起只适配超越维度 **0.9.0**。网络左侧的书本打开知识图鉴，下面的图标打开自动合成。装有 Curios 时，可以用线、金锭、末影珍珠和钻石制作维度饰链。戴在项链位后按 **分号键**，选择戒指、腰带或其他栏位，从背包、网络实物和已学物品中挑选装备。独立图腾位支持自动补货。

[查看配方、实机截图和测试记录](docs/chain.md)

## 按超越维度版本选择安装包

Minecraft **1.21.1** · Java **21** · NeoForge（开发环境 **21.1.249**）· [ProjectE **1.1.0**](https://www.curseforge.com/minecraft/mc-mods/projecte/files/6611984)

| 超越维度 | 下载超越等价，二选一 | 该组合还需安装 |
| --- | --- | --- |
| [0.9.0](https://www.curseforge.com/minecraft/mc-mods/beyond-dimensions/files/10371830) | [bd0.9.0 · 0.9.3](https://github.com/anengel/BeyondEquivalence/releases/download/v0.9.3/beyondequivalence-1.21.1-neoforge-bd0.9.0-0.9.3.jar) | [CompixelUI 0.3.1](https://github.com/Frostbite-time/CompixelUI/releases/tag/v0.3.1) + [Kotlin for Forge](https://www.curseforge.com/minecraft/mc-mods/kotlin-for-forge/files/9641139) |
| [0.7.30](https://www.curseforge.com/minecraft/mc-mods/beyond-dimensions/files/8812500) | [bd0.7.30 · 0.8.1（停止维护）](https://github.com/anengel/BeyondEquivalence/releases/download/v0.8.1/beyondequivalence-1.21.1-neoforge-bd0.7.30-0.8.1.jar) | — |

客户端与服务端使用同一行的组合。前置另装，均选 1.21.1 NeoForge 版。**升级前请备份存档与配置**，关服退出后替换旧包，无需修改存档或配置名。[升级、回退与卸载注意事项](docs/play.md#upgrade)

## 第一次使用

1. 打开超越维度的网络，存入一个允许折算的铁锭。打开「图鉴」，搜索铁锭，检查学习状态和余额。点击取回一件。网络知识与个人转换桌各自独立。
2. 要留着材料做实物合成，先到「图鉴 → 管理」为铁锭和木板设置「仅实物」。存入 5 个铁锭、8 块木板。在「合成」里搜索 `minecraft:hopper` 或从 JEI 拖入漏斗，查看树后下单。
3. 想持续补货，由管理者点「手动订单」切换到「定量补货」。设「低于 16，补到 64」。网络里剩 16 个时不启动，取走一个后触发，材料充足时补 49 个。

[跟着图文教程，从空网络搭到远端取货箱 →](docs/play.md#hopper)

## 还有哪些玩法

| 你想做什么 | 从这里开始 |
| --- | --- |
| 看清一件物品有多少实物、还能换多少 | [图鉴、收藏与收支](docs/play.md#knowledge) |
| 让 JEI 使用已学但没物化的材料，给玩家留一笔 EMC | [设备权限、保底与联动](docs/play.md#devices) |
| 给相邻机器送料，同时回收成品 | [维度物流站](docs/play.md#station) |
| 多台机器共用一条管，分送物品、水、电与氧气 | [管道、分色与远端库存](docs/play.md#pipe) |
| 合成停住、物品搜不到、机器不取料 | [按现象排查](docs/play.md#help) |

![物流站东面双向配置，铁锭留底 100，低于 16 补到 64](docs/images/station.png)

JEI、Create、Mekanism、AE2、RS 均为可选联动。自动合成支持标准工作台配方，熔炼和粉碎仍要安排机器。图中为隔离测试环境，价格和配方以所在整合包为准。

[开发与测试资料](docs/README.md) · [命令与配置参考](docs/reference.md) · [MIT](LICENSE) · Anengel
