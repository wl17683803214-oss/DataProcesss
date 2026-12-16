package com.example.dataadmin.service;

import com.example.dataadmin.config.OperationLogAdvice;
import com.example.dataadmin.dto.processing.TelemetryFilterClearRequest;
import com.example.dataadmin.dto.processing.TelemetryFilterSelectionRequest;
import com.example.dataadmin.dto.processing.TelemetrySystemSelectRequest;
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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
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
            // 根层复用参数解析配置的同名设备分组，真实设备仍按需展开。
            return groupDeviceNodes(deviceMapper.findOptions(taskId, null), null);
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

    /** 按设备和所属系统文件夹组织命中的遥测参数。 */
    private List<TelemetryFilterNodeVO> search(String taskId, String telemetryCode,
            int selectionType, long targetId) {
        // 沿用现有的代号匹配和勾选状态查询，再按设备归集命中参数。
        Map<Long, List<TelemetryFilterSearchRecord>> matchesByDevice = new LinkedHashMap<>();
        for (TelemetryFilterSearchRecord record : ruleMapper.searchByTelemetryCode(
                taskId, telemetryCode.trim(), selectionType, targetId)) {
            matchesByDevice.computeIfAbsent(record.getDeviceSatelliteId(), id -> new ArrayList<>())
                    .add(record);
        }

        // 每个命中设备只读取一次分类配置，按系统主键复用文件夹节点。
        if (matchesByDevice.isEmpty()) {
            return new ArrayList<>();
        }
        List<DeviceSatelliteOptionVO> matchedOptions = new ArrayList<>();
        Map<Long, TelemetryFilterNodeVO> devices = new HashMap<>();
        for (DeviceSatelliteOptionVO option : deviceMapper.findOptions(taskId, null)) {
            Long deviceId = option.getId();
            List<TelemetryFilterSearchRecord> records = matchesByDevice.get(deviceId);
            if (records == null) {
                continue;
            }
            TelemetryFilterNodeVO device = TelemetryFilterNodeVO.fromDeviceOption(option, false);
            Map<Long, TelemetrySystemConfig> systems = new HashMap<>();
            for (TelemetrySystemConfig system : systemMapper.findByDevice(taskId, deviceId)) {
                systems.put(system.getId(), system);
            }
            Map<Long, TelemetryFilterNodeVO> folders = new HashMap<>();

            // 参数沿用原有主键和勾选状态，未分类参数直接挂在设备下。
            for (TelemetryFilterSearchRecord record : records) {
                String name = record.getTelemetryName() == null ? "" : record.getTelemetryName();
                TelemetryFilterNodeVO parameter = TelemetryFilterNodeVO.of(record.getId(),
                        name + "/" + record.getTelemetryCode(), TelemetryFilterNodeType.PARAMETER,
                        Boolean.TRUE.equals(record.getChecked()), false);
                parameter.setDeviceSatelliteId(deviceId);
                parameter.setDeviceSatelliteName(record.getDeviceSatelliteName());
                parameter.setSystemName(record.getSystemName());
                resolveSearchFolder(device, record.getSystemId(), systems, folders).addChild(parameter);
            }
            matchedOptions.add(option);
            devices.put(deviceId, device);
        }
        return groupDeviceNodes(matchedOptions, devices);
    }

    /** 用同一分组规则组织普通根节点和搜索树。 */
    private List<TelemetryFilterNodeVO> groupDeviceNodes(List<DeviceSatelliteOptionVO> options,
            Map<Long, TelemetryFilterNodeVO> searchNodes) {
        List<TelemetryFilterNodeVO> roots = new ArrayList<>();
        for (DeviceSatelliteOptionVO option : DeviceSatelliteOptionVO.groupDevices(options)) {
            // 卫星保持根节点，设备挂到按名称生成的文件夹下。
            if (option.getChildren() == null) {
                roots.add(searchNodes == null ? TelemetryFilterNodeVO.fromDeviceOption(option, true)
                        : searchNodes.get(option.getId()));
                continue;
            }
            TelemetryFilterNodeVO folder = TelemetryFilterNodeVO.fromDeviceOption(option, false);
            for (DeviceSatelliteOptionVO child : option.getChildren()) {
                folder.addChild(searchNodes == null ? TelemetryFilterNodeVO.fromDeviceOption(child, true)
                        : searchNodes.get(child.getId()));
            }
            roots.add(folder);
        }
        return roots;
    }

    /** 沿系统父级找到已挂接的文件夹，再从上往下补齐本次命中的路径。 */
    private TelemetryFilterNodeVO resolveSearchFolder(TelemetryFilterNodeVO device, Long systemId,
            Map<Long, TelemetrySystemConfig> systems, Map<Long, TelemetryFilterNodeVO> folders) {
        // 遇到缺失或循环的上级关系时停止查找，避免阻断搜索。
        Deque<TelemetrySystemConfig> path = new ArrayDeque<>();
        Set<Long> visited = new HashSet<>();
        TelemetrySystemConfig system = systems.get(systemId);
        while (system != null && !folders.containsKey(system.getId()) && visited.add(system.getId())) {
            path.push(system);
            systemId = system.getParentId();
            system = systems.get(systemId);
        }

        // 只创建有匹配参数的文件夹及其上级。
        TelemetryFilterNodeVO parent = folders.getOrDefault(systemId, device);
        while (!path.isEmpty()) {
            TelemetrySystemConfig current = path.pop();
            TelemetryFilterNodeVO folder = TelemetryFilterNodeVO.of(current.getId(), current.getSystemName(),
                    TelemetryFilterNodeType.SYSTEM, false, false);
            parent.addChild(folder);
            folders.put(current.getId(), folder);
            parent = folder;
        }
        return parent;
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

        // 按提交顺序复用勾选写入和操作日志。
        List<TelemetryParseRuleConfig> rules = new ArrayList<>();
        for (Long id : ids) {
            rules.add(rulesById.get(id));
        }
        applySelections(request, scopeId, rules);
    }

    /** 为指定页面或组件全选系统及其下级参数。 */
    @Transactional(rollbackFor = Exception.class)
    public void selectSystem(TelemetrySystemSelectRequest request) {
        // 与单项勾选和配置导入共用事务锁，锁内校验场景及组件归属。
        deviceMapper.lockGlobalConfiguration();
        long scopeId = scopeService.require(null, request.getSelectionType(), request.getTargetId());

        // 一次查询校验系统归属并展开参数，不单独查询设备主键。
        List<TelemetryParseRuleConfig> rules = ruleMapper.findActiveInSystemTree(request.getSystemId());
        if (rules.isEmpty()) {
            throw new IllegalArgumentException("不存在有效的所属系统");
        }

        // 复用已有勾选规则，保留已选参数并只记录实际变化。
        TelemetryFilterSelectionRequest selection = new TelemetryFilterSelectionRequest();
        selection.setSelectionType(request.getSelectionType());
        selection.setChecked(true);
        applySelections(selection, scopeId, rules);
    }

    /** 按设备和遥测代号保存实际的勾选变化。 */
    private void applySelections(TelemetryFilterSelectionRequest request, long scopeId,
            List<TelemetryParseRuleConfig> rules) {
        // 业务层记录真实变化，避免响应切面生成重复日志。
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(OperationLogAdvice.SELECTION_RECORDED, true, RequestAttributes.SCOPE_REQUEST);
        }

        // 同一设备只查询一次已选代号，并跳过空系统记录和重复勾选关系。
        Map<Long, Set<String>> selectedByDevice = new HashMap<>();
        Map<Long, Set<String>> processedByDevice = new HashMap<>();
        for (TelemetryParseRuleConfig rule : rules) {
            if (rule.getId() == null) {
                continue;
            }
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
