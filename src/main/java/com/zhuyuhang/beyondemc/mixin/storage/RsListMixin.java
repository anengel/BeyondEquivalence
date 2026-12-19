package com.zhuyuhang.beyondemc.mixin.storage;

import com.refinedmods.refinedstorage.api.resource.*;
import com.wintercogs.beyonddimensions.integration.module.rs.RSHelper;
import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import com.zhuyuhang.beyondemc.network.Device;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.*;

@Mixin(targets="com.wintercogs.beyonddimensions.integration.module.rs.block.entity.RSNetPathwayBlockEntity",remap=false)
abstract class RsListMixin {
    @Shadow public abstract UnifiedStorage getUnifiedStorageForRsOrNull();

    @Inject(method="rsExternalSnapshotIterator",at=@At("RETURN"),cancellable=true)
    private void beyondemc$list(CallbackInfoReturnable<Iterator<ResourceAmount>> cir) {
        var storage=getUnifiedStorageForRsOrNull();
        if(storage==null) return;
        Map<ResourceKey,Long> extra=new LinkedHashMap<>();
        ItemMaterializer.offers(storage.getNet(),Device.RS,(key,n)->
                RSHelper.fromIStackToRSKey(key).ifPresent(k->extra.put(k,n)));
        if(extra.isEmpty()) return;
        List<ResourceAmount> result=new ArrayList<>();
        cir.getReturnValue().forEachRemaining(stack->{
            Long n=extra.remove(stack.resource());
            result.add(n==null ? stack : new ResourceAmount(stack.resource(),NetEmcAccessor.saturatingAdd(stack.amount(),n)));
        });
        extra.forEach((k,n)->result.add(new ResourceAmount(k,n)));
        cir.setReturnValue(result.iterator());
    }
}
