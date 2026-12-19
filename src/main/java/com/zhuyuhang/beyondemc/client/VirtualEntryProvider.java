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

    /** 仅在当前视图中缓存数量。收到实物、物化行或知识变化时重建对应项。 */
    public static final class Match {
        final ClientKnowledgeCache.Offer offer;
        long amount;
        Match(ClientKnowledgeCache.Offer offer,long amount) {
            this.offer=offer;
            this.amount=amount;
        }
        boolean refresh(ClientNetStorage view,long emc,boolean onlyAmountUpdate) {
            if (onlyAmountUpdate && !view.hasStack(offer.item())) return false;
            long next=offer.price()>0 ? emc/offer.price() : 0;
            if(next>0) lastInjectedCount++;
            if(amount==next) return false;
            view.setAmountByKey(offer.item(),next);
            amount=next;
            return true;
        }
    }

    public static void inject(ClientNetStorage view, boolean onlyAmountUpdate, boolean full,
                              java.util.Set<moze_intel.projecte.api.ItemInfo> changes, boolean balanceChanged,
                              java.util.Map<moze_intel.projecte.api.ItemInfo,Match> matches) {
        lastInjectedCount = 0;
        var entry = ClientKnowledgeCache.get();
        if (entry == null || !BeyondEmcConfig.showVirtualEntries()) return;

        var accessor = (ClientNetStorageAccessor) (Object) view;
        var real = accessor.beyondemc$getSourceStorage();
        long emc = real.getStackByKey(EmcStackKey.INSTANCE).amount();
        boolean changed = false;
        // 仅筛选或知识变化时匹配名称/标签。余额变化复用此视图的候选集合。
        boolean reset = full || entry.rebuild;
        if (reset) matches.clear();
        var updates = entry.changes(reset,changes);
        for (var row : updates) {
            ItemStackKey key=row.item();
            // 实物和可见物化行占用同一显示位置，变化时重新判断，余额变化不重复查这两张表。
            if (real.getStackByKey(key).amount()>0) {
                matches.remove(row.info());
                continue;
            }
            if (view.getStackByKey(row.materialized()).amount()>0 || !accessor.beyondemc$matchFilter(key)) {
                matches.remove(row.info());
                if (view.hasStack(key)) {
                    view.setAmountByKey(key,0);
                    changed=true;
                }
            } else {
                var match=new Match(row,view.getStackByKey(key).amount());
                matches.put(row.info(),match);
                if (!reset && !balanceChanged) changed |= match.refresh(view,emc,onlyAmountUpdate);
            }
        }
        if (reset || balanceChanged) {
            for(var match:matches.values()) changed |= match.refresh(view,emc,onlyAmountUpdate);
        }
        if (changed) accessor.beyondemc$setCacheIndexes(null);
    }
}
