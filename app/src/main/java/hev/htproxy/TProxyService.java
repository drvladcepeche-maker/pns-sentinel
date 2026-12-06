package hev.htproxy;

/** JNI bridge for the pinned HevSocks5Tunnel native library. */
public final class TProxyService {
    private TProxyService() {}

    static {
        System.loadLibrary("hev-socks5-tunnel");
    }

    public static native boolean TProxyStartService(String configPath, int tunFd);
    public static native boolean TProxyStopService();
    public static native boolean TProxyIsRunning();
    public static native long[] TProxyGetStats();
    public static native byte[] TProxyDrainPackets();
    public static native long TProxyGetTapDroppedPackets();
}
