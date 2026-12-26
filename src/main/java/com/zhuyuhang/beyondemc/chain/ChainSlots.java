package com.zhuyuhang.beyondemc.chain;

import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import top.theillusivec4.curios.common.network.server.sync.SPacketSyncModifiers;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;

/** Only the tail of each native handler belongs to the necklace. Never repurpose an ordinary slot. */
public abstract class ChainSlots {
    public static final ResourceLocation MODIFIER=ResourceLocation.fromNamespaceAndPath("beyondemc","chain_slots");
    private static final ThreadLocal<Boolean> CHECK=new ThreadLocal<>();
    public static boolean checking(){return CHECK.get()!=null;}
    static boolean check(BooleanSupplier test){
        if(checking())return test.getAsBoolean();
        CHECK.set(true);
        try{return test.getAsBoolean();}finally{CHECK.remove();}
    }
    public static int extra(Map<ResourceLocation,AttributeModifier> mods){
        var m=mods.get(MODIFIER);
        return m==null ? 0 : (int)m.amount();
    }
    static AttributeModifier extension(int count){
        return new AttributeModifier(MODIFIER,count,AttributeModifier.Operation.ADD_VALUE);
    }
    final ServerPlayer player;
    final String type;
    int base;
    ChainSlots(ServerPlayer p,String type,int base){this.player=p;this.type=type;this.base=base;}
    abstract int size();
    abstract void resize(int count);
    abstract ItemStack get(int index);
    abstract void set(int index,ItemStack stack);
    abstract boolean accepts(ItemStack stack);
    abstract boolean valid(int index,ItemStack stack);
    abstract boolean removable(int index);
    abstract void clear(int index);
    abstract List<Boolean> renders();
    abstract void sync();
    static Map<String,ChainSlots> all(ServerPlayer p){
        Map<String,ChainSlots> map=new TreeMap<>();
        CuriosApi.getCuriosInventory(p).ifPresent(inv->inv.getCurios().forEach((id,h)->{
            if(h.getSlots()>0)map.put("c/"+id,new Curio(p,id,h));
        }));
        if(ModList.get().isLoaded("accessories"))AccessorySlots.collect(p,map);
        return map;
    }
    static final class Curio extends ChainSlots {
        final ICurioStacksHandler handler;
        Curio(ServerPlayer p,String type,ICurioStacksHandler h){
            super(p,type,h.getSlots()-extra(h.getModifiers()));
            handler=h;
        }
        int size(){return handler.getSlots();}
        void resize(int count){
            if(extra(handler.getModifiers())!=0)handler.removeModifier(MODIFIER);
            if(count>0)handler.addTransientModifier(extension(count));
            int end=handler.getSlots();
            // Curios ordinarily sends stack deltas before the resize at the end of
            // its tick. Announce the new bounds first so clients can apply the deltas.
            if(count>0){
                var flags=handler.getRenders();
                for(int i=base;i<end;i++)flags.set(i,false);
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                        new SPacketSyncModifiers(player.getId(),Set.of(handler)));
            }
        }
        ItemStack get(int i){return handler.getStacks().getStackInSlot(i);}
        void set(int i,ItemStack s){handler.getStacks().setStackInSlot(i,s);}
        boolean accepts(ItemStack s){return CuriosApi.getItemStackSlots(s,player).containsKey(type);}
        boolean valid(int i,ItemStack s){return check(()->handler.getStacks().isItemValid(i,s));}
        boolean removable(int i){return check(()->!handler.getStacks().extractItem(i,1,true).isEmpty());}
        void clear(int i){
            if(!handler.getStacks().getPreviousStackInSlot(i).isEmpty()){
                handler.getActiveStates().set(i,false);
                handler.updateActiveState(i);
                handler.getStacks().setPreviousStackInSlot(i,ItemStack.EMPTY);
            }
            set(i,ItemStack.EMPTY);
            handler.getActiveStates().set(i,true);
        }
        List<Boolean> renders(){return handler.getRenders();}
        void sync(){
            CuriosApi.getCuriosInventory(player).ifPresent(inv->inv.getUpdatingInventories().add(handler));
        }
    }
}
