package com.zhuyuhang.beyondemc.exchange;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.materialize.MaterializeQuote;
import com.zhuyuhang.beyondemc.network.NetworkData;
import net.minecraft.world.entity.player.Player;
import java.util.*;

/** 原工作台清退后、第一次取料之前，按此时的背包、真实库存与保底重新核算整个请求。 */
public final class RecipeGuard {
    private RecipeGuard() {}
    public static boolean fits(Player player, Object source,List<IStackKey<?>> keys,List<Long> counts) {
        if (!(source instanceof UnifiedStorage store) || store.getNet()==null) return true;
        if(keys.size()!=counts.size() || keys.size()>4096) return false;
        Map<ItemStackKey,Long> stock=new HashMap<>();
        for(var stack:player.getInventory().items) RecipeBudget.add(stock,stack);
        Map<ItemStackKey,Long> physical=new HashMap<>();
        var net=store.getNet();
        long left=Math.max(0,NetEmcAccessor.getEmc(net)-NetworkData.of(net).reserve());
        for(int i=0;i<keys.size();i++) {
            if(!(keys.get(i) instanceof ItemStackKey key) || key.isEmpty() || counts.get(i)<=0) continue;
            long held=stock.computeIfAbsent(key,k->0L);
            long use=Math.min(held,counts.get(i));
            stock.put(key,held-use);
            long need=counts.get(i)-use;
            if(need==0) continue;
            long real=physical.computeIfAbsent(key,k->store.getStackByKey(k).amount());
            long take=Math.min(real,need);
            physical.put(key,real-take);
            long missing=need-take;
            if(missing==0) continue;
            var resolved=CanonicalExchange.resolve(key.getReadOnlyStack());
            if(resolved==null || !key.equals(new ItemStackKey(resolved.stack()))) return false;
            var policy=MaterializeQuote.policy(net,resolved.info());
            if(policy==null || missing>left/policy.unitPrice()
                    || MaterializeQuote.externalDeliverable(net,resolved.info(),missing)<missing) return false;
            long cost=missing*policy.unitPrice();
            if(take==0 && store.isFullSlotsSize() && cost<left+NetworkData.of(net).reserve()) return false;
            left-=cost;
        }
        return true;
    }
}
