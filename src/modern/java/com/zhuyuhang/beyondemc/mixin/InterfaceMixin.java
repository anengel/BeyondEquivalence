package com.zhuyuhang.beyondemc.mixin;

import com.zhuyuhang.beyondemc.network.Device;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.StackHandler;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets="com.wintercogs.beyonddimensions.common.menu.NetInterfaceAccess",remap=false)
interface InterfaceMixin {
    @WrapMethod(method="transferFromNet",require=1)
    private static boolean beyondemc$scope(DimensionsNet net, StackHandler output, StackHandler filter, int slots, com.wintercogs.beyonddimensions.common.machine.setting.FuzzyMode fuzzy, Operation<Boolean> original) {
        try(var scope=Device.INTERFACE.enter()) {
            return original.call(net, output, filter, slots, fuzzy);
        }
    }
}
