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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import net.neoforged.neoforge.common.util.FakePlayerFactory;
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
                    filterOutput(access);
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
        var loaded=DimensionsNet.load(copy.save(new CompoundTag(),access),access);
        var saved=com.zhuyuhang.beyondemc.network.NetworkData.of(loaded);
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
        boolean moved=(boolean)transfer.invoke(null,control,empty,filter,1,exact);
        long got=empty.getStackBySlot(0).amount();
        log("diamondControl emptySlotOutput="+got+" balance="+NetEmcAccessor.getEmc(control));
        check(got==(moved?64:0) && NetEmcAccessor.getEmc(control)==(64-got)*8192,"diamond charge");
        if(!moved) missedTransfers++;
    }

    private static void boundaries() {
        var full=new DimensionsNet(true);
        var storage=full.getUnifiedStorage();
        storage.setSlotMaxSize(N);
        for(Row r:rows) if(r.price()==0) check(storage.insert(r.key(),1,false).amount()==0,"fill");
        Row sample=rows.stream().filter(r->r.price()==10).findFirst().orElseThrow();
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
