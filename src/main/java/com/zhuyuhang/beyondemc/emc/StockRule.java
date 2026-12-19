package com.zhuyuhang.beyondemc.emc;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.core.MintingGuard;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import com.zhuyuhang.beyondemc.network.NetworkData;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.function.LongFunction;

public final class StockRule {
    private static final ThreadLocal<Boolean> SURPLUS = new ThreadLocal<>();
    private StockRule() {}

    // 返回 null 交给原路径。先放实物，未达到目标的部分绝不折算。
    public static KeyAmount split(UnifiedStorage storage, ItemStackKey key, long count,
                                  boolean simulate, LongFunction<KeyAmount> insert) {
        var net = storage.getNet();
        if (net == null || count <= 0 || MintingGuard.isMinting() || SURPLUS.get()!=null) return null;
        long target = NetworkData.of(net).keep(BuiltInRegistries.ITEM.getKey(key.getSource()).toString());
        target=com.zhuyuhang.beyondemc.craft.Workshop.retention(storage.getNet(),key,target);
        if (target == 0) return null;
        if (target > 0 && EmcDepositHandler.quote(new KeyAmount(key,count),net).info()==null) return null;
        long stock = storage.getStackByKey(key).amount();
        long keep = target < 0 ? count : Math.min(count,Math.max(0,target-stock));
        if (keep == 0) return null;
        long left;
        MintingGuard.enter();
        try {
            left = insert.apply(keep).amount();
        } finally {
            MintingGuard.exit();
        }
        if (!simulate && left < keep) ItemMaterializer.scheduleRefresh(net);
        if (left > 0 || count == keep) return new KeyAmount(key,count-keep+left);
        // 一次模拟可能先占用最后一个空槽，不能再把同一槽位分给 EMC。
        if (simulate && stock == 0 && !storage.hasStack(EmcStackKey.INSTANCE)
                && storage.getStorage().size() >= storage.slotMaxSize-1) {
            return new KeyAmount(key,count-keep);
        }
        SURPLUS.set(true);
        try { return insert.apply(count-keep); } finally { SURPLUS.remove(); }
    }
}
