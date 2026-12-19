package com.zhuyuhang.beyondemc.mixin;

import com.wintercogs.beyonddimensions.common.menu.NetStockEmitterMenu;
import com.zhuyuhang.beyondemc.network.EmitterMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=NetStockEmitterMenu.class,remap=false)
abstract class EmitterMenuMixin {
    @Inject(method="<init>(ILnet/minecraft/world/entity/player/Inventory;Lcom/wintercogs/beyonddimensions/api/storage/handler/IStackHandler;Lcom/wintercogs/beyonddimensions/common/block/entity/NetStockEmitterBlockEntity;)V",at=@At("RETURN"),require=1)
    private void beyondemc$bind(CallbackInfo ci) {
        var menu=(NetStockEmitterMenu)(Object)this;
        menu.addWidgetData(new EmitterMode(menu.be));
    }
}
