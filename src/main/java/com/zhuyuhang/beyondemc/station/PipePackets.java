package com.zhuyuhang.beyondemc.station;

import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class PipePackets {
    public static final int POLL=0,VIEW=1,SAVE=2,LINE=3,FRIEND=4,COPY=5,PASTE=6;
    public record Request(CompoundTag t) implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("beyondemc","pipe_request"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=ByteBufCodecs.COMPOUND_TAG.map(Request::new,Request::t).cast();
        public Type<Request> type(){return TYPE;}
    }
    public record Reply(CompoundTag t) implements CustomPacketPayload {
        static final Type<Reply> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("beyondemc","pipe_view"));
        static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC=ByteBufCodecs.COMPOUND_TAG.map(Reply::new,Reply::t).cast();
        public Type<Reply> type(){return TYPE;}
    }
    private record Session(long id,WeakReference<PipeEntity> ref){}
    private record Clip(String device,CompoundTag[] configs){}
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    private static final Map<ServerPlayer,Clip> clips=new WeakHashMap<>();
    public static void register(PayloadRegistrar r){
        r.playToServer(Request.TYPE,Request.CODEC,(p,c)->c.enqueueWork(()->{
            if(c.player() instanceof ServerPlayer sp)handle(sp,p.t);
        }));
        r.playToClient(Reply.TYPE,Reply.CODEC,(p,c)->c.enqueueWork(()->com.zhuyuhang.beyondemc.client.PipeScreen.accept(p.t)));
    }
    static void open(ServerPlayer p,PipeEntity e){
        var w=PipeWorld.get(p.serverLevel());w.rebuild(p.serverLevel());
        var g=w.groups.get(e);
        if(g==null || !g.line.allows(p.getUUID()) || p.isSpectator()){
            p.displayClientMessage(Component.literal("需要管线管理权限"),true);return;
        }
        var s=new Session(p.getRandom().nextLong(),new WeakReference<>(e));sessions.put(p,s);
        var t=view(p,s,g,w,0);t.putBoolean("open",true);send(p,t);
    }
    static void send(ServerPlayer p,CompoundTag t){PacketDistributor.sendToPlayer(p,new Reply(t));}
    static final int PAGE=48;
    static CompoundTag view(ServerPlayer p,Session s,PipeWorld.Group g,PipeWorld w,int offset){
        var t=new CompoundTag();var l=g.line;
        t.putLong("id",s.id);t.putLong("rev",w.revision);
        t.putInt("size",g.pipes.size());t.putInt("count",g.ends.size());
        t.putInt("maximum",com.zhuyuhang.beyondemc.config.BeyondEmcConfig.pipeMaximum());
        t.putIntArray("rates",l.rates);t.putBoolean("lights",l.lights);t.putInt("route",l.route);
        t.putBoolean("owner",l.owner.equals(p.getUUID()));
        t.putBoolean("manage",g.permits(p.getUUID()));t.putBoolean("safe",g.safe());
        var clip=clips.get(p);
        if(clip!=null){
            t.putString("clip",clip.device);
            for(int k=0;k<4;k++){
                var c=clip.configs[k];
                t.putInt("copy"+k,c.getInt("mode"));
                t.putInt("speed"+k,c.getInt("rate"));
                t.putInt("color"+k,c.getInt("color"));
                t.putInt("rules"+k,c.getList("rules",10).size());
                if(k==0)t.putBoolean("cross",c.getBoolean("cross"));
            }
        }
        var rows=new ListTag();
        offset=Math.clamp(offset,0,Math.max(0,g.ends.size()-1));t.putInt("start",offset);
        for(int i=offset;i<Math.min(g.ends.size(),offset+PAGE);i++){
            var a=g.ends.get(i);var r=new CompoundTag();rows.add(r);
            r.putString("device",PipeWorld.device(p.serverLevel(),a.pos));r.putLong("pos",a.pos.asLong());
            r.putInt("side",a.side.ordinal());r.putBoolean("pause",a.paused);
            r.putLongArray("out",a.lastOut);r.putLongArray("in",a.lastIn);
            for(int k=0;k<4;k++)r.putInt("mode"+k,a.config[k].mode);
            if(!a.pending.isEmpty()){
                var contents=a.pending.get(com.wintercogs.beyonddimensions.common.init.BDDataComponents.ISTACK_SLOTS);
                r.putLong("pending",a.pendingKind==0 || contents==null || contents.isEmpty()?a.pending.getCount():contents.getFirst().amount());
                r.putInt("kind",a.pendingKind);
            }
        }
        t.put("ends",rows);return t;
    }
    private static void check(boolean yes,String why){if(!yes)throw new IllegalArgumentException(why);}
    private static void approve(ServerPlayer p,PipeEntity.Port a){
        var s=a.station();
        if(s!=null)check(PipeWorld.admin(p.getUUID(),s.network),"需要物流站网络管理权限");
        check(a.pending.isEmpty(),"有资源待退，请先回收");
    }
    private static void activate(ServerPlayer p,PipeEntity.Port a){
        a.device=PipeWorld.device(p.serverLevel(),a.pos);a.net=a.station()==null?-1:a.station().network;
        a.paused=false;a.editor=p.getUUID();Arrays.fill(a.pulse,0);a.pipe.changed();
    }
    private static void handle(ServerPlayer p,CompoundTag t){
        var s=sessions.get(p);if(s==null || s.id!=t.getLong("id"))return;
        var e=s.ref.get();var w=PipeWorld.get(p.serverLevel());w.rebuild(p.serverLevel());
        var g=w.groups.get(e);var who=p.getUUID();
        if(g==null || !g.line.allows(who) || e.isRemoved() || p.isSpectator() || !e.getBlockPos().closerToCenterThan(p.position(),8)){
            sessions.remove(p);var close=new CompoundTag();close.putLong("id",s.id);close.putBoolean("close",true);send(p,close);return;
        }
        int op=t.getInt("op"),idx=t.getInt("idx"),k=t.getInt("kind");
        if(k<0 || k>3)return;
        var msg=new CompoundTag();String note="";
        try{
            if(op!=POLL){
                check(t.getLong("rev")==w.revision,"管线已变化，请刷新后重新选择");
                var line=g.line;
                if(op!=VIEW)check(g.permits(who),"需要管线和全部相关网络管理权限");
                if(op==LINE || op==FRIEND){
                    for(var group:w.loaded)if(group.line==line)check(group.permits(who),"其他分段缺少管理权限");
                    if(op==LINE){
                        int rate=PipeConfig.value(t,"rate",PipeConfig.MAX);
                        line.route=PipeConfig.value(t,"route",2);
                        line.lights=t.getBoolean("lights");line.rates[k]=rate;
                    }else{
                        check(line.owner.equals(who),"仅所有者可更改授权");
                        String name=t.getString("name");
                        var friend=p.getServer().getPlayerList().getPlayerByName(name);
                        UUID id=friend==null?UUID.fromString(name):friend.getUUID();
                        if(t.getBoolean("remove"))line.friends.remove(id);else line.friends.add(id);
                    }
                    w.setDirty();w.revision++;note="管线设置已更新";
                }else if(op==PASTE){
                    var clip=clips.get(p);check(clip!=null,"请先复制");
                    var indices=t.getIntArray("indices");check(indices.length>0 && indices.length<=256,"一次选择 1 至 256 个端口");
                    var targets=new LinkedHashSet<PipeEntity.Port>();
                    for(int i:indices){
                        check(i>=0 && i<g.ends.size(),"无效端口");
                        var a=g.ends.get(i);approve(p,a);
                        check(clip.device.equals(PipeWorld.device(p.serverLevel(),a.pos)),"仅能粘贴至同类设备");
                        targets.add(a);
                    }
                    for(var a:targets){
                        for(int j=0;j<4;j++)a.config[j]=PipeConfig.read(j,clip.configs[j],p.registryAccess());
                        activate(p,a);
                    }
                    note="已应用至 "+targets.size()+" 个端口";
                }else{
                    check(idx>=0 && idx<g.ends.size(),"请重新选择端口");
                    var a=g.ends.get(idx);
                    if(op==SAVE){
                        approve(p,a);
                        var cfg=t.getCompound("cfg");check(cfg.sizeInBytes()<=24000,"样品过大");
                        a.config[k]=PipeConfig.read(k,cfg,p.registryAccess());activate(p,a);note="已确认设备并保存";
                    }else if(op==COPY){
                        var configs=new CompoundTag[4];
                        for(int j=0;j<4;j++)configs[j]=a.config[j].save(p.registryAccess());
                        clips.put(p,new Clip(PipeWorld.device(p.serverLevel(),a.pos),configs));note="已复制四类配置，不含授权";
                    }else if(op==VIEW){
                        msg.putInt("idx",idx);msg.putInt("kind",k);msg.put("cfg",a.config[k].save(p.registryAccess()));
                    }
                }
            }
            if(w.dirty){w.rebuild(p.serverLevel());g=w.groups.get(e);}
            msg.putBoolean("ok",true);
        }catch(IllegalArgumentException ex){note=ex.getMessage();}
        if(g==null)return;
        msg.merge(view(p,s,g,w,t.getInt("start")));msg.putInt("op",op);
        if(note!=null && !note.isEmpty())msg.putString("note",note);
        send(p,msg);
    }
}
