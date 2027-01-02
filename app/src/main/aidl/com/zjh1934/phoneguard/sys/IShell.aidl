package com.zjh1934.phoneguard.sys;

import android.view.Surface;

interface IShell {
    String exec(String command) = 1;
    /**
     * 建后台屏，返回 ok:<displayId>:... 或 err:原因。
     * 画面直接进 App 进程的 ImageReader（surface 由 App 传进来），shell 只负责建屏。
     */
    String vCreate(int width, int height, int dpi, in Surface surface) = 2;
    /** 旧路：后台屏 JPEG。现在画面在 App 侧，这里恒返回空数组，保留占位防旧控制端报错 */
    byte[] vFrame(int width, int quality) = 3;
    void vDestroy() = 4;
    /** 协议版本握手：旧 shell 进程没有这个方法，调用会失败，App 据此提示重启 Shizuku */
    int version() = 5;
    /** 以 shell 身份写系统剪贴板（App 后台写会被系统拦），返回 ok 或 err:原因 */
    String setClipboard(String text) = 6;
    void destroy() = 16777114;
}
