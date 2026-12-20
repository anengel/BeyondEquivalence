package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.integration.module.mekanism.storage.ChemicalHandlerWrapper;
import com.wintercogs.beyonddimensions.integration.module.mekanism.storage.ChemicalStackKey;
import mekanism.api.Action;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.*;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import java.util.function.BiConsumer;
import static com.zhuyuhang.beyondemc.station.ResourceChannel.CHEMICAL;

/** Loaded only with Mekanism present. */
record ChemicalPort(StationEntity be,int side) implements IChemicalHandler {
    static void register(RegisterCapabilitiesEvent e){
        e.registerBlockEntity(Capabilities.CHEMICAL.block(),Station.TYPE.get(),(be,d)->
                be.exposes(d,CHEMICAL)?new ChemicalPort(be,d.ordinal()):null);
    }
    static ChemicalHandlerWrapper neighbor(Level level,BlockPos pos,Direction side){
        var h=level.getCapability(Capabilities.CHEMICAL.block(),pos,side);
        return h==null?null:new ChemicalHandlerWrapper(h);
    }
    static ChemicalStackKey identify(Object value){
        return value instanceof ChemicalStack s && !s.isEmpty()?new ChemicalStackKey(s):null;
    }
    static ChemicalStackKey key(ResourceLocation id){
        return identify(new ChemicalStack(MekanismAPI.CHEMICAL_REGISTRY.get(id),1));
    }
    static String id(Object value){
        if(value instanceof ChemicalStack stack)value=stack.getChemical();
        if(value instanceof Chemical c && !c.isEmptyType())return MekanismAPI.CHEMICAL_REGISTRY.getKey(c).toString();
        return null;
    }
    static void choices(BiConsumer<String,String> add){
        var registry=MekanismAPI.CHEMICAL_REGISTRY;
        for(var c:registry)if(!c.isEmptyType())add.accept(registry.getKey(c).toString(),c.getTextComponent().getString());
    }
    private ResourceChannel channel(){return be.faces[side].channels[CHEMICAL];}
    public int getChemicalTanks(){return channel().direction==3?2:1;}
    public ChemicalStack getChemicalInTank(int tank){return extractChemical(tank,Long.MAX_VALUE,Action.SIMULATE);}
    // This virtual view is not a mutable tank. All writes go through insertChemical.
    public void setChemicalInTank(int tank,ChemicalStack stack){}
    public long getChemicalTankCapacity(int tank){return tank>=0 && tank<getChemicalTanks()?channel().rate:0;}
    public boolean isValid(int tank,ChemicalStack stack){
        return tank==getChemicalTanks()-1 && channel().valid(identify(stack));
    }
    public ChemicalStack insertChemical(int tank,ChemicalStack stack,Action action){
        if(tank!=getChemicalTanks()-1 || stack.isEmpty())return stack;
        int n=channel().pipe(be,side,false,identify(stack),stack.getAmount(),action.simulate());
        return n==0?stack:stack.copyWithAmount(stack.getAmount()-n);
    }
    public ChemicalStack extractChemical(int tank,long amount,Action action){
        if(tank!=0 || !(channel().output() instanceof ChemicalStackKey key))return ChemicalStack.EMPTY;
        int n=channel().pipe(be,side,true,key,amount,action.simulate());
        return n>0?key.copyStackWithCount(n):ChemicalStack.EMPTY;
    }
    public ChemicalStack insertChemical(ChemicalStack s,Action a){return insertChemical(getChemicalTanks()-1,s,a);}
    public ChemicalStack extractChemical(long n,Action a){return extractChemical(0,n,a);}
    public ChemicalStack extractChemical(ChemicalStack s,Action a){
        return !s.isEmpty() && new ChemicalStackKey(s).equals(channel().output())
                ?extractChemical(0,s.getAmount(),a):ChemicalStack.EMPTY;
    }
}
