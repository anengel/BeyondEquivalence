# Beyond EMC 0.3.5 搜索与学习测试

在超越维度 0.7.30 上复现了接口能取、界面搜不到的问题。0.3.4 看到服务端开启物化后就跳过整张知识表，服务端默认只物化 512 种。旧版的 `*物品ID` 过滤器还会排除使用自定义资源键的物化条目。

0.3.5 在超越维度完成筛选后逐种检查。实物保留原数量，已有可见物化行时不重复显示，其余已学习且买得起的物品按服务端购买价补入界面。客户端不写入真实存储。默认开启 `showVirtualEntries`，无需提高 `maxMaterializedItems`。只遍历通用物品接口的自动化设备仍然只能枚举已物化的兑换物品。

## 客户端

测试在实际 Minecraft 客户端运行，构造独立的网络存储镜像和知识缓存，调用超越维度的过滤、增量刷新和排序代码。初始数据为 3,000 种实物、3,000 种已学会的可兑换物品和一行 EMC，其中 512 种已物化。随后在搜索钻石时添加第 3,001 种知识。

| 检查项 | 0.3.4 搭配 0.7.30 | 0.3.5 搭配 0.7.30 | 0.3.5 搭配 0.9.0 |
|---|---:|---:|---:|
| 添加钻石前的列表行数，含 EMC | 3,513 | 6,001 | 6,001 |
| 搜索 `priced_2999` | 0 | 1 | 1 |
| 搜索 `priced_0` | 1 | 1 | 1 |
| 搜索 `*priced_0` | 0 | 1 | 1 |
| 搜索 `plain_2999` | 1 | 1 | 1 |
| 新学钻石显示的可兑换数 | 0 | 18,358 | 18,358 |

两版还验证了按住 Shift 更新数量、物化行出现及退出时去重、实物优先、余额不足及恢复、清空知识、忽略其他网络增量、关闭物化后显示。最终客户端测试同时加载 Create 和 JEI。

## 服务端

在[混合存取测试](mixed-storage-0.3.4.md)中增加独立检查。加载含 6,000 种物品存入记录的网络后，先模拟再存入一颗原版钻石。模拟不学习，真实存入增加 8,192 EMC，已学种数从 3,000 增至 3,001。经过网络 NBT 保存和重载后仍能取出钻石，余额恢复到原值。

超越维度 0.7.30、0.9.0 分别在上限 512 和 4,096 下通过。上限为 512 时钻石未被物化，上限为 4,096 时已物化，两种情况均已学会。没有复现因种类多导致服务端停止学习。

客户端测试与服务端测试分开运行，没有在玩家存档里通过鼠标操作完整的联机流程。若某个实际物品仍有问题，可用 `/beyondemc why minecraft:diamond` 替换为对应物品 ID，查看本网络是否已学习、购买价、余额和存入策略。`/beyondemc knowledge list` 只列出前 30 项。

## 复测

使用项目开发环境，从根目录依次运行。客户端日志须出现 `SEARCH_TEST PASS`，服务端日志须出现 `MIXED_TEST PASS`。

```powershell
.\tools\gradlew-here.cmd runClient -Pisolated -PwithCreate -PwithJei -I tools/mixed-storage/client.gradle --offline
.\tools\gradlew-here.cmd runClient -Pisolated -PwithCreate -PwithJei -Pmodern "-Pjei_version=19.76.1.484" -I tools/mixed-storage/client.gradle --offline
node tools/mixed-storage/run.cjs legacy 512
node tools/mixed-storage/run.cjs legacy 4096
node tools/mixed-storage/run.cjs modern 512
node tools/mixed-storage/run.cjs modern 4096
```
