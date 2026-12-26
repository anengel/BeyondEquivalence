package com.zhuyuhang.beyondemc.chain;

import io.wispforest.accessories.api.*;
import io.wispforest.accessories.api.slot.SlotReference;
import io.wispforest.accessories.utils.AttributeUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Isolated so Curios-only installations never resolve Accessories classes. */
final class AccessorySlots extends ChainSlots {
    private final AccessoriesContainer handler;
    private AccessorySlots(ServerPlayer p,String type,AccessoriesContainer h){
        super(p,type,h.getSize()-extra(h.getModifiers()));
        handler=h;
    }
    static void collect(ServerPlayer p,Map<String,ChainSlots> map){
        AccessoriesCapability.getOptionally(p).ifPresent(cap->cap.getContainers().forEach((id,h)->{
            if(h.getSize()>0)map.put("a/"+id,new AccessorySlots(p,id,h));
        }));
    }
    int size(){return handler.getSize();}
    void resize(int count){
        if(handler.hasModifier(MODIFIER))handler.removeModifier(MODIFIER);
        if(count>0)handler.addTransientModifier(extension(count));
        handler.update();
    }
    ItemStack get(int i){return handler.getAccessories().getItem(i);}
    void set(int i,ItemStack s){handler.getAccessories().setItem(i,s);}
    boolean accepts(ItemStack s){
        return AccessoriesAPI.getStackSlotTypes(player,s).stream().anyMatch(t->t.name().equals(type));
    }
    private SlotReference ref(int i){return SlotReference.of(player,type,i);}
    boolean valid(int i,ItemStack s){return check(()->AccessoriesAPI.canInsertIntoSlot(s,ref(i)));}
    boolean removable(int i){return check(()->AccessoriesAPI.canUnequip(get(i),ref(i)));}
    void clear(int i){
        var stacks=handler.getAccessories();
        ItemStack before=stacks.getPreviousItem(i);
        if(!before.isEmpty()){
            var slot=ref(i);
            AttributeUtils.removeTransientAttributeModifiers(player,AccessoriesAPI.getAttributeModifiers(before,slot));
            AccessoriesAPI.getOrDefaultAccessory(get(i)).onUnequip(get(i),slot);
            stacks.setPreviousItem(i,ItemStack.EMPTY);
        }
        set(i,ItemStack.EMPTY);
    }
    List<Boolean> renders(){return handler.renderOptions();}
    void sync(){handler.markChanged(false);}
}
