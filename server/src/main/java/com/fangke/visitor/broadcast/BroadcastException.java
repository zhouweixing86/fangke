package com.fangke.visitor.broadcast;

/** 广播系统调用失败（网络、鉴权、合成失败等），由调用方降级处理，不影响通行主业。 */
public class BroadcastException extends RuntimeException {

    public BroadcastException(String message) {
        super(message);
    }
}
