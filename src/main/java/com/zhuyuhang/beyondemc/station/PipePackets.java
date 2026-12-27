package com.zhuyuhang.beyondemc.station;

import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.core.Direction;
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
    public static final int POLL=0,VIEW=1,SAVE=2,LINE=3,FRIEND=4,COPY=5,PASTE=6,SHARE=7,STATION=8;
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
    record Session(long id,WeakReference<PipeEntity> ref){}
    private record Clip(String device,CompoundTag[] configs){}
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    private static final Map<ServerPlayer,Clip> clips=new WeakHashMap<>();
    public static void register(PayloadRegistrar r){
        r.playToServer(Request.TYPE,Request.CODEC,(p,c)->c.enqueueWork(()->{
            if(c.player() instanceof ServerPlayer sp)handle(sp,p.t);
        }));
        r.playToClient(Reply.TYPE,Reply.CODEC,(p,c)->c.enqueueWork(()->com.zhuyuhang.beyondemc.client.PipeScreen.accept(p.t)));
    }
    static void open(ServerPlayer p,PipeEntity e,Direction arm,boolean routing){
        var w=PipeWorld.get(p.serverLevel());w.rebuild(p.serverLevel());
        var g=w.groups.get(e);
        if(g==null || !g.line.allows(p.getUUID()) || p.isSpectator()){
            p.displayClientMessage(Component.literal("需要管线管理权限"),true);return;
        }
        var port=g.end(e,arm);
        if(!routing && port!=null && port.shared && linked(p,g,port)){
            StationPackets.openLinked(p,port);
            return;
        }
        var s=new Session(p.getRandom().nextLong(),new WeakReference<>(e));sessions.put(p,s);
        var t=initial(p,s,g,w,port);send(p,t);
    }
    static boolean linked(ServerPlayer p,PipeWorld.Group g,PipeEntity.Port a){
        return g!=null && !a.paused && a.station()!=null && a.station().network==a.net && PipeWorld.admin(p.getUUID(),a.net)
                && !a.station().isRemoved() && g.end(a.pipe,a.side)==a && g.permits(p.getUUID())
                && a.pos.closerToCenterThan(p.position(),8) && a.pipe.getBlockPos().closerToCenterThan(p.position(),8)
                && p.serverLevel().hasChunkAt(a.pos) && p.serverLevel().getBlockEntity(a.pos)==a.station();
    }
    static CompoundTag initial(ServerPlayer p,Session s,PipeWorld.Group g,PipeWorld w,PipeEntity.Port port){
        int idx=port==null?-1:g.ends.indexOf(port);
        var t=view(p,s,g,w,Math.max(0,idx));
        t.putBoolean("open",true);
        if(idx>=0){
            int kind=0;
            for(int k=0;k<(ResourceChannel.MEK?4:3);k++)if(port.mode(k)!=0){kind=k;break;}
            detail(p,t,port,idx,kind,g);
        }
        return t;
    }
    private static void detail(ServerPlayer p,CompoundTag t,PipeEntity.Port a,int idx,int k,PipeWorld.Group g){
        t.putInt("idx",idx);t.putInt("kind",k);
        t.put("cfg",a.config[k].save(p.registryAccess()));
        if(k==2 && a.mode(k)==2){
            for(var other:g.ends){
                if(other.paused || other.config[k].color!=a.config[k].color || other.pos.equals(a.pos))continue;
                if(other.station()!=null){
                    if(other.stationMode(k)!=1 || !other.shared && other.config[k].mode!=1)continue;
                    if(!other.station().armed){
                        t.putString("powerHint","供电站 "+other.pos.toShortString()+" 已暂停，需在站内启用");
                        continue;
                    }
                }
                if(other.mode(k)==1){t.remove("powerHint");return;}
            }
            if(!t.contains("powerHint"))t.putString("powerHint","没有同色 FE 抽取端，请检查电源方向和通道");
        }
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
            if(a.station()!=null){
                r.putBoolean("station",true);r.putBoolean("shared",a.shared);
                r.putBoolean("armed",a.station().armed);
                r.putInt("net",a.station().network);
                r.putBoolean("near",a.pos.closerToCenterThan(p.position(),8) && a.pipe.getBlockPos().closerToCenterThan(p.position(),8));
            }
            for(int k=0;k<4;k++)r.putInt("mode"+k,a.mode(k));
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
        check(p.serverLevel().hasChunkAt(a.pos) && a.seen==p.serverLevel().getBlockEntity(a.pos)
                && (a.seen==null || !a.seen.isRemoved()),"设备已变化，请重新选择端口");
        var s=a.station();
        if(s!=null)check(PipeWorld.admin(p.getUUID(),s.network),"需要物流站网络管理权限");
        check(a.pending.isEmpty(),"有资源待退，请先回收");
    }
    private static void activate(ServerPlayer p,PipeEntity.Port a,boolean shared){
        a.confirm(p.getUUID(),shared,PipeWorld.device(p.serverLevel(),a.pos));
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
                        check(!a.shared,"请先在共享端口单独确认切换为独立规则");
                        check(clip.device.equals(PipeWorld.device(p.serverLevel(),a.pos)),"仅能粘贴至同类设备");
                        targets.add(a);
                    }
                    for(var a:targets){
                        for(int j=0;j<4;j++)a.config[j]=PipeConfig.read(j,clip.configs[j],p.registryAccess());
                        activate(p,a,false);
                    }
                    note="已应用至 "+targets.size()+" 个端口";
                }else{
                    check(idx>=0 && idx<g.ends.size(),"请重新选择端口");
                    var a=g.ends.get(idx);
                    if(op==STATION){
                        check(linked(p,g,a),"请靠近已确认的物流站端口并检查网络权限");
                        StationPackets.openLinked(p,a);return;
                    }else if(op==SHARE){
                        approve(p,a);
                        check(a.station()!=null,"此端口未接物流站");
                        boolean share=t.getBoolean("shared");
                        if(!share)check(!a.paused,"请先确认新设备");
                        activate(p,a,share);
                        if(share && a.pos.closerToCenterThan(p.position(),8) && a.pipe.getBlockPos().closerToCenterThan(p.position(),8)){
                            w.rebuild(p.serverLevel());
                            if(linked(p,w.groups.get(e),a)){StationPackets.openLinked(p,a);return;}
                        }
                        note=share?"已共享物流站对应面":"已恢复独立端口规则";
                    }else if(op==SAVE){
                        approve(p,a);
                        var cfg=t.getCompound("cfg");check(StationPackets.fits(cfg),"样品过大");
                        var edited=PipeConfig.read(k,cfg,p.registryAccess());
                        if(a.shared && a.station()!=null){
                            var route=a.config[k];
                            route.priority=edited.priority;route.color=edited.color;
                            route.rate=edited.rate;route.cross=edited.cross;
                        }else a.config[k]=edited;
                        activate(p,a,a.shared && a.station()!=null);
                        note=a.station()!=null && !a.station().armed?"端口已保存 · 物流站仍暂停，请到站内启用":"已确认设备并保存";
                    }else if(op==COPY){
                        check(!a.shared,"共享规则请在物流站复制");
                        var configs=new CompoundTag[4];
                        for(int j=0;j<4;j++)configs[j]=a.config[j].save(p.registryAccess());
                        clips.put(p,new Clip(PipeWorld.device(p.serverLevel(),a.pos),configs));note="已复制四类配置，不含授权";
                    }else if(op==VIEW){
                        detail(p,msg,a,idx,k,g);
                    }
                    if(op==SHARE || op==SAVE){
                        detail(p,msg,a,idx,k,g);
                        if(msg.contains("powerHint"))note="已保存 · "+msg.getString("powerHint");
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
