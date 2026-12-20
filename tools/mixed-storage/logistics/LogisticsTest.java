package com.zhuyuhang.beyondemc.station;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import com.zhuyuhang.beyondemc.network.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;
import net.minecraft.core.*;
import net.neoforged.neoforge.items.*;
import net.neoforged.neoforge.capabilities.Capabilities;
import dan200.computercraft.shared.platform.ForgeContainerTransfer;
import mekanism.common.lib.inventory.TransitRequest;
import de.maxhenkel.pipez.blocks.tileentity.*;
import de.maxhenkel.pipez.blocks.tileentity.types.ItemPipeType;
import java.util.List;
public class LogisticsTest {
 static void check(boolean ok,String why){StationTest.check(ok,why);}
 static void log(String s){StationTest.log(s);}
 static int diamonds(IItemHandler inv) {
   int n=0;
   for(int i=0;i<inv.getSlots();i++) if(inv.getStackInSlot(i).is(Items.DIAMOND)) n+=inv.getStackInSlot(i).getCount();
   return n;
 }
 public static void run(net.minecraft.server.level.ServerLevel level, DimensionsNet net) throws Exception {
   var pos=new BlockPos(3,level.getMaxBuildHeight()-13,3);
   String[] ids={"beyondemc:station","pipez:item_pipe","functionalstorage:oak_1","sophisticatedstorage:iron_chest"};
   for(int i=0;i<ids.length;i++) check(level.isEmptyBlock(pos.east(i)),"occupied");
   try {
    for(int i=0;i<ids.length;i++){
      var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(ids[i]));
      check(level.setBlockAndUpdate(pos.east(i),block.defaultBlockState()),"place "+ids[i]);
    }
    var be=(StationEntity)level.getBlockEntity(pos);
    be.bind(net);
    be.armed=true;
    var face=be.faces[Direction.EAST.ordinal()];
    face.direction=Face.SEND;
    face.connection=Face.PIPE;
    face.out[0]=new Face.Rule(new ItemStack(Items.DIAMOND));
    NetworkResourceTest.run(level,pos,net);
    var source=level.getCapability(Capabilities.ItemHandler.BLOCK,pos,Direction.EAST);
    var drawer=level.getCapability(Capabilities.ItemHandler.BLOCK,pos.east(2),Direction.WEST);
    var chest=level.getCapability(Capabilities.ItemHandler.BLOCK,pos.east(3),Direction.WEST);
    check(source!=null && drawer!=null && chest!=null,"caps "+source+" "+drawer+" "+chest);
    var store=net.getUnifiedStorage();
    var diamond=new ItemStackKey(new ItemStack(Items.DIAMOND));
    store.insert(diamond,64,false);
    ItemMaterializer.refresh(net);
    ItemMaterializer.clear(net);
    check(ItemMaterializer.currentEntries(net).isEmpty(),"clear materialized");
    var settings=NetworkData.of(net);
    settings.setReserve(2*8192);
    check(diamonds(source)==62,"report "+diamonds(source));
    var pipeState=level.getBlockState(pos.east()).setValue(de.maxhenkel.pipez.blocks.PipeBlock.HAS_DATA,true)
       .setValue(de.maxhenkel.pipez.blocks.PipeBlock.EAST,true).setValue(de.maxhenkel.pipez.blocks.PipeBlock.WEST,true);
    level.setBlockAndUpdate(pos.east(),pipeState);
    var pipe=(ItemPipeTileEntity)level.getBlockEntity(pos.east());
    check(pipe!=null,"no extracting pipe");
    pipe.setExtracting(Direction.WEST,true);
    var targets=List.of(new PipeTileEntity.Connection(level,pos.east(2),Direction.WEST,1));
    var move=ItemPipeType.class.getDeclaredMethod("insertOrdered",PipeLogicTileEntity.class,Direction.class,List.class,IItemHandler.class);
    move.setAccessible(true);
    check(drawer.insertItem(0,new ItemStack(Items.DIRT),false).isEmpty(),"prepare drawer");
    move.invoke(ItemPipeType.INSTANCE,pipe,Direction.WEST,targets,source);
    check(diamonds(drawer)==0 && NetEmcAccessor.getEmc(net)==64*8192,"rejected drawer");
    check(drawer.extractItem(0,1,false).is(Items.DIRT),"clear drawer");
    move.invoke(ItemPipeType.INSTANCE,pipe,Direction.WEST,targets,source);
    int piped=diamonds(drawer);
    check(piped>0 && NetEmcAccessor.getEmc(net)==(64-piped)*8192,"pipe "+piped);
    log("Pipez->FunctionalStorage="+piped+" rejectedCost=0");
    var request=TransitRequest.anyItem(source,7);
    var response=request.addToInventoryUnchecked(chest,1);
    check(response.getSendingAmount()==7 && NetEmcAccessor.getEmc(net)==(64-piped)*8192,"Mek request");
    response.useAll();
    check(diamonds(chest)==7 && NetEmcAccessor.getEmc(net)==(57-piped)*8192,"mek delivery");
    log("Mekanism->SophisticatedStorage=7");
    var cc=new ForgeContainerTransfer(source);
    var dst=new ForgeContainerTransfer(chest);
    settings.update(PanelAction.PERMISSION,"STATION",0);
    check(cc.moveTo(dst,64)<=0 && diamonds(chest)==7,"CC disabled");
    settings.update(PanelAction.PERMISSION,"STATION",1);
    int ccMoved=cc.moveTo(dst,64);
    log("CC moved="+ccMoved+" chest="+diamonds(chest)+" balance="+NetEmcAccessor.getEmc(net));
    check(ccMoved==55-piped && diamonds(chest)+piped==62 && NetEmcAccessor.getEmc(net)==16384,"CC remainder");
    check(cc.moveTo(dst,1)<=0 && diamonds(chest)+piped==62 && NetEmcAccessor.getEmc(net)==16384,"CC reserve");
    face.direction=Face.RECEIVE;
    face.in[0]=new Face.Rule(new ItemStack(Items.DIAMOND));
    face.in[0].physical=true;
    var rev=new ForgeContainerTransfer(drawer).moveTo(cc,piped);
    check(rev==piped && store.getStackByKey(diamond).amount()==piped && diamonds(drawer)==0 && NetEmcAccessor.getEmc(net)==16384,"CC reverse");
    log("CC reverse="+rev+" reserve=pass blocked=pass");
   } finally {
    for(int i=ids.length-1;i>=0;i--) level.removeBlock(pos.east(i),false);
    NetworkData.of(net).setReserve(0);
   }
 }
}
