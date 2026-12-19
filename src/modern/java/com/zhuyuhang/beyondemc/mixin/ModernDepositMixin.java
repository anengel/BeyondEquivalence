package com.zhuyuhang.beyondemc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.emc.StockRule;
import org.spongepowered.asm.mixin.Mixin;
import java.util.function.Predicate;

@Mixin(value=UnifiedStorage.class,remap=false)
public abstract class ModernDepositMixin {
    @WrapMethod(method="insert(Lcom/wintercogs/beyonddimensions/api/storage/key/IStackKey;JZLjava/util/function/Predicate;)Lcom/wintercogs/beyonddimensions/api/storage/key/KeyAmount;",require=1)
    private KeyAmount beyondemc$keep(IStackKey<?> key,long amount,boolean simulate,
                                    Predicate<IStackKey<?>> admits,Operation<KeyAmount> original) {
        if (key instanceof ItemStackKey item) {
            var split = StockRule.split((UnifiedStorage)(Object)this,item,amount,simulate,
                    n -> original.call(key,n,simulate,admits));
            if (split != null) return split;
        }
        return original.call(key,amount,simulate,admits);
    }
}
