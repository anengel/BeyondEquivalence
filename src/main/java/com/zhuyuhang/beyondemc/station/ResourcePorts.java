package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.storage.key.impl.EnergyStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.FluidStackKey;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import static com.zhuyuhang.beyondemc.station.ResourceChannel.*;

final class ResourcePorts {
    static void register(RegisterCapabilitiesEvent e){
        e.registerBlockEntity(Capabilities.FluidHandler.BLOCK,Station.TYPE.get(),(be,d)->
                be.exposes(d,FLUID)?new Fluid(be,d.ordinal()):null);
        e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK,Station.TYPE.get(),(be,d)->
                be.exposes(d,ENERGY)?new Energy(be,d.ordinal()):null);
        if(MEK)ChemicalPort.register(e);
    }

    private record Energy(StationEntity be,int side) implements IEnergyStorage {
        ResourceChannel channel(){return be.faces[side].channels[ENERGY];}
        public boolean canReceive(){return be.resourceReady() && channel().direction==Face.RECEIVE && (channel().connection&Face.PIPE)!=0;}
        public boolean canExtract(){return be.resourceReady() && channel().direction==Face.SEND && (channel().connection&Face.PIPE)!=0;}
        public int getEnergyStored(){return extractEnergy(Integer.MAX_VALUE,true);}
        public int getMaxEnergyStored(){return channel().rate;}
        public int receiveEnergy(int n,boolean simulate){
            return channel().pipe(be,side,false,EnergyStackKey.INSTANCE,n,simulate);
        }
        public int extractEnergy(int n,boolean simulate){
            return channel().pipe(be,side,true,EnergyStackKey.INSTANCE,n,simulate);
        }
    }

    private record Fluid(StationEntity be,int side) implements IFluidHandler {
        ResourceChannel channel(){return be.faces[side].channels[FLUID];}
        public int getTanks(){return channel().direction==3?2:1;}
        public FluidStack getFluidInTank(int i){return i==0?drain(Integer.MAX_VALUE,FluidAction.SIMULATE):FluidStack.EMPTY;}
        public int getTankCapacity(int i){return i>=0 && i<getTanks()?channel().rate:0;}
        public boolean isFluidValid(int i,FluidStack stack){
            return i==getTanks()-1 && !stack.isEmpty() && channel().valid(new FluidStackKey(stack));
        }
        public int fill(FluidStack stack,FluidAction action){
            return stack.isEmpty()?0:channel().pipe(be,side,false,new FluidStackKey(stack),stack.getAmount(),action.simulate());
        }
        public FluidStack drain(FluidStack stack,FluidAction action){
            if(stack.isEmpty())return FluidStack.EMPTY;
            int n=channel().pipe(be,side,true,new FluidStackKey(stack),stack.getAmount(),action.simulate());
            return n>0?stack.copyWithAmount(n):FluidStack.EMPTY;
        }
        public FluidStack drain(int max,FluidAction action){
            var key=channel().output();
            if(!(key instanceof FluidStackKey fluid))return FluidStack.EMPTY;
            int n=channel().pipe(be,side,true,key,max,action.simulate());
            return n>0?fluid.copyStackWithCount(n):FluidStack.EMPTY;
        }
    }
}
