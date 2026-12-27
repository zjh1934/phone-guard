package com.zjh1934.phoneguard;

/** R23：Muse 特权 shell 通道（借鉴 rootremon/RekanBridge 的 IPrivileged.aidl，MIT）。 */
interface IMusePrivileged {
    int probe();
    String shell(String cmd, int timeoutSec);
}
