package com.zhuyuhang.beyondemc.mixin;

import com.zhuyuhang.beyondemc.network.Device;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets="com.wintercogs.beyonddimensions.common.block.entity.BaseNetFurnaceBlockEntity",remap=false)
abstract class FurnaceMixin {
    @WrapMethod(method="workStart",require=1)
    private void beyondemc$scope(Operation<Void> original) {
        try(var scope=Device.FURNACE.enter()) {
            original.call();
        }
    }
}
