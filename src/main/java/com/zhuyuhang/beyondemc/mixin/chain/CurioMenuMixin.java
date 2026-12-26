package com.zhuyuhang.beyondemc.mixin.chain;

import com.zhuyuhang.beyondemc.chain.ChainSlots;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import com.llamalad7.mixinextras.sugar.Local;
import top.theillusivec4.curios.api.type.inventory.*;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.common.inventory.container.CuriosContainer;

@Mixin(value=CuriosContainer.class,remap=false)
abstract class CurioMenuMixin {
    @Redirect(method="setPage",at=@At(value="INVOKE",target="Ltop/theillusivec4/curios/api/type/capability/ICuriosItemHandler;getVisibleSlots()I"))
    private int beyondemc$pages(ICuriosItemHandler inv){
        int count=inv.getVisibleSlots();
        for(var h:inv.getCurios().values())if(h.isVisible())count-=ChainSlots.extra(h.getModifiers());
        return Math.max(0,count);
    }
    @Redirect(method="setPage",at=@At(value="INVOKE",target="Ltop/theillusivec4/curios/api/type/inventory/IDynamicStackHandler;getSlots()I"))
    private int beyondemc$native(IDynamicStackHandler stacks,@Local ICurioStacksHandler handler){
        return stacks.getSlots()-ChainSlots.extra(handler.getModifiers());
    }
}
