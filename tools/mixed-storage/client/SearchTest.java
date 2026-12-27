package com.zhuyuhang.beyondemc.mixedtest;

import com.wintercogs.beyonddimensions.api.storage.handler.impl.AbstractUnorderedStackHandler.UiTimestampPolicy;
import com.wintercogs.beyonddimensions.api.storage.handler.impl.UnorderedStackHandlerRemoveZero;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.common.menu.widget.ClientNetStorage;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.client.ClientKnowledgeCache;
import com.zhuyuhang.beyondemc.client.VirtualEntryProvider;
import com.zhuyuhang.beyondemc.emc.EmcItemKey;
import com.zhuyuhang.beyondemc.emc.EmcStackKey;
import com.zhuyuhang.beyondemc.exchange.KnowledgeSyncPacket.LearnedEntry;
import moze_intel.projecte.api.ItemInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import java.nio.file.Files;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.*;

@EventBusSubscriber(modid = BeyondEmc.MOD_ID, value = Dist.CLIENT)
public class SearchTest {
    private static boolean finished;
    private static int frames;
    private static void screenshot(Minecraft mc,String name) throws Exception {
        try(var img=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            img.writeToFile(java.nio.file.Path.of(name+".png"));
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (finished || mc.getOverlay() != null || mc.screen == null) return;
        try {
            if (frames++==0) {
                test();
                var src=new UnorderedStackHandlerRemoveZero(UiTimestampPolicy.NONE);
                src.setAmountByKey(EmcStackKey.INSTANCE,10384L);
                src.setAmountByKey(new ItemStackKey(new ItemStack(Items.DIAMOND)),12);
                var demo=List.of(Items.DIAMOND,Items.GOLD_INGOT,Items.EMERALD,Items.IRON_INGOT,Items.NETHER_STAR);
                long[] prices={8192,2048,16384,256,139264};
                List<LearnedEntry> rows=new ArrayList<>();
                for(int i=0;i<demo.size();i++) rows.add(new LearnedEntry(ItemInfo.fromItem(demo.get(i)),prices[i]));
                ClientKnowledgeCache.accept(7,rows,true);
                var entry=ClientKnowledgeCache.get();
                entry.manager=true;
                entry.catalogue.put(ItemInfo.fromItem(Items.GLOWSTONE_DUST),384L);

                var history=new net.minecraft.nbt.CompoundTag();
                var lines=new net.minecraft.nbt.ListTag();
                for(int i=0;i<3;i++){
                    var row=new net.minecraft.nbt.CompoundTag();
                    row.putLong("time",System.currentTimeMillis()-60000L*i);
                    row.putString("source",i==1?"自动化":"存入");
                    row.putString("item",BuiltInRegistries.ITEM.getKey(demo.get(i)).toString());
                    row.putLong("delta",i==1?-2048L:prices[i]);
                    lines.add(row);
                }
                history.put("log",lines);
                entry.settings.read(history);
                entry.settings.pin("minecraft:diamond",true);
                mc.pushGuiLayer(new com.zhuyuhang.beyondemc.client.GuideScreen(src));
            }
            if(frames<6) return;
            var screen=mc.screen;
            int x=(screen.width-Math.min(screen.width-8,404))/2;
            int y=(screen.height-Math.min(screen.height-8,314))/2;
            if(frames==6) {
                int right=screen.width-x;
                var file=FMLPaths.CONFIGDIR.get().resolve("beyondemc-stars-"+mc.getUser().getProfileId()+".txt");
                boolean wasFavorite=java.nio.file.Files.exists(file) && java.nio.file.Files.readAllLines(file).contains("minecraft:diamond");
                screen.mouseClicked(right-22,y+61,0);
                check(java.nio.file.Files.readAllLines(file).contains("minecraft:diamond")!=wasFavorite,"favorite not saved");
                screen.mouseClicked(right-22,y+61,0);
                check(java.nio.file.Files.readAllLines(file).contains("minecraft:diamond")==wasFavorite,"favorite toggle");
                screen.mouseClicked(right-55,y+35,0);
                BeyondEmc.LOGGER.info("SEARCH_TEST favoritePersistence=true");
            }
            if(frames==9) {screenshot(mc,"guide");screen.mouseClicked(x+55,y+12,0);}
            if(frames==14) {screenshot(mc,"ledger");screen.mouseClicked(x+104,y+12,0);}
            if(frames==16) screen.mouseClicked(x+50,y+61,0);
            if(frames==20) {
                screenshot(mc,"management");
                screen.mouseClicked(x+150,y+12,0);
            }
            if(frames<27) return;
            if(frames==27){
                screenshot(mc,"devices");
                com.zhuyuhang.beyondemc.client.CraftScreenTest.open(mc);
            }
            if(frames<34)return;
            if(frames==34)screenshot(mc,"craft");
            if(frames<=42)com.zhuyuhang.beyondemc.client.CraftScreenTest.interact(mc,frames);
            if(frames<42)return;
            if(frames==42)BeyondEmc.LOGGER.info("SEARCH_TEST craft ghost={} fold=true select=true search=true serverPreview={}",net.neoforged.fml.ModList.get().isLoaded("jei"),System.getProperty("mixed.preview")!=null);
            if(frames==42)com.zhuyuhang.beyondemc.client.StationScreenTest.open(mc);
            if(frames==48)screenshot(mc,"station-bag");
            if(frames==49)screenshot(mc,"station");
            if(frames==56)screenshot(mc,"picker");
            if(frames<=77)com.zhuyuhang.beyondemc.client.StationScreenTest.interact(mc,frames);
            if(frames==64)screenshot(mc,"resources");
            if(frames==68)screenshot(mc,"resourcePicker");
            if(frames==77)screenshot(mc,"chemical");
            if(frames==77)com.zhuyuhang.beyondemc.client.StationScreenTest.pipe(mc);
            if(frames==83)screenshot(mc,"pipe-bag");
            if(frames>77 && frames<84)com.zhuyuhang.beyondemc.client.StationScreenTest.dragPipe(mc,frames);
            if(frames<84)return;
            if(frames==84){screenshot(mc,"pipe");com.zhuyuhang.beyondemc.client.StationScreenTest.port(mc,false);}
            if(frames==88){screenshot(mc,"pipe-power");com.zhuyuhang.beyondemc.client.StationScreenTest.port(mc,true);}
            if(frames<93)return;
            screenshot(mc,"pipe-shared");
            BeyondEmc.LOGGER.info("SEARCH_TEST pipe selection=true search=true");
            BeyondEmc.LOGGER.info("SEARCH_TEST media MEK={} JEI={}",net.neoforged.fml.ModList.get().isLoaded("mekanism"),net.neoforged.fml.ModList.get().isLoaded("jei"));
            BeyondEmc.LOGGER.info("SEARCH_TEST station selection=true search=true");
            BeyondEmc.LOGGER.info("SEARCH_TEST station + pipe backpack drag components, hotbar, missed drops, unchanged counts PASS");
            BeyondEmc.LOGGER.info("SEARCH_TEST PASS");
        } catch(Throwable t) {
            BeyondEmc.LOGGER.error("SEARCH_TEST FAIL",t);
        }
        finished=true;
        mc.stop();
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static ItemInfo info(String path) {
        var item=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(BeyondEmc.MOD_ID,path));
        check(item!=Items.AIR,path);
        return ItemInfo.fromItem(item);
    }

    private static int search(ClientNetStorage view, String text) throws Exception {
        view.setSearchText(text);
        view.markForceAllUpdate();
        view.resolvePendingOrAllUpdate(false);
        // The two releases use different sort enums.
        var sort=Arrays.stream(ClientNetStorage.class.getMethods()).filter(m->m.getName().equals("buildSortedIndex"))
                .findFirst().orElseThrow();
        var byName=Arrays.stream(sort.getParameterTypes()[0].getEnumConstants())
                .filter(e->((Enum<?>)e).name().endsWith("NAME")).findFirst().orElseThrow();
        return ((List<?>)sort.invoke(view,byName,null,false)).size();
    }

    private static void quantity(ClientNetStorage view) throws Exception {
        var sort=Arrays.stream(ClientNetStorage.class.getMethods()).filter(m->m.getName().equals("buildSortedIndex"))
                .findFirst().orElseThrow();
        var quantity=Arrays.stream(sort.getParameterTypes()[0].getEnumConstants())
                .filter(e->((Enum<?>)e).name().endsWith("QUANTITY")).findFirst().orElseThrow();
        var indexes=(List<?>)sort.invoke(view,quantity,null,false);
        check(indexes.size()==view.getStorage().stream().filter(k->k!=null && !k.isEmpty()).count(),"quantity index size");
        int direction=0;
        long previous=-1;
        for(var index:indexes) {
            long next=view.getStorage().get((int)index).amount();
            if(previous>=0 && next!=previous){
                int sign=Long.compare(next,previous);
                check(sign>0 && (direction==0 || direction==sign),"quantity order");
                direction=sign;
            }
            previous=next;
        }
    }

    private static void budgets() {
        var x=new ItemStackKey(info("priced_59").createStack());
        var y=new ItemStackKey(info("priced_69").createStack());
        var z=new ItemStackKey(info("priced_29").createStack());
        var x1=new com.zhuyuhang.beyondemc.exchange.RecipeBudget.Input(List.of(x),1,false);
        var y1=new com.zhuyuhang.beyondemc.exchange.RecipeBudget.Input(List.of(y),1,false);
        var alt=new com.zhuyuhang.beyondemc.exchange.RecipeBudget.Input(List.of(y,z),1,false);
        var entry=ClientKnowledgeCache.get();
        var budget=new com.zhuyuhang.beyondemc.exchange.RecipeBudget(Map.of(),100,entry);
        check(budget.plan(List.of(x1,y1),1)==null,"over budget");
        var plan=budget.plan(List.of(x1,alt),1);
        check(plan.cost()==90 && plan.keys().get(1).equals(z),"substitute");
        entry.settings.setReserve(100);
        budget=new com.zhuyuhang.beyondemc.exchange.RecipeBudget(Map.of(x,1L),1600,entry);
        plan=budget.plan(List.of(x1,y1),64);
        check(plan.batches()==12 && plan.cost()==1500,"full batches");
        entry.settings.setReserve(0);
        entry.settings.update(5,"JEI",0);
        check(new com.zhuyuhang.beyondemc.exchange.RecipeBudget(Map.of(),1000,entry).plan(List.of(x1),1)==null,"JEI disabled");
        entry.settings.update(5,"JEI",1);
        BeyondEmc.LOGGER.info("SEARCH_TEST sharedBudget=true substitute=90 batches=12");
    }

    private static void test() throws Exception {
        var source=new UnorderedStackHandlerRemoveZero(UiTimestampPolicy.NONE);
        source.setAmountByKey(EmcStackKey.INSTANCE,150391708);
        var entries=new ArrayList<LearnedEntry>();
        for (int i=0;i<TestItems.N;i++) {
            source.setAmountByKey(new ItemStackKey(info("plain_"+i).createStack()),16);
            var item=info("priced_"+i);
            entries.add(new LearnedEntry(item,i+1));
            if (i<512) source.setAmountByKey(new EmcItemKey(item),150391708/(i+1));
        }
        ClientKnowledgeCache.accept(7,entries,true);
        var view=new ClientNetStorage(source);
        var hidden=new ItemStackKey(info("priced_"+(TestItems.N-1)).createStack());
        check(!source.hasStack(hidden) && !source.hasStack(new EmcItemKey(ItemInfo.fromStack(hidden.getReadOnlyStack()))),"hidden material precondition");
        if(net.neoforged.fml.ModList.get().isLoaded("jei")){
            check(RecipeCheck.accepts(source.getStorage(),hidden),"hidden JEI ingredient not detected");
            ClientKnowledgeCache.get().settings.setReserve(150391708-TestItems.N);
            check(!RecipeCheck.accepts(source.getStorage(),hidden),"JEI must respect reserve");
            var withStock=new ArrayList<>(source.getStorage());
            withStock.add(new com.wintercogs.beyonddimensions.api.storage.key.KeyAmount(hidden,1));
            check(RecipeCheck.accepts(withStock,hidden),"JEI must combine 1 real + 1 purchased");
            check(withStock.getLast().amount()==1,"JEI modified stock");
            ClientKnowledgeCache.get().settings.setReserve(0);
            ClientKnowledgeCache.add(7,new LearnedEntry(info("priced_"+(TestItems.N-1)),TestItems.N,false));
            check(!RecipeCheck.accepts(source.getStorage(),hidden),"blocked JEI ingredient");
            check(!RecipeCheck.accepts(withStock,hidden),"JEI must not supplement blocked stock");
            withStock.set(withStock.size()-1,new com.wintercogs.beyonddimensions.api.storage.key.KeyAmount(hidden,2));
            check(RecipeCheck.accepts(withStock,hidden),"JEI must use blocked item's real stock");
            ClientKnowledgeCache.add(7,entries.getLast());
            BeyondEmc.LOGGER.info("SEARCH_TEST JEI unmaterialized=true reserve=true blocked=true mixed=true stockOnly=true");
        }
        budgets();
        int all=search(view,"");
        var changed=new ItemStackKey(info("plain_1").createStack());
        long[] times=new long[100];
        for(int i=-30;i<100;i++){
            source.setAmountByKey(changed,(i&1)+10);
            long start=System.nanoTime();
            view.resolvePendingOrAllUpdate(false);
            if(i>=0) times[i]=(System.nanoTime()-start)/1000;
            check(view.getStackByKey(changed).amount()==(i&1)+10,"delta");
        }
        Arrays.sort(times);
        BeyondEmc.LOGGER.info("SEARCH_TEST delta_us n={} p50={} p95={}",2*TestItems.N,times[49],times[94]);
        for (String query:List.of("", "priced_"+(TestItems.N-1))) {
            search(view,query);
            var samples=new long[600];
            for(int i=-30;i<samples.length;i++) {
                long money=150391708L+8192*(i%7);
                source.setAmountByKey(EmcStackKey.INSTANCE,money);
                long begin=System.nanoTime();
                view.resolvePendingOrAllUpdate(false);
                if(i>=0) samples[i]=(System.nanoTime()-begin)/1000;
                check(view.getStackByKey(hidden).amount()==money/TestItems.N,"balance change during search");
            }
            Arrays.sort(samples);
            BeyondEmc.LOGGER.info("SEARCH_TEST balance_us n={} filter={} p50={} p95={}",2*TestItems.N,query,samples[299],samples[569]);
        }
        source.setAmountByKey(EmcStackKey.INSTANCE,150391708);
        search(view,"");
        for(long emc:new long[]{150391708,TestItems.N-1,TestItems.N,150391708}) {
            source.setAmountByKey(EmcStackKey.INSTANCE,emc);
            view.resolvePendingOrAllUpdate(false);
            check(view.getStackByKey(hidden).amount()==emc/TestItems.N,"threshold");
            quantity(view);
        }
        BeyondEmc.LOGGER.info("SEARCH_TEST quantitySort=true");
        int last=search(view,"priced_"+(TestItems.N-1));
        int first=search(view,"priced_0");
        int firstId=search(view,"*priced_0");
        int plain=search(view,"plain_"+(TestItems.N-1));
        var diamond=ItemInfo.fromItem(Items.DIAMOND);
        var key=new ItemStackKey(new ItemStack(Items.DIAMOND));
        String name=new ItemStack(Items.DIAMOND).getHoverName().getString().toLowerCase(Locale.ENGLISH);
        search(view,name);
        ClientKnowledgeCache.add(8,new LearnedEntry(diamond,8192));
        check(!ClientKnowledgeCache.learnedOrEmpty().containsKey(diamond),"knowledge from a different network");
        ClientKnowledgeCache.add(7,new LearnedEntry(diamond,8192));
        view.resolvePendingOrAllUpdate(false);
        long found=view.getStackByKey(key).amount();
        BeyondEmc.LOGGER.info("SEARCH_TEST rows={} learned={} last={} first={} firstId={} plain={} diamond={}",
                all,ClientKnowledgeCache.learnedOrEmpty().size(),last,first,firstId,plain,found);
        check(all==2*TestItems.N+1 && last==1 && first==1 && plain==1 && firstId==1,"mixed results");
        check(found==150391708/8192 && VirtualEntryProvider.isVirtual(view,key),"newly learned diamond");
        check(source.getStackByKey(key).amount()==0,"client wrote to source");
        view.markForceAllUpdate();
        view.resolvePendingOrAllUpdate(true);
        check(view.getStackByKey(key).amount()==found,"shift refresh lost virtual row");
        source.setAmountByKey(new EmcItemKey(diamond),found);
        view.resolvePendingOrAllUpdate(false);
        check(view.getStackByKey(key).amount()==0 && view.getStackByKey(new EmcItemKey(diamond)).amount()==found,"duplicate");
        source.setAmountByKey(new EmcItemKey(diamond),0);
        view.resolvePendingOrAllUpdate(false);
        check(view.getStackByKey(key).amount()==found,"cap eviction");
        source.setAmountByKey(key,4);
        view.resolvePendingOrAllUpdate(false);
        check(view.getStackByKey(key).amount()==4 && !VirtualEntryProvider.isVirtual(view,key),"real stock");
        source.setAmountByKey(key,0);
        source.setAmountByKey(EmcStackKey.INSTANCE,8192);
        view.resolvePendingOrAllUpdate(false);
        check(view.getStackByKey(key).amount()==1,"balance change");
        source.setAmountByKey(EmcStackKey.INSTANCE,8191);
        view.resolvePendingOrAllUpdate(false);
        check(view.getStackByKey(key).amount()==0,"stale unaffordable result");
        source.setAmountByKey(EmcStackKey.INSTANCE,8192);
        check(search(view,name)==1,"affordable again");
        ClientKnowledgeCache.accept(7,List.of(),true);
        check(search(view,name)==0,"cleared knowledge");
        ClientKnowledgeCache.accept(7,List.of(new LearnedEntry(diamond,8192)),false);
        check(search(view,name)==1,"materialization disabled");
        ClientKnowledgeCache.clear();
    }
}
