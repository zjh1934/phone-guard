package com.zjh1934.phoneguard.sys;

interface IShell {
    String exec(String command) = 1;
    /** 建后台屏，返回 ok:<displayId>:... 或 err:原因 */
    String vCreate(int width, int height, int dpi) = 2;
    /** 后台屏当前画面的 JPEG；还没画面返回空数组 */
    byte[] vFrame(int width, int quality) = 3;
    void vDestroy() = 4;
    void destroy() = 16777114;
}
