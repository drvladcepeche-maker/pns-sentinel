package com.psurvival.worker.nativebridge;

/** JNI bridge for the pinned local HevSocks5Server instance. */
public final class PnsSocks5Server {
    private PnsSocks5Server() {}

    static {
        System.loadLibrary("hev-socks5-server");
    }

    public static native boolean Socks5StartService(String configPath);
    public static native boolean Socks5StopService();
    public static native boolean Socks5IsRunning();
}
