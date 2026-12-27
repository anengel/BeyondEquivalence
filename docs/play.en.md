# Build a self-restocking hopper supply

[Downloads](../README.en.md) · [中文图文版](play.md) · [Permissions](#access) · [Logistics](#logistics) · [Troubleshooting](#help)

For Beyond Equivalence 0.8.1. Start with a Beyond Dimensions network you can manage. The examples use vanilla recipes. The screenshots are independent examples from a test client. Chinese labels in parentheses help you locate the controls.

## Read the network balance

Deposit a plain iron ingot. With default settings, an eligible stack is converted into ProjectE EMC and the network learns it on the first actual conversion. Items without a value stay in storage. Open the guide (图鉴), search by name or registry ID and hover for the price, stock and purchasing power. Click to take one or Shift-click for up to a stack. The guide sends items to your inventory. A star marks a personal favorite.

![Guide with balance, prices and learning status](images/guide.png)

The screenshot shows 10,384 EMC. Buying a diamond at 8,192 leaves enough for eight ingots at 256 each. The displayed purchasing power for each item draws on the same balance.

![Select an item before choosing a storage rule in the bottom row](images/management.png)

In management (管理), switch the filter to all (全部), select the item and choose a rule. With an empty network, depositing 120 eligible ingots under the default rule converts all 120. Enter 100 and press 保留量 to keep 100 and convert 20. Choose 仅实物 to store all 120 physically. These rules apply to future deposits. Existing stock remains available to withdraw.

## Make two hoppers, then scale up

1. Start without chests or hoppers in storage. Set iron ingots and oak planks to physical storage. In the devices tab, temporarily turn off EMC for manual crafting (手动合成) and restocking (自动补货). This affects other network users too.
2. Deposit 10 ingots and 16 planks. Open crafting (合成), search for `minecraft:hopper` or drag a hopper from JEI bookmarks. Enter 1, keep the network destination and review the tree. The recipe needs five ingots and a chest made from eight planks.
3. Click 合成. When finished, check for one hopper, five ingots and eight planks. Click the manual order button (手动订单) to switch to restocking (定量补货). Set both target and trigger to 2. Save. The remaining materials should turn into a second hopper. Take one out and watch the order wait for more supplies.
4. Restore the desired EMC permissions. Try the example below with only three physical ingots and two logs. A learned ingredient or intermediate can be purchased before the planner tries its recipe. The final item is always crafted.

![Tree with iron on the left and a chest, planks and logs on the right](images/craft.png)

The tree reads from the finished item down to its inputs. 存 means physical stock, 换 means exchange, 制 means craft, 余 means leftovers and 缺 indicates a shortage. Left-click a node to pin a recipe or material, right-click to collapse, drag the background to pan and scroll to zoom. Use 自动选路 to clear choices. If the network can buy a chest, pin its recipe to force the plank route.

**Orders add items.** Ordering 64 when you already have ten adds 64. Choose network storage or player inventory. Overflow goes to the network. Queue the full order with 排队等料 or submit only the feasible part with 先做 N. The preview spends nothing. When work starts the server recalculates and reserves the batch. Pausing holds it. Canceling returns unspent EMC, unused materials, crafted parts and containers. Free storage if a job is waiting to deposit. Orders persist across server restarts.

**Restocking targets physical stock.** Change the rule to trigger below 16 and refill to 64. At 15, with no incoming orders, the gap is 49 hoppers, or 245 ingots and 392 planks. Partial batches run as supplies arrive. Incoming hoppers fill the target before normal conversion rules apply. Removing the rule restores the original deposit policy.

<a id="access"></a>
## Decide how much automation can spend

Set an amount and press 设保底 in management. With 10,000 EMC and a reserve of 2,000, automation can spend 8,000 across all ingredients. Manual crafting respects the reserve too. Direct player exchanges can still use the full balance.

![Device-specific exchange permissions](images/devices.png)

- **Devices (设备)** control spending by category. Disabling spending leaves physical stock available. Members can place orders and cancel their own. Managers can control shared rules and the whole queue.
- **JEI** can fill the network crafting grid from learned items even outside the default 512 materialized entries. Use the recipe plus button. The planner considers physical supplies, exact components, alternatives and the combined cost of complete sets. Check 配方填充 if it fails.
- **Slot scanners** can benefit from the shared priority list (优先). The entry limit does not cap knowledge. The AE2 and RS priority display switches default to off and operate separately from extraction via Beyond Dimensions.
- **Create** can use the Beyond Dimensions schematicannon interface. Each line estimates stock and purchasing power separately. The checklist does not reserve the whole build cost.
- **Check the ledger (收支)** for the latest 200 grouped records. High-frequency transfers may share a row. Totals reflect the displayed history window.

![Ledger with two deposits and an automation expense](images/ledger.png)

<a id="logistics"></a>
## Deliver to a remote chest

Craft the station with a Beyond Dimensions network interface above a comparator, a network pump below it and a space-time bar on either side. Place it while connected to the right network. It starts paused, with all six faces closed.

![East face with a source floor and a refill threshold](images/station.png)

**Inventory samples in 0.9.2.** Select a direction. Drag an item from your inventory or hotbar to a filter slot, or click it to find a free slot starting at the selection. On smaller screens, click 背包 to show your inventory. Release outside the grid to cancel. Sampling preserves components and leaves the original stack untouched. Return to settings (返回设置) and save.

![A station taking a named paper sample and an apple from the inventory](images/station-bag.png)

Station faces can now add pages of 27 samples in each direction. Click **+** to extend the list. When prompted, click again to save and change pages. All pages are active together. Existing rules appear on the first page. Split unusually large item data across pages if prompted. When you break a station, large templates stay in the world and the drop carries a reference. Place it in the same save to recover those rules. Verify the binding and enable the station again.

**Adjacent chest.** Choose the face pointing to the chest, output (送出), active transfer (主动搬运) and a hopper sample. Select physical only (仅实物). Leave the network floor at 0, set the trigger to 4 and the target to 8. Save and enable the station. Taking five from a full chest should trigger delivery of five. The screenshot instead shows iron with a floor of 100, a target of 64 and a trigger of 16.

**Remote chest.** Craft 16 pipes with redstone dust in the center, glass above and below, and iron ingots on the left and right. A wrench uses two ingots with a gap between them and a stick directly below that gap.

1. Set the station face to output with pipe access (管道取放), keep the hopper sample, save and enable the station. Link the station and chest. In 0.9.1, right-click the arm touching a device to edit that port. Click the center or an arm between pipes for the line overview. A gray collar marks a closed port.
2. New station connections share the adjacent station face when the builder can manage both the line and the network. Station output means pipe extraction. Station input means pipe insertion. Right-click the chest arm, select items, choose insert (送入), set the hopper trigger to 4 and target to 8, and save. Use the same color at both ends.
3. Supply at least eight hoppers. Once the chest fills, remove five. The network and chest have separate targets. Sending eight from 64 leaves 56, so the network will wait until it drops below 16. Leave the network trigger blank to replenish every deficit.

**Existing lines** keep their previous settings. Click the station arm, choose Share (共享) and confirm to use the station face for direction, filters and redstone across all four resource types. Pipe settings (管道设置) still control color, priority, throughput and cross-network EMC. Switching back to independent mode (改独立) restores the original port rules.

![Pipe source port showing the sample grid and source floor](images/pipe.png)

**Follow insertion whitelists in 0.9.2.** On the destination ports, choose item insertion (送入), open 送入规则 and select 白名单. Drag iron into one machine's list and gold into the other. Choose the same channel color at the source and both machines.

* For a source chest, set 抽取规则 to 跟随送入. A shared station uses its output face instead. Enable pipe access, then switch 手动名单 to 跟随·实物 for physical stock. An independent station port needs both settings to supply items outside its manual station list.
* Save each endpoint. The source now follows the connected whitelists. Changing or removing a destination changes demand automatically. Unfiltered ports, exclusion lists and other colors do not create demand. Manual source floors still apply.
* Choose 跟随+EMC on the station to permit EMC fallback. Physical-only overrides, permissions, the network reserve and the cross-network switch still apply. Active station transfers and third-party pipes continue to use manual samples.

**Send supplies and collect products on one pipe (0.9.3+).** Configure the device ports at each end. Straight pipes, bends, branches and loops carry traffic both ways. If one segment disconnects, transfers can use any remaining loaded path.

1. On the shared station face, enable pipe access and bidirectional mode (双向). Choose physical stock on demand (跟随·实物) for output. Whitelist the products to collect or allow all returns. An empty return whitelist blocks all products.
2. At a Simulation Chamber, install a matching data model. Set the item port to 双向, whitelist prediction matrices for insertion and allow all extraction or list the products. Enable the station and match the channel colors. For power, enable FE output at the station and FE insertion at the machine.
3. Check the chamber for matrices and the network for products. Two moving lights on the same arm indicate recent transfers in both directions.

Bidirectional ports have separate send and receive allowances per tick and per pulse. Both directions share the line limit. A whitelist takes precedence over an unrestricted filter or exclusion list. Extraction wins when an independent port explicitly lists the same item on both whitelists. Open ports avoid immediately extracting their own deliveries. For dedicated production lines, specify the ingredients or products explicitly.

![Using the pipe inventory drawer to set item filters](images/pipe-bag.png)

Use the wrench on a pipe arm to disconnect or on the center face to reconnect. Routes only use loaded chunks. Reconfirm replaced machines or rebound stations. Station lines require relevant network management rights as well as pipe access. Two stations on the same network cannot transfer to each other. Cross-network transfers default to physical stock only.

![Water output on the station resource tab](images/resources.png)

**Add water, FE and oxygen.** Connect a compatible machine. On the station face, open resources (资源), select output and pipe access for each resource and save the face. Use `minecraft:water` for water and `mekanism:oxygen` with Mekanism installed. FE uses one direction per face. A shared port follows the station. Set the machine port to insert on the matching color. The network needs actual supplies of these resources.

**Simulation Chamber out of power?** Check that the station is running. Saving a face leaves a paused station paused. Set the chamber port to FE insertion. Check for other destinations on that color, including network interfaces used only to supply items. You can turn off FE separately on those ports.

Default per-tick pipe source limits are 1,024 items, 16,000 mB, 1,000,000 FE and 16,000 chemical units. Actual transfer depends on endpoints and scheduling limits. A line limit of zero follows eight times the fastest eligible source for that resource, capped at 2.1 billion.

<a id="help"></a>
## Troubleshooting

| Symptom | First check |
| --- | --- |
| Items vanish on deposit | Check ledger income. Set a physical storage rule before depositing more. |
| Learned but missing from search | Clear filters, compare both installed builds and run `/beyondemc why minecraft:iron_ingot`. |
| Manual exchange works but JEI fails | Check device permission, reserve, combined recipe cost, components and free network slots. JEI 19.76.1.484 needs [MezzConfig](https://modrinth.com/mod/mezzconfig/version/sCHar43R). |
| Plan too complex | Lock an intermediate recipe or request a smaller batch. Smelting and milling need machines. |
| Zero flow | Check face, direction, filter, channel, redstone, loaded route and pending returns. Make space at the source for rejected transfers. |

<a id="upgrade"></a>
## Upgrade or remove

Back up the world and configuration. Stop client and server, replace the previous JAR and verify the balance, knowledge and queue on a copy. Version 0.8.1 retains the internal ID and protocol 7 from 0.8.0.

**Before removal**, exchange network EMC into physical items and take them out. Unknown EMC entries may be discarded. Before downgrading or removing, disable restocking, finish or cancel jobs, let returns clear and dismantle stations and pipes. Collect all drops, including compression balls. Keep a complete backup for rollback.
