# Beyond EMC 0.4.0 与超越维度的联动

> 此表记录 0.4.0 行为。新版本的喂食器、发信器、JEI、外部存储与设备权限见 [0.5.0 验证记录](guide-0.5.0.md)。

适用于 Minecraft 1.21.1、超越维度 0.7.30 和 0.9.0。本文区分设备能否**找到**物品、能否**取出**物品，以及**存入**时是否折算。文末列出[底层优化建议](#底层优化建议)和验证方法。

## 先看怎么用

假设网络已学会铁锭，实物为 0，扣除保底后可以买 64 个，铁锭又没排进默认的 512 个物化名额。

| 想做什么 | 现在怎么做 |
|---|---|
| 在终端合成 | 在 JEI 点「+」。可直接使用已学习的铁锭，无需优先物化 |
| 给产线供货 | 给网络接口设铁锭过滤模板，接口能直接按物品请求 |
| 让只会扫描物品槽的管道找到铁锭 | 接维度网络通道，再将铁锭加入共享优先物化。已有实物时可直接发现实物槽 |
| 让 AE2 或 RS 的库存列表稳定显示铁锭 | 先设置实物保留量，再存入铁锭。也可以让外部系统读取已补好料的网络接口缓存 |
| 根据库存发红石信号 | 0.9.0 用存量发信器标记铁锭，按实物存量设阈值。余额足够时实物读数仍可能是 0 |
| 让网络喂食器持续工作 | 给食物设置「保留量」或「仅实物」，再存入食物。只设优先物化无效 |

**条件**　上述自动兑换要求开启 `allowInterfaceWithdraw`，价格有效，物品符合名单、组件和学习要求，并且有可用余额和交付空间。手动兑换可使用全部余额。保留量只对之后入库的物品起作用，设备可以取走已保留的实物。

### 三种库存视图

- **实物**用 `ItemStackKey` 存放。普通物品精确查询会读到这些条目，物品组件参与匹配。
- **物化条目**用 `EmcItemKey` 表示。它由余额和知识生成，没有提前扣款。物化默认最多 512 种，已存在相同实物的物品跳过。按总余额算出的显示量可能高于自动化在保底之上可以买到的量。
- **客户端虚拟行**由终端补齐可兑换物品。它们不会给外部设备增加物品槽。JEI 单独读取网络学习表和服务端给出的取用许可。

每种物品单独估算可买量，所有请求共用同一个 EMC 池。单种能买 64 个铁锭和单种能买 2 颗钻石，不保证这两笔能同时成交。

## 方块和物品索引

核对了两个版本的注册类、中文语言文件和存取路径。0.7.30 有 16 个方块、20 个独立物品，0.9.0 有 17 个方块、22 个独立物品。统计含选装模块、液态经验方块和桶、内部及测试物品，方块对应的同名物品合并说明。下表省略注册名前缀 `beyonddimensions:`。

**证据范围**　“已测”只指[0.4.0 本地测试记录](guide-0.4.0.md#本地验证)和[混合存取测试代码](../tools/mixed-storage/)覆盖的具体步骤。“源码”表示沿两端代码追踪，包含明确无专用支持的情况。“待测”表示还需用对应模组或场景确认。没有逐台机器进行整合包联机测试。

### 网络与机器

| 名称及注册名 | 0.7.30 | 0.9.0 | 证据与限制 |
|---|---|---|---|
| 网络终端 `net_terminal_block`、便携网络终端 `net_terminal_item` | 进入网络菜单，可搜索、手动兑换、打开图鉴，在合成菜单补料 | 同样支持，点击改走上游槽位交互 API | 已测搜索、结算与 JEI 两端各自路径。方块、便携和快捷键共用菜单关系来自源码 |
| 网络接口 `net_interface` | 按过滤项直接抽取，输入送回网络可折算 | 按缺口先模拟再转移，最终入网资源类型还受上游配置限制 | 已测两版过滤补货，未物化也可供料。缓存中已经匹配过滤项的物品会留在接口 |
| 维度网络通道 `net_pathway` | 对外提供物品能力，追加物化槽 | 同左 | 已测能力枚举和抽取。只扫描槽位时，实物与物化都没有的物品不可见 |
| 网络漏斗 `net_hopper_block` | 收集掉落物入网，可折算学习 | 同左 | 源码。经验和流体不折算 |
| 网络泵 `net_pump_block` | 从相邻容器抽入，支持物品、流体、能量等能力 | 按允许输入的面转移，先模拟接收量 | 源码。只有物品走折算，泵也能从物品容器抽取 |
| 网络熔炉 `net_furnace_block`、网络高炉 `net_blast_furnace_block`、网络烟熏炉 `net_smoker_block` | 原料和物品燃料按过滤键取用，可花 EMC。多取的物品可能再插回网络 | 用 `extractInto` 先确认本地能接收多少，再取用 | 源码。只有实际回到网络的产物或容器会按规则折算。注意买卖差价和循环生产 |
| 存量发信器 `net_stock_emitter` | 无此方块 | 普通物品标记读取同键实物或模糊匹配的实物变体 | 源码。不会自动叠加 EMC 购买力。不能据此推断标记 EMC 资源本身的行为 |
| 网络控制器 `net_control` | 管理网络、成员与权限 | 同左 | 源码。间接影响网络访问，图鉴管理权取决于网络所有者或管理者身份 |
| 维度网络能量通道 `net_energy_pathway` | 接收或输出能量 | 同左 | 源码。无 FE 与 EMC 直接互换 |
| 液态经验 `xp_fluid`、液态经验桶 `xp_fluid_bucket`、经验棒 `xp_exchange_item` | 操作经验与流体 | 同左 | 源码。流体本身不折算。桶作为物品存入时另按物品规则判断 |

### 随身工具、管理与材料

| 名称及注册名 | 0.7.30 | 0.9.0 | 证据与限制 |
|---|---|---|---|
| 网络磁铁 `net_magnet_item` | 吸入网络的物品可折算 | 新增仅网络、优先网络、优先背包、仅背包等去向 | 源码。进背包的部分不触发网络学习 |
| 网络补货器 `net_restocker_item` | 按模板补货，可能先取再退回 | 按目标缺额预估后搬运 | 源码。精确按键请求无需物化，退回网络的物品可能再次折算 |
| 网络喂食器 `net_feeder_item` | 先扫描存储，筛选真实食物 | 先通过模糊匹配索引筛选真实食物 | 源码。两版均要求找到 `ItemStackKey` 才会取食。食用后的容器可以入网 |
| 压缩物质球 `matter_compress_ball` | 直接入网时由底层存储解包，再逐项插入 | 直接入网改为存储事务内部递归解包 | 源码。潜行使用时背包装不下的内容可送入主网络。0.9.0 直接存整球可能跳过内容物的实物保留规则，待测 |
| 维度网络发生器 `net_creater` | 创建网络后插入 64 个破碎的时空结晶 | 同左 | 源码。它们是否折算取决于整合包定价和规则 |
| 成员连接符 `net_member_inviter`、管理员连接符 `net_manager_inviter` | 改变成员或管理者身份 | 同左 | 源码。网络管理权限与服务器 OP 命令权限分别检查 |
| 网络赠送符 `net_gifter` | 合网时通过专用保护避免实物再次折算 | 上游通过 `restore` 搬运库存 | 已测合并方法。实物、余额、知识和设置一起迁移，物化清理后重建。没有实测多人赠送流程 |
| 网络自毁符 `net_destroyer` | 销毁网络并清空存储 | 同左 | 源码。不要当成迁移工具，余额与知识依附于原网络 |
| 机器配置符 `machine_config_card` | 无此物品 | 复制机器配置 | 源码。不复制网络知识、优先清单、保底或账本 |
| 错误数据 `error_data` | 无此物品 | 封装载入失败的资源 | 源码。内部恢复用途，无专用 EMC 逻辑 |
| 维度连接方块 `dimensional_connect_block`、不稳定时空碎片 `unstable_space_time_fragment`、稳态时空碎片 `stable_space_time_fragment`、稳定的时空框架 `space_time_stable_frame`、破碎的时空结晶 `shattered_space_time_crystallization`、时空锭 `space_time_bar` | 材料及各自原有行为 | 同左 | 源码。无专用联动，作为普通物品入网时按实际定价和策略判断 |
| 测试-物品生成器 `test_item_generate` | 生成结果通过网络插入 | 同左 | 源码。仅说明注册及代码路径，未将其视作常规生存道具 |

### 可选联动

| 名称及注册名 | 两版共同路径和差异 | 证据与限制 |
|---|---|---|
| Create 蓝图接口 `schematicannon_pathway` | 按清单材料和火药快照查库存。专用补丁补充无实物时的显示与模拟，实际按物品键取料。未物化也有供料路径 | 源码。已有少量实物时，清单可能只显示实物。满槽条件也需单测。没有整张蓝图的总预算 |
| Create 移动装置上的网络接口 | 复用网络接口的入网和补货方法 | 源码。静态接口的补货测试未覆盖装配、移动和拆卸 |
| AE2 维度ME磁盘 `net_ae_storage_cell`、RS维度通道 `rs_net_pathway` | 映射后的普通物品请求经过统一存取。快照按资源类型转换，未见为 `EmcItemKey` 注册专用映射 | 源码。定向请求有兑换路径，终端发现零库存材料及自动合成调度待实机测试。优先物化不保证能被 AE2 或 RS 列出 |
| 维度魔源通道 `ars_source_pathway`、维度魔力池 `mana_pool_pathway`、灵魂标记器 `warden_soul_tag_item` | 各自处理魔源、魔力、灵魂相关功能 | 源码。无专用 EMC 转换 |
| JEI 配方填充 | 0.7.30 接入 `TransferHelper`，0.9.0 接入 `RecipeFillPlan.Pool.capture`，两者都使用完整已学表 | 已测同种未物化材料填两格、实物加兑换、禁止兑换及保底不足时的判断。客户端和服务端分开测试 |
| EMI 配方填充 | 0.9.0 的 `NetRecipeHandler.plan` 与 JEI 共用 `Pool.capture`，本模组的注入由 JEI 是否存在决定 | 源码。仅装 EMI 不应假定有本模组的额外材料池，两者共装的表现待测 |

## 底层优化建议

本轮只做源码分析。下面区分已确认的额外工作量和需要复现的边界行为。已有的[性能对比](guide-0.4.0.md#局部性能对比)测量了稳定知识表下的物化刷新及单项实物变更，没有测连续学习、余额频繁变化、图鉴重载和多玩家网络传输。不能用这组数据给以下优化预估收益。

### 第一优先级，避免无关的全表工作

**1. 把网络设置同步和知识同步拆开。** 改一次保底、保留量或优先级，都会经过 [PanelAction](../src/main/java/com/zhuyuhang/beyondemc/network/PanelAction.java#L32) 和 [NetworkData.changed](../src/main/java/com/zhuyuhang/beyondemc/network/NetworkData.java#L40)，清空候选排序并请求全量知识。随后 [KnowledgeSyncNotifier](../src/main/java/com/zhuyuhang/beyondemc/exchange/KnowledgeSyncNotifier.java#L71) 逐项查价并按 256 条分包。客户端换掉知识缓存后，[已打开的图鉴](../src/main/java/com/zhuyuhang/beyondemc/client/GuideScreen.java#L81) 又会请求目录。

例如，5,000 条知识、3 位查看者，单次全量同步需要每人 20 个知识包，共 60 个，另有设置包和可能的图鉴响应。这个数是按代码推算的包数。建议保底只更新自动化可用量，保留量只刷新物品规则，优先级只更新物化排序及标记。合网、清空和价格重载保留完整重建。重复设置相同值时直接返回。

**验收**　3 人打开同一网络，另 1 人查看其他网络。连续改保底和保留量时，知识包、图鉴重新请求和物化重排次数均为 0。3 人看到的新保底一致，JEI 当即更新，其他网络没有流量。

**2. 客户端分开处理余额变化和筛选变化。** [ClientNetStorageMixin](../src/main/java/com/zhuyuhang/beyondemc/mixin/ClientNetStorageMixin.java#L27) 在余额变化时要求全量更新，[VirtualEntryProvider](../src/main/java/com/zhuyuhang/beyondemc/client/VirtualEntryProvider.java#L37) 会遍历全部已学项并调用筛选逻辑。自动产线即便始终在处理同一物品，也可能不断触发这条路径。

建议先缓存当前筛选匹配的候选项，搜索、过滤、语言、知识变化时才更新匹配集合。余额变化时计算候选的新数量，只提交数量发生变化的行。必须同时处理刚好买得起、变成买不起、同名实物出现和物化被挤出的情况。按数量排序时依然要更新完整结果。

**验收**　分别用空搜索、只命中一种的搜索和按数量排序，连续 600 刻增减余额。对照全量计算检查每行的身份、数量与顺序，记录客户端更新耗时中位数、第 95 百分位和内存分配。

**3. 连续学习时增量维护物化候选。** [NetKnowledgeStore.learn](../src/main/java/com/zhuyuhang/beyondemc/knowledge/NetKnowledgeStore.java#L72) 新学一种就使整网排序失效。[ItemMaterializer.order](../src/main/java/com/zhuyuhang/beyondemc/materialize/ItemMaterializer.java#L398) 会在下次刷新重新查价并排序。同刻集中导入已经合并刷新，分散到连续多刻的导入仍会反复重建。

建议按网络保留有序候选和待加入集合。先比较有序合并与现有全量排序的实际耗时，再选择结构。价格表重载时全量重建，清空、合并、销毁网络时清理旧缓存。保持默认 512 个名额和现有的优先级、价格、注册名排序。

**验收**　从 3,000 种已学物品开始，每刻各加 1 种或 50 种，直至 5,000 种。每刻将物化结果与全量计算对照，统计查价次数和最慢一刻。另测首次批量导入，避免增量维护反而拖慢大批写入。

### 先做回归测试的正确性问题

| 关注点 | 源码依据 | 建议的复现和判断标准 |
|---|---|---|
| 整球存入可能跳过实物保留 | 0.9.0 的 `MatterCompressionBall.registerStorageRule` 生成转换计划，`StorageTransaction` 内部递归处理子项。外层 [ModernDepositMixin](../src/modern/java/com/zhuyuhang/beyondemc/mixin/ModernDepositMixin.java#L15) 调用的 [StockRule.split](../src/main/java/com/zhuyuhang/beyondemc/emc/StockRule.java#L16) 可能没有机会检查球内每种物品 | 用 15 个铁锭、保留 10，分别直接存铁、存整球、背包已满时潜行使用。比较两版的实物 10、折算 5、学习、账本以及模拟不写入。再测仅实物和嵌套球。若复现，优先在转换计划中处理子项规则 |
| 机器报量与最终交付可能不同 | [统一抽取](../src/main/java/com/zhuyuhang/beyondemc/exchange/InterfaceWithdrawService.java#L214) 会检查临时槽位，[通道](../src/main/java/com/zhuyuhang/beyondemc/mixin/ItemUnifiedStorageHandlerMixin.java#L265) 和[蓝图接口](../src/main/java/com/zhuyuhang/beyondemc/mixin/create/NetedSchematicannonItemHandlerMixin.java#L125) 可能在原生模拟失败后按购买力补报。蓝图的库存显示在已有实物时还会提前返回 | 满槽、余额 20、单价 10，分别请求 1 和 2 件，比较底层、通道、大炮的模拟、实取和扣费。另测实物 10、请求 64。现行满槽规则保留，未证实发生丢物 |
| JEI 多种材料合计超支 | [EmcAvailabilityInjector](../src/main/java/com/zhuyuhang/beyondemc/exchange/EmcAvailabilityInjector.java#L76) 给每种材料分别分配同一可用余额。两格相同材料的测试覆盖不到不同材料共享预算 | 可用 100，配方需要单价 60 和 70 的两件不同材料。验证预览和实际填充。建议只对本次配方选定材料扣除实物后合计缺口，保留替代材料和未物化支持。无需锁定余额 |
| 组件变体设置优先时可能无响应 | [图鉴](../src/main/java/com/zhuyuhang/beyondemc/client/GuideScreen.java#L284) 按注册名判断是否已学，[服务端](../src/main/java/com/zhuyuhang/beyondemc/network/PanelAction.java#L38) 按默认物品身份校验 | 在允许保留组件身份的配置下只学习某一变体，尝试设优先。确认服务端和客户端采用一致的身份粒度，并给出拒绝原因。默认策略排除多数带组件物品 |

### 联动扩展的取舍

- **先补喂食器的可选兑换。** 当前用保留食物即可绕开限制。若增加功能，建议默认保持现状，显式开启后才在没有合适实物时按过滤顺序购入一份，遵守自动化保底并处理容器返还。
- **发信器保留实物模式。** 若需要红石控制 EMC 产线，可另加“可兑换量”和“实物加可兑换量”读数。直接改默认值可能让现有产线在没有实物时误停。
- **AE2 和 RS 先测外部调度。** 先验证上游是否会尝试请求列表中不存在的材料。向外部系统发布全部可兑换库存可能让同一笔余额被多个合成任务重复计入。建议先试按需查询，或仅暴露经过明确选择的少量材料。

## 源码核查索引

超越维度源码按两版的 `com/wintercogs/beyonddimensions` 包定位。表中行号对应本次核查的 0.7.30 源码和 0.9.0 源码包。可选模块需对应前置存在。以下位置便于升级后复查。

| 入口 | 0.7.30 | 0.9.0 |
|---|---|---|
| 方块、物品、流体 | `api/ids/BDBlockIds`、`BDItemIds`，`common/init/BDBlocks`、`BDItems`、`BDFluids` 和各模块的 `init` | 同左。增加发信器、机器配置符、错误数据 |
| 接口、炉、补货器 | `NetInterfaceAccess:127`、`BaseNetFurnaceBlockEntity:419,522`、`NetRestockerItem:144,255` | `NetInterfaceAccess:147`、`BaseNetFurnaceBlockEntity:451,550`、`NetRestockerItem:150,229`，经 `UnifiedStorage.extractInto:184` |
| 入网收集 | `NetPumpBlockEntity:103–126`、`NetHopperBlockEntity:104–144`、`NetMagnetItem:119–171` | `NetPumpBlockEntity:119–168`、`NetHopperBlockEntity:157–197`、`NetMagnetItem:196–252` |
| 喂食、计数 | `NetFeederItem:96–111` | `NetFeederItem:104–120`、`NetStockEmitterBlockEntity:84–100` |
| 物质球、合网 | `AbstractUnorderedStackHandler:534,624`、`DimensionsNet:726–743` | `MatterCompressionBall:44–59`、`StorageTransaction:140–165,230–241`、`DimensionsNet:988–1006` |
| 外部库存与清单 | `ItemUnifiedStorageHandler:97–102`、`SchematicannonPathWayBlockEntity:305–335`、`NetStorageCell:72–90,129`、`RSNetPathwayBlockEntity:252` | 同名方法，另查 `AEHelper.fromIStackToAEKey` 与 `RSHelper.fromIStackToRSKey` |

Beyond EMC 的入口可从[旧版存入](../src/legacy/java/com/zhuyuhang/beyondemc/mixin/LegacyDepositMixin.java)、[新版转换](../src/modern/java/com/zhuyuhang/beyondemc/DimensionHooks.java)、[折算与学习](../src/main/java/com/zhuyuhang/beyondemc/emc/EmcDepositHandler.java)、[统一抽取](../src/main/java/com/zhuyuhang/beyondemc/mixin/UnifiedStorageExtractMixin.java)、[自动化报价](../src/main/java/com/zhuyuhang/beyondemc/materialize/MaterializeQuote.java)、[网络合并](../src/main/java/com/zhuyuhang/beyondemc/mixin/DimensionsNetMixin.java)和[手动交付](../src/main/java/com/zhuyuhang/beyondemc/exchange/ExchangeService.java)查起。
