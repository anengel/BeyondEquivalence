package com.zhuyuhang.beyondemc.mixin.storage;

import com.zhuyuhang.beyondemc.network.Device;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import appeng.api.stacks.*;
import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="com.wintercogs.beyonddimensions.integration.module.ae2.me.NetStorageCell",remap=false)
abstract class AeCellMixin {
    @Shadow @Final private UnifiedStorage storage;

    @Inject(method="getAvailableStacks",at=@At("RETURN"))
    private void beyondemc$list(KeyCounter out, CallbackInfo ci) {
        ItemMaterializer.offers(storage.getNet(),Device.AE2,(key,n)->{
            var id=AEItemKey.of(key.getReadOnlyStack());
            if(id!=null) out.add(id,n);
        });
    }

    @WrapMethod(method="extract",require=1)
    private long beyondemc$scope(AEKey key, long amount, Actionable action, IActionSource source, Operation<Long> original) {
        try(var scope=Device.AE2.enter()) {
            return original.call(key, amount, action, source);
        }
    }
}
