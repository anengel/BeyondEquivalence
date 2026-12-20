package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.items.IItemHandler;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore;
import java.util.*;
import java.nio.file.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import static net.minecraft.world.item.Items.*;
import static com.zhuyuhang.beyondemc.station.StationTest.*;
import static com.zhuyuhang.beyondemc.station.Face.*;

/** Isolated real-tick benchmark. No direct calls to StationEntity.work(). */
public final class StationBenchmark {
    private static final int MAX=128, WARM=40, N=160;
    private enum Mode { BASE, PAUSED, IDLE, BLOCKED, MOVE, EMC, SCAN, MEDIA, ALL }
    private record Phase(Mode mode,int stations) {
        boolean moving(){return mode==Mode.MOVE || mode==Mode.EMC || mode==Mode.ALL;}
        boolean media(){return mode==Mode.MEDIA || mode==Mode.ALL;}
    }
    private static final boolean DENSE=Boolean.getBoolean("mixed.dense");
    private static final Map<Item,Long> prices=new IdentityHashMap<>();
    private static final Item[] physical=new Item[SIZE];
    private static final IItemHandler[] ports=new IItemHandler[MAX];
    public interface Resources {
        void setup(StationEntity be,int i);
        void prepare(int i);
        void verify(int n);
    }
    private static Resources resources;
    private static final Phase[] tests=Boolean.getBoolean("mixed.media")?new Phase[]{
        new Phase(Mode.BASE,0),new Phase(Mode.MEDIA,1),new Phase(Mode.MEDIA,64),new Phase(Mode.MOVE,64),
        new Phase(Mode.ALL,64),new Phase(Mode.ALL,MAX),new Phase(Mode.BASE,0)
    }:DENSE?new Phase[]{
        new Phase(Mode.BASE,0),new Phase(Mode.BLOCKED,MAX),new Phase(Mode.SCAN,MAX),
        new Phase(Mode.MOVE,64),new Phase(Mode.EMC,64),new Phase(Mode.BASE,0)
    }:new Phase[]{
        new Phase(Mode.BASE,0), new Phase(Mode.PAUSED,MAX), new Phase(Mode.IDLE,MAX),
        new Phase(Mode.BLOCKED,MAX), new Phase(Mode.MOVE,1), new Phase(Mode.MOVE,16),
        new Phase(Mode.MOVE,64), new Phase(Mode.MOVE,MAX), new Phase(Mode.EMC,64),
        new Phase(Mode.MOVE,64), new Phase(Mode.BASE,0)
    };
    private static final BarrelBlockEntity[] from=new BarrelBlockEntity[MAX], to=new BarrelBlockEntity[MAX];
    private static final long[] nanos=new long[N], fixture=new long[N], duration=new long[N];
    private static final StringBuilder csv=new StringBuilder("phase,mode,stations,sample,server_ns,fixture_ns,elapsed_ns,each_direction\n");
    private static DimensionsNet net;
    private static int phase, age;
    private static long start, overhead, prevStone, prevIron, prevEmc, price;
    private static BlockPos pos(int i){return new BlockPos(1+4*(i%4),240+2*(i/32),1+2*((i/4)%8));}

    private static Item sample(String group,int index){
        var item=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("beyondemc",group+"_"+index));
        check(item!=AIR,"missing benchmark item");
        return item;
    }
    private static void init(ServerLevel level){
        level.setChunkForced(0,0,true);
        level.getChunkAt(pos(0));
        net=DimensionsNet.createNewNetForPlayer(FakePlayerFactory.getMinecraft(level),Long.MAX_VALUE,10000);
        net.getUnifiedStorage().insert(key(IRON_INGOT),1,false);
        price=NetEmcAccessor.getEmc(net);
        check(price>0,"iron price");
        NetEmcAccessor.addEmc(net,price*100_000_000L);
        put(net,IRON_INGOT,200_000_000);
        if(DENSE){
            NetEmcAccessor.addEmc(net,100_000_000_000L);
            prices.put(IRON_INGOT,price);
            for(int j=0;j<SIZE;j++){
                prices.put(sample("priced",2900+j),2901L+j);
                physical[j]=sample("plain",j);
            }
            for(int i=0;i<3000;i++){
                put(net,sample("plain",i),i<SIZE?20_000_000:64);
                var result=net.getUnifiedStorage().insert(key(sample("priced",i)),1,false);
                check(result.amount()==0,"bulk insert");
            }
            check(NetKnowledgeStore.snapshot(net).size()==3001,"learned items");
        }
        for(int i=0;i<MAX;i++){
            BlockPos p=pos(i);
            for(var q:List.of(p.east(),p.west()))level.setBlockAndUpdate(q,Blocks.BARREL.defaultBlockState());
            from[i]=(BarrelBlockEntity)level.getBlockEntity(p.west());
            to[i]=(BarrelBlockEntity)level.getBlockEntity(p.east());
        }
    }
    private static void setup(ServerLevel level,Phase test){
        if(DENSE)check(ItemMaterializer.currentEntries(net).size()==512,"materialized limit");
        for(int i=0;i<MAX;i++){
            var p=pos(i);
            from[i].clearContent();to[i].clearContent();
            if(i>=test.stations){level.removeBlock(p,false);continue;}
            level.setBlockAndUpdate(p,Station.BLOCK.get().defaultBlockState());
            var be=(StationEntity)level.getBlockEntity(p);
            be.bind(net);
            var send=be.faces[E]=new Face();
            send.direction=SEND;send.out[0]=new Rule(stack(test.mode==Mode.IDLE?GOLD_INGOT:IRON_INGOT,1));
            if(test.mode==Mode.EMC)send.out[0].keep=Integer.MAX_VALUE;
            var receive=be.faces[W]=new Face();
            receive.direction=RECEIVE;receive.in[0]=new Rule(stack(STONE,1));receive.in[0].physical=true;
            if(DENSE){
                // Items priced above 2900 EMC are outside the cheapest 512.
                for(int j=1;j<SIZE;j++){
                    send.out[j]=new Rule(stack(test.mode==Mode.MOVE?physical[j]:sample("priced",2900+j),1));
                    receive.in[j]=new Rule(stack(sample("plain",j),1));
                }
                if(test.mode==Mode.SCAN){
                    send.out[0]=new Rule(stack(sample("priced",2900),1));
                    send.connection=PIPE;
                    receive.direction=0;
                    ports[i]=be.port(Direction.EAST);
                }
            }
            if(test.media()){
                if(!test.moving())send.direction=receive.direction=0;
                resources.setup(be,i);
            }
            be.armed=test.mode!=Mode.PAUSED;be.changed();
            if(test.mode==Mode.BLOCKED)for(int j=0;j<27;j++)to[i].setItem(j,stack(STONE,64));
        }
    }
    private static void prepare(Phase test){
        if(test.media())for(int i=0;i<test.stations;i++)resources.prepare(i);
        if(!test.moving())return;
        for(int i=0;i<test.stations;i++){
            to[i].clearContent();
            for(int j=0;j<16;j++)from[i].setItem(j,stack(STONE,64));
        }
    }
    private static void account(Phase test,boolean verify){
        long stone=count(net,STONE),iron=count(net,IRON_INGOT),emc=NetEmcAccessor.getEmc(net);
        if(DENSE)for(Item item:physical)iron+=count(net,item);
        if(verify){
            if(test.media())resources.verify(test.stations);
            long expected=test.moving()?1024L*test.stations:0;
            long cost=test.mode==Mode.EMC?expected*price:0;
            if(DENSE && test.mode==Mode.EMC){
                cost=0;
                for(int i=0;i<test.stations;i++)for(int j=0;j<27;j++){
                    var stack=to[i].getItem(j);
                    if(!stack.isEmpty())cost+=prices.get(stack.getItem())*stack.getCount();
                }
            }
            check(stone-prevStone==expected && prevIron-iron==(test.mode==Mode.EMC?0:expected)
                    && prevEmc-emc==cost,
                    "throughput "+test+" age="+age+" stone="+(stone-prevStone)+" iron="+(prevIron-iron)+" cost="+(prevEmc-emc));
            if(test.moving())for(int i=0;i<test.stations;i++)
                check(sum(to[i])==1024 && sum(from[i])==0,"barrel "+i);
        }
        prevStone=stone;prevIron=iron;prevEmc=emc;
    }
    private static void report(Phase test){
        for(int i=0;i<N;i++)csv.append(phase).append(',').append(test.mode).append(',').append(test.stations)
                .append(',').append(i).append(',').append(nanos[i]).append(',').append(fixture[i]).append(',')
                .append(duration[i]).append(',').append(test.moving()?1024*test.stations:0).append('\n');
        Arrays.sort(nanos);
        log(String.format(Locale.ROOT,"TPS phase=%d %s n=%d ticks=%d tps=%.3f mean=%.4f p50=%.4f p95=%.4f max=%.4f fixture=%.4f over50=%d",
                phase,test.mode,test.stations,N,N*1e9/Arrays.stream(duration).sum(),
                Arrays.stream(nanos).average().orElseThrow()/1e6,nanos[N/2-1]/1e6,nanos[N*95/100-1]/1e6,nanos[N-1]/1e6,
                Arrays.stream(fixture).average().orElseThrow()/1e6,Arrays.stream(nanos).filter(x->x>50_000_000).count()));
    }
    public static boolean tick(MinecraftServer server,int step) throws Exception {
        long now=System.nanoTime();
        var level=server.overworld();
        if(step==0){
            if(Boolean.getBoolean("mixed.media"))
                resources=(Resources)Class.forName("com.zhuyuhang.beyondemc.station.MediaTest").getConstructor().newInstance();
            init(level);
        }
        if(step<60)return false;
        var test=tests[phase];
        if(age>WARM){
            int idx=age-WARM-1;
            long[] history=server.getTickTimesNanos();
            nanos[idx]=history[(server.getTickCount()-1)%history.length];
            fixture[idx]=overhead;
            duration[idx]=now-start;
            check(nanos[idx]>=overhead,"server sample alignment");
        }
        if(age>=WARM)account(test,age>WARM);
        if(age==WARM+N){
            report(test);
            if(++phase==tests.length){
                Files.writeString(Path.of("station-tps.csv"),csv);
                level.setChunkForced(0,0,false);
                return true;
            }
            test=tests[phase];age=0;
        }
        if(age==0)setup(level,test);
        prepare(test);
        start=now;overhead=System.nanoTime()-now;age++;
        // The external scanner is the load under test, outside fixture accounting.
        if(test.mode==Mode.SCAN){
            int seen=0;
            for(int i=0;i<test.stations;i++)
                for(int j=0;j<SIZE;j++)seen+=ports[i].getStackInSlot(j).getCount();
            check(seen==test.stations*SIZE*64,"virtual stock");
        }
        return false;
    }
}
