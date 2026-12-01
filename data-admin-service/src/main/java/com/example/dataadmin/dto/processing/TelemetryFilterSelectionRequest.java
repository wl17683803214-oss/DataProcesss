package com.example.dataadmin.dto.processing;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

/** 单个或多个遥测参数勾选状态更新请求。 */
public class TelemetryFilterSelectionRequest {
    /** 参数解析配置主键，多个使用英文逗号分隔；数字单值由现有反序列化配置兼容为字符串。 */
    @NotBlank(message = "参数解析配置主键不能为空")
    private String parseRuleId;
    /** 勾选时为真，取消时为假。 */
    @NotNull
    private Boolean checked;
    /** 勾选场景编码。 */
    @NotNull
    private Integer selectionType;
    /** 固定页面为零，可视化页面为组件主键。 */
    @NotNull
    private Long targetId;

    /** 兼容内部调用，勾选和布局不再具有任务归属。 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String getTaskId() { return null; }
    /** 兼容旧参数，不保存任务绑定。 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public void setTaskId(String ignored) { }
    /** 读取兼容单选和多选的参数主键文本。 */
    public String getParseRuleId() { return parseRuleId; }
    /** 保存原始主键文本，由业务层统一校验并去重。 */
    public void setParseRuleId(String parseRuleId) { this.parseRuleId = parseRuleId; }
    public Boolean getChecked() { return checked; }
    public void setChecked(Boolean checked) { this.checked = checked; }
    public Integer getSelectionType() { return selectionType; }
    public void setSelectionType(Integer value) { this.selectionType = value; }
    public Long getTargetId() { return targetId; }
    public void setTargetId(Long value) { this.targetId = value; }
}
