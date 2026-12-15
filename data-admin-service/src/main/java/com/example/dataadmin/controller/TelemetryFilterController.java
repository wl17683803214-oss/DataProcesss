package com.example.dataadmin.controller;

import com.example.common.response.ApiResponse;
import com.example.dataadmin.dto.processing.TelemetryFilterClearRequest;
import com.example.dataadmin.dto.processing.TelemetryFilterSelectionRequest;
import com.example.dataadmin.dto.processing.TelemetrySystemSelectRequest;
import com.example.dataadmin.vo.processing.TelemetrySystemNodeVO;
import com.example.dataadmin.service.TelemetryFilterService;
import com.example.dataadmin.vo.processing.TelemetryFilterNodeVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/** 数据处理页面所属系统与参数筛选接口。 */
@RestController
@RequestMapping("/processing")
public class TelemetryFilterController {
    private final TelemetryFilterService service;

    public TelemetryFilterController(TelemetryFilterService service) {
        this.service = service;
    }

    /** 查询当前设备的有效所属系统节点。 */
    @GetMapping("/systems")
    public ApiResponse<List<TelemetrySystemNodeVO>> systems( @RequestParam Long deviceSatelliteId) {
        return ApiResponse.success(service.systems(null, deviceSatelliteId));
    }

    /** 常规模式逐级展开，传遥测代号时按所属系统文件夹返回匹配参数。 */
    @GetMapping("/telemetry-filter-tree")
    public ApiResponse<List<TelemetryFilterNodeVO>> tree(
            @RequestParam(required = false) Long deviceSatelliteId,
            @RequestParam(required = false) Long systemId,
            @RequestParam(required = false) String telemetryCode,
            @RequestParam Integer selectionType,
            @RequestParam Long targetId) {
        return ApiResponse.success(service.list(null, deviceSatelliteId, systemId,
                telemetryCode, selectionType, targetId));
    }

    /** 勾选或取消勾选时，在同一事务中保存单个或多个遥测参数。 */
    @PostMapping("/telemetry-filter-selection/update")
    public ApiResponse<Boolean> update(@Valid @RequestBody TelemetryFilterSelectionRequest request) {
        service.update(request);
        return ApiResponse.success(true);
    }

    /** 全选指定系统及其下级系统的遥测参数。 */
    @PostMapping("/telemetry-filter-selection/select-system")
    public ApiResponse<Boolean> selectSystem(@Valid @RequestBody TelemetrySystemSelectRequest request) {
        // 后端展开参数范围，空系统也视为操作成功。
        service.selectSystem(request);
        return ApiResponse.success(true);
    }

    /** 清除当前页面或组件的全部参数勾选。 */
    @PostMapping("/telemetry-filter-selection/clear")
    public ApiResponse<Boolean> clear(@Valid @RequestBody TelemetryFilterClearRequest request) {
        // 第一步：由业务层校验清除范围并在事务内取消勾选。
        service.clear(request);
        // 第二步：当前范围没有勾选记录时也返回成功，允许重复调用。
        return ApiResponse.success(true);
    }
}
