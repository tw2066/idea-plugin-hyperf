package com.base.idea.hyperf.apidoc;

import org.jetbrains.annotations.NotNull;

/**
 * http.json operation 的一个 query/path 参数:name + 采样值(供请求骨架填充)。
 */
public class ApiParam {

    public final String name;
    /** 采样值(example > default > enum[0] > 类型占位),已转为字符串 */
    public final String sampleValue;

    public ApiParam(@NotNull String name, @NotNull String sampleValue) {
        this.name = name;
        this.sampleValue = sampleValue;
    }
}
