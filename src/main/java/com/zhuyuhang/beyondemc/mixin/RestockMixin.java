package com.zhuyuhang.beyondemc.mixin;

import com.zhuyuhang.beyondemc.network.Device;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets="com.wintercogs.beyonddimensions.common.item.NetRestockerItem",remap=false)
abstract class RestockMixin {
    @WrapMethod(method="workContent",require=1)
    private void beyondemc$scope(ItemStack stack, net.minecraft.world.level.Level level, net.minecraft.world.entity.Entity holder, int slot, boolean selected, Operation<Void> original) {
        try(var scope=Device.RESTOCK.enter()) {
            original.call(stack, level, holder, slot, selected);
        }
    }
}
