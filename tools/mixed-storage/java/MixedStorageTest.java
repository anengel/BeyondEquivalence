package com.zhuyuhang.beyondemc.mixedtest;

import com.wintercogs.beyonddimensions.api.capability.helper.unordered.ItemUnifiedStorageHandler;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.StackHandler;
import com.wintercogs.beyonddimensions.common.menu.NetInterfaceAccess;
import com.zhuyuhang.beyondemc.config.BeyondEmcConfig;
import com.zhuyuhang.beyondemc.core.EmcAvailability;
import com.zhuyuhang.beyondemc.emc.EmcItemKey;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.exchange.KnowledgeSyncPacket;
import com.zhuyuhang.beyondemc.client.ClientKnowledgeCache;
import com.zhuyuhang.beyondemc.exchange.RecipeBudget;
import com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import io.netty.buffer.Unpooled;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.api.proxy.IEMCProxy;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import net.neoforged.neoforge.common.util.FakePlayerFactory;
import com.zhuyuhang.beyondemc.network.*;
import com.wintercogs.beyonddimensions.common.init.BDItems;
import com.wintercogs.beyonddimensions.common.init.BDDataComponents;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static com.zhuyuhang.beyondemc.mixedtest.TestItems.N;

@EventBusSubscriber(modid = BeyondEmc.MOD_ID)
public final class MixedStorageTest {
    private record Row(ItemStackKey key, ItemInfo info, int price, int quantity) {}
    private static final List<Row> rows = new ArrayList<>();
    private static final Set<ItemInfo> learned = new HashSet<>();
    private static DimensionsNet net;
    private static int step;
    private static long balance, refreshStart;
    private static int cap, zeroPreviews, missedTransfers;

    private static void log(String text) { BeyondEmc.LOGGER.info("MIXED_TEST {}", text); }
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
    private static long actual() { return NetEmcAccessor.getEmc(net); }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Pre event) {
        if (!EmcAvailability.isReady() || step < 0) return;
        try {
            if(Boolean.getBoolean("mixed.pipe")){
                if((boolean)Class.forName("com.zhuyuhang.beyondemc.station.PipeTest")
                        .getMethod("tick",net.minecraft.server.MinecraftServer.class,int.class).invoke(null,event.getServer(),step++)){
                    step=-1;log("PASS pipe");
                }
                return;
            }
            if(Boolean.getBoolean("mixed.tps")){
                if(com.zhuyuhang.beyondemc.station.StationBenchmark.tick(event.getServer(),step++)){
                    step=-1;log("PASS tps");
                }
                return;
            }
            if(Boolean.getBoolean("mixed.station")){
                if(com.zhuyuhang.beyondemc.station.StationTest.run(event.getServer(),step++)){
                    step=-1;log("PASS station");
                }
                return;
            }
            if(Boolean.getBoolean("mixed.restart")){
                if(com.zhuyuhang.beyondemc.craft.CraftingTest.restart(event.getServer(),step++)){
                    step=-1;
                    log("PASS restart");
                }
                return;
            }
            var access = event.getServer().registryAccess();
            switch (step++) {
                case 0 -> insert();
                case 1 -> {
                    check(ItemMaterializer.refreshCount()-refreshStart == 1, "expected single refresh");
                    verify("inserted", false);
                    roundTrip(access);
                    verify("reloaded", false);
                    benchmark();
                    capability();
                    withdraw();
                }
                case 2 -> {
                    verify("partial", true);
                    drain();
                }
                case 3 -> {
                    check(actual()==0 && ItemMaterializer.currentEntries(net).isEmpty(), "balance/materialized after drain");
                    check(net.getUnifiedStorage().getStorage().stream().noneMatch(k -> k.amount()>0), "leftover stock");
                    check(NetKnowledgeStore.snapshot(net).equals(learned), "knowledge after drain");
                    for (var r : rows) check(net.getUnifiedStorage().extract(r.key(),1,false,false).amount()==0, "overdraw "+r.info());
                    log("drain stock=0 emc=0 materialized=0 learned="+learned.size()+" overdrawRejected="+rows.size());
                    boundaries();
                    step=-1;
                    learnAfterBulkLoad(access);
                    features(access,event.getServer());
                    settingsAndBudget(event.getServer());
                    filterOutput(access);
                    learning();
                    balls();
                    devices(event.getServer());
                    if(Boolean.getBoolean("mixed.storage")) Class.forName("com.zhuyuhang.beyondemc.mixedtest.StorageCheck")
                            .getDeclaredMethod("test",net.minecraft.server.MinecraftServer.class).invoke(null,event.getServer());
                    com.zhuyuhang.beyondemc.craft.CraftingTest.run(event.getServer());
                    log("accounting=PASS zeroPreviews="+zeroPreviews+" missedTransfers="+missedTransfers);
                    log(zeroPreviews==0 && missedTransfers==0 ? "PASS" : "FAIL simulation/transfer");
                }
            }
        } catch (Throwable t) {
            step=-1;
            BeyondEmc.LOGGER.error("MIXED_TEST FAIL", t);
        }
    }

    private static void insert() {
        cap=BeyondEmcConfig.maxMaterializedItems();
        int naturalPriced=0, naturalPlain=0;
        for (var item : BuiltInRegistries.ITEM) {
            if (item==Items.AIR || BuiltInRegistries.ITEM.getKey(item).getNamespace().equals(BeyondEmc.MOD_ID)) continue;
            if (IEMCProxy.INSTANCE.getSellValue(ItemInfo.fromItem(item))>0) naturalPriced++; else naturalPlain++;
        }
        log("baseRegistry positiveSellPrice="+naturalPriced+" zeroSellPrice="+naturalPlain+" cap="+cap);
        for(int i=0;i<N;i++) {
            for(boolean priced : new boolean[]{false,true}) {
                var id=ResourceLocation.fromNamespaceAndPath(BeyondEmc.MOD_ID,(priced?"priced_":"plain_")+i);
                var item=BuiltInRegistries.ITEM.get(id);
                var info=ItemInfo.fromItem(item);
                int price=priced?i+1:0;
                long sell=IEMCProxy.INSTANCE.getSellValue(info);
                check(item!=Items.AIR && sell==price && IEMCProxy.INSTANCE.getValue(info)==price, "price "+id+" sell="+sell);
                rows.add(new Row(new ItemStackKey(new ItemStack(item)),info,price,3+i%62));
                if (priced) learned.add(info);
            }
        }
        check(learned.size()==N && rows.stream().map(Row::key).distinct().count()==2*N,"distinct IDs");
        Collections.shuffle(rows,new Random(1211));
        net=new DimensionsNet(true);
        var storage=net.getUnifiedStorage();
        refreshStart=ItemMaterializer.refreshCount();
        for (Row r : rows) check(storage.insert(r.key(),r.quantity(),true).amount()==0,"preview "+r.info());
        check(actual()==0 && storage.getStorage().isEmpty() && NetKnowledgeStore.snapshot(net).isEmpty(),"simulation side effects");
        // Two passes force new slot allocation followed by a merge into every existing slot.
        for (int pass=0;pass<2;pass++) for (var r : rows) {
            int n=pass==0?1:r.quantity()-1;
            check(storage.insert(r.key(),n,false).amount()==0,"remainder "+r.info());
            balance+=(long)n*r.price();
            check(actual()==balance,"insert balance "+r.info());
        }
        check(ItemMaterializer.refreshCount()==refreshStart,"refresh during insert");
        log("simulated="+rows.size()+" realInserts="+(2*rows.size())+" duringInsertRefresh=0");
    }

    private static void verify(String stage, boolean partial) {
        var storage=net.getUnifiedStorage();
        var materialized=ItemMaterializer.currentEntries(net);
        check(actual()==balance,stage+" EMC "+actual()+" expected="+balance);
        check(NetKnowledgeStore.snapshot(net).equals(learned),stage+" knowledge");
        check(materialized.size()==Math.min(cap,N),stage+" materialized="+materialized.size());
        long total=0;
        for (Row r : rows) {
            long expected=r.price()>0?0:r.quantity()-(partial?1:0);
            long stock=storage.getStackByKey(r.key()).amount();
            check(stock==expected,stage+" stock "+r.info()+" "+stock+" expected="+expected);
            total+=stock;
            long offer=r.price()>0 && r.price()<=cap ? balance/r.price():0;
            check(materialized.getOrDefault(r.info(),0L)==offer,stage+" offer "+r.info());
        }
        log(stage+" plainTypes="+N+" plainCount="+total+" emc="+balance+" learned="+learned.size()+" materialized="+materialized.size());
    }

    private static void roundTrip(RegistryAccess access) throws Exception {
        var path=Path.of("mixed-network.dat");
        NbtIo.write(net.save(new CompoundTag(),access),path);
        net=DimensionsNet.load(Objects.requireNonNull(NbtIo.read(path)),access);
        var packet=new KnowledgeSyncPacket(net.getId(), rows.stream().filter(r->r.price()>0)
                .map(r->new KnowledgeSyncPacket.LearnedEntry(r.info(),r.price())).toList(), true);
        var received=new ArrayList<KnowledgeSyncPacket.LearnedEntry>();
        int[] packets={0};
        com.zhuyuhang.beyondemc.exchange.KnowledgeSyncNotifier.batches(packet.learned(),false,(first,batch)->{
            check(!first && batch.size()<=256,"batch size");
            var payload=new com.zhuyuhang.beyondemc.exchange.KnowledgeLearnedPacket(net.getId(),batch);
            var bytes=new RegistryFriendlyByteBuf(Unpooled.buffer(),access);
            var codec=com.zhuyuhang.beyondemc.exchange.KnowledgeLearnedPacket.STREAM_CODEC;
            try {
                codec.encode(bytes,payload);
                received.addAll(codec.decode(bytes).entries());
                packets[0]++;
            } finally {bytes.release();}
        });
        check(received.equals(packet.learned()),"batch order");
        log("learnedBatchPackets="+packets[0]);
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),access);
        try {
            KnowledgeSyncPacket.STREAM_CODEC.encode(buf,packet);
            int size=buf.readableBytes();
            check(packet.equals(KnowledgeSyncPacket.STREAM_CODEC.decode(buf)) && !buf.isReadable(),"sync codec");
            log("nbtBytes="+Files.size(path)+" knowledgePacketBytes="+size);
        } finally {buf.release();}
    }

    private static ItemStackKey ball(ItemStackKey content,long count) {
        var stack=new ItemStack(com.wintercogs.beyonddimensions.common.init.BDItems.MATTER_COMPRESS_BALL.get());
        stack.set(com.wintercogs.beyonddimensions.common.init.BDDataComponents.ISTACK_SLOTS,
                List.of(new com.wintercogs.beyonddimensions.api.storage.key.KeyAmount(content,count)));
        return new ItemStackKey(stack);
    }

    private static void balls() {
        var key=new ItemStackKey(new ItemStack(Items.IRON_INGOT));
        for (var input:List.of(key,ball(key,15),ball(ball(key,15),1))) {
            var network=new DimensionsNet(true);
            var store=network.getUnifiedStorage();
            com.zhuyuhang.beyondemc.network.NetworkData.of(network).setKeep("minecraft:iron_ingot",10);
            int count=input==key?15:1;
            long preview=store.insert(input,count,true).amount();
            check(NetEmcAccessor.getEmc(network)==0 && store.getStackByKey(key).amount()==0,"ball simulated writes");
            long rejected=store.insert(input,count,false).amount();
            check(rejected==0 && preview==0 && store.getStackByKey(key).amount()==10
                    && NetEmcAccessor.getEmc(network)==1280,"ball keep");
            log("ball preview="+preview+" rejected="+rejected+" stock="+store.getStackByKey(key).amount()+" emc="+NetEmcAccessor.getEmc(network));
        }
    }

    private static void learning() {
        var ordered=rows.stream().filter(r->r.price>0).sorted(Comparator.comparingInt(Row::price).reversed()).toList();
        for (int batch:List.of(1,50)) {
            var network=new DimensionsNet(true);
            NetEmcAccessor.addEmc(network,1000000);
            int start=N==5000?3000:2000;
            for (var r:ordered.subList(0,start)) NetKnowledgeStore.learn(network,r.info);
            ItemMaterializer.refresh(network);
            long[] times=new long[(N-start)/batch];
            for(int index=0; index<times.length; index++) {
                long begin=System.nanoTime();
                int end=start+(index+1)*batch;
                for(int j=end-batch;j<end;j++) NetKnowledgeStore.learn(network,ordered.get(j).info);
                ItemMaterializer.refresh(network);
                times[index]=(System.nanoTime()-begin)/1000;
                var applied=ItemMaterializer.currentEntries(network);
                check(applied.size()==Math.min(end,cap),"incremental size");
                for (int j=end-applied.size();j<end;j++) {
                    var r=ordered.get(j);
                    check(applied.getOrDefault(r.info,0L)==1000000/r.price,"incremental mismatch");
                }
            }
            Arrays.sort(times);
            log("learn_us n="+N+" batch="+batch+" p50="+times[times.length/2]+" p95="+times[times.length*95/100]);
        }
    }

    private static void benchmark() {
        long[] elapsed = new long[100];
        for (int i=-30;i<elapsed.length;i++) {
            if ((i&1)==0) NetEmcAccessor.addEmc(net,8192); else NetEmcAccessor.spendEmc(net,8192);
            long start=System.nanoTime();
            ItemMaterializer.refresh(net);
            if (i>=0) elapsed[i]=(System.nanoTime()-start)/1000;
        }
        Arrays.sort(elapsed);
        log("benchmark types="+2*N+" refresh_us p50="+elapsed[49]+" p95="+elapsed[94]);
        verify("bench",false);
    }

    private static void capability() {
        var handler=new ItemUnifiedStorageHandler(net.getUnifiedStorage());
        var exposed=new HashSet<ItemStackKey>();
        for(int i=0;i<handler.getSlots();i++) {
            var display=handler.getStackInSlot(i);
            if (display.isEmpty()) continue;
            var preview=handler.extractItem(i,1,true);
            check(preview.getCount()==1 && ItemStack.isSameItemSameComponents(display,preview),"bad preview slot "+i);
            check(exposed.add(new ItemStackKey(display)),"duplicate slot "+i);
        }
        for (Row r:rows) check(exposed.contains(r.key())==(r.price()<=cap),"capability "+r.info());
        check(actual()==balance,"capability simulation charged");
        log("capabilityTypes="+exposed.size()+" hiddenPriced="+(2*N-exposed.size()));
    }

    private static void withdraw() {
        var storage=net.getUnifiedStorage();
        int zeroPreview=0,hidden=0;
        Collections.shuffle(rows,new Random(903));
        for (Row r:rows) {
            var simulated=storage.extract(r.key(),1,true,false);
            long preview=simulated.amount();
            check(preview==0 || (preview==1 && simulated.key().equals(r.key())),"invalid preview "+r.info());
            if(r.price()>0 && preview==0) zeroPreview++;
            if(r.price()==0) check(preview==1,"ordinary preview "+r.info());
            check(actual()==balance,"preview charged "+r.info());
            var got=storage.extract(r.key(),1,false,false);
            check(got.amount()==1 && got.key().equals(r.key()),"delivery "+r.info()+" "+got);
            if (r.price()>cap) hidden++;
            balance-=r.price();
            check(actual()==balance,"withdraw balance "+r.info());
        }
        zeroPreviews=zeroPreview;
        log("exactKeyDelivered="+rows.size()+" hiddenDelivered="+hidden+" pricedZeroSimulationButDelivered="+zeroPreview);
    }

    private static void drain() {
        var storage=net.getUnifiedStorage();
        int viaMaterialized=0;
        for(Row r:rows) {
            var key=r.price()>0 && r.price()<=cap ? new EmcItemKey(r.info()) : r.key();
            int n=r.quantity()-1;
            var got=storage.extract(key,n,false,false);
            check(got.key().equals(r.key()) && got.amount()==n,"drain "+r.info()+" got="+got);
            if(key instanceof EmcItemKey) viaMaterialized++;
            balance-=r.price()*(long)n;
            check(actual()==balance,"drain balance "+r.info());
        }
        log("drainViaMaterialized="+viaMaterialized+" byKey="+(rows.size()-viaMaterialized));
    }

    private static void settingsAndBudget(net.minecraft.server.MinecraftServer server) {
        var network=new DimensionsNet(true);
        var a=rows.stream().filter(r->r.price()==60).findFirst().orElseThrow();
        var b=rows.stream().filter(r->r.price()==70).findFirst().orElseThrow();
        var viewers=new ArrayList<net.minecraft.server.level.ServerPlayer>();
        var clients=new ArrayList<ClientKnowledgeCache.Entry>();
        for(int i=0;i<4;i++) {
            var p=FakePlayerFactory.get(server.overworld(),new com.mojang.authlib.GameProfile(UUID.randomUUID(),"observer"+i));
            if(i<3) Grid.open(p,i==2?new DimensionsNet(true):network);
            viewers.add(p);
            ClientKnowledgeCache.accept(network.getId(),List.of(new KnowledgeSyncPacket.LearnedEntry(a.info(),60,true)),true);
            clients.add(ClientKnowledgeCache.get());
        }
        var input=List.of(new RecipeBudget.Input(List.of(a.key()),1,false));
        for(int setting:new int[]{PanelAction.RESERVE,PanelAction.PERMISSION,PanelAction.PIN,PanelAction.KEEP}) {
            var recipients=new HashSet<Integer>();
            String id=setting==PanelAction.PERMISSION?"JEI":NetworkData.id(a.info());
            PanelPacket.sendDelta(viewers,network,setting,id,setting==PanelAction.PERMISSION?0:1,(player,packet)->{
                int i=viewers.indexOf(player);
                check(packet.data().size()==3 && recipients.add(i),"delta payload");
                packet.apply(clients.get(i));
            });
            check(recipients.equals(Set.of(0,1)),"viewers "+recipients);
            for(int i=0;i<4;i++){
                var c=clients.get(i);
                check(c.learned().size()==1 && c.offer(a.key())!=null,"retained knowledge");
                check((new RecipeBudget(Map.of(),60,c).plan(input,1)==null)==(i<2),"sync reserve");
                check((new RecipeBudget(Map.of(),100,c).plan(input,1)==null)==(i<2 && setting!=PanelAction.RESERVE),"sync JEI");
            }
        }
        ClientKnowledgeCache.clear();
        for(var p:viewers) p.containerMenu=p.inventoryMenu;
        var player=viewers.getFirst();
        network.setOwner(player.getUUID());
        network.getUnifiedStorage().insert(a.key(),1,false);
        network.getUnifiedStorage().insert(b.key(),1,false);
        NetEmcAccessor.addEmc(network,870);
        check(Grid.pair(player,network,a.key(),b.key(),0) && NetEmcAccessor.getEmc(network)==1000,"stale request");
        NetEmcAccessor.addEmc(network,560);
        check(Grid.pair(player,network,a.key(),b.key(),12) && NetEmcAccessor.getEmc(network)==0,"complete batches");
        log("viewers=2/4 deltas=4 JEI stale=0 complete=12");
    }

    private static void features(RegistryAccess access,net.minecraft.server.MinecraftServer server) throws Exception {
        var copy=DimensionsNet.load(Objects.requireNonNull(NbtIo.read(Path.of("mixed-network.dat"))),access);
        var dispatcher=server.getCommands().getDispatcher();
        var user=server.createCommandSourceStack().withPermission(0);
        var admin=user.withPermission(2);
        for (String path : List.of("emc add","emc spend","knowledge clear","materialize clear","materialize rebuild","selftest","ping","cannon")) {
            var command=dispatcher.findNode(List.of(("beyondemc "+path).split(" ")));
            check(!command.canUse(user) && command.canUse(admin),"permissions "+path);
        }
        for (String path : List.of("emc query","knowledge list","why","exchange")) {
            check(dispatcher.findNode(List.of(("beyondemc "+path).split(" "))).canUse(user),"member "+path);
        }
        log("permissions adminOnly=8 member=4");
        var data=com.zhuyuhang.beyondemc.network.NetworkData.of(copy);
        var row=rows.stream().filter(r->r.price()==N).findFirst().orElseThrow();
        var key=row.key();
        String id=com.zhuyuhang.beyondemc.network.NetworkData.id(row.info());
        var player=FakePlayerFactory.getMinecraft(server.overworld());
        copy.setOwner(player.getUUID());
        long before=NetEmcAccessor.getEmc(copy);
        if (cap<N) {
            check(!ItemMaterializer.currentEntries(copy).containsKey(row.info()),"unexpected materialization");
            check(Grid.fill(player,copy,key),"JEI grid fill");
            check(NetEmcAccessor.getEmc(copy)==before-2*N,"JEI grid charge");
            log("unmaterializedJEI serverGrid=2 emcCost="+(2*N));
            player.containerMenu=player.inventoryMenu;
        }
        data.pin(id,true);
        data.changed(copy);
        ItemMaterializer.refresh(copy);
        check(ItemMaterializer.currentEntries(copy).containsKey(row.info()),"priority");
        data.setKeep(id,10);
        var storage=copy.getUnifiedStorage();
        long start=NetEmcAccessor.getEmc(copy);
        check(storage.insert(key,15,true).amount()==0 && NetEmcAccessor.getEmc(copy)==start,"keep simulation");
        check(storage.insert(key,15,false).amount()==0 && storage.getStackByKey(key).amount()==10
                && NetEmcAccessor.getEmc(copy)==start+5*N,"keep and convert");
        data.setReserve(start+2*N);
        check(storage.extract(key,64,true,false).amount()==13 && storage.getStackByKey(key).amount()==10,"mixed preview");
        check(storage.extract(key,64,false,false).amount()==13 && NetEmcAccessor.getEmc(copy)==data.reserve(),"mixed debit");
        check(storage.extract(key,1,true,false).amount()==0,"reserve");
        data.setKeep(id,-1);
        check(storage.insert(key,3,false).amount()==0 && storage.getStackByKey(key).amount()==3,"physical only");
        data.update(PanelAction.PERMISSION,"FEEDER",0);
        data.update(PanelAction.DISPLAY,"RS",1);
        var loaded=DimensionsNet.load(copy.save(new CompoundTag(),access),access);
        var saved=com.zhuyuhang.beyondemc.network.NetworkData.of(loaded);
        check(!saved.allows(Device.FEEDER) && saved.displays(Device.RS) && !saved.displays(Device.AE2),"saved devices");
        check(saved.pinned(id) && saved.keep(id)==-1 && saved.reserve()==data.reserve()
                && saved.lines().size()==200,"saved rules and ledger");
        NetEmcAccessor.spendEmc(copy,NetEmcAccessor.getEmc(copy)-4*N);
        var result=com.zhuyuhang.beyondemc.exchange.ExchangeService.pickupToCursor(player,copy,key.getReadOnlyStack(),64);
        check(result.given()==7 && result.spent()==4*N && NetEmcAccessor.getEmc(copy)==0,"cursor mixed "+result);
        player.containerMenu.setCarried(ItemStack.EMPTY);
        NetEmcAccessor.addEmc(copy,4*N);
        result=com.zhuyuhang.beyondemc.exchange.ExchangeService.exchange(player,copy,key.getReadOnlyStack(),64);
        check(result.given()==4 && result.spent()==4*N && NetEmcAccessor.getEmc(copy)==0,"shift "+result);
        player.getInventory().clearContent();
        var target=new DimensionsNet(true);
        var source=new DimensionsNet(true);
        var settings=com.zhuyuhang.beyondemc.network.NetworkData.of(source);
        settings.setKeep(id,-1);
        source.getUnifiedStorage().insert(key,3,false);
        check(!NetKnowledgeStore.knows(source,row.info()),"only physical should not learn");
        settings.setKeep(id,0);
        settings.setReserve(15);
        settings.pin(id,true);
        var diamond=new ItemStackKey(new ItemStack(Items.DIAMOND));
        source.getUnifiedStorage().insert(diamond,1,false);
        target.mergeOtherNet(source);
        var combined=com.zhuyuhang.beyondemc.network.NetworkData.of(target);
        check(target.getUnifiedStorage().getStackByKey(key).amount()==3 && NetEmcAccessor.getEmc(target)==8192
                && !NetKnowledgeStore.knows(target,row.info()),"merge converted physical stock");
        check(NetKnowledgeStore.knows(target,ItemInfo.fromItem(Items.DIAMOND))
                && combined.reserve()==15 && combined.pinned(id),"merge knowledge and settings");
        log("merge preserved=3 emc=8192 knowledge=true");
        log("features priority=true mixed=13 ledger=200 cursor=7 shift=4");
    }

    private static void learnAfterBulkLoad(RegistryAccess access) throws Exception {
        var copy=DimensionsNet.load(Objects.requireNonNull(NbtIo.read(Path.of("mixed-network.dat"))),access);
        var diamond=ItemInfo.fromItem(Items.DIAMOND);
        var key=new ItemStackKey(new ItemStack(Items.DIAMOND));
        long before=NetEmcAccessor.getEmc(copy);
        check(NetKnowledgeStore.snapshot(copy).size()==N && !NetKnowledgeStore.knows(copy,diamond),"new item precondition");
        check(copy.getUnifiedStorage().insert(key,1,true).amount()==0 && !NetKnowledgeStore.knows(copy,diamond),"preview learned");
        check(copy.getUnifiedStorage().insert(key,1,false).amount()==0,"new item rejected");
        check(NetEmcAccessor.getEmc(copy)==before+8192 && NetKnowledgeStore.knows(copy,diamond),"new item not learned");
        ItemMaterializer.refresh(copy);
        boolean listed=ItemMaterializer.currentEntries(copy).containsKey(diamond);
        check(listed==(cap>N),"materialization cutoff");
        var restored=DimensionsNet.load(copy.save(new CompoundTag(),access),access);
        check(NetKnowledgeStore.snapshot(restored).size()==N+1 && NetKnowledgeStore.knows(restored,diamond),"lost new knowledge");
        check(restored.getUnifiedStorage().extract(key,1,false,false).amount()==1
                && NetEmcAccessor.getEmc(restored)==before,"withdraw new item");
        log("learnAfterBulkLoad learned="+(N+1)+" diamondMaterialized="+listed+" persisted=true delivered=1");
    }

    // The enum moved packages between the two BD releases. Resolve its type from the real method.
    private static void filterOutput(RegistryAccess access) throws Exception {
        var transfer=Arrays.stream(NetInterfaceAccess.class.getMethods())
                .filter(m->m.getName().equals("transferFromNet") && m.getParameterCount()==5)
                .findFirst().orElseThrow();
        Object exact=Arrays.stream(transfer.getParameterTypes()[4].getEnumConstants())
                .filter(e->e.toString().equals("DISABLE")).findFirst().orElseThrow();
        var copy=DimensionsNet.load(Objects.requireNonNull(NbtIo.read(Path.of("mixed-network.dat"))),access);
        long expected=NetEmcAccessor.getEmc(copy);
        int plainOK=0, pricedOK=0, visibleOK=0;
        var output=new StackHandler(1);
        var filter=new StackHandler(1);
        for (var row:rows) {
            // Pre-fill to 63 so that the actual BD interface requests exactly one item.
            filter.setStackDirectly(0,row.key(),1);
            output.setStackDirectly(0,row.key(),63);
            boolean moved=(boolean)transfer.invoke(null,copy,output,filter,1,exact);
            var result=output.getStackBySlot(0);
            check(result.key().equals(row.key()) && result.amount()==(moved?64:63),"wrong output "+row.info());
            if (moved) {
                if(row.price()==0) plainOK++;
                else {
                    pricedOK++;
                    if(row.price()<=cap) visibleOK++;
                    expected-=row.price();
                }
            }
            check(NetEmcAccessor.getEmc(copy)==expected,"interface charge "+row.info());
            long expectedReal=row.price()==0?row.quantity()-(moved?1:0):0;
            check(copy.getUnifiedStorage().getStackByKey(row.key()).amount()==expectedReal,"interface stock "+row.info());
        }
        log("filterOutput plain="+plainOK+"/"+N+" priced="+pricedOK+"/"+N+" pricedVisible="+visibleOK+"/"+Math.min(cap,N));
        missedTransfers=2*N-plainOK-pricedOK;

        // Independent real-item control with an empty output slot, sufficient EMC and no competing inventory.
        var control=new DimensionsNet(true);
        var diamond=new ItemStackKey(new ItemStack(Items.DIAMOND));
        control.getUnifiedStorage().insert(diamond,64,false);
        ItemMaterializer.refresh(control);
        check(NetEmcAccessor.getEmc(control)==524288,"diamond deposit");
        filter.setStackDirectly(0,diamond,1);
        var empty=new StackHandler(1);
        var rules=NetworkData.of(control);
        rules.update(PanelAction.PERMISSION,"INTERFACE",0);
        check(!(boolean)transfer.invoke(null,control,empty,filter,1,exact)
                && empty.getStackBySlot(0).amount()==0 && NetEmcAccessor.getEmc(control)==524288,"interface disabled");
        rules.update(PanelAction.PERMISSION,"INTERFACE",1);
        rules.update(PanelAction.PERMISSION,"OTHER",0);
        boolean moved=(boolean)transfer.invoke(null,control,empty,filter,1,exact);
        long got=empty.getStackBySlot(0).amount();
        log("diamondControl emptySlotOutput="+got+" balance="+NetEmcAccessor.getEmc(control));
        check(got==(moved?64:0) && NetEmcAccessor.getEmc(control)==(64-got)*8192,"diamond charge");
        if(!moved) missedTransfers++;
    }

    private static void devices(net.minecraft.server.MinecraftServer server) throws Exception {
        var level=server.overworld();
        var player=FakePlayerFactory.getMinecraft(level);
        var network=DimensionsNet.createNewNetForPlayer(player,Long.MAX_VALUE,10000);
        DimensionsNet.setPrimaryNetForPlayer(player,network);
        var settings=NetworkData.of(network);
        var store=network.getUnifiedStorage();
        var iron=new ItemStackKey(new ItemStack(Items.IRON_INGOT));
        try {
            settings.setKeep("minecraft:iron_ingot",10);
            player.getInventory().clearContent();
            for (int i=0;i<36;i++) player.getInventory().setItem(i,new ItemStack(Items.STONE,64));
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND,ball(iron,15).copyStackWithCount(1));
            player.getMainHandItem().use(level,player,InteractionHand.MAIN_HAND);
            player.setShiftKeyDown(false);
            player.getInventory().clearContent();
            log("shiftBall stock="+store.getStackByKey(iron).amount()+" emc="+NetEmcAccessor.getEmc(network));
            check(store.getStackByKey(iron).amount()==10 && NetEmcAccessor.getEmc(network)==1280,"shift ball");
            var apple=new ItemStackKey(new ItemStack(Items.APPLE));
            var food=new ItemStack(BDItems.NET_FEEDER_ITEM.get());
            food.set(BDDataComponents.NET_ID_DATA,network.getId());
            food.set(BDDataComponents.ISTACK_SLOTS,List.of(new KeyAmount(apple,1)));
            var feeder=(com.wintercogs.beyonddimensions.common.item.NetFeederItem)food.getItem();
            long unit=IEMCProxy.INSTANCE.getValue(ItemInfo.fromItem(Items.APPLE));
            check(unit>0,"apple price");
            store.insert(apple,2,false);
            settings.setKeep("minecraft:apple",-1);
            store.insert(apple,1,false);
            long before=NetEmcAccessor.getEmc(network);
            for(int i=0;i<4;i++) {
                player.getFoodData().setFoodLevel(1);
                if(i==2) settings.update(PanelAction.PERMISSION,"FEEDER",0);
                if(i==3) {
                    settings.update(PanelAction.PERMISSION,"FEEDER",1);
                    settings.setReserve(NetEmcAccessor.getEmc(network));
                }
                feeder.workContent(food,level,player,0,false);
                check((player.getFoodData().getFoodLevel()>1)==(i<2),"feeder result "+i);
                check(NetEmcAccessor.getEmc(network)==before-(i>0?unit:0),"feeder cost "+i);
            }
            settings.setReserve(0);
            check(settings.lines().stream().anyMatch(line->line.source().equals("喂食器")),"feeder ledger");
            var cannon=new com.wintercogs.beyonddimensions.integration.module.create.block.entity.SchematicannonPathWayBlockEntity.NetedSchematicannonItemHandler(List.of(iron.copyStackWithCount(1)),network);
            check(cannon.getStackInSlot(0).getCount()==10+(before-unit)/256,"cannon total");
            settings.update(PanelAction.PERMISSION,"CANNON",0);
            check(cannon.getStackInSlot(0).getCount()==10 && cannon.extractItem(0,64,true).getCount()==10,"cannon blocked");
            settings.update(PanelAction.PERMISSION,"CANNON",1);
            check(cannon.extractItem(0,64,true).getCount()==10+(before-unit)/256,"cannon supplement");
            Grid.emitter(level,network,iron,10,(before-unit)/256);
            for(Device device:Device.values()) {
                settings.update(PanelAction.PERMISSION,device.name(),0);
                try(var scope=device.enter()) {
                    check(store.extract(apple,1,true,false).amount()==0,"permission "+device);
                }
                settings.update(PanelAction.PERMISSION,device.name(),1);
            }
            log("devices feeder=real+purchase+blocked+reserve ledger=true cannon=true permissions="+Device.values().length);
        } finally {
            player.setShiftKeyDown(false);
            player.getInventory().clearContent();
            player.containerMenu=player.inventoryMenu;
            network.destroySelf();
        }
    }

    private static void fullBridges(Row sample) {
        for (int variant=0;variant<2;variant++) {
            var network=new DimensionsNet(true);
            var storage=network.getUnifiedStorage();
            storage.insert(sample.key,2,false);
            ItemMaterializer.refresh(network);
            storage.setSlotMaxSize(storage.getStorage().size());
            net.neoforged.neoforge.items.IItemHandler bridge=variant==0
                    ? new ItemUnifiedStorageHandler(storage)
                    : new com.wintercogs.beyonddimensions.integration.module.create.block.entity.SchematicannonPathWayBlockEntity.NetedSchematicannonItemHandler(List.of(sample.key.copyStackWithCount(1)),network);
            int slot=bridge.getSlots()-1;
            check(bridge.extractItem(slot,1,true).isEmpty() && bridge.extractItem(slot,1,false).isEmpty(),"full bridge "+variant);
            check(NetEmcAccessor.getEmc(network)==20 && bridge.extractItem(slot,2,true).getCount()==2
                    && bridge.extractItem(slot,2,false).getCount()==2 && NetEmcAccessor.getEmc(network)==0,"full release "+variant);
        }
        log("fullBridges preview=0/2 actual=0/2");
    }

    private static void boundaries() {
        var full=new DimensionsNet(true);
        var storage=full.getUnifiedStorage();
        storage.setSlotMaxSize(N);
        for(Row r:rows) if(r.price()==0) check(storage.insert(r.key(),1,false).amount()==0,"fill");
        Row sample=rows.stream().filter(r->r.price()==10).findFirst().orElseThrow();
        fullBridges(sample);
        long rest=storage.insert(sample.key(),10,false).amount();
        log("fullSlots remainder="+rest+" learned="+NetKnowledgeStore.snapshot(full).size()+" emc="+NetEmcAccessor.getEmc(full));
        check(rest==10 && NetKnowledgeStore.snapshot(full).isEmpty() && NetEmcAccessor.getEmc(full)==0,"reject when full");
        var partial=new DimensionsNet(true);
        partial.getUnifiedStorage().setSlotCapacity(25);
        long rejected=partial.getUnifiedStorage().insert(sample.key(),10,false).amount();
        long emc=NetEmcAccessor.getEmc(partial);
        log("partialCapacity=25 unit=10 requested=10 rejected="+rejected+" emc="+emc);
        check(rejected==8 && emc==20,"partial conversion");
        var limited=partial.getUnifiedStorage();
        limited.setSlotMaxSize(1);
        check(limited.extract(sample.key(),1,true,false).amount()==0,"no free mint slot");
        check(limited.extract(sample.key(),1,false,false).amount()==0 && NetEmcAccessor.getEmc(partial)==20,
                "no free mint slot refund");
        Row unknown=rows.stream().filter(r->r.price()==1).findFirst().orElseThrow();
        check(limited.extract(unknown.key(),1,true,false).amount()==0,"preview unlearned item");
        check(limited.extract(sample.key(),64,true,false).amount()==2,"preview exceeds balance");
        check(limited.extract(new EmcItemKey(sample.info()),64,true,false).amount()==2,"materialized preview");
        check(NetEmcAccessor.getEmc(partial)==20 && !limited.hasStack(sample.key()),"preview side effects");
        check(limited.extract(sample.key(),64,false,false).amount()==2 && NetEmcAccessor.getEmc(partial)==0,"partial withdrawal");
        check(limited.extract(sample.key(),1,true,false).amount()==0,"empty balance preview");
        log("limitedPreview=2 delivered=2 unknownRejected=true emptyRejected=true");
    }
}
