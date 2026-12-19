package com.zhuyuhang.beyondemc.mixedtest;

import appeng.api.config.Actionable;
import appeng.api.networking.storage.IStorageService;
import appeng.crafting.inv.NetworkCraftingSimulationState;
import com.refinedmods.refinedstorage.api.autocrafting.*;
import com.refinedmods.refinedstorage.api.autocrafting.calculation.*;
import com.refinedmods.refinedstorage.api.autocrafting.craftability.IsCraftableCraftingCalculatorListener;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;
import com.refinedmods.refinedstorage.api.storage.root.RootStorageImpl;
import java.util.List;
import java.util.UUID;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.KeyCounter;
import com.refinedmods.refinedstorage.api.core.Action;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.integration.module.ae2.me.NetStorageCell;
import com.wintercogs.beyonddimensions.integration.module.rs.RSHelper;
import com.wintercogs.beyonddimensions.integration.module.rs.block.entity.RSNetPathwayBlockEntity;
import com.wintercogs.beyonddimensions.integration.module.rs.storage.BD_RSExternalStorageProvider;
import com.wintercogs.beyonddimensions.integration.module.rs.init.RSModuleBlocks;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.network.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

final class StorageCheck {
    static void check(boolean ok,String msg){if(!ok) throw new AssertionError(msg);}
    // 使用实际存储适配器的快照，给计划器提供与终端一致的库存。
    static void schedule(NetStorageCell cell,BD_RSExternalStorageProvider rs,ResourceKey key,long expected) {
        var service=(IStorageService)java.lang.reflect.Proxy.newProxyInstance(
                IStorageService.class.getClassLoader(),new Class<?>[]{IStorageService.class},(proxy,method,args)->{
                    if(method.getName().equals("getCachedInventory")) return cell.getAvailableStacks();
                    throw new UnsupportedOperationException(method.getName());
                });
        var simulation=new NetworkCraftingSimulationState(service,null);
        var diamond=AEItemKey.of(Items.DIAMOND);
        check(simulation.extract(diamond,64,Actionable.MODULATE)==expected
                && simulation.extract(diamond,1,Actionable.MODULATE)==0,"AE2 simulation");
        var list=MutableResourceListImpl.create();
        rs.iterator().forEachRemaining(stack->list.add(stack.resource(),stack.amount()));
        var block=RSHelper.fromIStackToRSKey(new ItemStackKey(new ItemStack(Items.DIAMOND_BLOCK))).orElseThrow();
        var patterns=new PatternRepositoryImpl();
        patterns.add(new Pattern(UUID.randomUUID(),PatternLayout.external(
                List.of(new Ingredient(9,List.of(key))),List.of(new ResourceAmount(block,1)))),0);
        var calc=new CraftingCalculatorImpl(patterns,new RootStorageImpl(list));
        long possible=IsCraftableCraftingCalculatorListener.binarySearchMaxAmount(calc,block,CancellationToken.NONE);
        check(possible==expected/9,"RS diamond blocks="+possible);
        BeyondEmc.LOGGER.info("MIXED_TEST AE2 simulation={} RS blocks={}",expected,possible);
    }
    static void test(MinecraftServer server) {
        var level=server.overworld();
        var player=FakePlayerFactory.getMinecraft(level);
        var net=DimensionsNet.createNewNetForPlayer(player,Long.MAX_VALUE,10000);
        var pos=new BlockPos(0,level.getMaxBuildHeight()-10,0);
        check(level.isEmptyBlock(pos),"isolated test area occupied");
        try {
            var store=net.getUnifiedStorage();
            var key=new ItemStackKey(new ItemStack(Items.DIAMOND));
            store.insert(key,64,false);
            var ae=new NetStorageCell(store);
            var diamond=AEItemKey.of(Items.DIAMOND);
            var counter=new KeyCounter();
            ae.getAvailableStacks(counter);
            check(counter.get(diamond)==0,"unexpected AE default");
            check(ae.extract(diamond,1,Actionable.SIMULATE,null)==1 && ae.extract(diamond,1,Actionable.MODULATE,null)==1,"AE pull");
            level.setBlockAndUpdate(pos,RSModuleBlocks.RS_NET_PATHWAY.get().defaultBlockState());
            var be=(RSNetPathwayBlockEntity)level.getBlockEntity(pos);
            be.setNetId(net.getId());
            var rs=new BD_RSExternalStorageProvider(level,pos);
            var rsKey=RSHelper.fromIStackToRSKey(key).orElseThrow();
            check(!rs.iterator().hasNext(),"unexpected RS default");
            schedule(ae,rs,rsKey,0);
            check(rs.extract(rsKey,1,Action.SIMULATE,null)==1 && rs.extract(rsKey,1,Action.EXECUTE,null)==1,"RS pull");
            check(NetEmcAccessor.getEmc(net)==62*8192,"external charge");
            BeyondEmc.LOGGER.info("MIXED_TEST AE2 RS default=hidden exactExtract=1+1");
            var data=NetworkData.of(net);
            data.pin("minecraft:diamond",true);
            data.changed(net);
            data.setReserve(2*8192);
            data.update(PanelAction.DISPLAY,"AE2",1);
            data.update(PanelAction.DISPLAY,"RS",1);
            var show=new KeyCounter();
            ae.getAvailableStacks(show);
            check(show.get(diamond)==60,"AE2 pinned");
            var it=rs.iterator();
            check(it.hasNext() && it.next().amount()==60 && !it.hasNext(),"RS pinned");
            schedule(ae,rs,rsKey,60);
            check(ae.extract(diamond,60,Actionable.SIMULATE,null)==60
                    && rs.extract(rsKey,60,Action.SIMULATE,null)==60,"shared preview");
            check(ae.extract(diamond,40,Actionable.MODULATE,null)==40
                    && rs.extract(rsKey,60,Action.EXECUTE,null)==20
                    && NetEmcAccessor.getEmc(net)==2*8192,"shared budget");
            BeyondEmc.LOGGER.info("MIXED_TEST AE2 RS competing=40+20 preview=60+60");
            NetEmcAccessor.addEmc(net,60*8192);
            data.update(PanelAction.PERMISSION,"AE2",0);
            check(ae.extract(diamond,1,Actionable.MODULATE,null)==0,"AE2 disabled");
            check(rs.extract(rsKey,1,Action.SIMULATE,null)==1,"RS independent");
            data.update(PanelAction.PERMISSION,"RS",0);
            check(!rs.iterator().hasNext() && rs.extract(rsKey,1,Action.EXECUTE,null)==0,"RS disabled");
            data.setKeep("minecraft:diamond",-1);
            store.insert(key,2,false);
            check(ae.extract(diamond,1,Actionable.MODULATE,null)==1
                    && rs.extract(rsKey,1,Action.EXECUTE,null)==1 && NetEmcAccessor.getEmc(net)==62*8192,"real preserved");
            BeyondEmc.LOGGER.info("MIXED_TEST AE2 RS pinned=60 reserve=2 blocked=true real=true");
            ae.close();
        } finally {
            level.removeBlock(pos,false);
            if(net!=null) net.destroySelf();
        }
    }
}
