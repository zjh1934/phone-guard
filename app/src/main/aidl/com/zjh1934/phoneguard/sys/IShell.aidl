package com.zjh1934.phoneguard.sys;

interface IShell {
    String exec(String command) = 1;
    void destroy() = 16777114;
}
