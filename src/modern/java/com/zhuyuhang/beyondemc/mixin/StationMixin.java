package com.zhuyuhang.beyondemc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.common.menu.widget.WorkstationWidget;
import com.zhuyuhang.beyondemc.exchange.RecipeGuard;
import com.zhuyuhang.beyondemc.network.Device;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.List;

@Mixin(value=WorkstationWidget.class,remap=false)
abstract class StationMixin extends com.wintercogs.beyonddimensions.api.menu.widget.MenuWidget {
    @Shadow @Final protected com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler storage;
    protected StationMixin(com.wintercogs.beyonddimensions.common.menu.BDBaseMenu owner) { super(owner); }
    @WrapMethod(method="fillRecipe",require=1)
    private boolean beyondemc$scope(List<IStackKey<?>> keys,List<Long> counts,boolean compress,
            ResourceLocation recipe,Operation<Boolean> original) {
        try(var scope=Device.JEI.enter()) {
            return original.call(keys,counts,compress,recipe);
        }
    }

    @Inject(method="fillRecipe",require=1,cancellable=true,at=@At(value="INVOKE",shift=At.Shift.AFTER,
            target="Lcom/wintercogs/beyonddimensions/common/menu/widget/WorkstationWidget;returnInputs(Z)V"))
    private void beyondemc$check(List<IStackKey<?>> keys,List<Long> counts,boolean compress,
            ResourceLocation recipe, CallbackInfoReturnable<Boolean> ci) {

        if(!RecipeGuard.fits(menu.player,storage,keys,counts)) ci.setReturnValue(false);
    }
}
