package com.example.dataadmin.dto.collection;

import com.example.dataadmin.dto.IdRequest;

import javax.validation.constraints.NotNull;

/** 卫星采集接口解扰开关请求。 */
public class DescrambleUpdateRequest extends IdRequest {

    /** 解扰状态必须显式提交。 */
    @NotNull(message = "是否解扰不能为空")
    private Boolean descramble;

    public Boolean getDescramble() {
        return descramble;
    }

    public void setDescramble(Boolean descramble) {
        this.descramble = descramble;
    }
}
