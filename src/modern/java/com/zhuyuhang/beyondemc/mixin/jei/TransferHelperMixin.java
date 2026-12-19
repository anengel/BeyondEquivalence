package com.zhuyuhang.beyondemc.mixin.jei;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.client.recipe.RecipeFillPlan;
import com.zhuyuhang.beyondemc.exchange.EmcAvailabilityInjector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = RecipeFillPlan.Pool.class, remap = false)
public class TransferHelperMixin {
    @ModifyExpressionValue(method = "capture", at = @At(value = "INVOKE",
            target = "Lcom/wintercogs/beyonddimensions/api/storage/handler/impl/AbstractUnorderedStackHandler;getStorage()Ljava/util/List;"), require = 1)
    private static List<KeyAmount> beyondemc$availability(List<KeyAmount> storage) {
        EmcAvailabilityInjector.noteMixinInvoked();
        return EmcAvailabilityInjector.withEmcAvailability(storage);
    }
}
