package com.zhuyuhang.beyondemc.network;

/** 在服务端取料入口标记调用来源。存档按稳定名称保存，客户端不能替请求指定来源。 */
public enum Device {
    INTERFACE("网络接口"), PATHWAY("维度网络通道"), FURNACE("炉类"), RESTOCK("补货器"),
    FEEDER("喂食器"), CANNON("蓝图接口"), JEI("配方填充"), AE2("AE2"), RS("RS"), OTHER("其他自动化"),
    CRAFT("手动合成"), SUPPLY("自动补货"), STATION("维度物流站"), CHAIN_TOTEM("饰链图腾");
    public final String title;
    Device(String title) { this.title=title; }
    private static final ThreadLocal<Device> ACTIVE=new ThreadLocal<>();
    public static Device current() { return ACTIVE.get()==null ? OTHER : ACTIVE.get(); }
    public Scope enter() {
        Device previous=ACTIVE.get();
        ACTIVE.set(this);
        return ()->{ if(previous==null) ACTIVE.remove(); else ACTIVE.set(previous); };
    }
    public interface Scope extends AutoCloseable { @Override void close(); }
}
