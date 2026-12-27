package com.zhuyuhang.beyondemc.station;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.*;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import java.nio.file.*;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.network.NetworkData;
import static com.zhuyuhang.beyondemc.station.StationTest.*;
import static net.minecraft.world.item.Items.*;

public class PipeTest {
    static ServerLevel level;
    static PipeWorld w;
    static UUID owner;
    static PipeEntity install(BlockPos pos){
        level.setBlockAndUpdate(pos,Station.PIPE.get().defaultBlockState());
        var e=(PipeEntity)level.getBlockEntity(pos);
        w.place(level,e,owner);
        return e;
    }
    static PipeEntity.Port port(PipeEntity p,Direction d,int mode){
        w.rebuild(level);
        var a=p.ports.get(d);
        check(a!=null,"missing port "+d);
        a.config[0].mode=mode;a.editor=owner;a.paused=false;p.changed();
        return a;
    }
    static void run(PipeEntity e){
        w.rebuild(level);
        var g=w.groups.get(e);
        g.flow.run(level,g);
    }
    static BarrelBlockEntity barrel(BlockPos p){
        level.setBlockAndUpdate(p,Blocks.BARREL.defaultBlockState());
        return (BarrelBlockEntity)level.getBlockEntity(p);
    }
    static void hitTest(){
        var center=POS.getCenter();
        for(var arm:Direction.values()){
            var normal=arm.getAxis()==Direction.Axis.Y?Direction.WEST:Direction.UP;
            var point=center.relative(arm,0.32).relative(normal,3.0/16);
            var hit=new net.minecraft.world.phys.BlockHitResult(point,normal,POS,false);
            check(PipeBlock.hitArm(POS,hit)==arm,"arm "+arm);
            hit=new net.minecraft.world.phys.BlockHitResult(center.relative(arm,3.0/16),arm,POS,false);
            check(PipeBlock.hitArm(POS,hit)==null,"pipe core "+arm);
        }
        log("port picking all six arms and core PASS");
    }
    private static PipeConfig.Entry sample(net.minecraft.world.item.Item item){
        var entry=new PipeConfig.Entry();entry.sample=new Face.Rule(stack(item,1));
        return entry;
    }
    private static int amount(BarrelBlockEntity barrel,net.minecraft.world.item.Item item){
        int count=0;
        for(int i=0;i<barrel.getContainerSize();i++)if(barrel.getItem(i).is(item))count+=barrel.getItem(i).getCount();
        return count;
    }
    static boolean duplex(int y,int length,int rate,int leftFilter,int rightFilter,boolean open){
        var pos=new BlockPos(2,y,12);
        var left=barrel(pos.west());var right=barrel(pos.east(length));
        var line=new PipeEntity[length];
        for(int i=0;i<length;i++)line[i]=install(pos.east(i));
        var a=port(line[0],Direction.WEST,3);var b=port(line[length-1],Direction.EAST,3);
        for(var p:List.of(a,b)){
            var c=p.config[0];
            c.rate=rate;
            c.filter[0]=p==a?leftFilter:rightFilter;
            if(open)continue;
            c.filter[1]=1;
            if(c.filter[0]==1)c.rules[0][0]=sample(p==a?IRON_INGOT:GOLD_INGOT);
            c.rules[1][0]=sample(p==a?GOLD_INGOT:IRON_INGOT);
        }
        left.setItem(0,stack(IRON_INGOT,1));right.setItem(0,stack(GOLD_INGOT,1));
        run(line[0]);
        int east=amount(right,IRON_INGOT),west=amount(left,GOLD_INGOT);
        var mid=line[length/2];
        var client=new PipeEntity(mid.getBlockPos(),mid.getBlockState());
        client.loadAdditional(mid.getUpdateTag(level.registryAccess()),level.registryAccess());
        log("duplex length="+length+" rate="+rate+" filters="+leftFilter+"/"+rightFilter+" open="+open+" east="+east+" west="+west
                +" lights="+client.flowDirection(Direction.WEST)+"/"+client.flowDirection(Direction.EAST));
        check(client.flowDirection(Direction.WEST)==3 && client.flowDirection(Direction.EAST)==3
                && client.flowDirection(Direction.UP)==0,"both directions in update tag");
        check(sum(right)+sum(left)==2,"duplex conservation");
        for(int i=0;i<10;i++)run(line[0]);
        boolean stable=a.sent[0]==1 && b.sent[0]==1 && amount(right,IRON_INGOT)==1 && amount(left,GOLD_INGOT)==1;
        if(open){
            right.clearContent();
            for(int i=0;i<10;i++)run(line[0]);
            right.setItem(0,stack(IRON_INGOT,2));
            for(int i=0;i<10;i++)run(line[0]);
            check(amount(left,IRON_INGOT)==2 && sum(right)==0,"empty then restocked can reverse");
        }
        // Keep one live trunk for the restart check.
        if(y!=252)a.config[0].mode=b.config[0].mode=0;
        line[0].changed();
        return east==1 && west==1 && stable;
    }
    static void bidirectional(){
        boolean ok=duplex(252,5,1,1,1,false);
        ok&=duplex(254,1,1,1,1,false);
        ok&=duplex(256,5,1024,1,1,false);
        ok&=duplex(258,5,1024,0,1,false);
        ok&=duplex(260,5,1024,3,1,false);
        ok&=duplex(262,5,1024,0,0,true);
        ok&=duplex(264,5,1024,2,0,false);
        check(ok,"expected both directions to deliver across the same connected pipe");
    }
    static void crossing(){
        var pos=new BlockPos(2,266,10);
        var west=barrel(pos.west());var east=barrel(pos.east(5));
        var left=barrel(pos.north());var right=barrel(pos.east(4).north());
        var main=new PipeEntity[5];var detour=new PipeEntity[5];
        for(int i=0;i<5;i++)main[i]=install(pos.east(i));
        for(int i=0;i<5;i++)detour[i]=install(pos.south().east(i));
        var a=port(main[0],Direction.WEST,1);var b=port(main[4],Direction.EAST,1);
        var c=port(main[0],Direction.NORTH,2);var d=port(main[4],Direction.NORTH,2);
        a.config[0].color=d.config[0].color=1;b.config[0].color=c.config[0].color=2;
        a.config[0].rate=b.config[0].rate=1;
        west.setItem(0,stack(IRON_INGOT,4));east.setItem(0,stack(GOLD_INGOT,4));
        run(main[0]);
        check(amount(left,GOLD_INGOT)==1 && amount(right,IRON_INGOT)==1
                && main[2].flowDirection(Direction.WEST)==3 && detour[2].flow==0,"two channels crossing");
        main[1].cuts|=1<<Direction.EAST.ordinal();main[1].changed();run(main[0]);
        check(amount(left,GOLD_INGOT)==2 && amount(right,IRON_INGOT)==2 && main[2].flowDirection(Direction.WEST)==0
                && detour[2].flowDirection(Direction.WEST)==3,"both directions reroute around cut");
        detour[1].cuts|=1<<Direction.EAST.ordinal();detour[1].changed();
        run(main[0]);run(main[4]);
        check(sum(left)==2 && sum(right)==2 && sum(west)==2 && sum(east)==2,"split line stops both ways");
        main[1].cuts=0;main[1].changed();
        var line=w.lines.get(main[0].line);line.rates[0]=1;
        run(main[0]);check(sum(left)+sum(right)==5,"one aggregate line budget");
        run(main[0]);check(amount(left,GOLD_INGOT)==3 && amount(right,IRON_INGOT)==3,"rotate through capped line");
        line.rates[0]=0;line.lights=false;run(main[0]);
        check(amount(left,GOLD_INGOT)==4 && amount(right,IRON_INGOT)==4 && main[2].flow==0,"lights optional");
        a.config[0].mode=b.config[0].mode=0;main[0].changed();
        log("duplex fork, loop reroute, split, reconnect, channels, quota and lights PASS");
    }
    static void duplexPulse(){
        var pos=new BlockPos(2,268,10);
        var west=barrel(pos.west());var east=barrel(pos.east());var pipe=install(pos);
        var a=port(pipe,Direction.WEST,3);var b=port(pipe,Direction.EAST,3);
        for(var p:List.of(a,b)){
            var c=p.config[0];c.signal=3;c.rate=2;
            c.filter[1]=1;c.rules[1][0]=sample(p==a?GOLD_INGOT:IRON_INGOT);
        }
        west.setItem(0,stack(IRON_INGOT,4));run(pipe);check(sum(east)==0,"no pulse");
        level.setBlockAndUpdate(pos.below(),Blocks.REDSTONE_BLOCK.defaultBlockState());
        run(pipe);
        check(sum(east)==2 && pipe.flowDirection(Direction.WEST)==1 && pipe.flowDirection(Direction.EAST)==2,"one-way light");
        var tag=a.save(level.registryAccess());var restored=new PipeEntity.Port(pipe,Direction.WEST);
        restored.read(tag,level.registryAccess());
        check(restored.pulse[0]==0 && restored.pulseIn[0]==2,"independent pulse persistence");
        tag.remove("pulseIn");tag.putIntArray("pulse",new int[]{1,0,0,0});restored.read(tag,level.registryAccess());
        check(restored.pulse[0]==1 && restored.pulseIn[0]==1,"legacy pulse allowance");
        east.setItem(1,stack(GOLD_INGOT,4));
        for(int i=0;i<10;i++)run(pipe);
        check(amount(west,GOLD_INGOT)==2 && amount(east,IRON_INGOT)==2 && sum(east)==4 && sum(west)==4,"one pulse each way");
        check(a.pulse[0]==0 && a.pulseIn[0]==0 && b.pulse[0]==0 && b.pulseIn[0]==0,"no double draw");
        a.config[0].mode=b.config[0].mode=0;pipe.changed();
        log("duplex pulse independent budgets and legacy NBT PASS");
    }
    static void demand(){
        var pos=new BlockPos(5,214,5);
        var input=barrel(pos.west());var sink=barrel(pos.east());
        var other=barrel(pos.above());var any=barrel(pos.below());
        var pipe=install(pos);
        var a=port(pipe,Direction.WEST,1).config[0];
        var b=port(pipe,Direction.EAST,2).config[0];
        var c=port(pipe,Direction.UP,2).config[0];
        var d=port(pipe,Direction.DOWN,2).config[0];
        a.filter[0]=PipeConfig.FOLLOW;d.priority=99;
        input.setItem(0,stack(IRON_INGOT,48));input.setItem(1,stack(GOLD_INGOT,30));
        input.setItem(2,stack(BIRCH_PLANKS,16));
        run(pipe);check(sum(input)==94,"empty demand");
        b.filter[1]=1;b.rules[1][0]=sample(IRON_INGOT);b.rules[1][0].target=12;
        a.rules[0][0]=sample(GOLD_INGOT);a.rules[0][0].keep=10;
        c.color=1;c.filter[1]=1;c.rules[1][0]=sample(GOLD_INGOT);
        pipe.changed();run(pipe);
        check(sum(sink)==12 && sum(other)==0 && sum(any)==0 && sum(input)==82,"whitelist only");
        c.color=0;pipe.changed();run(pipe);
        check(sum(sink)==12 && sum(other)==20 && sum(input)==62 && sum(any)==0,"multiple destinations/keep");
        b.rules[1][0]=sample(OAK_PLANKS);b.rules[1][0].sample.match=2;b.rules[1][0].sample.tag="minecraft:planks";
        c.filter[1]=2;pipe.changed();run(pipe);
        check(sum(input)==46 && sum(sink)==28 && sum(other)==20 && sum(any)==0,"live tag and exclusion");
        b.rules[1][0]=sample(IRON_INGOT);b.signal=1;pipe.changed();run(pipe);
        check(sum(input)==46,"redstone blocked");
        b.signal=0;a.mode=3;a.filter[1]=1;a.rules[1][0]=sample(IRON_INGOT);pipe.changed();run(pipe);
        check(sum(input)==46,"duplex no backflow");
        a.rules[1][0]=sample(GOLD_INGOT);pipe.changed();run(pipe);
        check(sum(input)==10 && sum(sink)==64 && sum(any)==0,"duplex outbound");
        a.mode=0;pipe.changed();
        log("pipe demand PASS empty/all, colors, multiple sinks, keep, target, tag, exclusion, redstone, duplex");
    }
    static void stationDemand(){
        var pos=new BlockPos(9,214,5);
        var player=FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"DemandTester"));
        var net=DimensionsNet.createNewNetForPlayer(player,Long.MAX_VALUE,10000);
        net.addManager(owner);
        level.setBlockAndUpdate(pos.west(),Station.BLOCK.get().defaultBlockState());
        var src=(StationEntity)level.getBlockEntity(pos.west());src.bind(net);
        var f=src.faces[E];f.direction=Face.SEND;f.connection=Face.PIPE;
        src.armed=true;src.changed();
        put(net,IRON_INGOT,80);put(net,BIRCH_PLANKS,17);
        var sink=barrel(pos.east());var any=barrel(pos.above());var pipe=install(pos);
        var b=port(pipe,Direction.EAST,2).config[0];port(pipe,Direction.UP,2);
        var a=pipe.ports.get(Direction.WEST);
        b.filter[1]=1;b.rules[1][0]=sample(IRON_INGOT);
        run(pipe);check(a.shared && sum(sink)==0 && count(net,IRON_INGOT)==80,"default manual");
        f.follow=1;src.changed(E);run(pipe);
        check(sum(sink)==80 && sum(any)==0 && count(net,IRON_INGOT)==0,"station automatic");
        check(src.port(Direction.EAST).getStackInSlot(0).isEmpty(),"demand not exposed to external pipes");
        b.rules[1][0]=sample(OAK_PLANKS);b.rules[1][0].sample.match=2;b.rules[1][0].sample.tag="minecraft:planks";
        pipe.changed();run(pipe);
        check(sum(sink)==97 && count(net,BIRCH_PLANKS)==0,"physical variants");
        net.getUnifiedStorage().insert(key(IRON_INGOT),50,false);
        long total=NetEmcAccessor.getEmc(net),price=total/50;
        check(price>0,"EMC price");
        b.rules[1][0]=sample(IRON_INGOT);pipe.changed();run(pipe);
        check(sum(sink)==97 && NetEmcAccessor.getEmc(net)==total,"no implicit EMC");
        NetworkData.of(net).setReserve(42*price);f.follow=2;src.changed(E);run(pipe);
        check(sum(sink)==105 && NetEmcAccessor.getEmc(net)==42*price,"explicit EMC + reserve");
        f.out=new Face.Rule[Face.SIZE*4];f.out[93]=new Face.Rule(stack(IRON_INGOT,1));
        f.out[93].keep=15;f.out[93].buy=false;put(net,IRON_INGOT,27);
        NetworkData.of(net).setReserve(0);src.changed(E);run(pipe);
        check(count(net,IRON_INGOT)==15 && sum(sink)==117 && NetEmcAccessor.getEmc(net)==42*price,"high slot override");
        f.follow=0;f.out[93].keep=0;src.changed(E);run(pipe);
        check(count(net,IRON_INGOT)==0 && sum(sink)+sum(any)==132,"manual high slot");
        // One shared station face supplies a machine's whitelist and takes products back.
        pipe.ports.get(Direction.UP).config[0].mode=0;
        f.direction=3;f.follow=1;f.filter=1;f.out[93]=null;
        f.in[0]=new Face.Rule(stack(GOLD_INGOT,1));f.in[0].physical=true;
        b.mode=3;b.filter[0]=0;
        sink.clearContent();sink.setItem(0,stack(GOLD_INGOT,6));put(net,IRON_INGOT,7);
        src.changed(E);pipe.changed();run(pipe);
        log("station duplex delivered="+amount(sink,IRON_INGOT)+" returned="+count(net,GOLD_INGOT));
        check(amount(sink,IRON_INGOT)==7 && sum(sink)==7 && count(net,GOLD_INGOT)==6
                && count(net,IRON_INGOT)==0,"station follow + collect all");
        src.armed=false;src.changed();
        log("shared station demand PASS scope, physical, tag variants, EMC reserve, high slot, manual override");
    }
    static void manyPorts(){
        var pos=new BlockPos(2,270,10);
        var operator=FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"ManyPorts"));
        var net=DimensionsNet.createNewNetForPlayer(operator,Long.MAX_VALUE,10000);net.addManager(owner);
        level.setBlockAndUpdate(pos.west(),Station.BLOCK.get().defaultBlockState());
        var src=(StationEntity)level.getBlockEntity(pos.west());src.bind(net);
        var face=src.faces[E];face.direction=3;face.follow=1;face.filter=1;face.connection=Face.PIPE;
        face.in[0]=new Face.Rule(stack(GOLD_INGOT,1));face.in[0].physical=true;
        src.armed=true;src.changed();put(net,IRON_INGOT,12);
        var machines=new ArrayList<BarrelBlockEntity>();
        for(int i=0;i<12;i++){
            var pt=pos.east(i);
            var machine=barrel(pt.north());machines.add(machine);machine.setItem(0,stack(GOLD_INGOT,1));
            var c=port(install(pt),Direction.NORTH,3).config[0];
            c.filter[1]=1;c.rules[1][0]=sample(IRON_INGOT);c.rules[1][0].target=1;
        }
        var start=w.nodes.get(pos);
        for(int i=0;i<30;i++)run(start);
        long supplied=machines.stream().filter(m->amount(m,IRON_INGOT)==1).count();
        log("duplex 12 branches supplied="+supplied+" returned="+count(net,GOLD_INGOT));
        check(supplied==12 && count(net,GOLD_INGOT)==12 && count(net,IRON_INGOT)==0,"busy line eventually services both ways");
        src.armed=false;src.changed();
        for(int i=0;i<12;i++)w.nodes.get(pos.east(i)).ports.get(Direction.NORTH).config[0].mode=0;
        start.changed();
    }
    // Real HNN block, not MediaTest's barrel capability. The chamber faces
    // east, the station faces north and the line has seven consecutive pipes.
    static void chamber() throws ReflectiveOperationException{
        if(!net.neoforged.fml.ModList.get().isLoaded("hostilenetworks"))return;
        var block=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("hostilenetworks:sim_chamber"));
        var pos=new BlockPos(9,225,3);
        level.setBlockAndUpdate(pos.west(),block.defaultBlockState());
        var power=net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK;
        var sink=level.getCapability(power,pos.west(),Direction.EAST);
        check(sink!=null && sink.receiveEnergy(128,false)==128,"chamber east FE");
        var stationPos=pos.south(7);
        level.setBlockAndUpdate(stationPos,Station.BLOCK.get().defaultBlockState());
        var station=(StationEntity)level.getBlockEntity(stationPos);
        var operator=FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"ChamberTester"));
        var network=DimensionsNet.createNewNetForPlayer(operator,Long.MAX_VALUE,10000);
        network.addManager(owner);
        station.bind(network);
        var north=station.faces[Direction.NORTH.ordinal()];
        north.direction=3;north.channels[ResourceChannel.ENERGY].direction=Face.SEND;station.changed();
        var key=EnergyStackKey.INSTANCE;
        var storage=network.getUnifiedStorage();
        check(storage.insert(key,5000000,false).amount()==0,"energy seed");
        var other=pos.south().west();
        var iface=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("beyonddimensions:net_interface"));
        level.setBlockAndUpdate(other,iface.defaultBlockState());
        ((com.wintercogs.beyonddimensions.common.block.entity.NetedBlockEntity)level.getBlockEntity(other)).setNetId(network.getId());
        var e=install(pos);
        for(int n=1;n<=6;n++)install(pos.south(n));
        w.rebuild(level);
        var src=w.nodes.get(pos.south(6)).ports.get(Direction.SOUTH);
        var dest=e.ports.get(Direction.WEST);
        var secondary=w.nodes.get(pos.south()).ports.get(Direction.WEST);
        secondary.editor=owner;secondary.config[2].mode=2;
        src.editor=dest.editor=owner;
        check(src.shared && src.face()==north,"wrong shared station face");
        check(src.mode(2)==0 && src.config[2].mode==0,"station paused");
        dest.config[2].mode=2;
        // FE editor serializes both rows as zero when no floor or target was set.
        for(var p:List.of(src,dest))for(var rows:p.config[2].rules)rows[0]=new PipeConfig.Entry();
        e.changed();run(e);
        check(sink.getEnergyStored()==128 && storage.getStackByKey(key).amount()==5000000,"paused station");
        var player=FakePlayerFactory.getMinecraft(level);
        var session=new PipePackets.Session(17,new java.lang.ref.WeakReference<>(e));
        var view=PipePackets.initial(player,session,w.groups.get(e),w,dest);
        check(view.getInt("kind")==2 && view.getString("powerHint").contains("已暂停"),"station diagnosis");
        station.armed=true;station.changed();
        check(src.mode(2)==1 && src.config[2].mode==0,"live FE settings");
        for(int i=0;i<6 && sink.getEnergyStored()==128;i++)run(e);
        int after=sink.getEnergyStored();
        log("HNN chamber east before=128 paused=128 enabled="+after+" network="+storage.getStackByKey(key).amount()+" interface="+secondary.received[2]);
        check(after>128 && after-128+secondary.received[2]==5000000-storage.getStackByKey(key).amount(),"HNN station FE balance");
        secondary.config[2].mode=0;
        // Optional HNN test fixture. Seed a real model and output stack without
        // requiring a mob farm or a compile-time dependency on the mod.
        var registry=Class.forName("dev.shadowsoffire.hostilenetworks.data.DataModelRegistry");
        var models=(Collection<?>)registry.getMethod("getForEntity",net.minecraft.world.entity.EntityType.class)
                .invoke(registry.getField("INSTANCE").get(null),net.minecraft.world.entity.EntityType.ZOMBIE);
        var items=net.minecraft.core.registries.BuiltInRegistries.ITEM;
        var model=stack(items.get(net.minecraft.resources.ResourceLocation.parse("hostilenetworks:data_model")),1);
        model.getItem().getClass().getMethod("setStoredModel",ItemStack.class,
                Class.forName("dev.shadowsoffire.hostilenetworks.data.DataModel")).invoke(null,model,models.iterator().next());
        var matrix=items.get(net.minecraft.resources.ResourceLocation.parse("hostilenetworks:prediction_matrix"));
        var product=items.get(net.minecraft.resources.ResourceLocation.parse("hostilenetworks:overworld_prediction"));
        var inventory=(net.neoforged.neoforge.items.IItemHandlerModifiable)level.getCapability(
                net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,pos.west(),Direction.EAST);
        inventory.setStackInSlot(0,model);inventory.setStackInSlot(2,stack(product,64));
        put(network,matrix,64);
        north.follow=1;north.filter=1;
        north.in[0]=new Face.Rule(stack(product,1));north.in[0].physical=true;
        var machine=dest.config[0];
        machine.mode=3;machine.filter[1]=1;machine.rules[1][0]=sample(matrix);
        machine.rate=src.config[0].rate=64;
        station.changed();e.changed();run(e);
        var middle=w.nodes.get(pos.south(3));
        log("HNN duplex matrices="+inventory.getStackInSlot(1).getCount()+" products="+count(network,product)
                +" mid="+middle.flowDirection(Direction.NORTH)+"/"+middle.flowDirection(Direction.SOUTH));
        check(inventory.getStackInSlot(1).is(matrix) && inventory.getStackInSlot(1).getCount()==64
                && inventory.getStackInSlot(2).isEmpty() && count(network,product)==64 && count(network,matrix)==0
                && middle.flowDirection(Direction.NORTH)==3 && middle.flowDirection(Direction.SOUTH)==3,"HNN shared duplex");
        machine.mode=0;machine.rules[1][0]=null;
        inventory.setStackInSlot(0,ItemStack.EMPTY);inventory.setStackInSlot(1,ItemStack.EMPTY);
        after=sink.getEnergyStored();
        station.armed=false;station.changed();
        var battery=barrel(pos.east());
        var source=level.getCapability(power,battery.getBlockPos(),Direction.WEST);
        source.receiveEnergy(50000,false);
        var supply=port(e,Direction.EAST,0);
        supply.config[2].mode=1;e.changed();run(e);
        check(sink.getEnergyStored()==after+50000 && source.getEnergyStored()==0,"HNN direct FE");
        log("HNN battery +50000 PASS");
        supply.config[2].mode=0;e.changed();
    }
    static void bulk(){
        var player=FakePlayerFactory.getMinecraft(level);
        var other=FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"PipeTester"));
        var net=DimensionsNet.createNewNetForPlayer(player,Long.MAX_VALUE,10000);
        var dst=DimensionsNet.createNewNetForPlayer(other,Long.MAX_VALUE,10000);
        dst.addManager(owner);
        var pos=POS.south(4);
        for(var pt:List.of(pos.west(),pos.east()))level.setBlockAndUpdate(pt,Station.BLOCK.get().defaultBlockState());
        var src=(StationEntity)level.getBlockEntity(pos.west());
        var end=(StationEntity)level.getBlockEntity(pos.east());
        src.bind(net);end.bind(dst);
        src.faces[E].direction=1;src.faces[E].out[0]=new Face.Rule(stack(IRON_INGOT,1));
        end.faces[W].direction=2;end.faces[W].in[0]=new Face.Rule(stack(IRON_INGOT,1));end.faces[W].in[0].physical=true;
        src.armed=end.armed=true;src.changed();end.changed();
        put(net,IRON_INGOT,PipeConfig.MAX);
        var e=install(pos);w.rebuild(level);
        var a=e.ports.get(Direction.WEST);var b=e.ports.get(Direction.EAST);
        check(a.shared && b.shared && a.mode(0)==1 && b.mode(0)==2,"share both stations");
        check(a.face()==src.faces[E] && b.face()==end.faces[W],"station sides");
        var restored=new PipeEntity.Port(e,Direction.WEST);
        var tag=a.save(level.registryAccess());restored.read(tag,level.registryAccess());
        check(restored.shared,"shared link NBT");
        tag.remove("shared");restored.read(tag,level.registryAccess());
        check(!restored.shared,"legacy links stay manual");
        src.faces[E].connection=Face.ACTIVE;src.changed(E);run(e);
        check(a.mode(0)==0 && count(net,IRON_INGOT)==PipeConfig.MAX,"active only");
        src.faces[E].connection=Face.PIPE;src.changed(E);
        a.config[0].rate=b.config[0].rate=PipeConfig.MAX;
        w.rebuild(level);check(w.groups.get(e).permits(owner) && !w.groups.get(e).permits(other.getUUID()),"ACL");
        long stamp=System.nanoTime();run(e);
        log("bulk="+count(dst,IRON_INGOT)+" left="+count(net,IRON_INGOT)+" elapsedUs="+(System.nanoTime()-stamp)/1000);
        check(count(net,IRON_INGOT)==0 && count(dst,IRON_INGOT)==PipeConfig.MAX,"bulk balance");
        media.bulkMedia(src,end,a,b,()->run(e));
        net.getUnifiedStorage().insert(key(IRON_INGOT),90,false);
        long total=NetEmcAccessor.getEmc(net);
        check(total>0,"learn iron");
        run(e);check(NetEmcAccessor.getEmc(net)==total && count(dst,IRON_INGOT)==PipeConfig.MAX,"implicit cross buy");
        NetworkData.of(net).setReserve(46*(total/90));
        a.config[0].cross=true;e.changed();run(e);
        check(NetEmcAccessor.getEmc(net)==46*(total/90) && count(dst,IRON_INGOT)==PipeConfig.MAX+44L,"explicit cross reserve");
        log("cross default=0 explicit=44 reserve=46");
        var send=src.faces[E];var receive=end.faces[W];
        send.follow=2;
        receive.in=new Face.Rule[Face.SIZE*3];
        receive.in[66]=new Face.Rule(stack(GOLD_INGOT,1));receive.in[66].physical=true;
        a.config[0].cross=false;
        put(net,GOLD_INGOT,63);
        src.changed(E);end.changed(W);run(e);
        check(count(dst,GOLD_INGOT)==63 && count(net,GOLD_INGOT)==0,"follow station high input");
        receive.in[66]=new Face.Rule(stack(IRON_INGOT,1));receive.in[66].physical=true;
        NetworkData.of(net).setReserve(0);end.changed(W);run(e);
        check(NetEmcAccessor.getEmc(net)==46*(total/90),"no cross-network EMC through follow");
        log("shared destination whitelist page 3, default cross-network physical-only PASS");
        end.bind(net);check(b.paused,"station rebind");end.armed=true;b.net=net.getId();b.paused=false;e.changed();
        put(net,IRON_INGOT,128);a.sent[0]=0;run(e);check(a.sent[0]==0,"same net");
        src.armed=false;src.changed();e.changed();
    }
    static void routing(){
        var left=barrel(POS.west());var right=barrel(POS.east(3));
        var start=install(POS);install(POS.east());var end=install(POS.east(2));
        install(POS.south());install(POS.south().east());install(POS.south().east(2));
        var a=port(start,Direction.WEST,1);var b=port(end,Direction.EAST,2);
        w.rebuild(level);
        var group=w.groups.get(start);
        check(group.end(start,Direction.WEST)==a && group.end(start,Direction.EAST)==null && group.end(start,null)==null,"end lookup");
        check(start.sockets==1<<Direction.WEST.ordinal(),"device collar excludes pipe arms");
        var session=new PipePackets.Session(8,new java.lang.ref.WeakReference<>(start));
        var actor=FakePlayerFactory.getMinecraft(level);
        check(!PipePackets.initial(actor,session,group,w,null).contains("cfg"),"core opens overview");
        var view=PipePackets.initial(actor,session,group,w,b);
        check(view.getInt("idx")==group.ends.indexOf(b) && view.getCompound("cfg").getInt("mode")==2,"direct port");
        var cfg=b.config[0];cfg.color=2;
        var r=new PipeConfig.Entry();r.sample=new Face.Rule(stack(IRON_INGOT,1));r.low=16;r.target=64;
        cfg.rules[1][0]=r;cfg.filter[1]=1;
        left.setItem(0,stack(IRON_INGOT,64));left.setItem(1,stack(IRON_INGOT,64));
        run(start);check(sum(right)==0,"color");
        a.config[0].color=2;start.changed();level.destroyBlock(POS.east(),false);
        run(start);check(sum(right)==64 && sum(left)==64,"loop reroute");
        right.setItem(0,stack(IRON_INGOT,18));run(start);check(sum(right)==18,"trigger");
        level.destroyBlock(POS.south().east(),false);
        right.clearContent();run(start);check(sum(right)==0 && sum(left)==64,"disconnect");
        install(POS.south().east());run(start);check(sum(right)==64 && sum(left)==0,"reconnect");
        level.destroyBlock(POS.east(3),false);barrel(POS.east(3));run(start);check(b.paused,"replacement");
        for(int i=0;i<27;i++)left.setItem(i,stack(STONE,64));
        a.hold(0,key(GOLD_INGOT),9);a.config[0].mode=0;start.changed();
        log("loop split reconnect color threshold replacement PASS");
    }
    static void stationAfterPipe(){
        var pos=new BlockPos(5,218,5);
        var e=install(pos);
        var stationPos=pos.above();
        var block=Station.BLOCK.get();
        level.setBlockAndUpdate(stationPos,block.defaultBlockState());
        var player=FakePlayerFactory.getMinecraft(level);
        block.setPlacedBy(level,stationPos,block.defaultBlockState(),player,new ItemStack(block));
        w.rebuild(level);
        var a=e.ports.get(Direction.UP);
        check(a.shared && !a.paused && a.mode(0)==0,"station second paused");
        var f=a.face();
        f.direction=3;f.connection=Face.PIPE;
        f.out[0]=new Face.Rule(stack(IRON_INGOT,1));
        f.in[0]=new Face.Rule(stack(GOLD_INGOT,1));
        a.station().armed=true;a.station().changed();
        w.rebuild(level);
        check(a.mode(0)==3 && a.config[0].mode==0,"duplex live");
        var access=new PipeAccess(level,a,0,1024);
        check(access.rule(1,key(GOLD_INGOT))!=null && access.accept(key(GOLD_INGOT),1,true)==1
                && access.accept(key(IRON_INGOT),1,true)==0,"duplex no echo");
        a.station().armed=false;a.station().changed();
        level.destroyBlock(stationPos,false);
        level.setBlockAndUpdate(stationPos,block.defaultBlockState());
        block.setPlacedBy(level,stationPos,block.defaultBlockState(),player,new ItemStack(block));
        w.rebuild(level);
        check(a.paused,"replacing station must not silently reauthorize");
        var foreign=FakePlayerFactory.get(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"Visitor"));
        var other=pos.west();
        level.setBlockAndUpdate(other,Station.PIPE.get().defaultBlockState());
        var outsider=(PipeEntity)level.getBlockEntity(other);
        w.place(level,outsider,foreign.getUUID());
        var above=other.above();
        level.setBlockAndUpdate(above,block.defaultBlockState());
        block.setPlacedBy(level,above,block.defaultBlockState(),player,new ItemStack(block));
        w.rebuild(level);
        check(!outsider.ports.get(Direction.UP).shared,"no line permission");
        log("station second, duplex, replacement and unauthorized link PASS");
    }
    static void merge(){
        var pos=new BlockPos(3,230,3);
        var first=install(pos);var second=install(pos.east(2));var bridge=install(pos.east());
        w.rebuild(level);
        check(w.groups.get(first)!=w.groups.get(second),"unexpected merge");
        var actor=FakePlayerFactory.getMinecraft(level);
        check(PipeBlock.wrench(actor,bridge,Direction.EAST).contains("确认"),"merge preview");
        check(PipeBlock.wrench(actor,bridge,Direction.EAST).contains("已合并"),"merge");
        w.rebuild(level);check(w.groups.get(first)==w.groups.get(second),"merge graph");
        PipeBlock.wrench(actor,bridge,Direction.EAST);w.rebuild(level);
        check(w.groups.get(first)!=w.groups.get(second),"wrench cut");
        log("merge preview and wrench cut PASS");
    }
    static void controls(){
        var pos=POS.south(6);
        var left=barrel(pos.west());var right=barrel(pos.east());var high=barrel(pos.above());
        var e=install(pos);var a=port(e,Direction.WEST,1);var b=port(e,Direction.EAST,2);
        var h=port(e,Direction.UP,2);
        a.config[0].rate=128;
        for(int i=0;i<6;i++)left.setItem(i,stack(IRON_INGOT,64));
        run(e);check(sum(right)==64 && sum(high)==64,"round robin");
        h.config[0].priority=5;w.groups.get(e).line.rates[0]=32;
        run(e);check(sum(high)==96 && sum(right)==64,"line cap priority");
        a.config[0].signal=3;a.config[0].rate=16;e.changed();
        run(e);check(sum(high)==96,"pulse off");
        level.setBlockAndUpdate(pos.below(),Blocks.REDSTONE_BLOCK.defaultBlockState());
        run(e);run(e);check(sum(high)==112,"pulse one");
        var r=new PipeConfig.Entry();r.sample=new Face.Rule(stack(IRON_INGOT,1));r.keep=203;
        a.config[0].rules[0][0]=r;a.config[0].signal=0;e.changed();
        run(e);check(sum(left)==203 && sum(high)==117,"keep");
        a.config[0].mode=0;
        a.config[1].mode=1;b.config[1].mode=2;e.changed();
        media.rejection(pos,()->run(e),a);
        a.config[1].mode=0;e.changed();
        log("quota roundRobin priority pulse keep partial refund PASS");
    }
    static final int N=64;
    static MediaTest media=new MediaTest();
    static BarrelBlockEntity[] from=new BarrelBlockEntity[N],to=new BarrelBlockEntity[N];
    static PipeEntity[] pipes=new PipeEntity[N];
    static long[] times=new long[100];
    static long stamp;
    static void setup(){
        for(int i=0;i<N;i++){
            var pos=new BlockPos(3+i%4*3,180+i/4*2,8);
            from[i]=barrel(pos.west());to[i]=barrel(pos.east());media.pair(i,pos);
            var e=install(pos);pipes[i]=e;
            var a=port(e,Direction.WEST,1);var b=port(e,Direction.EAST,2);
            for(int k=1;k<4;k++){a.config[k].mode=1;b.config[k].mode=2;}
        }
    }
    public static boolean tick(MinecraftServer server,int tick)throws Exception{
        level=server.overworld();w=PipeWorld.get(level);
        if(tick==0){
            level.getChunkAt(POS);level.setChunkForced(0,0,true);
            owner=FakePlayerFactory.getMinecraft(level).getUUID();
            if(Files.exists(Path.of("pipe.id"))){
                var pos=new BlockPos(2,252,12);
                var first=(PipeEntity)level.getBlockEntity(pos);
                var last=(PipeEntity)level.getBlockEntity(pos.east(4));
                var west=(BarrelBlockEntity)level.getBlockEntity(pos.west());
                var east=(BarrelBlockEntity)level.getBlockEntity(pos.east(5));
                check(amount(west,GOLD_INGOT)==1 && amount(east,IRON_INGOT)==1,"duplex stock persisted");
                check(first.ports.get(Direction.WEST).mode(0)==3 && last.ports.get(Direction.EAST).mode(0)==3,"duplex modes persisted");
                west.setItem(3,stack(IRON_INGOT,1));east.setItem(3,stack(GOLD_INGOT,1));
                var follow=(PipeEntity)level.getBlockEntity(new BlockPos(5,214,5));
                check(follow.ports.get(Direction.WEST).config[0].follows(),"demand mode persisted");
                var start=(PipeEntity)level.getBlockEntity(POS);
                var linked=(PipeEntity)level.getBlockEntity(POS.south(4));
                check(linked.ports.get(Direction.WEST).shared && !start.ports.get(Direction.WEST).shared,"shared vs manual restart");
                check(start!=null && start.ports.get(Direction.WEST).config[0].color==2,"load config");
                var src=(BarrelBlockEntity)level.getBlockEntity(POS.west());
                var port=start.ports.get(Direction.WEST);
                check(port.pending.is(GOLD_INGOT) && port.pending.getCount()==9 && sum(src)==1728,"pending persisted");
                src.clearContent();
                new PipeAccess(level,port,0,1024).retry();
                check(port.pending.isEmpty() && src.getItem(0).is(GOLD_INGOT) && sum(src)==9,"retry after restart");
                return false;
            }
            hitTest();routing();bulk();controls();merge();stationAfterPipe();chamber();demand();stationDemand();
            bidirectional();crossing();duplexPulse();manyPorts();
        }

        // Tick zero runs before chunk block entities register with PipeWorld.
        // Let the normal level tick rebuild the graph and service both ports.
        if(tick==10 && Files.exists(Path.of("pipe.id"))){
            var pos=new BlockPos(2,252,12);
            var west=(BarrelBlockEntity)level.getBlockEntity(pos.west());
            var east=(BarrelBlockEntity)level.getBlockEntity(pos.east(5));
            check(amount(west,GOLD_INGOT)==2 && amount(east,IRON_INGOT)==2 && sum(west)+sum(east)==4,"duplex restart");
            log("five-pipe duplex after restart PASS");
            log("pipe restart PASS");return true;
        }
        if(tick==130)setup();
        if(tick>=131 && tick<=260){
            for(int i=0;i<N;i++){
                check(sum(to[i])==1024 && sum(from[i])==0,"item throughput "+i+" tick="+tick+" got="+sum(to[i]));
                to[i].clearContent();
            }
            media.verifyPairs(N);
        }
        if(tick>=130 && tick<260)for(int i=0;i<N;i++){
            for(int j=0;j<16;j++)from[i].setItem(j,stack(IRON_INGOT,64));
            media.prepare(i);
        }
        int age=tick%130;
        if(age==30)stamp=System.nanoTime();
        if(age>30 || age==0 && tick>0){
            var history=server.getTickTimesNanos();
            times[age==0?99:age-31]=history[(server.getTickCount()-1)%history.length];
            if(age==0){
                Arrays.sort(times);
                log(String.format(Locale.ROOT,"pipe n=%d TPS=%.3f mean=%.3f p95=%.3f max=%.3f",tick==130?0:N,1e11/(System.nanoTime()-stamp),Arrays.stream(times).average().orElseThrow()/1e6,times[94]/1e6,times[99]/1e6));
            }
        }
        if(tick==260){
            var start=(PipeEntity)level.getBlockEntity(POS);
            check(start.ports.get(Direction.WEST).pending.getCount()==9,"pending under backpressure");
            Files.writeString(Path.of("pipe.id"),"ok");
            return true;
        }
        return false;
    }
}
