package com.zhuyuhang.beyondemc.client;

import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.common.menu.widget.ClientNetStorage;
import com.zhuyuhang.beyondemc.config.BeyondEmcConfig;
import com.zhuyuhang.beyondemc.emc.EmcStackKey;
import com.zhuyuhang.beyondemc.mixin.ClientNetStorageAccessor;
import org.jetbrains.annotations.Nullable;

/** 只补齐当前搜索结果中缺失的可兑换物品，不改动真实存储镜像。 */
public final class VirtualEntryProvider {
    private static long lastInjectedCount;

    private VirtualEntryProvider() {}

    public static boolean isVirtual(@Nullable ClientNetStorage view, @Nullable IStackKey<?> key) {
        if (view == null || !(key instanceof ItemStackKey)) return false;
        var accessor = (ClientNetStorageAccessor) (Object) view;
        return accessor.beyondemc$getSourceStorage().getStackByKey(key).amount() <= 0;
    }

    public static long lastInjectedCount() {
        return lastInjectedCount;
    }

    public static void inject(ClientNetStorage view, boolean onlyAmountUpdate, boolean full,
                              java.util.Set<moze_intel.projecte.api.ItemInfo> changes) {
        lastInjectedCount = 0;
        var entry = ClientKnowledgeCache.get();
        if (entry == null || !BeyondEmcConfig.showVirtualEntries()) return;

        var accessor = (ClientNetStorageAccessor) (Object) view;
        var real = accessor.beyondemc$getSourceStorage();
        long emc = real.getStackByKey(EmcStackKey.INSTANCE).amount();
        boolean changed = false;
        for (var offer : entry.changes(full,changes)) {
            ItemStackKey key = offer.item();
            // 实物必须以源存储为准，视图里可能仍有上次补入的同名行。
            if (real.getStackByKey(key).amount() > 0) continue;
            // 按住 Shift 时 BD 保留原槽位，但会把没有实物的行暂时写成 0。
            if (onlyAmountUpdate && !view.hasStack(key)) continue;
            long previous = view.getStackByKey(key).amount();

            // 只对本次筛选中已经可见的物化行去重。旧版 *ID 搜索会过滤掉 EmcItemKey。
            long amount = offer.price() > 0 ? emc / offer.price() : 0;
            if (amount > 0 && (view.getStackByKey(offer.materialized()).amount() > 0
                    || !accessor.beyondemc$matchFilter(key))) {
                amount = 0;
            }
            if (amount > 0) lastInjectedCount++;
            if (amount != previous) {
                // 余额不足、物化行刚出现时也要撤回旧的虚拟数量。
                view.setAmountByKey(key, amount);
                changed = true;
            }
        }
        if (changed) accessor.beyondemc$setCacheIndexes(null);
    }
}
