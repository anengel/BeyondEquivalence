package com.zhuyuhang.beyondemc.mixin.chain;

import it.unimi.dsi.fastutil.objects.*;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.emc.EMCMappingHandler;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Filter generated, precomputed and network-synchronized tables before ProjectE exposes them. */
@Mixin(value=EMCMappingHandler.class,remap=false)
abstract class ChainEmcMixin {
    @ModifyVariable(method="updateEmcValues",at=@At("HEAD"),argsOnly=true)
    private static Object2LongMap<ItemInfo> beyondemc$exclude(Object2LongMap<ItemInfo> input){
        if(input==null)return null;
        var key=ResourceLocation.parse("beyondemc:dimension_chain");
        Object2LongMap<ItemInfo> filtered=null;
        for(var info:input.keySet()){
            if(!info.getItem().is(key))continue;
            if(filtered==null)filtered=new Object2LongOpenHashMap<>(input);
            filtered.removeLong(info);
        }
        return filtered==null?input:filtered;
    }
}
