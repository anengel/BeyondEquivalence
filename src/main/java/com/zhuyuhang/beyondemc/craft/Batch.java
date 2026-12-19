package com.zhuyuhang.beyondemc.craft;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import com.zhuyuhang.beyondemc.network.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import java.util.*;

import com.zhuyuhang.beyondemc.core.MintingGuard;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.PlayerMainInvWrapper;
import static com.zhuyuhang.beyondemc.craft.Plan.*;

/** 预留物料和未结算的 EMC 与任务存放在同一网络存档中。只有完成一步才把对应的预留记作支出。 */
final class Batch {
    final Map<ItemStackKey,Long> held=new LinkedHashMap<>();
    final Map<ItemStackKey,Long> bought=new LinkedHashMap<>(),prices=new HashMap<>();
    final Deque<Step> steps=new ArrayDeque<>();
    long escrow;
    int total,done,inStep;
    boolean cancelled;

    boolean reserve(DimensionsNet net,Plan plan) {
        var storage=net.getUnifiedStorage();
        for(var row:plan.real.entrySet()){
            long n=row.getValue();
            if(storage.getStackByKey(row.getKey()).amount()<n) return false;
            var got=storage.extract(row.getKey(),n,false,false);
            if(got.amount()>0 && got.key() instanceof ItemStackKey actual) add(held,actual,got.amount());
            if(got.amount()!=n || !row.getKey().equals(got.key())) return false;
        }
        if(plan.cost>Math.max(0,NetEmcAccessor.getEmc(net)-NetworkData.of(net).reserve())) return false;
        escrow=NetEmcAccessor.spendEmc(net,plan.cost);
        if(escrow!=plan.cost) return false;
        bought.putAll(plan.buys);
        for(var key:bought.keySet()) prices.put(key,plan.price(key));
        steps.addAll(plan.steps);
        for(var s:steps) total+=s.times();
        ItemMaterializer.scheduleRefresh(net);
        return true;
    }

    void cancel() {
        cancelled=true;
        steps.clear();
        bought.clear();
        prices.clear();
    }

    boolean execute(ServerLevel level,DimensionsNet net,Device device) {
        var s=steps.getFirst();
        var holder=level.getRecipeManager().byKey(s.recipe()).orElse(null);
        if(holder==null || !(holder.value() instanceof CraftingRecipe recipe)) return false;
        var rest=s.validate(level,recipe);
        if(rest==null) return false;
        Map<ItemStackKey,Long> needed=new HashMap<>();
        for(var k:s.slots()) if(!k.isEmpty()) add(needed,k,1);
        long charge=0;
        for(var row:needed.entrySet()) {
            var key=row.getKey();
            long missing=Math.max(0,row.getValue()-held.getOrDefault(key,0L));
            if(missing>bought.getOrDefault(key,0L)) return false;
            charge=Math.addExact(charge,Math.multiplyExact(missing,prices.getOrDefault(key,0L)));
        }
        if(charge>escrow) return false;
        for(var row:needed.entrySet()) {
            long used=take(held,row.getKey(),row.getValue());
            take(bought,row.getKey(),row.getValue()-used);
        }
        escrow-=charge;
        add(held,s.out(),s.per());
        for(var stack:rest) if(!stack.isEmpty()) add(held,new ItemStackKey(stack),stack.getCount());
        done++;
        if(++inStep==s.times()) {steps.removeFirst();inStep=0;}
        if(charge>0) NetworkData.of(net).record(net,device.title,id(s.out()),-charge);
        return true;
    }

    // 只把成品送进指定玩家背包。余料、容器和放不下的成品均按实物回库。
    boolean flush(DimensionsNet net,ItemStackKey target,ServerPlayer player) {
        if(escrow>0) escrow-=NetEmcAccessor.addEmc(net,escrow);
        MintingGuard.enter();
        try {
            for(var it=held.entrySet().iterator();it.hasNext();) {
                var row=it.next();
                var k=row.getKey();
                long n=row.getValue();
                if(player!=null && !cancelled && k.equals(target)) {
                    while(n>0) {
                        var stack=k.copyStackWithCount(Math.min(n,k.getVanillaMaxStackSize()));
                        int before=stack.getCount();
                        stack=ItemHandlerHelper.insertItemStacked(
                                new PlayerMainInvWrapper(player.getInventory()),stack,false);
                        n-=before-stack.getCount();
                        row.setValue(n);
                        if(!stack.isEmpty()) break;
                    }
                }
                if(n>0) n=net.getUnifiedStorage().insert(k,n,false).amount();
                if(n==0) it.remove(); else row.setValue(n);
            }
        } finally {MintingGuard.exit();}
        ItemMaterializer.scheduleRefresh(net);
        return escrow==0 && held.isEmpty();
    }

    static Tag stack(HolderLookup.Provider access,ItemStackKey key) {
        return key.getReadOnlyStack().saveOptional(access);
    }
    static ItemStackKey key(HolderLookup.Provider access,CompoundTag tag) {
        return new ItemStackKey(ItemStack.parseOptional(access,tag));
    }
    private static ListTag amounts(HolderLookup.Provider access,Map<ItemStackKey,Long> values) {
        var result=new ListTag();
        values.forEach((k,n)->{
            var row=new CompoundTag();
            row.put("k",stack(access,k));
            row.putLong("n",n);
            result.add(row);
        });
        return result;
    }
    private static void amounts(HolderLookup.Provider access,ListTag data,Map<ItemStackKey,Long> values) {
        for(var tag:data) {
            var row=(CompoundTag)tag;
            var item=key(access,row.getCompound("k"));
            if(!item.isEmpty()) values.put(item,row.getLong("n"));
        }
    }
    CompoundTag save(HolderLookup.Provider access) {
        var tag=new CompoundTag();
        tag.put("held",amounts(access,held));
        tag.put("buys",amounts(access,bought));
        tag.put("prices",amounts(access,prices));
        tag.putLong("emc",escrow);
        tag.putInt("done",done);
        tag.putInt("total",total);
        tag.putInt("at",inStep);
        tag.putBoolean("cancel",cancelled);
        var list=new ListTag();
        for(var s:steps){
            var t=new CompoundTag();
            t.putString("id",s.recipe().toString());
            t.putInt("times",s.times());
            t.putInt("per",s.per());
            t.put("out",stack(access,s.out()));
            var slots=new ListTag();
            for(var k:s.slots()) slots.add(stack(access,k));
            t.put("grid",slots);
            list.add(t);
        }
        tag.put("steps",list);
        return tag;
    }
    static Batch read(HolderLookup.Provider access,CompoundTag tag) {
        var batch=new Batch();
        amounts(access,tag.getList("held",10),batch.held);
        amounts(access,tag.getList("buys",10),batch.bought);
        amounts(access,tag.getList("prices",10),batch.prices);
        batch.escrow=tag.getLong("emc");
        batch.done=tag.getInt("done");
        batch.total=tag.getInt("total");
        batch.inStep=tag.getInt("at");
        batch.cancelled=tag.getBoolean("cancel");
        for(var entry:tag.getList("steps",10)){
            var t=(CompoundTag)entry;
            var slots=new ArrayList<ItemStackKey>();
            for(var slot:t.getList("grid",10)) slots.add(key(access,(CompoundTag)slot));
            batch.steps.add(new Step(ResourceLocation.parse(t.getString("id")),slots,key(access,t.getCompound("out")),
                    t.getInt("per"),t.getInt("times")));
        }
        return batch;
    }
}
