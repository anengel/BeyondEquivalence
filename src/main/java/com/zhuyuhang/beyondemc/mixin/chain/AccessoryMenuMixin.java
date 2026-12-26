package com.zhuyuhang.beyondemc.mixin.chain;

import com.zhuyuhang.beyondemc.chain.ChainSlots;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import io.wispforest.accessories.api.AccessoriesContainer;
import io.wispforest.accessories.menu.variants.*;

@Mixin(value={AccessoriesMenu.class, AccessoriesExperimentalMenu.class},remap=false)
abstract class AccessoryMenuMixin {
    @Redirect(method="<init>",at=@At(value="INVOKE",target="Lio/wispforest/accessories/api/AccessoriesContainer;getSize()I"))
    private int beyondemc$native(AccessoriesContainer h){
        return h.getSize()-ChainSlots.extra(h.getModifiers());
    }
}
