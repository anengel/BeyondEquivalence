package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.core.MintingGuard;
import com.zhuyuhang.beyondemc.emc.*;
import com.zhuyuhang.beyondemc.exchange.*;
import com.zhuyuhang.beyondemc.materialize.*;
import com.zhuyuhang.beyondemc.network.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import static com.zhuyuhang.beyondemc.station.Face.Rule;

/** One exact item transfer. A neighbouring handler may accept less than it simulated. */
final class Transfer {
    static int insert(DimensionsNet net,ItemStack s,boolean physical,boolean simulate){
        if(s.isEmpty())return 0;
        var k=new ItemStackKey(s);
        try(var ignored=Device.STATION.enter()){
            if(physical)MintingGuard.enter();
            try{
                int count=s.getCount()-(int)net.getUnifiedStorage().insert(k,s.getCount(),simulate).amount();
                if(!simulate && count>0 && physical)ItemMaterializer.scheduleRefresh(net);
                return count;
            }finally{if(physical)MintingGuard.exit();}
        }
    }
    static int offer(DimensionsNet net,Rule rule,int want,boolean simulate,IItemHandler destination,int slot,StationEntity station){
        return perform(net,rule,want,simulate,station,destination==null?null:
                stack->stack.getCount()-destination.insertItem(slot,stack,false).getCount());
    }
    static int deliver(DimensionsNet net,Rule rule,int want,StationEntity station,java.util.function.ToIntFunction<ItemStack> sink){
        return perform(net,rule,want,false,station,sink);
    }
    private static int perform(DimensionsNet net,Rule rule,int want,boolean simulate,StationEntity station,
                               java.util.function.ToIntFunction<ItemStack> sink){
        var key=new ItemStackKey(rule.item);
        var storage=net.getUnifiedStorage();
        long stock=storage.getStackByKey(key).amount();
        int real=(int)Math.min(want,Math.max(0,stock-rule.keep));
        int buy=0;
        long unit=0;
        if(real<want && rule.buy){
            try(var scope=Device.STATION.enter()){
                var quote=InterfaceWithdrawService.supplementQuote(net,key);
                if(quote!=null){
                    buy=(int)Math.min(want-real,quote.affordable());
                    unit=quote.unitPrice();
                }
            }
        }
        if(simulate || real+buy==0)return real+buy;
        if(real>0){
            var got=storage.extract(key,real,false,false);
            real=(int)got.amount();
        }
        long cost=unit*buy;
        if(cost>0){
            long paid=NetEmcAccessor.spendEmc(net,cost);
            if(paid!=cost){NetEmcAccessor.addEmc(net,paid);buy=0;cost=0;}
        }
        int total=real+buy;
        int sent=total;
        if(sink!=null && total>0){
            sent=Math.clamp(sink.applyAsInt(rule.item.copyWithCount(total)),0,total);
            int refund=Math.min(total-sent,buy);
            long returned=refund>0?NetEmcAccessor.addEmc(net,unit*refund):0;
            // If the network filled during the callback, keep each unrefundable unit
            // as a paid physical item. A dismantled station can drop it safely.
            if(returned<unit*refund){
                long fraction=returned%unit;
                if(fraction>0)NetEmcAccessor.spendEmc(net,fraction);
                refund=(int)(returned/unit);
            }
            int rest=total-sent-refund;
            if(rest>0)station.returnStock(net,rule.item.copyWithCount(rest),true);
            cost=unit*(buy-refund);
        }
        if(cost>0)NetworkData.of(net).record(net,Device.STATION.title,BuiltInRegistries.ITEM.getKey(rule.item.getItem()).toString(),-cost);
        if(total>0)ItemMaterializer.scheduleRefresh(net);
        return sent;
    }
}
