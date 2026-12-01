package com.example.dataadmin.service;

import com.example.dataadmin.config.OperationLogAdvice;
import com.example.dataadmin.dto.processing.TelemetryFilterClearRequest;
import com.example.dataadmin.dto.processing.TelemetryFilterSelectionRequest;
import com.example.dataadmin.entity.MonitorDashboardWidget;
import com.example.dataadmin.entity.TelemetryParseRuleConfig;
import com.example.dataadmin.entity.TelemetryFilterSearchRecord;
import com.example.dataadmin.entity.TelemetrySystemConfig;
import com.example.dataadmin.enums.TelemetryFilterNodeType;
import com.example.dataadmin.enums.BusinessEnums;
import com.example.dataadmin.enums.SystemLogLevel;
import com.example.dataadmin.enums.SystemLogSource;
import com.example.dataadmin.mapper.DeviceSatelliteMapper;
import com.example.dataadmin.mapper.ProcessedTelemetryFilterSelectionMapper;
import com.example.dataadmin.mapper.TelemetryParseRuleConfigMapper;
import com.example.dataadmin.mapper.TelemetrySystemConfigMapper;
import com.example.dataadmin.vo.processing.DeviceSatelliteOptionVO;
import com.example.dataadmin.vo.processing.TelemetryFilterNodeVO;
import com.example.dataadmin.vo.processing.TelemetrySystemNodeVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;

/** 按需展开遥测筛选树并持久保存参数勾选状态。 */
@Service
@Transactional(readOnly = true)
public class TelemetryFilterService {
    /** 参数主键分批查询，避免一次勾选过多参数时超过数据库绑定参数限制。 */
    private static final int RULE_QUERY_BATCH_SIZE = 500;

    /** 复用操作日志服务，离线构造时可不注入。 */
    @org.springframework.beans.factory.annotation.Autowired
    private OperationLogService operationLogs;
    @org.springframework.beans.factory.annotation.Autowired
    private com.example.dataadmin.mapper.MonitorDashboardWidgetMapper widgetMapper;

    private final DeviceSatelliteMapper deviceMapper;
    private final TelemetrySystemConfigMapper systemMapper;
    private final TelemetryParseRuleConfigMapper ruleMapper;
    private final ProcessedTelemetryFilterSelectionMapper selectionMapper;
    private final TelemetrySelectionScopeService scopeService;

    public TelemetryFilterService(DeviceSatelliteMapper deviceMapper,
            TelemetrySystemConfigMapper systemMapper,
            TelemetryParseRuleConfigMapper ruleMapper,
            ProcessedTelemetryFilterSelectionMapper selectionMapper,
            TelemetrySelectionScopeService scopeService) {
        this.deviceMapper = deviceMapper;
        this.systemMapper = systemMapper;
        this.ruleMapper = ruleMapper;
        this.selectionMapper = selectionMapper;
        this.scopeService = scopeService;
    }

    /** 按当前展开位置返回直属节点，设备级参数排在系统节点前面。 */
    public List<TelemetryFilterNodeVO> list(String taskId, Long deviceId, Long systemId,
            String telemetryCode, Integer selectionType, Long targetId) {
        long scopeId = scopeService.require(taskId, selectionType, targetId);
        if (telemetryCode != null && !telemetryCode.trim().isEmpty()) {
            if (deviceId != null || systemId != null) {
                throw new IllegalArgumentException("按遥测代号搜索时不能同时指定设备卫星或所属系统");
            }
            return search(taskId, telemetryCode, selectionType, scopeId);
        }
        List<TelemetryFilterNodeVO> nodes = new ArrayList<>();
        if (deviceId == null) {
            if (systemId != null) {
                throw new IllegalArgumentException("展开所属系统时必须指定设备卫星主键");
            }
            for (DeviceSatelliteOptionVO device : deviceMapper.findOptions(taskId, null)) {
                nodes.add(TelemetryFilterNodeVO.of(device.getId(), device.getName(),
                        TelemetryFilterNodeType.DEVICE, false, true));
            }
            return nodes;
        }
        if (deviceMapper.findActive(taskId, deviceId) == null) {
            throw new IllegalArgumentException("不存在有效的设备卫星");
        }
        if (systemId != null && systemMapper.findActive(taskId, deviceId, systemId) == null) {
            throw new IllegalArgumentException("当前设备下不存在有效的所属系统");
        }
        // 一次取得当前设备已选代号，再只查询当前展开层级直属参数。
        Set<String> selected = new HashSet<>(selectionMapper.findSelectedCodes(
                taskId, deviceId, selectionType, scopeId));
        for (TelemetryParseRuleConfig rule : ruleMapper.findDirectBySystem(taskId, deviceId, systemId)) {
            String name = rule.getTelemetryName() == null ? "" : rule.getTelemetryName();
            nodes.add(TelemetryFilterNodeVO.of(rule.getId(),
                    name + "/" + rule.getTelemetryCode(), TelemetryFilterNodeType.PARAMETER,
                    selected.contains(rule.getTelemetryCode()), false));
        }
        long parentId = systemId == null ? 0L : systemId;
        for (TelemetrySystemConfig system : systemMapper.findChildren(taskId, deviceId, parentId)) {
            nodes.add(TelemetryFilterNodeVO.of(system.getId(), system.getSystemName(),
                    TelemetryFilterNodeType.SYSTEM, false, true));
        }
        return nodes;
    }

    /** 遥测代号搜索直接返回当前任务全部匹配的可勾选参数。 */
    private List<TelemetryFilterNodeVO> search(String taskId, String telemetryCode,
            int selectionType, long targetId) {
        // 去除输入两端空白后按遥测代号的包含内容查询。
        String code = telemetryCode.trim();
        List<TelemetryFilterNodeVO> nodes = new ArrayList<>();
        for (TelemetryFilterSearchRecord record : ruleMapper.searchByTelemetryCode(
                taskId, code, selectionType, targetId)) {
            String name = record.getTelemetryName() == null ? "" : record.getTelemetryName();
            TelemetryFilterNodeVO node = TelemetryFilterNodeVO.of(record.getId(),
                    name + "/" + record.getTelemetryCode(), TelemetryFilterNodeType.PARAMETER,
                    Boolean.TRUE.equals(record.getChecked()), false);
            node.setDeviceSatelliteId(record.getDeviceSatelliteId());
            node.setDeviceSatelliteName(record.getDeviceSatelliteName());
            // 直接使用导入时保存的完整系统路径，不逐条查询系统表。
            node.setSystemName(record.getSystemName());
            nodes.add(node);
        }
        return nodes;
    }

    /** 参数管理页面查询设备下全部系统层级，供前端组织树形显示。 */
    public List<TelemetrySystemNodeVO> systems(String taskId, Long deviceId) {
        if (deviceId == null || deviceMapper.findActive(taskId, deviceId) == null) {
            throw new IllegalArgumentException("全局配置中不存在有效的设备卫星");
        }
        List<TelemetrySystemConfig> systems = systemMapper.findByDevice(taskId, deviceId);
        Map<Long, TelemetrySystemNodeVO> nodesById = new HashMap<>();
        for (TelemetrySystemConfig system : systems) {
            TelemetrySystemNodeVO node = new TelemetrySystemNodeVO();
            node.setId(system.getId());
            node.setSystemName(system.getSystemName());
            node.setParentId(system.getParentId());
            node.setSortOrder(system.getSortOrder());
            nodesById.put(node.getId(), node);
        }
        // 第二遍按父主键挂接，根节点按导入顺序返回。
        List<TelemetrySystemNodeVO> roots = new ArrayList<>();
        for (TelemetrySystemConfig system : systems) {
            TelemetrySystemNodeVO node = nodesById.get(system.getId());
            TelemetrySystemNodeVO parent = nodesById.get(system.getParentId());
            if (parent == null) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }

    /** 先校验整批参数，再在同一事务中保存勾选，任意异常整体回滚。 */
    @Transactional(rollbackFor = Exception.class)
    public void update(TelemetryFilterSelectionRequest request) {
        // 第一步：兼容单个主键和英文逗号分隔的多个主键，完整校验格式后去重。
        List<Long> ids = parseRuleIds(request.getParseRuleId());
        if (request.getChecked() == null) {
            throw new IllegalArgumentException("勾选状态不能为空");
        }

        // 第二步：与整页导入、参数表替换共用事务锁，锁内复用场景与组件归属校验。
        deviceMapper.lockGlobalConfiguration();
        long scopeId = scopeService.require(request.getTaskId(),
                request.getSelectionType(), request.getTargetId());

        // 第三步：复用现有批量查询，全部参数均有效后才允许修改任何勾选记录。
        Map<Long, TelemetryParseRuleConfig> rulesById = new HashMap<>();
        for (int start = 0; start < ids.size(); start += RULE_QUERY_BATCH_SIZE) {
            List<Long> batch = ids.subList(start, Math.min(start + RULE_QUERY_BATCH_SIZE, ids.size()));
            for (TelemetryParseRuleConfig rule : ruleMapper.findActiveByIds(request.getTaskId(), batch)) {
                rulesById.put(rule.getId(), rule);
            }
        }
        for (Long id : ids) {
            if (!rulesById.containsKey(id)) {
                throw new IllegalArgumentException("全局配置中不存在有效的遥测参数，参数主键：" + id);
            }
        }

        // 第四步：业务层记录真实变化，禁止响应日志切面再追加笼统或重复的成功日志。
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(OperationLogAdvice.SELECTION_RECORDED, true, RequestAttributes.SCOPE_REQUEST);
        }

        // 第五步：同一设备仅查询一次已选代号，同设备同代号的多个参数共用一份勾选。
        Map<Long, Set<String>> selectedByDevice = new HashMap<>();
        Map<Long, Set<String>> processedByDevice = new HashMap<>();
        for (Long id : ids) {
            TelemetryParseRuleConfig rule = rulesById.get(id);
            Long deviceId = rule.getDeviceSatelliteId();
            Set<String> processed = processedByDevice.computeIfAbsent(deviceId, key -> new HashSet<>());
            if (!processed.add(rule.getTelemetryCode())) {
                continue;
            }
            Set<String> selected = selectedByDevice.computeIfAbsent(deviceId,
                    key -> new HashSet<>(selectionMapper.findSelectedCodes(request.getTaskId(),
                            key, request.getSelectionType(), scopeId)));
            updateSelection(request, rule, scopeId, selected.contains(rule.getTelemetryCode()));
        }
    }

    /** 主键只允许正整数字符串，空项、非法字符及超出长整数范围均拒绝整批请求。 */
    private List<Long> parseRuleIds(String value) {
        // 第一步：保留分隔后的空项，防止连续逗号或末尾逗号被静默忽略。
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("参数解析配置主键不能为空");
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (String part : value.split(",", -1)) {
            String idText = part.trim();
            if (!idText.matches("[0-9]+")) {
                throw new IllegalArgumentException("参数解析配置主键必须为正整数，多个主键请使用英文逗号分隔，且不能包含空项");
            }
            // 第二步：按数值去重并保持提交顺序，避免同一主键产生重复写入与日志。
            try {
                long id = Long.parseLong(idText);
                if (id <= 0) {
                    throw new IllegalArgumentException("参数解析配置主键必须大于零");
                }
                ids.add(id);
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("参数解析配置主键超出长整数范围");
            }
        }
        return new ArrayList<>(ids);
    }

    /** 复用单个勾选的持久化与提交后日志逻辑，由批量入口统一控制事务。 */
    private void updateSelection(TelemetryFilterSelectionRequest request, TelemetryParseRuleConfig rule,
            long scopeId, boolean before) {
        // 第一步：勾选时只保存有效记录，取消时物理删除并清理历史取消记录。
        boolean after = Boolean.TRUE.equals(request.getChecked());
        if (after) {
            if (!before) {
                selectionMapper.save(request.getTaskId(), rule.getDeviceSatelliteId(),
                        rule.getTelemetryCode(), request.getSelectionType(), scopeId);
            }
        } else {
            selectionMapper.deleteSelected(request.getTaskId(), rule.getDeviceSatelliteId(),
                    rule.getTelemetryCode(), request.getSelectionType(), scopeId);
        }
        // 第二步：重复取消可清理历史记录，只有状态变化时才在事务提交后记录中文日志。
        if (before == after) { return; }
        if (operationLogs != null) {
            com.example.dataadmin.entity.DeviceSatellite device = deviceMapper.findActive(request.getTaskId(), rule.getDeviceSatelliteId());
            String scope = com.example.dataadmin.enums.BusinessEnums.SelectionType.fromCode(request.getSelectionType()).getLabel();
            com.example.dataadmin.entity.MonitorDashboardWidget widget = scopeId == 0 ? null : widgetMapper.findById(scopeId);
            String detail = "筛选框：" + scope + "；目标ID：" + scopeId
                    + (widget == null ? "" : "；组件名称：" + widget.getWidgetTitle() + "；组件ID：" + widget.getId())
                    + "；设备卫星：" + (device == null ? "未取得名称" : device.getName()) + "；设备卫星ID：" + rule.getDeviceSatelliteId()
                    + "；所属系统路径：" + rule.getSystemName() + "；参数名称：" + rule.getTelemetryName()
                    + "；遥测代号：" + rule.getTelemetryCode() + "；参数ID：" + rule.getId()
                    + "；状态：" + (before ? "已勾选" : "未勾选") + " → " + (after ? "已勾选" : "未勾选");
            operationLogs.record(request.getTaskId(), com.example.dataadmin.enums.SystemLogSource.TELEMETRY_FILTER,
                    com.example.dataadmin.enums.SystemLogLevel.INFO,
                    scope + "遥测参数" + (after ? "已勾选" : "已取消勾选"), detail);
        }
    }

    /** 按现有勾选场景清除单个页面或组件，整个操作失败时统一回滚。 */
    @Transactional(rollbackFor = Exception.class)
    public void clear(TelemetryFilterClearRequest request) {
        // 第一步：取得全局事务锁，与单项勾选和配置导入保持串行。
        String taskId = request.getTaskId();
        deviceMapper.lockGlobalConfiguration();

        // 第二步：锁内复用场景校验，确保组件属于当前用户且类型匹配。
        long scopeId = scopeService.require(taskId, request.getSelectionType(), request.getTargetId());

        // 第三步：物理删除当前范围内全部勾选记录，不受树展开或搜索条件影响。
        int clearedCount = selectionMapper.clearByScope(taskId, request.getSelectionType(), scopeId);

        // 第四步：业务层负责真实变化日志，重复清除成功时不生成重复日志。
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(OperationLogAdvice.SELECTION_RECORDED, true, RequestAttributes.SCOPE_REQUEST);
        }
        if (clearedCount == 0 || operationLogs == null) {
            return;
        }

        // 第五步：复用已有枚举中文名称和事务提交后日志，记录清除范围及实际数量。
        String scope = BusinessEnums.SelectionType.fromCode(request.getSelectionType()).getLabel();
        MonitorDashboardWidget widget = scopeId == 0 ? null : widgetMapper.findById(scopeId);
        String detail = "筛选框：" + scope + "；目标ID：" + scopeId
                + (widget == null ? "" : "；组件名称：" + widget.getWidgetTitle() + "；组件ID：" + widget.getId())
                + "；删除勾选记录数量：" + clearedCount + "；结果：勾选记录已清除";
        operationLogs.record(taskId, SystemLogSource.TELEMETRY_FILTER, SystemLogLevel.INFO,
                scope + "遥测参数筛选已清除", detail);
    }

}
