package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.*;
import com.wintercogs.beyonddimensions.integration.module.mekanism.storage.*;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import mekanism.api.Action;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.ChemicalStack;
import static com.zhuyuhang.beyondemc.station.Face.*;
import static com.zhuyuhang.beyondemc.station.StationTest.*;

@EventBusSubscriber(modid="beyondemc",bus=EventBusSubscriber.Bus.MOD)
public final class MediaTest implements StationBenchmark.Resources {
    private static final Map<BlockPos,Tanks> tanks=new HashMap<>();
    private static class Tanks {
        boolean partial,reject;
        final EnergyStorage battery=new EnergyStorage(2_000_000);
        final FluidTank tank=new FluidTank(32_000){
            @Override public int fill(FluidStack stack,FluidAction action){
                if(reject)return 0;
                return super.fill(partial && action.execute()?stack.copyWithAmount(Math.min(777,stack.getAmount())):stack,action);
            }
        };
        final ChemicalUnifiedStorageHandler gas=new ChemicalUnifiedStorageHandler(new DimensionsNet(true).getUnifiedStorage());
    }
    @SubscribeEvent public static void register(RegisterCapabilitiesEvent e){
        e.registerBlockEntity(Capabilities.FluidHandler.BLOCK,BlockEntityType.BARREL,(be,side)->tanks.computeIfAbsent(be.getBlockPos(),k->new Tanks()).tank);
        e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK,BlockEntityType.BARREL,(be,side)->tanks.computeIfAbsent(be.getBlockPos(),k->new Tanks()).battery);
        e.registerBlockEntity(mekanism.common.capabilities.Capabilities.CHEMICAL.block(),BlockEntityType.BARREL,(be,side)->tanks.computeIfAbsent(be.getBlockPos(),k->new Tanks()).gas);
    }
    private final FluidStack water=new FluidStack(Fluids.WATER,16000);
    private final ChemicalStack oxygen=new ChemicalStack(MekanismAPI.CHEMICAL_REGISTRY.get(ResourceLocation.parse("mekanism:oxygen")),16000);
    private final List<IStackKey<?>> keys=List.of(new FluidStackKey(water),new ChemicalStackKey(oxygen),EnergyStackKey.INSTANCE);
    private final Tanks[] input=new Tanks[128],output=new Tanks[128];
    private DimensionsNet network;
    private long emc;
    private static final long STOCK=500_000_000;
    private void config(Face face,int dir){
        for(var c:face.channels){
            c.direction=dir;
            String id=c.kind==0?"minecraft:water":c.kind==2?"mekanism:oxygen":"";
            if(dir==SEND)c.out=id;else c.in=id;
        }
    }
    public void setup(StationEntity be,int i){
        var pos=be.getBlockPos();
        input[i]=tanks.computeIfAbsent(pos.west(),k->new Tanks());
        output[i]=tanks.computeIfAbsent(pos.east(),k->new Tanks());
        if(network==null){
            network=be.network();emc=NetEmcAccessor.getEmc(network);
        for(var key:keys)check(network.getUnifiedStorage().insert(key,STOCK,false).amount()==0,"resource seed");
            passive(be);
        }
        config(be.faces[W],RECEIVE);
        config(be.faces[E],SEND);
    }
    private void passive(StationEntity be){
        var level=(ServerLevel)be.getLevel();
        var pos=be.getBlockPos();
        be.armed=true;
        config(be.faces[E],SEND);config(be.faces[W],RECEIVE);
        be.changed();
        var fluids=Capabilities.FluidHandler.BLOCK;
        var energy=Capabilities.EnergyStorage.BLOCK;
        var gas=mekanism.common.capabilities.Capabilities.CHEMICAL.block();
        var out=level.getCapability(fluids,pos,Direction.EAST);
        var in=level.getCapability(fluids,pos,Direction.WEST);
        var fe=level.getCapability(energy,pos,Direction.EAST);
        var charge=level.getCapability(energy,pos,Direction.WEST);
        var chem=level.getCapability(gas,pos,Direction.EAST);
        var sink=level.getCapability(gas,pos,Direction.WEST);
        check(out!=null && in!=null && fe!=null && charge!=null && chem!=null && sink!=null,"media caps");
        check(in.fill(new FluidStack(Fluids.LAVA,8),FluidAction.EXECUTE)==0 && out.fill(water,FluidAction.EXECUTE)==0,"filters");
        for(boolean sim:new boolean[]{true,false}){
            var fa=sim?FluidAction.SIMULATE:FluidAction.EXECUTE;
            var ca=sim?Action.SIMULATE:Action.EXECUTE;
            check(out.drain(30000,fa).getAmount()==16000 && in.fill(water.copy(),fa)==16000,"fluid port");
            check(fe.extractEnergy(2_000_000,sim)==1_000_000 && charge.receiveEnergy(2_000_000,sim)==1_000_000,"FE port");
            check(chem.extractChemical(oxygen.copy(),ca).getAmount()==16000 && sink.insertChemical(oxygen.copy(),ca).isEmpty(),"gas port");
        }
        check(out.drain(1,FluidAction.EXECUTE).isEmpty() && fe.extractEnergy(1,false)==0
                && chem.extractChemical(1,Action.EXECUTE).isEmpty(),"shared cap");
        be.work();
        check(output[0].tank.isEmpty() && output[0].battery.getEnergyStored()==0,"active cap");
        be.armed=false;be.changed();
        check(out.drain(100,FluidAction.EXECUTE).isEmpty() && fe.extractEnergy(1,false)==0 && chem.extractChemical(1,Action.EXECUTE).isEmpty(),"cached pause");
        be.armed=true;
        be.faces[E].channels[0].direction=3;
        be.changed();
        check(out.fill(water,FluidAction.EXECUTE)==0 && out.fill(new FluidStack(Fluids.LAVA,1),FluidAction.SIMULATE)==1,"reverse block");
        var tmp=Face.read(be.faces[E].save(level.registryAccess()),level.registryAccess());
        check(tmp.channels[0].direction==3 && tmp.channels[2].out.equals("mekanism:oxygen"),"copy settings");
        be.faces[E].channels[1].direction=be.faces[E].channels[2].direction=0;
        output[0].partial=true;
        be.changed();be.work();
        check(output[0].tank.getFluidAmount()==777 && network.getUnifiedStorage().getStackByKey(keys.getFirst()).amount()==STOCK-777,"partial fluid refund");
        be.returnResource(network,keys.getFirst(),output[0].tank.drain(777,FluidAction.EXECUTE).getAmount());
        output[0].partial=false;
        be.faces[E]=new Face();be.faces[W]=new Face();
        log("media passive water=16000 FE=1000000 oxygen=16000 cap=true filter=true refund=777 pause=true");
    }
    public void prepare(int i){
        var src=input[i];var dst=output[i];
        src.tank.setFluid(water.copy());
        src.battery.receiveEnergy(1_000_000,false);
        src.gas.insertChemical(oxygen.copy(),Action.EXECUTE);
        dst.tank.setFluid(FluidStack.EMPTY);
        dst.battery.extractEnergy(2_000_000,false);
        dst.gas.extractChemical(oxygen.copy(),Action.EXECUTE);
    }
    void bulkMedia(StationEntity src,StationEntity end,PipeEntity.Port a,PipeEntity.Port b,Runnable run){
        config(src.faces[E],SEND);config(end.faces[W],RECEIVE);
        for(int i=1;i<=3;i++){
            src.faces[E].channels[i-1].rate=end.faces[W].channels[i-1].rate=PipeConfig.MAX;
            a.config[i].rate=b.config[i].rate=PipeConfig.MAX;
            check(a.mode(i)==1 && b.mode(i)==2 && a.config[i].mode==0 && b.config[i].mode==0,"shared media "+i);
        }
        src.changed();end.changed();a.pipe.changed();
        for(var key:keys)check(src.network().getUnifiedStorage().insert(key,PipeConfig.MAX,false).amount()==0,"seed 21e8");
        run.run();
        for(var key:keys){
            long sent=end.network().getUnifiedStorage().getStackByKey(key).amount();
            check(src.network().getUnifiedStorage().getStackByKey(key).amount()==0 && sent==PipeConfig.MAX,"bulk media "+key+" received="+sent);
        }
        log("bulk water=2100000000 FE=2100000000 oxygen=2100000000");
    }
    void rejection(BlockPos pos,Runnable run,PipeEntity.Port port){
        pair(0,pos);
        var src=input[0];var dst=output[0];
        src.tank.setFluid(water.copy());dst.partial=true;
        port.config[1].rate=16000;
        // Refuse the refund too. The first partial transfer must stop further extraction.
        src.reject=true;run.run();
        check(src.tank.isEmpty() && dst.tank.getFluidAmount()==777 && !port.pending.isEmpty(),"partial held");
        src.reject=false;
        var access=new PipeAccess((ServerLevel)port.pipe.getLevel(),port,1,16000);
        access.retry();
        check(port.pending.isEmpty() && src.tank.getFluidAmount()==15223 && dst.tank.getFluidAmount()==777,"retry refund");
    }
    void pair(int i,BlockPos pos){
        input[i]=tanks.computeIfAbsent(pos.west(),k->new Tanks());
        output[i]=tanks.computeIfAbsent(pos.east(),k->new Tanks());
    }
    void verifyPairs(int n){
        for(int i=0;i<n;i++){
            var src=input[i];var dst=output[i];
            check(src.tank.isEmpty() && dst.tank.getFluidAmount()==16000,"active water "+i);
            check(src.battery.getEnergyStored()==0 && dst.battery.getEnergyStored()==1000000,"active FE "+i);
            check(src.gas.extractChemical(oxygen.copy(),Action.SIMULATE).isEmpty() &&
                  dst.gas.extractChemical(oxygen.copy(),Action.SIMULATE).getAmount()==16000,"active oxygen "+i);
        }
    }
    public void verify(int n){
        verifyPairs(n);
        for(var key:keys)check(network.getUnifiedStorage().getStackByKey(key).amount()==STOCK,"network balance "+key);
        check(NetEmcAccessor.getEmc(network)==emc,"unexpected EMC change");
    }
}
