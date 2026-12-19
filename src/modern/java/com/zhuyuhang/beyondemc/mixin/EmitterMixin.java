package com.zhuyuhang.beyondemc.mixin;

import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.common.block.entity.NetStockEmitterBlockEntity;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.exchange.CanonicalExchange;
import com.zhuyuhang.beyondemc.materialize.MaterializeQuote;
import com.zhuyuhang.beyondemc.network.EmitterMode;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=NetStockEmitterBlockEntity.class,remap=false)
abstract class EmitterMixin {
    @Inject(method="amount",at=@At("RETURN"),cancellable=true,require=1)
    private void beyondemc$read(CallbackInfoReturnable<Long> cir) {
        var be=(NetStockEmitterBlockEntity)(Object)this;
        int mode=EmitterMode.read(be);
        if(mode==0 || !(be.getMarkSlot().getStackBySlot(0).key() instanceof ItemStackKey key)) return;
        var resolved=CanonicalExchange.resolve(key.getReadOnlyStack());
        long buy=resolved!=null && ItemStack.isSameItemSameComponents(resolved.stack(),key.getReadOnlyStack())
                ? MaterializeQuote.emitterAmount(be.getNet(),resolved.info()) : 0;
        cir.setReturnValue(mode==1?buy:NetEmcAccessor.saturatingAdd(cir.getReturnValue(),buy));
    }
}
