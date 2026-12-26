package com.zhuyuhang.beyondemc.mixin.chain;

import com.zhuyuhang.beyondemc.chain.ChainSlots;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import com.zhuyuhang.beyondemc.chain.ChainRuntime;
import java.util.function.Function;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.common.inventory.DynamicStackHandler;

@Mixin(value=DynamicStackHandler.class,remap=false)
abstract class CurioHandlerMixin {
    @Shadow protected Function<Integer,SlotContext> ctxBuilder;
    @Inject(method="isItemValid",at=@At("HEAD"),cancellable=true)
    private void beyondemc$insert(int i,ItemStack item,CallbackInfoReturnable<Boolean> cir){
        if(!ChainSlots.checking() && ChainRuntime.expanded(ctxBuilder.apply(i)))cir.setReturnValue(false);
    }
    @Inject(method="extractItem",at=@At("HEAD"),cancellable=true)
    private void beyondemc$extract(int i,int amount,boolean simulate,CallbackInfoReturnable<ItemStack> cir){
        if(!ChainSlots.checking() && ChainRuntime.expanded(ctxBuilder.apply(i)))cir.setReturnValue(ItemStack.EMPTY);
    }
}
