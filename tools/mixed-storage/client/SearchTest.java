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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.*;

@EventBusSubscriber(modid = BeyondEmc.MOD_ID, value = Dist.CLIENT)
public class SearchTest {
    private static boolean finished;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (finished || mc.getOverlay() != null || mc.screen == null) return;
        finished = true;
        try {
            test();
            BeyondEmc.LOGGER.info("SEARCH_TEST PASS");
        } catch (Throwable t) {
            BeyondEmc.LOGGER.error("SEARCH_TEST FAIL", t);
        } finally {
            mc.stop();
        }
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
        int all=search(view,"");
        int last=search(view,"priced_2999");
        int first=search(view,"priced_0");
        int firstId=search(view,"*priced_0");
        int plain=search(view,"plain_2999");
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
        check(all==6001 && last==1 && first==1 && plain==1 && firstId==1,"mixed results");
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
