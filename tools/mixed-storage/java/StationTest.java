package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.network.*;
import net.minecraft.core.*;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import com.zhuyuhang.beyondemc.craft.Workshop;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.*;
import java.nio.file.*;
import static net.minecraft.world.item.Items.*;
import static com.zhuyuhang.beyondemc.station.Face.*;

public class StationTest {
    static void check(boolean ok,String note){if(!ok)throw new AssertionError(note);}
    static void log(String msg){BeyondEmc.LOGGER.info("STATION_TEST {}",msg);}
    static ItemStack stack(Item i,int n){return new ItemStack(i,n);}
    static ItemStackKey key(Item i){return new ItemStackKey(stack(i,1));}
    static long count(DimensionsNet n,Item i){return n.getUnifiedStorage().getStackByKey(key(i)).amount();}
    static void put(DimensionsNet n,Item i,int amount){check(Transfer.insert(n,stack(i,amount),true,false)==amount,"put");}
    static final BlockPos POS=new BlockPos(1,240,1);
    static final int E=Direction.EAST.ordinal(),W=Direction.WEST.ordinal();
    static Rule named(int i){
        var s=stack(PAPER,1);
        s.set(DataComponents.CUSTOM_NAME,Component.literal("Template "+i));
        return new Rule(s);
    }
    private static void largeList(StationEntity be,DimensionsNet net){
        var access=be.getLevel().registryAccess();
        var f=new Face();f.direction=3;f.connection=PIPE;
        f.out=new Rule[SIZE*120];f.in=new Rule[SIZE*120];
        for(int i=0;i<f.out.length;i++){
            f.out[i]=named(i);f.in[i]=named(10000+i);
        }
        f.out[3211].target=200;f.out[3211].low=25;
        f.in[3211].physical=true;
        var encoded=f.save(access);
        f=Face.read(encoded,access);
        check(f.pages()==120 && f.out[3211].target==200 && f.in[3211].physical,"large list save");
        check(StationPackets.fits(f.page(access,119)),"page payload");
        var more=Face.read(f.page(access,120),access);
        more.out[1]=new Rule(stack(IRON_INGOT,1));
        more.in[1]=new Rule(stack(GOLD_INGOT,1));more.in[1].physical=true;
        f=f.edit(more.save(access),access,120);
        check(f.pages()==121 && f.out[3211].target==200,"extend");
        try{f.edit(more.save(access),access,118);throw new AssertionError("duplicate allowed");}
        catch(IllegalArgumentException expected){}
        try{f.edit(more.save(access),access,Integer.MAX_VALUE);throw new AssertionError("unbounded page");}
        catch(IllegalArgumentException expected){}
        int side=Direction.SOUTH.ordinal();
        be.faces[side]=f;be.changed(side);
        var h=be.port(Direction.SOUTH);
        check(h.getSlots()==121*SIZE+1,"handler width");
        check(h.extractItem(3241,1,true).getCount()==1,"high export");
        check(h.isItemValid(h.getSlots()-1,stack(GOLD_INGOT,1)) && !h.isItemValid(h.getSlots()-1,stack(IRON_INGOT,1)),"high input");
        check(f.sender(named(3211).item)==f.out[3211],"high output lookup");
        check(f.receiver(named(13211).item)==f.in[3211],"high input lookup");
        check(h.insertItem(h.getSlots()-1,stack(GOLD_INGOT,1),true).isEmpty() && count(net,GOLD_INGOT)==0,"high input simulation");
        var copy=new StationEntity(POS,be.getBlockState());
        StationPackets.paste(copy,be.templates(access),0,1,access);
        check(copy.faces[W].out[3241].item.is(IRON_INGOT),"copy/rotate extra pages");
        var world=(net.minecraft.server.level.ServerLevel)be.getLevel();
        var extra=new BlockPos(6,232,6);
        world.setBlockAndUpdate(extra,Station.BLOCK.get().defaultBlockState());
        world.setBlockAndUpdate(extra.east(),Blocks.BARREL.defaultBlockState());
        var active=(StationEntity)world.getBlockEntity(extra);
        active.bind(net);
        var sending=active.faces[E]=Face.read(f.save(access),access);
        sending.connection=ACTIVE;sending.direction=SEND;
        for(var rule:sending.out)if(rule!=null)rule.buy=false;
        sending.out[3241].keep=122;sending.out[3241].low=1;sending.out[3241].target=3;
        active.armed=true;active.changed();
        var target=(BarrelBlockEntity)world.getBlockEntity(extra.east());
        for(int i=0;i<600 && sum(target)==0;i++)active.work();
        check(sum(target)==1 && count(net,IRON_INGOT)==122,"last page active transfer");
        var bits=active.saveWithoutMetadata(access).getLongArray("fillingBits"+E);
        check(java.util.BitSet.valueOf(bits).get(3241),"last page refill latch");
        target.clearContent();put(net,IRON_INGOT,1);
        world.removeBlock(extra,false);world.removeBlock(extra.east(),false);
        log("bounded rotation to rule 3242 and refill latch PASS");
        var drop=Block.getDrops(be.getBlockState(),world,POS,be).getFirst();
        var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),world.registryAccess());
        try{
            ItemStack.STREAM_CODEC.encode(buf,drop);
            check(buf.readableBytes()<1024,"large configuration leaked into item");
            var item=ItemStack.STREAM_CODEC.decode(buf);
            var tag=item.get(DataComponents.CUSTOM_DATA).copyTag();
            check(tag.equals(StationTemplates.pack(world,be.templates(access))),"deduplicate templates");
            var barrel=(BarrelBlockEntity)world.getBlockEntity(POS.west());
            barrel.clearContent();barrel.setItem(0,item);
        }finally{buf.release();}
        f.direction=0;be.changed(side);
        log("large list 3241+3241, page edit, duplicate, rotate, capabilities PASS");
    }
    static int sum(BarrelBlockEntity h){
        int total=0;
        for(int i=0;i<27;i++)total+=h.getItem(i).getCount();
        return total;
    }
    private static int measured;
    private static long beforeStone,firstTick;
    private static final int ROUNDS=100;
    private static boolean live(net.minecraft.server.level.ServerLevel world,int tick){
        var be=(StationEntity)world.getBlockEntity(POS);
        var net=be.network();
        var dest=(BarrelBlockEntity)world.getBlockEntity(POS.east());
        var source=(BarrelBlockEntity)world.getBlockEntity(POS.west());
        if(tick==0){
            world.setChunkForced(0,0,true);
            for(int i=0;i<6;i++)be.faces[i]=new Face();
            var f=be.faces[E];f.direction=SEND;
            f.out[0]=new Rule(stack(IRON_INGOT,1));f.out[0].buy=false;
            var g=be.faces[W];g.direction=RECEIVE;
            g.in[0]=new Rule(stack(STONE,1));g.in[0].physical=true;
            be.changed();
            put(net,IRON_INGOT,ROUNDS*1024);
            beforeStone=count(net,STONE);
        }else{
            if(measured==0 && sum(dest)==0 && tick<100)return false;
            if(measured==0)firstTick=world.getGameTime();
            check(world.getGameTime()==firstTick+measured && sum(dest)==1024 && sum(source)==704,
                    "live tick "+tick+" sent="+sum(dest)+" source="+sum(source));
            if(++measured==ROUNDS){
                check(count(net,IRON_INGOT)==132 && count(net,STONE)==beforeStone+1024*ROUNDS,"live balance");
                log("live ticks="+measured+" out=102400 in=102400 ironAfter=132");
                be.armed=false;be.changed();
                world.setChunkForced(0,0,false);
                return true;
            }
        }
        dest.clearContent();
        for(int i=0;i<27;i++)source.setItem(i,stack(STONE,64));
        return false;
    }
    public static boolean run(MinecraftServer server,int tick)throws Exception{
        var world=server.overworld();
        var flag=Path.of("station.id");
        if(tick>0)return live(world,tick);
        world.getChunkAt(POS);
        if(Files.exists(flag)){
            var n=DimensionsNet.getNetFromId(Integer.parseInt(Files.readString(flag)));
            var be=(StationEntity)world.getBlockEntity(POS);
            check(be!=null && be.network()==n && be.armed && be.faces[E].out[0].item.is(IRON_INGOT),"restart config");
            var large=be.faces[Direction.SOUTH.ordinal()];
            check(large.pages()==121 && large.out[3241].item.is(IRON_INGOT) && large.in[3241].physical
                    && large.out[3211].low==25,"121 pages after restart");
            log("large list restart 121 pages PASS");
            var drop=((BarrelBlockEntity)world.getBlockEntity(POS.west())).getItem(0);
            var pos=POS.south(3);
            var block=Station.BLOCK.get();
            world.setBlockAndUpdate(pos,block.defaultBlockState());
            block.setPlacedBy(world,pos,block.defaultBlockState(),FakePlayerFactory.getMinecraft(world),drop);
            var placed=(StationEntity)world.getBlockEntity(pos);
            check(!placed.armed && placed.faces[Direction.SOUTH.ordinal()].out[3241].item.is(IRON_INGOT),"re-place archive");
            world.removeBlock(pos,false);
            log("large template drop packet + archive restart + re-place PASS");
            log("pre-recovery iron="+count(n,IRON_INGOT)+" pending="+be.pending.getCount()+" hopper="+count(n,HOPPER)+" planks="+(count(n,OAK_PLANKS)+count(n,BIRCH_PLANKS)));
            check(count(n,IRON_INGOT)==123 && be.pending.getCount()==9,"restart count");
            n.getUnifiedStorage().setSlotCapacity(Long.MAX_VALUE);
            be.work();
            check(count(n,IRON_INGOT)==132 && be.clear(),"restored pending");
            var red=be.port(Direction.UP);
            check(red.extractItem(0,64,false).getCount()==5 && red.extractItem(0,64,false).isEmpty(),"pulse once after restart");
            var port=world.getCapability(Capabilities.FluidHandler.BLOCK,POS,Direction.UP);
            check(port!=null && port.drain(100,FluidAction.EXECUTE).getAmount()==50
                && port.drain(100,FluidAction.EXECUTE).isEmpty(),"water recovery");
            var waterKey=new FluidStackKey(new FluidStack(Fluids.WATER,1));
            check(n.getUnifiedStorage().getStackByKey(waterKey).amount()==79,"water after restart");
            log("restart pulse=5 waterPulse=50 recovered=6 left=79");
            log("restart config=true stock=123 pending=9 after=132");
            return live(world,0);
        }
        var player=FakePlayerFactory.getMinecraft(world);
        var net=DimensionsNet.createNewNetForPlayer(player,Long.MAX_VALUE,10000);
        if(Boolean.getBoolean("mixed.logistics")){
            Class.forName("com.zhuyuhang.beyondemc.station.LogisticsTest")
                .getMethod("run",net.minecraft.server.level.ServerLevel.class,DimensionsNet.class)
                .invoke(null,world,net);
            NetEmcAccessor.spendEmc(net,NetEmcAccessor.getEmc(net));
        }
        world.setBlockAndUpdate(POS,Station.BLOCK.get().defaultBlockState());
        world.setBlockAndUpdate(POS.east(),Blocks.BARREL.defaultBlockState());
        world.setBlockAndUpdate(POS.west(),Blocks.BARREL.defaultBlockState());
        var be=(StationEntity)world.getBlockEntity(POS);
        var dest=(BarrelBlockEntity)world.getBlockEntity(POS.east());
        var source=(BarrelBlockEntity)world.getBlockEntity(POS.west());
        be.bind(net);
        var pipe=world.getCapability(Capabilities.ItemHandler.BLOCK,POS,Direction.EAST);
        check(pipe!=null && pipe.extractItem(0,64,true).isEmpty(),"disabled");
        be.armed=true;
        var f=be.faces[E];f.direction=SEND;f.out[0]=new Rule(stack(IRON_INGOT,1));
        var g=be.faces[W];g.direction=RECEIVE;g.filter=1;
        g.in[0]=new Rule(stack(STONE,1));g.in[0].physical=true;
        be.changed();
        int rounds=100;
        put(net,IRON_INGOT,1024*rounds);
        long elapsed=0;
        for(int t=0;t<rounds;t++){
            dest.clearContent();
            for(int j=0;j<27;j++)source.setItem(j,stack(STONE,64));
            long start=System.nanoTime();
            be.work();
            elapsed+=System.nanoTime()-start;
            check(sum(dest)==1024 && sum(source)==704,"rate "+sum(dest)+"/"+sum(source));
        }
        check(count(net,IRON_INGOT)==0 && count(net,STONE)==1024*rounds,"balance");
        log("barrels out=1024 in=1024 per tick rounds="+rounds+" mean_us="+elapsed/1000/rounds);
        source.clearContent();dest.clearContent();
        g.direction=0;
        f.direction=3;f.filter=1;f.out[0].target=64;f.out[0].low=16;
        put(net,IRON_INGOT,120);f.out[0].keep=100;
        net.getUnifiedStorage().insert(key(IRON_INGOT),90,false);
        long total=NetEmcAccessor.getEmc(net),price=total/90;
        check(price>0,"unit");
        NetworkData.of(net).setReserve(46*price);
        check(pipe.extractItem(0,64,true).getCount()==64 && NetEmcAccessor.getEmc(net)==total,"free simulation");
        be.work();
        check(sum(dest)==64 && count(net,IRON_INGOT)==100 && NetEmcAccessor.getEmc(net)==46*price,"20+44 and no loop");
        check(pipe.extractItem(0,1,false).isEmpty(),"reserve");
        check(pipe.insertItem(SIZE,stack(IRON_INGOT,1),false).getCount()==1,"reverse");
        NetworkData.of(net).setReserve(0);
        NetworkData.of(net).update(PanelAction.PERMISSION,"STATION",0);
        check(pipe.extractItem(0,1,true).isEmpty(),"permission");
        NetworkData.of(net).update(PanelAction.PERMISSION,"STATION",1);
        check(pipe.extractItem(0,1,false).getCount()==1 && NetEmcAccessor.getEmc(net)==45*price,"pipe");
        log("simulation=true mixed=20+44 keep=100 reserve=true permission=true reverse=blocked");
        f.out[0].keep=0;
        dest.clearContent();
        for(int i=0;i<27;i++)dest.setItem(i,stack(STONE,64));
        f.direction=SEND;f.out[0].target=0;
        be.changed();be.work();
        check(NetEmcAccessor.getEmc(net)==45*price && count(net,IRON_INGOT)==100,"full");
        var reject=new ItemStackHandler(1){
            @Override public ItemStack insertItem(int idx,ItemStack s,boolean sim){return sim?ItemStack.EMPTY:s;}
        };
        check(Transfer.offer(net,f.out[0],120,false,reject,0,be)==0,"reject");
        check(NetEmcAccessor.getEmc(net)==45*price && count(net,IRON_INGOT)==100,"refund");
        log("full=true rejectionRefund=true");
        check(world.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath("beyondemc","station")).isPresent(),"recipe");
        var access=world.registryAccess();
        var testPos=POS.south(3);
        var block=Station.BLOCK.get();
        world.setBlockAndUpdate(testPos,block.defaultBlockState());
        var copy=(StationEntity)world.getBlockEntity(testPos);
        StationPackets.paste(copy,be.templates(access),0,1,access);
        check(copy.network()==null && copy.faces[Direction.SOUTH.ordinal()].out[0].item.is(IRON_INGOT),"rotate");
        StationPackets.paste(copy,f.save(access),E,0,access);
        check(copy.faces[E].out[0].target==0 && copy.faces[E].out[0].low==0,"single paste");
        copy.bind(net);copy.armed=true;
        var drop=Block.getDrops(copy.getBlockState(),world,testPos,copy).getFirst();
        var tag=drop.get(DataComponents.CUSTOM_DATA).copyTag();
        check(!tag.contains("network") && !tag.contains("armed") && tag.contains("templates"),"drop data");
        world.removeBlock(testPos,false);
        world.setBlockAndUpdate(testPos,block.defaultBlockState());
        block.setPlacedBy(world,testPos,block.defaultBlockState(),player,drop);
        var rebuilt=(StationEntity)world.getBlockEntity(testPos);
        check(!rebuilt.armed && rebuilt.faces[E].out[0].item.is(IRON_INGOT) &&
            rebuilt.port(Direction.EAST).getStackInSlot(0).isEmpty(),"rebuild");
        world.removeBlock(testPos,false);
        log("recipe=true rotate=true drop=true rebindPaused=true");
        var sample=new Rule(stack(OAK_PLANKS,1));
        var styled=stack(OAK_PLANKS,1);
        styled.set(DataComponents.CUSTOM_NAME,Component.literal("sample"));
        check(!sample.matches(styled),"component");
        sample.match=1;
        check(sample.matches(styled) && !sample.matches(stack(BIRCH_PLANKS,1)),"id");
        sample.match=2;sample.tag="minecraft:planks";sample.keep=8;sample.physical=true;
        g.in[0]=sample;g.direction=RECEIVE;g.filter=0;
        var input=be.port(Direction.WEST);
        check(input.insertItem(SIZE,stack(STONE,1),false).getCount()==1,"whitelist");
        check(input.insertItem(SIZE,stack(BIRCH_PLANKS,3),true).isEmpty() && count(net,BIRCH_PLANKS)==0,"simulate in");
        source.setItem(0,stack(OAK_PLANKS,6));source.setItem(1,stack(BIRCH_PLANKS,12));
        be.changed();be.work();
        check(sum(source)==8 && count(net,BIRCH_PLANKS)+count(net,OAK_PLANKS)==10,"tag keep");
        g.filter=2;
        check(!input.isItemValid(SIZE,stack(OAK_PLANKS,1)) && input.isItemValid(SIZE,stack(STONE,1)),"blacklist");
        g.direction=0;
        dest.clearContent();
        f.out[1]=new Rule(stack(STONE,1));f.out[1].priority=true;
        f.rate=7;
        be.changed();be.work();
        check(sum(dest)==7 && count(net,IRON_INGOT)==100,"priority");
        f.out[1]=null;f.rate=0;
        f.connection=PIPE;
        f.out[0].keep=100;f.out[0].buy=false;
        check(pipe.getStackInSlot(0).isEmpty(),"physical only");
        f.out[0].buy=true;
        var partial=new ItemStackHandler(1){
            @Override public int getSlotLimit(int slot){return 3;}
        };
        check(Transfer.offer(net,f.out[0],12,false,partial,0,be)==3 && partial.getStackInSlot(0).getCount()==3
                && NetEmcAccessor.getEmc(net)==42*price,"partial refund");
        dest.clearContent();
        f.connection=ACTIVE;f.out[0].target=64;f.out[0].low=16;
        f.out[0].keep=0;f.out[0].buy=false;
        be.changed();be.work();
        check(sum(dest)==64,"refill");
        for(int j=0;j<27;j++)if(!dest.getItem(j).isEmpty()){dest.removeItem(j,1);break;}
        be.work();
        check(sum(dest)==63,"no top-up until trigger");
        put(net,IRON_INGOT,64);
        f.connection=PIPE;f.out[0].target=0;f.out[0].buy=true;
        log("refill=64 afterConsumption=63");
        log("components=true tagKeep=8 blacklist=true priority=true partialRefund=true");
        var top=be.faces[Direction.UP.ordinal()];
        top.direction=SEND;top.connection=PIPE;top.out[0]=new Rule(stack(STONE,1));
        var red=be.port(Direction.UP);
        top.redstone=1;
        check(red.getStackInSlot(0).isEmpty(),"requires power");
        top.redstone=2;
        check(!red.getStackInSlot(0).isEmpty(),"inverted");
        top.redstone=3;top.batch=7;
        var water=top.channels[ResourceChannel.FLUID];
        water.direction=SEND;water.connection=PIPE;water.out="minecraft:water";water.rate=63;
        be.changed();
        var waterKey=new FluidStackKey(new FluidStack(Fluids.WATER,1));
        check(net.getUnifiedStorage().insert(waterKey,100,false).amount()==0,"water supply");
        var port=world.getCapability(Capabilities.FluidHandler.BLOCK,POS,Direction.UP);
        check(port!=null && port.drain(99,FluidAction.EXECUTE).isEmpty(),"water pulse locked");
        world.setBlockAndUpdate(POS.above(),Blocks.REDSTONE_BLOCK.defaultBlockState());
        be.work();
        check(port.drain(13,FluidAction.EXECUTE).getAmount()==13,"water pulse first");
        check(red.extractItem(0,2,false).getCount()==2,"pulse first");
        be.work();
        check(red.extractItem(0,64,true).getCount()==5,"pulse held");
        check(Workshop.canSupply(world,key(ENDER_CHEST)),"ender chest recipe");
        check(Workshop.stationSupply(net,player.getUUID(),key(ENDER_CHEST),0,0).startsWith("尚未"),"supply query");
        Workshop.stationSupply(net,player.getUUID(),key(ENDER_CHEST),4,2);
        check(Workshop.stationSupply(net,player.getUUID(),key(ENDER_CHEST),8,4).startsWith("已有常备 2 → 4"),"no overwrite");
        log("redstone=true pulseRemaining=5 supply=true");
        put(net,IRON_INGOT,23);
        largeList(be,net);
        be.armed=false;
        net.getUnifiedStorage().setSlotCapacity(123);
        be.returnResource(net,waterKey,42);
        check(!be.clear() && net.getUnifiedStorage().getStackByKey(waterKey).amount()==123,"partial water overflow");
        be.pending=stack(IRON_INGOT,9);be.raw=true;
        be.armed=true;
        be.faces[E].connection=PIPE;
        be.setChanged();net.setDirty();
        Files.writeString(flag,""+net.getId());
        log("ready for restart");
        return true;
    }
}
