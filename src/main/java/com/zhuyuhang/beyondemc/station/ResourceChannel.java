package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.*;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.impl.*;
import com.wintercogs.beyonddimensions.common.block.entity.NetedBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import java.util.function.BiConsumer;
import static com.zhuyuhang.beyondemc.station.Face.*;

/** One non-item channel per medium and face. Amounts stay in native units, never EMC. */
public final class ResourceChannel {
    public static final int FLUID=0, ENERGY=1, CHEMICAL=2, COUNT=3, LIMIT=1_000_000_000;
    public static final boolean MEK=ModList.get().isLoaded("mekanism");
    public final int kind;
    public int direction, connection=3, rate;
    public String out="", in="";
    private IStackKey<?> sendKey, receiveKey;
    private int pulseOut,pulseIn,usedOut,usedIn,skip,cursor;
    private long tick=Long.MIN_VALUE, sent, received, lastSent, lastReceived;
    private String reason="等待";
    private boolean resolved;

    public ResourceChannel(int kind){
        this.kind=kind;
        rate=kind==ENERGY?1_000_000:16_000;
    }
    public static void choices(int kind,BiConsumer<String,String> add){
        if(kind==FLUID){
            for(var f:BuiltInRegistries.FLUID){
                if(f!=Fluids.EMPTY && f.defaultFluidState().isSource())
                    add.accept(BuiltInRegistries.FLUID.getKey(f).toString(),new FluidStack(f,1).getHoverName().getString());
            }
        }else if(kind==CHEMICAL && MEK)ChemicalPort.choices(add);
    }
    public static String ingredient(int kind,Object value){
        if(kind==FLUID && value instanceof FluidStack f && !f.isEmpty())
            return BuiltInRegistries.FLUID.getKey(f.getFluid()).toString();
        if(kind==CHEMICAL && MEK)return ChemicalPort.id(value);
        return null;
    }
    private IStackKey<?> key(String name){
        if(kind==ENERGY)return EnergyStackKey.INSTANCE;
        var id=ResourceLocation.tryParse(name);
        if(id==null)return null;
        if(kind==CHEMICAL)return MEK?ChemicalPort.key(id):null;
        var f=BuiltInRegistries.FLUID.get(id);
        return f==Fluids.EMPTY || !f.defaultFluidState().isSource()?null:new FluidStackKey(new FluidStack(f,1));
    }
    void reset(){
        resolved=false;skip=0;tick=Long.MIN_VALUE;
        pulseOut=pulseIn=0;
    }
    boolean resolve(){
        if(!resolved){
            sendKey=key(out);
            receiveKey=key(in);
            resolved=true;
        }
        return direction!=0 && (kind!=CHEMICAL || MEK)
                && ((direction&SEND)==0 || sendKey!=null)
                && ((direction&RECEIVE)==0 || in.isEmpty() || receiveKey!=null)
                && (direction!=3 || kind!=ENERGY && !sendKey.equals(receiveKey));
    }
    void validate(){
        if(direction!=0 && (kind!=CHEMICAL || MEK) && !resolve())
            throw new IllegalArgumentException("请选择有效的送出资源，收发不可同种");
    }
    CompoundTag save(){
        var t=new CompoundTag();
        t.putInt("dir",direction);t.putInt("link",connection);t.putInt("rate",rate);
        t.putString("out",out);t.putString("in",in);
        return t;
    }
    static ResourceChannel read(int kind,CompoundTag t){
        var c=new ResourceChannel(kind);
        c.direction=t.getInt("dir");c.connection=t.getInt("link");c.rate=t.getInt("rate");
        c.out=t.getString("out");c.in=t.getString("in");
        if(c.direction<0 || c.direction>3 || c.connection<1 || c.connection>3 || c.rate<1 || c.rate>LIMIT
                || c.in.length()>200 || c.out.length()>200 || kind==ENERGY && c.direction==3)
            throw new IllegalArgumentException("资源方向或速率无效");
        return c;
    }
    void savePulse(CompoundTag t,String prefix){
        t.putInt(prefix+"s",pulseOut);t.putInt(prefix+"r",pulseIn);
    }
    void loadPulse(CompoundTag t,String prefix){
        pulseOut=Math.clamp(t.getInt(prefix+"s"),0,rate);
        pulseIn=Math.clamp(t.getInt(prefix+"r"),0,rate);
    }
    void pulse(){pulseOut=pulseIn=rate;skip=0;}
    void report(CompoundTag row){
        row.putString("why"+kind,direction==0?"关闭":reason);
        row.putLong("sent"+kind,lastSent);row.putLong("received"+kind,lastReceived);
    }
    private int limit(StationEntity be,int side,boolean output){
        if((direction&(output?SEND:RECEIVE))==0)return 0;
        long now=be.getLevel().getGameTime();
        if(tick!=now){tick=now;usedOut=usedIn=0;}
        int left=rate-(output?usedOut:usedIn);
        return switch(be.faces[side].redstone){
            case 1 -> be.powered(side)?left:0;
            case 2 -> be.powered(side)?0:left;
            case 3 -> Math.min(left,output?pulseOut:pulseIn);
            default -> left;
        };
    }
    private void moved(StationEntity be,int side,boolean output,int n){
        if(n<=0)return;
        if(output){usedOut+=n;sent+=n;}else{usedIn+=n;received+=n;}
        if(be.faces[side].redstone==3){
            if(output)pulseOut-=n;else pulseIn-=n;
            be.setChanged();
        }
        skip=0;reason="运行中";
    }
    private boolean accepts(IStackKey<?> k){
        return (direction&RECEIVE)!=0 && k!=null && ((direction&SEND)==0 || !k.equals(sendKey))
                && (in.isEmpty() || k.equals(receiveKey));
    }
    IStackKey<?> output(){return resolve() && (direction&SEND)!=0?sendKey:null;}
    boolean valid(IStackKey<?> key){return resolve() && accepts(key);}

    int pipe(StationEntity be,int side,boolean output,IStackKey<?> key,long request,boolean simulate){
        if(request<=0 || (connection&PIPE)==0 || !resolve() || !be.resourceReady())return 0;
        if(output?sendKey==null || !sendKey.equals(key):!accepts(key))return 0;
        int n=(int)Math.min(request,limit(be,side,output));
        if(n<=0)return 0;
        var net=be.network();
        if(net==null)return 0;
        be.busy=true;
        try{
            int actual=network(net,key,output,n,simulate);
            if(!simulate)moved(be,side,output,actual);
            return actual;
        }finally{be.busy=false;}
    }
    private static int network(DimensionsNet net,IStackKey<?> k,boolean output,int n,boolean simulate){
        var storage=net.getUnifiedStorage();
        long done=output?storage.extract(k,n,simulate,false).amount():n-storage.insert(k,n,simulate).amount();
        return Math.clamp(done,0,n);
    }
    private IStackHandlerWrapper<?> neighbor(Level level,BlockPos pos,Direction side){
        if(kind==FLUID){
            var h=level.getCapability(Capabilities.FluidHandler.BLOCK,pos,side);
            return h==null?null:new FluidHandlerWrapper(h);
        }
        if(kind==ENERGY){
            var h=level.getCapability(Capabilities.EnergyStorage.BLOCK,pos,side);
            return h==null?null:new EnergyHandlerWrapper(h);
        }
        return MEK?ChemicalPort.neighbor(level,pos,side):null;
    }
    private IStackKey<?> identify(Object stack){
        if(kind==ENERGY)return EnergyStackKey.INSTANCE;
        if(stack instanceof FluidStack f)return f.isEmpty()?null:new FluidStackKey(f);
        return kind==CHEMICAL && MEK?ChemicalPort.identify(stack):null;
    }
    // Wrappers consume the native stack type selected by neighbor() and key().
    @SuppressWarnings("unchecked")
    void work(StationEntity be,int side,DimensionsNet net){
        var level=be.getLevel();
        if(level.getGameTime()%20==0){lastSent=sent;lastReceived=received;sent=received=0;}
        if(!resolve()){reason=kind==CHEMICAL && !MEK?"未装 Mekanism":"资源不可用";return;}
        int a=limit(be,side,true), b=limit(be,side,false);
        if(a+b==0){if(usedIn+usedOut==0)reason="红石暂停";return;}
        if((connection&ACTIVE)==0){if(sent+received==0)reason="等待管道";return;}
        if(skip>0){skip--;return;}
        Direction d=StationEntity.SIDES[side];
        BlockPos pos=be.getBlockPos().relative(d);
        skip=9;
        if(!level.hasChunkAt(pos)){reason="区块未加载";return;}
        var other=level.getBlockEntity(pos);
        if(other instanceof StationEntity || other instanceof NetedBlockEntity){reason="防回流";return;}
        var h=(IStackHandlerWrapper<Object>)neighbor(level,pos,d.getOpposite());
        if(h==null){reason="无相邻接口";return;}
        reason="无库存或对方拒收";
        if(a>0){
            int n=network(net,sendKey,true,a,true);
            if(n>0){
                n-=Math.clamp(h.insert(sendKey.copyStackWithCount(n),true),0,n);
                if(n>0)n=network(net,sendKey,true,n,false);
                if(n>0){
                    int rest=Math.clamp(h.insert(sendKey.copyStackWithCount(n),false),0,n);
                    if(rest>0)be.returnResource(net,sendKey,rest);
                    moved(be,side,true,n-rest);
                }
            }
        }
        if(b<=0 || !be.clear())return;
        int slots=h.getSlots();
        for(int i=0;i<Math.min(64,slots);i++){
            int slot=Math.floorMod(cursor++,slots);
            var k=identify(h.getStackInSlot(slot));
            if(!accepts(k))continue;
            int n=Math.clamp(h.extract(k.copyStackWithCount(b),true),0,b);
            if(n==0)continue;
            n=network(net,k,false,n,true);
            if(n==0){reason="网络已满";continue;}
            int got=Math.clamp(h.extract(k.copyStackWithCount(n),false),0,n);
            if(got==0)continue;
            be.returnResource(net,k,got);
            moved(be,side,false,got);
            break;
        }
    }
}
