package com.example.dataadmin.dto.processing;

import javax.validation.constraints.NotNull;
import javax.validation.constraints.Positive;

/** 系统参数全选请求。 */
public class TelemetrySystemSelectRequest extends TelemetryFilterClearRequest {
    /** 筛选树系统节点主键。 */
    @NotNull(message = "所属系统主键不能为空")
    @Positive(message = "所属系统主键必须大于零")
    private Long systemId;

    /** 获取系统主键。 */
    public Long getSystemId() {
        return systemId;
    }

    /** 设置系统主键。 */
    public void setSystemId(Long systemId) {
        this.systemId = systemId;
    }
}
