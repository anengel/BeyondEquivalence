package com.zhuyuhang.beyondemc.mixin.storage;

import com.zhuyuhang.beyondemc.network.Device;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.storage.Actor;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets="com.wintercogs.beyonddimensions.integration.module.rs.storage.BD_RSExternalStorageProvider",remap=false)
abstract class RsProviderMixin {

    @WrapMethod(method="extract",require=1)
    private long beyondemc$scope(ResourceKey key, long amount, Action action, Actor actor, Operation<Long> original) {
        try(var scope=Device.RS.enter()) {
            return original.call(key, amount, action, actor);
        }
    }
}
