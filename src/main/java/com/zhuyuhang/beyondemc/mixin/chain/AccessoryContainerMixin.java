package com.zhuyuhang.beyondemc.mixin.chain;

import com.zhuyuhang.beyondemc.chain.ChainSlots;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.wispforest.accessories.api.AccessoriesContainer;
import io.wispforest.accessories.api.slot.ExtraSlotTypeProperties;
import io.wispforest.accessories.impl.AccessoriesContainerImpl;
import net.minecraft.nbt.*;

@Mixin(value=AccessoriesContainerImpl.class,remap=false)
abstract class AccessoryContainerMixin {
    // Aether unique slots reject ordinary resize modifiers. Add only the necklace tail.
    @ModifyExpressionValue(method="update",at=@At(value="INVOKE",target="Ljava/lang/Math;round(D)J"))
    private long beyondemc$unique(long size){
        var h=(AccessoriesContainer)(Object)this;
        int count=ChainSlots.extra(h.getModifiers());
        if(!ExtraSlotTypeProperties.getProperty(h.getSlotName(),false).allowResizing())size+=count;
        com.zhuyuhang.beyondemc.chain.ChainRuntime.changing(h.capability().entity(),"a/"+h.getSlotName(),(int)size-count);
        return size;
    }
    @ModifyExpressionValue(method="write*",at=@At(value="INVOKE",target="Lio/wispforest/accessories/impl/ExpandedSimpleContainer;createTag(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/ListTag;"))
    private ListTag beyondemc$save(ListTag items,@Local(argsOnly=true) boolean sync){
        if(!sync){
            var h=(AccessoriesContainer)(Object)this;
            int base=h.getSize()-ChainSlots.extra(h.getModifiers());
            items.removeIf(t->((CompoundTag)t).getInt("Slot")>=base);
        }
        return items;
    }
}
