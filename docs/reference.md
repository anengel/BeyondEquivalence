# 超越等价 · 命令、服务端配置与构建

[返回首页](../README.md) · [图文教程](play.md)

## 命令

普通成员可查询余额、知识、物化列表、取用条件和正常兑换。修改余额、清空知识、重建或清空物化、ping、自检及蓝图诊断要求权限等级 2。带“需要玩家”的命令必须在游戏内以玩家身份执行。

| 命令 | 说明 | 需要玩家 |
|---|---|---|
| `/beyondemc ping` | 联通性自检：EMC 表状态、当前网络概况 | 否 |
| `/beyondemc selftest` | 完整自检（存储层 / 折算 / 兑换 / 策略 / Mixin 存活性 / 接口兑换 / **物化**） | 否 |
| `/beyondemc emc query` | 查看当前网络 EMC 余额 | 是 |
| `/beyondemc emc add <数量>` | 给网络加 EMC（调试用） | 是 |
| `/beyondemc emc spend <数量>` | 从网络扣 EMC（调试用） | 是 |
| `/beyondemc knowledge list` | 列出网络已学习的物品 | 是 |
| `/beyondemc knowledge clear` | 清空网络的学习集合（调试用） | 是 |
| `/beyondemc materialize list` | 列出物化条目的**实际内容**与**应然内容**（对不上会标出来） | 是 |
| `/beyondemc materialize rebuild` | 按权威数据（EMC + 学习集合 + 价格）重建全部物化条目 | 是 |
| `/beyondemc materialize clear` | 清空物化条目（调试用；下次 EMC 变化或开界面会自动重建） | 是 |
| `/beyondemc why <物品>` | **诊断**：逐条说明"这个物品现在能不能被取用、卡在哪一道闸"（未学习 / 无价 / 余额不足 / 被黑白名单排除 / 已有真实库存 / 只是派生条目暂时缺失）。数量按实物和保底以上余额估算 | 是 |
| `/beyondemc cannon <x> <y> <z>` | **诊断**（需安装 Create）：对着坐标上的蓝图大炮**跑一遍与游戏完全相同的清单重算**，逐材料打印「满足 / 还缺」、需求量与网络侧能提供的数量。控制台可用 | 否 |
| `/beyondemc exchange <物品> <数量>` | 用 EMC 换取物品（与界面点击走同一套服务端逻辑） | 是 |

---

## 配置

顶层配置 `pipeOperations` 控制每个连通管网每类资源每刻的调度尝试预算，默认 256。`pipeMaximum` 控制每类资源额定速率的服主上限，默认 2,100,000,000。

顶层配置 `stationRate` 控制每台物流站主动物品收发的独立上限，默认各 1,024 件/游戏刻，范围 1–65,536。物品管道主动取放不占用该额度。流体、FE 和化学品使用各面的独立限额，主动与管道共用。

顶层配置 `craftRate` 控制每个网络每游戏刻执行的配方次数，默认 8，范围 1–256，放在第一个分组标题之前。

配置文件：`config/beyondemc-server.toml`（服务端配置，首次启动时生成）

### `[deposit]`

| 项 | 默认 | 说明 |
|---|---|---|
| `enableEmcDeposit` | `true` | 折算总开关。关闭后所有物品按 BD 原逻辑入库 |
| `convertComponentItems` | `false` | 是否折算带非默认数据组件的物品。**打开会销毁附魔/耐久/容器内容物** |
| `emcDepositBlacklist` | 空 | 命中的物品**不折算**。支持 `minecraft:diamond` 与标签 `#minecraft:swords` |
| `emcDepositWhitelist` | 空 | **非空时只折算命中的物品**，优先级高于黑名单 |

### `[exchange]`

| 项 | 默认 | 说明 |
|---|---|---|
| `showVirtualEntries` | `true` | 是否在界面显示"无库存可兑换"的物品 |
| `exchangeRequiresKnowledge` | `true` | 兑换是否必须命中学习集合。**改成 false 会绕开核心规则，不建议** |
| `maxExchangePerClick` | `Long.MAX_VALUE` | 单次点击的兑换数量上限 |
| `allowInterfaceWithdraw` | `true` | 是否允许网络接口用 EMC 兑换物品（自动化向） |
| `exchangeFeedback` | `NONE` | 成功提示方式：`NONE` / `CHAT` / `ACTION_BAR`（失败提示始终走聊天栏） |

### `[materialize]`（0.3.0 新增）

| 项 | 默认 | 说明 |
|---|---|---|
| `materializeItems` | `true` | 物化总开关。**关闭时会【清空】已有物化条目**，行为回到 0.2（由客户端虚拟条目兜底） |
| `materializeMode` | `STORAGE` | 写入模式。`STORAGE` = 写进网络存储（唯一正常模式）；`LEDGER` **当前尚未实现**（等同 `OFF`，会记警告）；`OFF` = 不物化且清空条目 |
| `maxMaterializedItems` | `512` | 物化条目数上限，优先清单排在前面，同组按价格和物品注册名排序 |

## 从源码构建

```bash
# 在仓库根目录，使用 JDK 21。离线依赖见 libs/README.md。
./gradlew build                  # 超越维度 0.7.30
./gradlew build -Pmodern         # 超越维度 0.9.0
```

Windows 上如果没有配置 `JAVA_HOME`，可用随仓库提供的包装脚本：

```powershell
tools\gradlew-here.cmd build      # 显式指定 JDK 21 并隔离 GRADLE_USER_HOME
tools\play.cmd                    # 双击即可启动客户端（开发用）
```

> `tools/` 下的脚本是 Windows 专用的便利包装，里面的 JDK 路径是机器相关的，
> 换机器时需要改；标准的 `gradlew` 不依赖它们。

产物：`build/libs/beyondequivalence-1.21.1-neoforge-bd<超越维度版本>-<版本>.jar`
