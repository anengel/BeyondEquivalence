package com.zhuyuhang.beyondemc.mixin.chain;

import com.zhuyuhang.beyondemc.chain.ChainSlots;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import com.zhuyuhang.beyondemc.chain.ChainRuntime;
import org.spongepowered.asm.mixin.injection.*;
import net.minecraft.nbt.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.common.inventory.CurioStacksHandler;

@Mixin(value=CurioStacksHandler.class,remap=false)
abstract class CurioSaveMixin {
    @Shadow @Final private ICuriosItemHandler itemHandler;

    @Inject(method="resize",at=@At("HEAD"))
    private void beyondemc$rebase(int size,CallbackInfo ci){
        if(itemHandler==null)return;
        var h=(ICurioStacksHandler)(Object)this;
        ChainRuntime.changing(itemHandler.getWearer(),"c/"+h.getIdentifier(),size-ChainSlots.extra(h.getModifiers()));
    }

    @Inject(method="serializeNBT",at=@At("RETURN"))
    private void beyondemc$save(CallbackInfoReturnable<CompoundTag> cir){
        var h=(ICurioStacksHandler)(Object)this;
        int count=ChainSlots.extra(h.getModifiers());
        if(count==0)return;
        var tag=cir.getReturnValue();
        int base=h.getSlots()-count;
        for(String key:new String[]{"Stacks","Cosmetics","Renders","ActiveStates"}){
            CompoundTag list=tag.getCompound(key);
            list.getList(key.equals("Renders") || key.equals("ActiveStates")?key:"Items",Tag.TAG_COMPOUND).removeIf(e->((CompoundTag)e).getInt("Slot")>=base);
            list.putInt("Size",base);
        }
        tag.getList("CachedModifiers",Tag.TAG_COMPOUND).removeIf(e->((CompoundTag)e).getString("id").equals(ChainSlots.MODIFIER.toString()));
    }
}
