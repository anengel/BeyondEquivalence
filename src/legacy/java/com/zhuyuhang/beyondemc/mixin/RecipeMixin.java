package com.zhuyuhang.beyondemc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.common.menu.DimensionsCraftMenu;
import com.zhuyuhang.beyondemc.exchange.RecipeGuard;
import com.zhuyuhang.beyondemc.network.Device;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.List;

@Mixin(value=DimensionsCraftMenu.class,remap=false)
abstract class RecipeMixin {

    @WrapMethod(method="transferRecipe(Ljava/util/List;Ljava/util/List;Z)V",require=1)
    private void beyondemc$scope(List<IStackKey<?>> keys,List<Long> counts,boolean compress,
            Operation<Void> original) {
        try(var scope=Device.JEI.enter()) {
            original.call(keys,counts,compress);
        }
    }

    @Inject(method="transferRecipe(Ljava/util/List;Ljava/util/List;Z)V",require=1,cancellable=true,at=@At(value="INVOKE",shift=At.Shift.AFTER,
            target="Lcom/wintercogs/beyonddimensions/common/menu/DimensionsCraftMenu;cleanCraftSlots(Z)V"))
    private void beyondemc$check(List<IStackKey<?>> keys,List<Long> counts,boolean compress,
            CallbackInfo ci) {
        var owner=(DimensionsCraftMenu)(Object)this;
        if(!RecipeGuard.fits(owner.player,owner.storage,keys,counts)) ci.cancel();
    }
}
