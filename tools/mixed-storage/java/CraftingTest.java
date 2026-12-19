package com.zhuyuhang.beyondemc.craft;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.materialize.*;
import com.zhuyuhang.beyondemc.network.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import java.util.*;

import com.zhuyuhang.beyondemc.core.MintingGuard;
import static net.minecraft.world.item.Items.*;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

public class CraftingTest {
    static void check(boolean ok,String s){ if(!ok) throw new AssertionError(s); }
    static void log(String s){ BeyondEmc.LOGGER.info("CRAFT_TEST {}",s); }
    static ItemStackKey k(Item item){return new ItemStackKey(new ItemStack(item));}
    static long count(DimensionsNet net,Item item){return net.getUnifiedStorage().getStackByKey(k(item)).amount();}
    static void put(DimensionsNet net,Item item,int n){
        MintingGuard.enter();
        try { check(net.getUnifiedStorage().insert(k(item),n,false).amount()==0,"put "+item); }
        finally { MintingGuard.exit(); }
    }
    static UUID user=UUID.randomUUID();
    static void order(DimensionsNet net,Item item,int n,int low){
        Workshop.of(net).order(net,user,k(item),n,low,new CompoundTag(),false);
    }
    static Plan plan(MinecraftServer s,DimensionsNet net,Item item,int n){
        return Plan.calculate(s.overworld(),net,k(item),n,new CompoundTag(),Device.CRAFT,true);
    }
    private static DimensionsNet seeded;
    public static boolean restart(MinecraftServer server,int tick) throws Exception {
        var file=java.nio.file.Path.of("restart.id");
        if(tick==0 && !java.nio.file.Files.exists(file)){
            var player=net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(server.overworld());
            seeded=DimensionsNet.createNewNetForPlayer(player,Long.MAX_VALUE,10000);
            put(seeded,OAK_LOG,1024);
            put(seeded,IRON_INGOT,2560);
            order(seeded,HOPPER,512,0);
            java.nio.file.Files.writeString(file,""+seeded.getId());
            return false;
        }
        if(seeded!=null){
            var job=Workshop.of(seeded).jobs.getFirst();
            check(job.batch!=null && job.batch.done==8,"first tick");
            log("shutdown first="+job.batch.done+" total="+job.batch.total+" net="+seeded.getId());
            return true;
        }
        if(tick<280)return false;
        var resumed=DimensionsNet.getNetFromId(Integer.parseInt(java.nio.file.Files.readString(file)));
        log("offline restart count="+count(resumed,HOPPER)+" jobs="+Workshop.of(resumed).jobs.size());
        check(count(resumed,HOPPER)==512 && Workshop.of(resumed).jobs.isEmpty()
                && count(resumed,IRON_INGOT)==0 && count(resumed,OAK_LOG)==0,"offline resume");
        return true;
    }
    public static void run(MinecraftServer server) throws Exception {
        var net=new DimensionsNet(true);
        put(net,OAK_LOG,24);
        put(net,IRON_INGOT,60);
        Plan first=plan(server,net,HOPPER,12);
        log("hopper complete="+first.complete+" steps="+first.steps.size()+" nodes="+first.nodes.size()+" raw="+first.real.size());
        check(first.complete && first.cost==0 && first.real.get(k(OAK_LOG))==24,"physical recursive");
        order(net,HOPPER,12,0);
        Workshop.of(net).process(net,server);
        var job=Workshop.of(net).jobs.getFirst();
        check(job.batch.done==8 && count(net,IRON_INGOT)==0,"reserve 8");
        var access=server.registryAccess();
        net=DimensionsNet.load(net.save(new CompoundTag(),access),access);
        for(int i=0;i<10;i++) Workshop.of(net).process(net,server);
        check(Workshop.of(net).jobs.isEmpty() && count(net,HOPPER)==12 && NetEmcAccessor.getEmc(net)==0,"resume");
        log("resume=12 speed=8");
        net=new DimensionsNet(true);
        net.getUnifiedStorage().insert(k(CHEST),20,false);
        put(net,OAK_PLANKS,160);
        put(net,IRON_INGOT,100);
        long emc=NetEmcAccessor.getEmc(net);
        check(emc>0 && plan(server,net,HOPPER,20).cost==emc,"priority EMC chest");
        NetworkData.of(net).setReserve(emc);
        check(plan(server,net,HOPPER,20).cost==0,"reserve fallback");
        NetworkData.of(net).setReserve(0);
        order(net,HOPPER,20,0);
        var ws=Workshop.of(net);
        ws.process(net,server);
        check(NetEmcAccessor.getEmc(net)==0 && count(net,IRON_INGOT)==0,"escrow");
        ws.cancel(ws.jobs.getFirst());
        ws.process(net,server);
        check(count(net,HOPPER)==8 && count(net,IRON_INGOT)==60 && count(net,OAK_PLANKS)==160
                && NetEmcAccessor.getEmc(net)==emc*12/20,"cancel");
        log("cancel=8 unused=12");
        net=new DimensionsNet(true);
        put(net,OAK_PLANKS,6);
        check(plan(server,net,STICK,64).max==12,"partial sticks");
        order(net,STICK,64,32);
        ws=Workshop.of(net);
        ws.process(net,server);
        check(count(net,STICK)==12,"partial stock");
        net.getUnifiedStorage().insert(k(STICK),20,false);
        check(count(net,STICK)==32 && NetEmcAccessor.getEmc(net)==0,"external stock");
        put(net,OAK_PLANKS,16);
        ws.jobs.getFirst().retry=0;
        ws.process(net,server);
        check(count(net,STICK)==64,"refill target");
        net.getUnifiedStorage().extract(k(STICK),1,false,false);
        ws.jobs.getFirst().retry=0;
        ws.process(net,server);
        check(count(net,STICK)==63 && !ws.jobs.getFirst().refill,"low mark");
        ws.cancel(ws.jobs.getFirst());
        net.getUnifiedStorage().insert(k(STICK),2,false);
        check(count(net,STICK)==63 && NetEmcAccessor.getEmc(net)>0,"restore rule");
        log("low=32 target=64 partial=12");
        net=new DimensionsNet(true);
        put(net,MILK_BUCKET,3);put(net,WHEAT,3);put(net,EGG,1);put(net,SUGAR,2);
        order(net,CAKE,1,0);
        Workshop.of(net).process(net,server);
        check(count(net,CAKE)==1 && count(net,BUCKET)==3,"cake and buckets");
        check(!plan(server,new DimensionsNet(true),IRON_BLOCK,1).complete,"loop");
        log("cake buckets=3 cycle=blocked");
        net=new DimensionsNet(true);
        put(net,IRON_BLOCK,1);
        check(!plan(server,net,IRON_BLOCK,1).complete,"do not recycle product");
        net=new DimensionsNet(true);
        put(net,OAK_PLANKS,13);put(net,BIRCH_PLANKS,11);
        var mixed=plan(server,net,CHEST,3);
        check(mixed.complete && mixed.cost==0 && mixed.real.size()==2,"mixed planks");
        var pins=new CompoundTag();
        pins.putString("i0.0","minecraft:oak_planks");
        var locked=Plan.calculate(server.overworld(),net,k(CHEST),3,pins,Device.CRAFT,true);
        check(!locked.complete && locked.max==1,"material pin");
        var fake=FakePlayerFactory.getMinecraft(server.overworld());
        var args=new CompoundTag();
        args.put("item",new ItemStack(CHEST).save(access));
        args.putInt("n",3);
        var answer=new CompoundTag();
        CraftPackets.run(fake,net,new CraftPackets.Request(net.getId(),CraftPackets.PREVIEW,args),answer);
        check(answer.getCompound("plan").getInt("max")==3 && count(net,OAK_PLANKS)==13,"preview");
        args.putInt("low",1);
        CraftPackets.run(fake,net,new CraftPackets.Request(net.getId(),CraftPackets.SUPPLY,args),answer);
        check(Workshop.of(net).jobs.isEmpty() && answer.contains("notice"),"manager guard");
        order(net,CHEST,3,0);
        args.putUUID("id",Workshop.of(net).jobs.getFirst().id);
        CraftPackets.run(fake,net,new CraftPackets.Request(net.getId(),CraftPackets.CANCEL,args),answer);
        check(!Workshop.of(net).jobs.isEmpty(),"cancel guard");
        Workshop.of(net).process(net,server);
        check(count(net,CHEST)==3 && count(net,OAK_PLANKS)==0 && count(net,BIRCH_PLANKS)==0,"mixed batches");
        log("mixed=13+11 chests=3 locked=1 preview=true permissions=true");
        net=new DimensionsNet(true);
        put(net,OAK_PLANKS,3);
        net.getUnifiedStorage().setSlotMaxSize(1);
        order(net,STICK,4,0);
        ws=Workshop.of(net);
        ws.process(net,server);
        check(ws.jobs.size()==1 && ws.jobs.getFirst().ending() && count(net,STICK)==0,"full waiting");
        net=DimensionsNet.load(net.save(new CompoundTag(),access),access);
        ws=Workshop.of(net);
        net.getUnifiedStorage().extract(k(OAK_PLANKS),1,false,false);
        ws.process(net,server);
        check(ws.jobs.isEmpty() && count(net,STICK)==4,"full resume");
        log("full=held retries=4");
        net=new DimensionsNet(true);
        net.getUnifiedStorage().insert(k(CHEST),4,false);
        put(net,IRON_INGOT,20);
        var settings=NetworkData.of(net);
        settings.update(PanelAction.PERMISSION,"CRAFT",0);
        check(!plan(server,net,HOPPER,1).complete,"manual disabled");
        long before=NetEmcAccessor.getEmc(net);
        order(net,HOPPER,2,0);
        order(net,HOPPER,4,4);
        ws=Workshop.of(net);
        ws.process(net,server);
        check(count(net,HOPPER)==2 && NetEmcAccessor.getEmc(net)==before/2,"pending manual");
        settings.update(PanelAction.PERMISSION,"CRAFT",1);
        ws.jobs.getFirst().retry=0;
        ws.process(net,server);
        check(count(net,HOPPER)==4 && NetEmcAccessor.getEmc(net)==0,"manual after supply");
        for(var d:List.of(Device.CRAFT,Device.SUPPLY))
            check(settings.lines().stream().anyMatch(l->l.source().equals(d.title) && l.delta()==-before/2),"ledger "+d);
        log("queue pending=2 supply=2 craft=2 ledger=split");
        net=new DimensionsNet(true);
        net.getUnifiedStorage().insert(k(HOPPER),10,false);
        check(!plan(server,net,HOPPER,1).complete,"never buy final");
        put(net,HOPPER,10);put(net,IRON_INGOT,5);put(net,CHEST,1);
        order(net,HOPPER,1,0);
        Workshop.of(net).process(net,server);
        check(count(net,HOPPER)==11,"additional output");
        var batch=new Batch();
        var inventory=fake.getInventory();
        for(int slot=0;slot<36;slot++)inventory.setItem(slot,new ItemStack(STONE,64));
        inventory.setItem(0,new ItemStack(HOPPER,62));
        batch.held.put(k(HOPPER),5L);
        check(batch.flush(net,k(HOPPER),fake) && count(net,HOPPER)==14 && inventory.getItem(0).getCount()==64,"bag overflow");
        inventory.clearContent();
        log("final=crafted additional=1 bag=2 overflow=3");
        net=new DimensionsNet(true);
        net.getUnifiedStorage().insert(k(IRON_INGOT),2,false);
        put(net,IRON_INGOT,3);put(net,OAK_LOG,2);
        args.put("item",new ItemStack(HOPPER).save(access));
        args.putInt("n",1);
        answer=new CompoundTag();
        answer.putInt("seq",1);
        CraftPackets.run(fake,net,new CraftPackets.Request(net.getId(),CraftPackets.PREVIEW,args),answer);
        var view=answer.getCompound("plan");
        check(view.getBoolean("ok") && view.getList("rows",10).size()==5
                && view.getLong("cost")==NetEmcAccessor.getEmc(net),"preview handoff");
        NbtIo.write(answer,java.nio.file.Path.of("craft-view.nbt"));
        log("handoff nodes=5 cost="+view.getLong("cost")+" PASS");
    }
}
