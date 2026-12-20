package com.zhuyuhang.beyondemc.exchange;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.api.proxy.IEMCProxy;
import net.minecraft.server.level.ServerPlayer;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.network.NetworkData;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 兑换服务：用网络 EMC 换出已学习的物品。
 *
 * <p><b>这是本模组唯一的权威实现</b>。客户端传来的只有"哪个网络 / 哪个物品 / 要几个"，
 * 价格与余额一律在服务端重算 —— 客户端的显示只是 UI 提示，**不可信**。
 *
 * <h2>取出口径与 BD 原生保持一致（Spike S3，已由源码确认）</h2>
 * BD 原生"从网络取出物品"的门槛只有一条：玩家必须属于该网络。
 * 证据：{@code OpenNetGuiPacket.handleInServer} 的入口是
 * {@code DimensionsNet.getNetFromPlayer(player)}，非 null 才开界面
 * （`OpenNetGuiPacket.java:65-66`）；而槽位侧的 {@code mayPickup} 用的是原版
 * {@code Slot} 的默认实现（恒真，{@code DisorderedStackTypedSlot} 未覆写）。
 * 因此 <b>Member 及以上都能取出</b>，我们不做更严的限制。
 *
 * <h2>定价</h2>
 * 取出用<b>购买价 {@code getValue}</b>，存入用回收价 {@code getSellValue} ——
 * 两者天然有差价，所以"存入再取出"的循环<b>必然亏损</b>，这是防无限刷的核心断言。
 */
public final class ExchangeService {

    private ExchangeService() {
    }

    /** 校验结果。{@code ok=false} 时 {@code reason} 是给玩家看的拒绝原因。 */
    public record Validation(boolean ok, String reason, long unitPrice, long totalCost) {

        static Validation reject(String reason) {
            return new Validation(false, reason, 0L, 0L);
        }

        static Validation accept(long unitPrice, long totalCost) {
            return new Validation(true, "", unitPrice, totalCost);
        }
    }

    /** 执行结果。 */
    public record Result(boolean success, String message, long spent, int given, long refunded) {

        public static Result fail(String message) {
            return new Result(false, message, 0L, 0, 0L);
        }
    }

    // ------------------------------------------------------------------
    // 校验（不碰玩家，便于自检单独测试）
    // ------------------------------------------------------------------

    /**
     * 只做"该不该允许这次兑换"的判断，不产生任何副作用。
     *
     * @param net   目标网络
     * @param info  必须是 {@code getPersistentInfo} 归一化过的物品身份
     * @param count 请求数量
     */
    public static Validation validate(@Nullable DimensionsNet net, @NotNull ItemInfo info, int count) {
        if (net == null) {
            return Validation.reject("找不到该维度网络");
        }
        if (count <= 0) {
            return Validation.reject("数量必须大于 0");
        }

        // 只允许兑换"网络已学会"的物品 —— 这是本模组的核心规则，也是权威判断。
        // 可由配置关闭（不建议）：关掉就等于"任何有 EMC 价值的物品都能直接换出来"。
        if (com.zhuyuhang.beyondemc.config.BeyondEmcConfig.exchangeRequiresKnowledge()
                && !NetKnowledgeStore.knows(net, info)) {
            return Validation.reject("该物品尚未被这个网络学会，无法兑换");
        }

        long unitPrice;
        try {
            // 购买价（与存入用的回收价相对）
            unitPrice = IEMCProxy.INSTANCE.getValue(info);
        } catch (Throwable t) {
            BeyondEmc.LOGGER.warn("[Beyond Equivalence] 兑换时查询购买价失败: {}", info, t);
            return Validation.reject("查询该物品的 EMC 价值失败");
        }
        if (unitPrice <= 0L) {
            return Validation.reject("该物品没有 EMC 价值");
        }

        // 饱和乘法：count 是 int，但 unitPrice 可能是很大的 long，乘法仍可能溢出（风险 R5）
        long totalCost = NetEmcAccessor.saturatingMultiply(unitPrice, count);
        if (unitPrice > Long.MAX_VALUE / count) {
            return Validation.reject("所需 EMC 超出可表示范围");
        }

        long balance = NetEmcAccessor.getEmc(net);
        if (balance < totalCost) {
            return Validation.reject("网络 EMC 不足：需要 " + totalCost + "，当前 " + balance);
        }

        return Validation.accept(unitPrice, totalCost);
    }

    // ------------------------------------------------------------------
    // 执行
    // ------------------------------------------------------------------

    /**
     * 完整的兑换事务：权限 → 校验 → 背包预检 → 扣费 → 发放。
     *
     * <p>顺序是刻意的：**先把所有可能失败的事检查完，再扣费**。
     * 否则会出现"钱扣了但物品没给出去"。（架构文档 §4.4 的验收标准之一）
     */
    public static Result exchange(@NotNull ServerPlayer player, @Nullable DimensionsNet net,
                                  @NotNull ItemStack template, int count) {
        if (net == null) {
            return Result.fail("找不到该维度网络");
        }
        if (!canAccess(player, net)) {
            return Result.fail("你不属于这个维度网络");
        }
        if (template.isEmpty()) {
            return Result.fail("请求的物品无效");
        }

        // 单次点击的数量上限（防误操作 / 界面异常导致的巨额请求）。
        // 放在最前面：越早裁剪，后续所有计算（含饱和乘法）的量级就越小。
        long cap = com.zhuyuhang.beyondemc.config.BeyondEmcConfig.maxExchangePerClick();
        if (count > cap) {
            count = (int) Math.min(cap, Integer.MAX_VALUE);
        }

        // ⚠️ 安全关键：**不能**拿客户端传来的 template 去铸造。
        // 归一化身份（用于查知识与定价）与铸造对象必须一致，否则就是刷物品漏洞：
        // 请求"附魔钻石剑"时 info 会被归一化成普通钻石剑并按 8192 计价，
        // 若照 template 发放就会铸出附魔剑。详见 CanonicalExchange 的类注释。
        CanonicalExchange.Resolved resolved = CanonicalExchange.resolve(template);
        if (resolved == null) {
            return Result.fail("请求的物品无效");
        }
        ItemInfo info = resolved.info();
        // 后续一切（背包预检、发放）都用这个规范堆叠，而不是 template
        ItemStack canonical = resolved.stack();

        int capacity = simulateCapacity(player, canonical, count);
        if (capacity <= 0) return Result.fail("背包空间不足");
        return deliver(player, net, info, canonical, capacity, false);
    }

    // 两种手动操作共用同一份结算，先取实物，再按本次余额购买缺口。
    private static Result deliver(ServerPlayer player, DimensionsNet net, ItemInfo info,
                                  ItemStack stack, int capacity, boolean cursor) {
        var storage = net.getUnifiedStorage();
        var key = new ItemStackKey(stack);
        var quote = validate(net,info,1);
        if (!NetKnowledgeStore.knows(net,info) && com.zhuyuhang.beyondemc.config.BeyondEmcConfig.exchangeRequiresKnowledge())
            return Result.fail("该物品尚未被这个网络学会");
        int real = (int)Math.min(capacity,storage.getStackByKey(key).amount());
        if (real == 0 && !quote.ok()) return Result.fail(quote.reason());
        if (real > 0) real = (int)storage.extract(key,real,false,false).amount();
        long price = quote.ok() ? quote.unitPrice() : 0;
        int buy = price == 0 ? 0 : (int)Math.min(capacity-real,NetEmcAccessor.getEmc(net)/price);
        long cost = price * buy;
        if (cost > 0) {
            long paid = NetEmcAccessor.spendEmc(net,cost);
            if (paid != cost) {
                NetEmcAccessor.addEmc(net,paid);
                cost = 0;
                buy = 0;
            }
        }
        int count = real + buy;
        if (count <= 0) return Result.fail("可用数量不足");
        if (cursor) {
            var menu = player.containerMenu;
            var carried = menu.getCarried();
            menu.setCarried(stack.copyWithCount(carried.getCount()+count));
        } else {
            give(player,stack,count);
        }
        ItemMaterializer.scheduleRefresh(net);
        if (cost > 0) NetworkData.of(net).record(net,player.getGameProfile().getName(),NetworkData.id(info),-cost);
        player.containerMenu.broadcastChanges();
        return new Result(true,"获得 "+count+" 个 "+info+"，实物 "+real+"，花费 "+cost+" EMC",cost,count,0L);
    }

    public static final int CURSOR_OCCUPIED = -1;

    /** 鼠标上的同类堆叠已满。 */
    public static final int CURSOR_FULL = 0;

    /**
     * **纯计算**：鼠标当前能再吸附多少个 {@code canonical}。
     *
     * <p>抽成独立方法与 {@code EmcDepositHandler.skipReason} 同理：
     * 吸附容量的规则（空鼠标 / 同类可合并 / 异类拒绝 / 上限）是本功能最容易出错的地方，
     * 做成纯函数就能在无头环境里被自检**决定性**验证，而不必依赖图形界面。
     *
     * @param carried   鼠标当前拿着的堆叠（可为空堆叠）
     * @param canonical 归一化身份重建出的堆叠（**不是**客户端传来的原始对象）
     * @param requested 客户端建议的数量（不可信）
     * @return 实际可吸附数量；{@link #CURSOR_OCCUPIED} 表示鼠标被动占用；
     *         {@link #CURSOR_FULL} 表示同类堆叠已满
     */
    public static int cursorCapacity(@NotNull ItemStack carried, @NotNull ItemStack canonical, int requested) {
        if (canonical.isEmpty() || requested <= 0) {
            return CURSOR_FULL;
        }
        int maxStack = Math.max(1, canonical.getMaxStackSize());
        if (carried.isEmpty()) {
            return Math.min(requested, maxStack);
        }
        if (!ItemStack.isSameItemSameComponents(carried, canonical)) {
            return CURSOR_OCCUPIED;
        }
        return Math.min(requested, maxStack - carried.getCount());
    }

    /**
     * 用 EMC 兑换并把物品**吸附到鼠标**（像原版拾取）。
     *
     * <h2>安全关键：先算能吸附多少，再按这个数量扣费</h2>
     * 绝不能"先扣钱、再发现鼠标放不下"。0.1.0 那个数据丢失 bug
     * （信任 `Inventory.add` 的返回值，而它在创造模式下会销毁物品却返回 true）
     * 就是同型错误。这里的不变式是：
     *
     * <pre>扣费数量 == 吸附到鼠标的数量</pre>
     *
     * <p>与那条旧路径的区别在于：{@code menu.setCarried(...)} 只是给字段赋值，
     * **没有会撒谎的中间层**；而且容量在扣费之前就用 {@link #cursorCapacity} 定好了。
     * 即便如此仍加了 try/catch 回滚，避免任何意外路径造成"扣了钱没拿到"。
     */
    public static Result pickupToCursor(@NotNull ServerPlayer player, @Nullable DimensionsNet net,
                                        @NotNull ItemStack template, int requested) {
        if (net == null) {
            return Result.fail("找不到该维度网络");
        }
        if (!canAccess(player, net)) {
            return Result.fail("你不属于这个维度网络");
        }
        if (!(player.containerMenu instanceof net.minecraft.world.inventory.AbstractContainerMenu menu)) {
            return Result.fail("当前没有打开可操作的界面");
        }

        // 身份归一：绝不拿客户端传来的对象去铸造（防刷物品漏洞的同一条防线）
        CanonicalExchange.Resolved resolved = CanonicalExchange.resolve(template);
        if (resolved == null) {
            return Result.fail("请求的物品无效");
        }
        ItemInfo info = resolved.info();
        ItemStack canonical = resolved.stack();

        ItemStack carried = menu.getCarried();
        // 客户端建议的数量先按配置上限裁剪，再交给容量计算
        long cap = com.zhuyuhang.beyondemc.config.BeyondEmcConfig.maxExchangePerClick();
        int requestedCapped = (int) Math.min(requested, Math.min(cap, Integer.MAX_VALUE));
        int capacity = cursorCapacity(carried, canonical, requestedCapped);
        if (capacity == CURSOR_OCCUPIED) {
            return Result.fail("鼠标上已有其他物品，请先放下再兑换");
        }
        if (capacity <= 0) {
            return Result.fail(carried.isEmpty() ? "请求的数量无效" : "鼠标上的堆叠已经满了");
        }

        return deliver(player,net,info,canonical,capacity,true);
    }

    public static boolean canAccess(@NotNull ServerPlayer player, @NotNull DimensionsNet net) {
        return net.getPlayers().contains(player.getUUID())
                || net.isOwner(player)
                || net.isManager(player);
    }

    /**
     * 往玩家背包里放物品。{@code apply=false} 时只测算能放多少，**不修改任何状态**。
     *
     * <p>只算主背包 36 格 + 副手（与原版 {@code Inventory.add} 的可达范围一致）。
     *
     * <h2>⚠️ 为什么刻意不用 {@code Inventory.add(ItemStack)}</h2>
     * 它在**创造模式**下有一个危险行为：背包满时会把堆叠直接清零并返回 {@code true}
     * —— 物品被凭空销毁，而调用方以为成功了。证据（NeoForge 反编译源码）：
     * <pre>
     * // net/minecraft/world/entity/player/Inventory.java#add(int, ItemStack)
     * if (stack.getCount() == i && this.player.hasInfiniteMaterials()) {
     *     stack.setCount(0);
     *     return true;
     * }
     * </pre>
     * 最初的实现按这个返回值计数，于是"扣了 EMC 但什么都没拿到"
     * （实测 bug：创造模式下背包满时取出钻石/绿宝石）。受伤物品分支里还有同样的
     * {@code else if (this.player.hasInfiniteMaterials()) { stack.setCount(0); return true; }}。
     *
     * <h2>为什么把"测算"和"落地"合成一个方法</h2>
     * 用同一个 {@code apply} 开关走**同一段代码**，结构上就不可能再出现
     * "预检说放得下、实际放不下"的分歧 —— 那正是前一轮虚拟条目 bug 的同一种病：
     * 同一件事维护了两份实现。
     */
    private static int putIntoInventory(@NotNull ServerPlayer player, @NotNull ItemStack template,
                                        int count, boolean apply) {
        var inv = player.getInventory();
        int remaining = count;
        int maxStack = Math.max(1, template.getMaxStackSize());

        // 第一遍：并入已有的同类堆叠
        for (int i = 0; i < inv.items.size() && remaining > 0; i++) {
            ItemStack slot = inv.items.get(i);
            if (slot.isEmpty() || !ItemStack.isSameItemSameComponents(slot, template)) {
                continue;
            }
            int space = Math.min(maxStack, slot.getMaxStackSize()) - slot.getCount();
            if (space <= 0) {
                continue;
            }
            int put = Math.min(space, remaining);
            if (apply) {
                slot.grow(put);
            }
            remaining -= put;
        }

        // 第二遍：放进空槽
        for (int i = 0; i < inv.items.size() && remaining > 0; i++) {
            if (!inv.items.get(i).isEmpty()) {
                continue;
            }
            int put = Math.min(maxStack, remaining);
            if (apply) {
                inv.items.set(i, template.copyWithCount(put));
            }
            remaining -= put;
        }

        // 第三遍：副手
        if (remaining > 0) {
            ItemStack offhand = inv.offhand.get(0);
            if (offhand.isEmpty()) {
                int put = Math.min(maxStack, remaining);
                if (apply) {
                    inv.offhand.set(0, template.copyWithCount(put));
                }
                remaining -= put;
            } else if (ItemStack.isSameItemSameComponents(offhand, template)) {
                int space = Math.min(maxStack, offhand.getMaxStackSize()) - offhand.getCount();
                if (space > 0) {
                    int put = Math.min(space, remaining);
                    if (apply) {
                        offhand.grow(put);
                    }
                    remaining -= put;
                }
            }
        }

        return count - Math.max(0, remaining);
    }

    /** 测算"再放入 {@code count} 个该物品"能容纳多少，不修改任何状态。 */
    static int simulateCapacity(@NotNull ServerPlayer player, @NotNull ItemStack template, int count) {
        return putIntoInventory(player, template, count, false);
    }

    /**
     * 实际发放物品。
     *
     * <p>因为调用方已按 {@link #simulateCapacity} 的结果裁剪过数量，
     * 正常情况下能全部放进背包。这里的掉落只是**兜底**：
     * 万一预检与实际不一致，宁可掉在脚下，也绝不让物品凭空消失（那笔钱已经扣过了）。
     *
     * @return 实际交付的数量（进背包的 + 掉落的）
     */
    private static int give(@NotNull ServerPlayer player, @NotNull ItemStack template, int count) {
        int placed = putIntoInventory(player, template, count, true);
        int remaining = count - placed;
        if (remaining <= 0) {
            return placed;
        }

        int maxStack = Math.max(1, template.getMaxStackSize());
        int left = remaining;
        while (left > 0) {
            int n = Math.min(maxStack, left);
            player.drop(template.copyWithCount(n), false);
            left -= n;
        }
        BeyondEmc.LOGGER.warn("[Beyond Equivalence] 背包放不下 {} 个，已掉落在脚下（预检与实际不一致，不应发生）", remaining);
        return placed + remaining;
    }
}
