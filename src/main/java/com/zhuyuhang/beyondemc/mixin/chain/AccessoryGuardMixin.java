package com.zhuyuhang.beyondemc.mixin.chain;

import com.zhuyuhang.beyondemc.chain.ChainSlots;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import io.wispforest.accessories.api.AccessoriesAPI;
import io.wispforest.accessories.api.slot.SlotReference;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=AccessoriesAPI.class,remap=false)
abstract class AccessoryGuardMixin {
    @Inject(method={"canInsertIntoSlot","canUnequip"},at=@At("HEAD"),cancellable=true)
    private static void beyondemc$protected(ItemStack stack,SlotReference slot,CallbackInfoReturnable<Boolean> cir){
        if(ChainSlots.checking() || slot.entity()==null)return;
        var h=slot.slotContainer();
        if(h!=null && ChainSlots.extra(h.getModifiers())>0 && slot.slot()>=h.getSize()-ChainSlots.extra(h.getModifiers()))
            cir.setReturnValue(false);
    }
}
