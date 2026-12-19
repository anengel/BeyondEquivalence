package com.zhuyuhang.beyondemc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.zhuyuhang.beyondemc.core.MintingGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = DimensionsNet.class, remap = false)
public abstract class LegacyMergeMixin {
    // 0.7.30 合并网络使用普通 insert。已有实物应原样转移，不能触发折算或学习。
    @WrapOperation(method = "mergeOtherNet", require = 1, at = @At(value = "INVOKE",
            target = "Lcom/wintercogs/beyonddimensions/api/dimensionnet/UnifiedStorage;insert(Lcom/wintercogs/beyonddimensions/api/storage/key/IStackKey;JZ)Lcom/wintercogs/beyonddimensions/api/storage/key/KeyAmount;"))
    private KeyAmount beyondemc$transferStock(UnifiedStorage storage, IStackKey<?> key, long amount,
                                             boolean simulate, Operation<KeyAmount> original) {
        MintingGuard.enter();
        try {
            return original.call(storage, key, amount, simulate);
        } finally {
            MintingGuard.exit();
        }
    }
}
