package com.example.dataprocess.collection;

import com.example.dataprocess.entity.CollectInterfaceRuntimeConfig;
import java.util.Arrays;

/** 接收线程提交给数据处理线程的不可变报文。 */
public final class ReceivedDatagram {

    /** 收包时使用的接口配置快照。 */
    private final CollectInterfaceRuntimeConfig interfaceConfig;
    /** 报文交给处理线程前记录的接收时间。 */
    private final long receivedAtMillis;
    /** 本次报文的完整字节副本。 */
    private final byte[] data;

    public ReceivedDatagram(
            CollectInterfaceRuntimeConfig interfaceConfig,
            byte[] data) {
        // 复制字节，确保接收缓冲区不会被其他线程修改。
        this.interfaceConfig = interfaceConfig;
        this.receivedAtMillis = System.currentTimeMillis();
        this.data = Arrays.copyOf(data, data.length);
    }

    public CollectInterfaceRuntimeConfig getInterfaceConfig() {
        return interfaceConfig;
    }

    /** 返回收包时间，避免把处理队列排队时间计入接收时间。 */
    public long getReceivedAtMillis() {
        return receivedAtMillis;
    }

    public byte[] getData() {
        return Arrays.copyOf(data, data.length);
    }
}
