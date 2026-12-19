package com.zhuyuhang.beyondemc.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.common.item.NetedItem;
import com.wintercogs.beyonddimensions.common.item.NetFeederItem;
import com.wintercogs.beyonddimensions.common.init.BDDataComponents;
import com.wintercogs.beyonddimensions.common.machine.setting.FeederMode;
import com.zhuyuhang.beyondemc.network.Device;
import com.zhuyuhang.beyondemc.network.NetworkData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;

@Mixin(value=NetFeederItem.class,remap=false)
abstract class FeederMixin {
    // 上游已经检查喂食模式和饥饿值。先让现有食物优先，缺货才请求一件。
    @Inject(method="workContent",at=@At(value="INVOKE",target="Lcom/wintercogs/beyonddimensions/api/dimensionnet/DimensionsNet;getUnifiedStorage()Lcom/wintercogs/beyonddimensions/api/dimensionnet/UnifiedStorage;"),cancellable=true,require=1)
    private void beyondemc$feed(ItemStack feeder,Level level,Entity holder,int slot,boolean selected,
                                CallbackInfo ci,@Local FeederMode mode) {
        if (level.isClientSide || !(holder instanceof Player player)) return;
        var net=NetedItem.getNet(feeder);
        if(net==null || !NetworkData.of(net).allows(Device.FEEDER)) return;
        var storage=net.getUnifiedStorage();
        var filters=feeder.getOrDefault(BDDataComponents.ISTACK_SLOTS,List.<KeyAmount>of());
        for(var filter:filters) {
            if (!(filter.key() instanceof ItemStackKey)) continue;
            for(var entry:storage.getFuzzyMatches(filter.key()))
                if(entry.amount()>0 && entry.key() instanceof ItemStackKey food && food.isSame(filter.key())
                        && beyondemc$suitable(food,player,mode)) return;
        }
        for(var filter:filters) {
            if(!(filter.key() instanceof ItemStackKey food) || !beyondemc$suitable(food,player,mode)) continue;
            ItemStack stack;
            try(var scope=Device.FEEDER.enter()) {
                if(storage.extract(food,1,false,false).amount()!=1) continue;
                stack=food.copyStackWithCount(1);
            }
            ci.cancel();
            var rest=EventHooks.onItemUseFinish(player,stack.copy(),0,stack.getItem().finishUsingItem(stack,level,player));
            if(!rest.isEmpty()) {
                var leftover=storage.insert(new ItemStackKey(rest),rest.getCount(),false);
                if(!leftover.isEmpty()) player.drop((ItemStack)leftover.toStack(),false);
            }
            return;
        }
    }

    private static boolean beyondemc$suitable(ItemStackKey key,Player player,FeederMode mode) {
        var food=key.getReadOnlyStack().getFoodProperties(player);
        if(food==null) return false;
        if(mode==FeederMode.SATURATION_KEEP) return food.saturation()>0;
        return food.nutrition()>0 && (mode!=FeederMode.NO_WASTE || player.getFoodData().getFoodLevel()+food.nutrition()<=20);
    }
}
