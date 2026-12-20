package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.common.block.entity.NetPathwayBlockEntity;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import mekanism.api.Action;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.ChemicalStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import static com.zhuyuhang.beyondemc.station.StationTest.*;

final class NetworkResourceTest {
    static void run(ServerLevel level, BlockPos station, DimensionsNet net) {
        Direction side=Direction.EAST;
        var gas=mekanism.common.capabilities.Capabilities.CHEMICAL.block();
        log("station caps fluid="+(level.getCapability(Capabilities.FluidHandler.BLOCK,station,side)!=null)
                +" energy="+(level.getCapability(Capabilities.EnergyStorage.BLOCK,station,side)!=null)
                +" chemical="+(level.getCapability(gas,station,side)!=null));
        var pos=station.north(2);
        var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("beyonddimensions:net_pathway"));
        check(level.isEmptyBlock(pos) && level.setBlockAndUpdate(pos,block.defaultBlockState()),"pathway placement");
        try {
            ((NetPathwayBlockEntity)level.getBlockEntity(pos)).setNetId(net.getId());
            var fluid=level.getCapability(Capabilities.FluidHandler.BLOCK,pos,side);
            var energy=level.getCapability(Capabilities.EnergyStorage.BLOCK,pos,side);
            var chemical=level.getCapability(gas,pos,side);
            log("pathway caps fluid="+(fluid!=null)+" energy="+(energy!=null)+" chemical="+(chemical!=null));
            var water=new FluidStack(Fluids.WATER,16000);
            var oxygen=new ChemicalStack(MekanismAPI.CHEMICAL_REGISTRY.get(ResourceLocation.parse("mekanism:oxygen")),8000);
            check(!oxygen.isEmpty(),"oxygen");
            long emc=NetEmcAccessor.getEmc(net);
            check(fluid.fill(water.copy(),FluidAction.SIMULATE)==16000 && fluid.drain(water.copy(),FluidAction.EXECUTE).isEmpty(),"simulate water");
            check(energy.receiveEnergy(1000000,true)==1000000 && energy.getEnergyStored()==0,"simulate energy");
            check(chemical.insertChemical(oxygen.copy(),Action.SIMULATE).isEmpty()
                    && chemical.extractChemical(oxygen.copy(),Action.EXECUTE).isEmpty(),"simulate oxygen");
            check(fluid.fill(water.copy(),FluidAction.EXECUTE)==16000,"fill");
            check(energy.receiveEnergy(1000000,false)==1000000,"charge");
            check(chemical.insertChemical(oxygen.copy(),Action.EXECUTE).isEmpty(),"oxygen in");
            for(boolean sim:new boolean[]{true,false}){
                var drained=fluid.drain(water.copy(),sim?FluidAction.SIMULATE:FluidAction.EXECUTE);
                check(drained.getAmount()==16000 && drained.getFluid()==Fluids.WATER,"water out");
                check(energy.extractEnergy(1000000,sim)==1000000,"FE out");
                var got=chemical.extractChemical(oxygen.copy(),sim?Action.SIMULATE:Action.EXECUTE);
                check(got.getAmount()==8000 && got.getChemical()==oxygen.getChemical(),"oxygen out");
            }
            check(fluid.drain(water,FluidAction.EXECUTE).isEmpty() && energy.getEnergyStored()==0
                    && chemical.extractChemical(oxygen,Action.EXECUTE).isEmpty() && NetEmcAccessor.getEmc(net)==emc,"balance");
            log("pathway water=16000 FE=1000000 oxygen=8000 simulate=true overdrawBlocked=true emcDelta=0");
        } finally {
            level.removeBlock(pos,false);
        }
    }
}
