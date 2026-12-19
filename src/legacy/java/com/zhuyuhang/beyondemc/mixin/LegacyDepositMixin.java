package com.zhuyuhang.beyondemc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.emc.EmcDepositHandler;
import com.zhuyuhang.beyondemc.emc.EmcStackKey;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = UnifiedStorage.class, remap = false)
public abstract class LegacyDepositMixin {
    @WrapMethod(method = "insert", require = 1)
    private KeyAmount beyondemc$insert(IStackKey<?> key, long amount, boolean simulate, Operation<KeyAmount> original) {
        if (!(key instanceof ItemStackKey) || amount <= 0) return original.call(key, amount, simulate);
        var storage = (UnifiedStorage)(Object)this;
        var net = storage.getNet();
        var split = com.zhuyuhang.beyondemc.emc.StockRule.split(storage,(ItemStackKey)key,amount,simulate,
                n -> storage.insert(key,n,simulate));
        if (split != null) return split;
        var quote = EmcDepositHandler.quote(new KeyAmount(key, amount), net);
        if (quote.info() == null) return original.call(key, amount, simulate);

        // BD 0.7 返回转换后的剩余量。先试存，按整件向下取整，返回值始终以原物品计。
        long requested = quote.beforeInsert().amount();
        long remainder = original.call(EmcStackKey.INSTANCE, requested, true).amount();
        long accepted = (requested - remainder) / quote.price();
        if (!simulate && accepted > 0) {
            long left = original.call(EmcStackKey.INSTANCE, accepted * quote.price(), false).amount();
            accepted -= left / quote.price();
            EmcDepositHandler.committed(net, quote, accepted);
        }
        return new KeyAmount(key, amount - accepted);
    }
}
