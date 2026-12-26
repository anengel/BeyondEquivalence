package com.zhuyuhang.beyondemc.chain;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.saveddata.SavedData;

/** Single canonical inventory in the overworld. Native attachment slots are transient projections. */
public final class ChainData extends SavedData {
    static final String ID="beyondemc_chain";
    static final String TOTEM="totem";
    final Map<UUID,Loadout> sets=new HashMap<>();

    static final class Entry {
        final String slot;
        ItemStack item;
        CompoundTag unresolved;
        String reason="";
        Entry(String slot, ItemStack item){this.slot=slot;this.item=item;}
    }
    static final class Loadout {
        final UUID id;
        final List<Entry> entries=new ArrayList<>();
        final Set<String> hidden=new HashSet<>();
        final Map<String,Entry> display=new HashMap<>();
        int refill; // 0 auto, 1 physical, 2 paused
        String status="";
        boolean warned;
        long retry;
        Loadout(UUID id){this.id=id;}
        Entry totem(){
            for(Entry e:entries) if(e.slot.equals(TOTEM)) return e;
            return null;
        }
        void remove(Entry e){
            entries.remove(e);
            display.remove(e.slot,e);
        }
    }

    static ChainData of(ServerPlayer p){
        return p.server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(ChainData::new,ChainData::read),"beyondemc_chains");
    }
    static UUID id(ItemStack stack){
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        return data.hasUUID(ID) ? data.getUUID(ID) : null;
    }
    Loadout resolve(ItemStack stack){
        if(!stack.is(ChainItem.ITEM.get()) || stack.getCount()!=1)return null;
        UUID key=id(stack);
        if(key!=null)return sets.get(key);
        UUID created=UUID.randomUUID();
        CustomData.update(DataComponents.CUSTOM_DATA,stack,t->t.putUUID(ID,created));
        Loadout set=new Loadout(created);
        sets.put(created,set);
        setDirty();
        return set;
    }
    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider provider){
        ListTag all=new ListTag();
        for(Loadout set:sets.values()){
            CompoundTag t=new CompoundTag();
            t.putUUID("id",set.id);
            t.putInt("refill",set.refill);
            ListTag list=new ListTag();
            for(Entry e:set.entries){
                if(e.item.isEmpty() && e.unresolved==null)continue;
                CompoundTag row=new CompoundTag();
                row.putString("slot",e.slot);
                row.put("item",e.unresolved!=null?e.unresolved.copy():e.item.save(provider));
                row.putBoolean("display",set.display.get(e.slot)==e);
                list.add(row);
            }
            t.put("entries",list);
            ListTag hidden=new ListTag();
            set.hidden.forEach(x->hidden.add(StringTag.valueOf(x)));
            t.put("hidden",hidden);
            all.add(t);
        }
        root.put("sets",all);
        return root;
    }
    static ChainData read(CompoundTag root, HolderLookup.Provider provider){
        ChainData data=new ChainData();
        for(Tag tag:root.getList("sets",Tag.TAG_COMPOUND)){
            CompoundTag t=(CompoundTag)tag;
            Loadout set=new Loadout(t.getUUID("id"));
            set.refill=t.getInt("refill");
            for(Tag row:t.getList("entries",Tag.TAG_COMPOUND)){
                CompoundTag r=(CompoundTag)row;
                CompoundTag raw=r.getCompound("item");
                Entry e=new Entry(r.getString("slot"),ItemStack.parseOptional(provider,raw));
                if(e.item.isEmpty())e.unresolved=raw.copy();
                set.entries.add(e);
                if(r.getBoolean("display"))set.display.put(e.slot,e);
            }
            for(Tag x:t.getList("hidden",Tag.TAG_STRING))set.hidden.add(x.getAsString());
            data.sets.put(set.id,set);
        }
        return data;
    }
}
