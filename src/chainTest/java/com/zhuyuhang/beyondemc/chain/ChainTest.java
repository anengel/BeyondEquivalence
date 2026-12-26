package com.zhuyuhang.beyondemc.chain;

import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.chain.ChainData.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import top.theillusivec4.curios.api.CuriosApi;
import java.util.*;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.core.EmcAvailability;
import com.zhuyuhang.beyondemc.core.MintingGuard;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore;
import com.zhuyuhang.beyondemc.network.*;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.emc.EMCMappingHandler;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

@EventBusSubscriber(modid="beyondemc")
public class ChainTest {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    @SubscribeEvent public static void start(ServerStartedEvent ev){
        var server=ev.getServer();
        try{
            var p=FakePlayerFactory.getMinecraft(server.overworld());
            var data=ChainData.of(p);
            var slots=ChainSlots.all(p);
            BeyondEmc.LOGGER.info("CHAIN slots {}",slots.keySet());
            var h=CuriosApi.getCuriosInventory(p).orElseThrow().getCurios().get("necklace");
            var neck=h;
            h=CuriosApi.getCuriosInventory(p).orElseThrow().getCurios().get("ring");
            int base=h.getSlots();
            var chain=ChainItem.ITEM.get().getDefaultInstance();
            check(neck.getStacks().isItemValid(0,chain),"necklace");
            neck.getStacks().setStackInSlot(0,chain);
            var set=data.resolve(chain);
            check(CuriosApi.getCurio(chain).isPresent(),"curio capability");
            check(!neck.getStacks().isItemValid(0,ChainItem.ITEM.get().getDefaultInstance()),"second necklace");
            for(var s:data.sets.values())if(s.entries.size()==500)BeyondEmc.LOGGER.info("CHAIN RESTORED {}",s.id);
            var baseline=new top.theillusivec4.curios.common.inventory.container.CuriosContainer(1,p.getInventory());
            for(int count:new int[]{50,200,500}){
                set.entries.clear();
                for(int i=0;i<count;i++)set.entries.add(new Entry("c/ring",Items.GOLD_NUGGET.getDefaultInstance()));
                long begin=System.nanoTime();
                int steps=(count+ChainRuntime.BATCH-1)/ChainRuntime.BATCH;
                for(int i=0;i<steps;i++)ChainRuntime.step(p);
                var live=ChainRuntime.ACTIVE.get(p);
                long duration=System.nanoTime()-begin;
                check(live.live.size()==count,"activation "+live.live.size()+" / "+count+" "+set.entries.getFirst().reason);
                var expanded=new top.theillusivec4.curios.common.inventory.container.CuriosContainer(1,p.getInventory());
                check(baseline.totalPages==expanded.totalPages && baseline.slots.size()==expanded.slots.size(),"native menu");
                check(h.getStacks().extractItem(base,1,true).isEmpty(),"external extraction");
                check(h.serializeNBT().getCompound("Stacks").getList("Items",10).size()==0,"double save");
                long[] times=new long[120];
                for(int i=-20;i<times.length;i++){
                    long t=System.nanoTime();
                    ChainRuntime.step(p);
                    NeoForge.EVENT_BUS.post(new EntityTickEvent.Post(p));
                    live.capture();
                    if(i>=0)times[i]=System.nanoTime()-t;
                }
                Arrays.sort(times);
                BeyondEmc.LOGGER.info("CHAIN PERF {} activation {} steps {} us, steady median {} us p95 {} us",count,steps,duration/1000,times[60]/1000,times[114]/1000);
                check(set.entries.size()==count,"steady");
                if(count==50){
                    var modifier=new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                            ResourceLocation.parse("beyondemc:fixture"),2,net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE);
                    h.addTransientModifier(modifier);
                    h.getSlots();
                    for(int i=0;i<steps;i++)ChainRuntime.step(p);
                    check(live.live.size()==count && h.getStacks().getStackInSlot(base).isEmpty(),"native grow");
                    h.removeModifier(modifier.id());
                    h.getSlots();
                    for(int i=0;i<steps;i++)ChainRuntime.step(p);
                    check(live.live.size()==count && !h.getStacks().getStackInSlot(base).isEmpty(),"native shrink");
                }
                ChainRuntime.detach(p);
                check(h.getSlots()==base,"restore size");
                check(set.entries.size()==count,"detach");
            }
            var other=ChainItem.ITEM.get().getDefaultInstance();
            neck.getStacks().setStackInSlot(0,other);
            var test=data.resolve(other);
            var ring=BuiltInRegistries.ITEM.get(ResourceLocation.parse("aether:iron_ring")).getDefaultInstance();
            if(!ring.isEmpty()){
                var type=slots.entrySet().stream().filter(x->x.getKey().startsWith("a/") && x.getValue().accepts(ring)).map(Map.Entry::getKey).findFirst().orElseThrow();
                test.entries.add(new Entry(type,ring));
                BeyondEmc.LOGGER.info("CHAIN AETHER {}",type);
            }
            test.entries.add(new Entry(ChainData.TOTEM,Items.TOTEM_OF_UNDYING.getDefaultInstance()));
            ChainRuntime.step(p);
            if(!ring.isEmpty())check(ChainRuntime.ACTIVE.get(p).live.size()==1,"ring: "+test.entries.getFirst().reason);
            p.setHealth(0);
            check(NeoForge.EVENT_BUS.post(new LivingDeathEvent(p,p.damageSources().generic())).isCanceled(),"totem");
            check(test.totem()==null && p.getHealth()==1,"single use");
            test.entries.add(new Entry(ChainData.TOTEM,Items.TOTEM_OF_UNDYING.getDefaultInstance()));
            p.setHealth(0);
            check(!NeoForge.EVENT_BUS.post(new LivingDeathEvent(p,p.damageSources().genericKill())).isCanceled(),"bypass");
            check(test.totem()!=null && !ChainRuntime.ACTIVE.containsKey(p),"dropped twice");
            p.setHealth(20);
            var n=DimensionsNet.createNewNetForPlayer(p,100000L,200);
            check(n!=null && ChainRuntime.net(p)==n,"network");
            var prices=new Object2LongOpenHashMap<ItemInfo>();
            var totem=ItemInfo.fromItem(Items.TOTEM_OF_UNDYING);
            prices.put(totem,123);
            prices.put(ItemInfo.fromItem(ChainItem.ITEM.get()),13336);
            EMCMappingHandler.updateEmcValues(prices);
            EmcAvailability.onRemap(null);
            check(!EMCMappingHandler.hasEmcValue(ItemInfo.fromItem(ChainItem.ITEM.get())),"chain EMC");
            NetKnowledgeStore.learn(n,totem);
            NetEmcAccessor.addEmc(n,1000);
            var key=new ItemStackKey(totem.createStack());
            var network=NetworkData.of(n);
            network.update(PanelAction.RESERVE,"",NetEmcAccessor.getEmc(n)-122);
            test.remove(test.totem());
            ChainRuntime.step(p);
            check(test.totem()==null,"reserve");
            network.update(PanelAction.RESERVE,"",0);
            network.update(PanelAction.PERMISSION,Device.CHAIN_TOTEM.name(),0);
            test.retry=0;
            ChainRuntime.step(p);
            check(test.totem()==null,"device permission");
            MintingGuard.enter();
            try{n.getUnifiedStorage().insert(key,1,false);}finally{MintingGuard.exit();}
            long balance=NetEmcAccessor.getEmc(n);
            test.retry=0;
            ChainRuntime.step(p);
            check(test.totem()!=null && n.getUnifiedStorage().getStackByKey(key).amount()==0 && NetEmcAccessor.getEmc(n)==balance,"physical first");
            network.update(PanelAction.PERMISSION,Device.CHAIN_TOTEM.name(),1);
            test.remove(test.totem());
            test.retry=0;
            ChainRuntime.step(p);
            check(test.totem()!=null && NetEmcAccessor.getEmc(n)==balance-123,"supplement");
            ChainRuntime.detach(p);
            BeyondEmc.LOGGER.info("CHAIN network, permission, reserve, EMC pass");
            var heart=BuiltInRegistries.ITEM.get(ResourceLocation.parse("artifacts:crystal_heart")).getDefaultInstance();
            if(!heart.isEmpty()){
                test.entries.add(new Entry("c/belt",heart));
                float before=p.getMaxHealth();
                ChainRuntime.step(p);
                NeoForge.EVENT_BUS.post(new EntityTickEvent.Post(p));
                float after=p.getMaxHealth();
                BeyondEmc.LOGGER.info("CHAIN heart {} -> {}",before,after);
                check(after>before,"heart not active");
                ChainRuntime.detach(p);
                check(p.getMaxHealth()==before,"lingering attribute");
            }
            var edit=ChainItem.ITEM.get().getDefaultInstance();
            neck.getStacks().setStackInSlot(0,edit);
            var manual=data.resolve(edit);
            manual.refill=2;
            ChainRuntime.step(p);
            var inv=p.getInventory();
            inv.setItem(0,new ItemStack(Items.IRON_INGOT,3));
            ChainPackets.open(p,0);
            var args=new net.minecraft.nbt.CompoundTag();
            args.putUUID("id",manual.id);
            args.putString("slot","c/ring");
            args.putInt("source",0);
            ChainPackets.handle(p,new ChainPackets.Request(ChainPackets.VIEW,args));
            args.putInt("rev",2);
            ChainPackets.handle(p,new ChainPackets.Request(ChainPackets.PUT,args));
            check(inv.getItem(0).getCount()==2 && manual.entries.size()==1,"equip from backpack");
            ChainPackets.handle(p,new ChainPackets.Request(ChainPackets.PUT,args));
            check(manual.entries.size()==1,"replayed put");
            for(int i=0;i<36;i++)inv.setItem(i,new ItemStack(Items.STONE,64));
            args.putInt("rev",4);
            ChainPackets.handle(p,new ChainPackets.Request(ChainPackets.TAKE,args));
            check(manual.entries.size()==1,"full inventory");
            args.putInt("rev",5);
            ChainPackets.handle(p,new ChainPackets.Request(ChainPackets.RETURN,args));
            var ironKey=new ItemStackKey(Items.IRON_INGOT.getDefaultInstance());
            check(manual.entries.isEmpty() && n.getUnifiedStorage().getStackByKey(ironKey).amount()==1,"return physical");
            args.putInt("source",1);
            ChainPackets.handle(p,new ChainPackets.Request(ChainPackets.VIEW,args));
            args.putInt("rev",7);
            ChainPackets.handle(p,new ChainPackets.Request(ChainPackets.PUT,args));
            check(manual.entries.size()==1 && n.getUnifiedStorage().getStackByKey(ironKey).amount()==0,"network take");
            var iron=ItemInfo.fromItem(Items.IRON_INGOT);
            prices.put(iron,25);
            EMCMappingHandler.updateEmcValues(prices);
            NetKnowledgeStore.learn(n,iron);
            args.putInt("source",2);
            ChainPackets.handle(p,new ChainPackets.Request(ChainPackets.VIEW,args));
            args.putInt("rev",9);
            balance=NetEmcAccessor.getEmc(n);
            prices.put(iron,30);
            EMCMappingHandler.updateEmcValues(prices);
            ChainPackets.handle(p,new ChainPackets.Request(ChainPackets.PUT,args));
            check(manual.entries.size()==1 && NetEmcAccessor.getEmc(n)==balance,"price changed");
            args.putInt("rev",10);
            ChainPackets.handle(p,new ChainPackets.Request(ChainPackets.PUT,args));
            check(manual.entries.size()==2 && NetEmcAccessor.getEmc(n)==balance-30,"buy confirmed");
            ChainRuntime.detach(p);
            BeyondEmc.LOGGER.info("CHAIN manual, stale, full backpack, network, pricing pass");
            data.setDirty();
            BeyondEmc.LOGGER.info("CHAIN PASS");
        }catch(Throwable t){BeyondEmc.LOGGER.error("CHAIN FAILED",t);}
        finally{server.halt(false);}
    }
}
