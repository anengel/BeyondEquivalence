package com.zhuyuhang.beyondemc.emc;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.config.BeyondEmcConfig;
import com.zhuyuhang.beyondemc.config.EmcItemFilter;
import com.zhuyuhang.beyondemc.core.EmcAvailability;
import com.zhuyuhang.beyondemc.core.LoadingGuard;
import com.zhuyuhang.beyondemc.core.MintingGuard;
import com.zhuyuhang.beyondemc.exchange.KnowledgeSyncNotifier;
import com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.api.proxy.IEMCProxy;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.atomic.AtomicLong;

/** 两代存储 API 共用定价策略，只有实际入库后才能学习、计数和刷新。 */
public final class EmcDepositHandler {
    public record Quote(KeyAmount beforeInsert, ItemInfo info, long price) {}

    private static final AtomicLong CONVERTED_ITEMS = new AtomicLong();

    private static final AtomicLong CONVERTED_EMC = new AtomicLong();

    private static final int LOG_FIRST_N = 3;

    private static final AtomicLong LOGGED = new AtomicLong();

    public static Quote quote(
            @NotNull KeyAmount tryInsert,
            @org.jetbrains.annotations.Nullable DimensionsNet net) {

        // ---- 1. 网络为空（UnifiedStorage.getEmpty() 的壳）→ 原样放行 ----
        if (net == null) {
            return pass(tryInsert);
        }

        // ---- 2. 空堆叠 ----
        if (tryInsert.isEmpty()) {
            return pass(tryInsert);
        }

        // ---- 3. 总开关 ----
        if (!BeyondEmcConfig.enableEmcDeposit()) {
            return pass(tryInsert);
        }

        // ---- 4. 读档中不折算（否则每次读档都会不可逆地重写存档，风险 R1）----
        if (LoadingGuard.isLoading()) {
            return pass(tryInsert);
        }

        // ---- 4b. 铸造中不折算 ----
        // 网络接口兑换的实现是"先把物品写进存储、再让原生抽取取走"（见 InterfaceWithdrawService）。
        // 若这里不拦，那件物品会被当场按回收价折算回 EMC，
        // 而兑换已经按购买价扣过费 → 兑换自我抵消。
        if (MintingGuard.isMinting()) {
            return pass(tryInsert);
        }

        // ---- 5. 只处理物品，其它资源（流体/能量/EMC 自身）原样放行 ----
        if (!(tryInsert.key() instanceof ItemStackKey itemKey)) {
            return pass(tryInsert);
        }

        // IStackKey 契约：getReadOnlyStack() 返回的堆叠数量恒为 1，数量在 KeyAmount 里
        ItemStack stack = itemKey.getReadOnlyStack();
        if (stack.isEmpty()) {
            return pass(tryInsert);
        }

        // ---- 6/7. 策略判断：物品筛选 + 组件策略 ----
        // 抽成独立方法，既能在无头环境里被自检决定性验证，也便于日志带上原因
        String skip = skipReason(stack);
        if (skip != null) {
            return pass(tryInsert);
        }
        ItemInfo info = ItemInfo.fromStack(stack);

        // ---- 8. EMC 表未就绪不折算 ----
        // 阶段 1 实测：EMC 表要等有玩家登录或 /reload 才由 ProjectE 算出。
        // 未就绪时 getSellValue 本来就会返回 0，这里显式判一次是为了语义清晰、并省一次查表。
        if (!EmcAvailability.isReady()) {
            return pass(tryInsert);
        }

        // ---- 9. 定价：用【回收价】(getSellValue)，与 ProjectE 转换桌烧物品/凝聚器完全一致 ----
        // （证据：SlotConsume.java:29、CondenserBlockEntity.java:150 等 5 处）
        // 若误用 getValue（购买价），在 covalenceLoss < 1 的服务器上会形成无风险套利。
        long sell;
        try {
            sell = IEMCProxy.INSTANCE.getSellValue(info);
        } catch (Throwable t) {
            BeyondEmc.LOGGER.warn("[Beyond Equivalence] 查询回收价失败，本次按原样入库: {}", info, t);
            return pass(tryInsert);
        }
        if (sell <= 0L) {
            return pass(tryInsert);
        }

        // ---- 10. 换算（饱和乘法，风险 R5）----
        long emc = NetEmcAccessor.saturatingMultiply(sell, tryInsert.amount());
        if (emc <= 0L) {
            return pass(tryInsert);
        }

        return new Quote(new KeyAmount(EmcStackKey.INSTANCE, emc), info, sell);
    }

    public static void committed(DimensionsNet net, Quote quote, long count) {
        if (count <= 0 || quote.info() == null) return;
        ItemInfo info = quote.info();
        long sell = quote.price();
        long emc = NetEmcAccessor.saturatingMultiply(sell, count);
        com.zhuyuhang.beyondemc.network.NetworkData.of(net).record(net, com.zhuyuhang.beyondemc.network.Device.current()==com.zhuyuhang.beyondemc.network.Device.STATION ? "维度物流站" : "存入", com.zhuyuhang.beyondemc.network.NetworkData.id(info), emc);
        try {
            ItemInfo persistent = IEMCProxy.INSTANCE.getPersistentInfo(info);
            if (NetKnowledgeStore.learn(net, persistent)) {
                BeyondEmc.LOGGER.debug("[Beyond Equivalence] 网络 {} 学会新物品: {}", net.getId(), persistent);
                // 增量推给正在看这个网络的玩家：这样"存入新物品后不用关界面重开就能直接取出"
                // （只在新学会时为 true，重复存入不会重复发）
                KnowledgeSyncNotifier.notifyLearned(net, persistent);
            }
        } catch (Throwable t) {
            BeyondEmc.LOGGER.warn("[Beyond Equivalence] 记入学习集合失败（折算仍继续）: {}", info, t);
        }

        CONVERTED_ITEMS.addAndGet(count);
        CONVERTED_EMC.addAndGet(emc);
        if (LOGGED.getAndIncrement() < LOG_FIRST_N) {
            BeyondEmc.LOGGER.info("[Beyond Equivalence] 折算：{} ×{} → {} EMC（回收单价 {}）",
                    info, count, emc, sell);
        }

        ItemMaterializer.scheduleRefresh(net);
    }

    /**
     * 只做**策略判断**（不查价格）：返回 {@code null} 表示"允许继续走价格流程"，
     * 否则返回人类可读的跳过原因。
     *
     * <p>抽成独立方法的两个理由：
     * <ol>
     *   <li><b>可测</b>：在无头环境里 EMC 表永远为空，价格那一步走不到，
     *       光看"钩子原样返回"无法区分是被哪一道门挡的。有了这个方法，
     *       "组件物品不折算""黑名单不折算"就能被自检**决定性**验证；</li>
     *   <li><b>可观测</b>：日志/命令里可以直接带上原因，而不是只有一个布尔结果。</li>
     * </ol>
     */
    public static @org.jetbrains.annotations.Nullable String skipReason(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "空堆叠";
        }
        if (!EmcItemFilter.allows(stack)) {
            return "被配置的黑名单/白名单排除";
        }
        ItemInfo info = ItemInfo.fromStack(stack);
        if (!BeyondEmcConfig.convertComponentItems() && info.hasModifiedComponents()) {
            return "带非默认数据组件（附魔/耐久/自定义名/容器内容物等），且 convertComponentItems=false";
        }
        return null;
    }

    private static Quote pass(KeyAmount input) {
        return new Quote(input, null, 0);
    }

    /** 累计折算过的物品数量（诊断用）。 */
    public static long convertedItemCount() {
        return CONVERTED_ITEMS.get();
    }

    /** 累计折算出的 EMC 总量（诊断用）。 */
    public static long convertedEmcTotal() {
        return CONVERTED_EMC.get();
    }
}
