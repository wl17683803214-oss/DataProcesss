package com.example.dataadmin.service.impl;

import com.example.common.response.PageResult;
import com.example.common.enums.TelemetryFrameStatus;
import com.example.common.greptime.GreptimeStore;
import com.example.dataadmin.service.support.TelemetryFrameAssembler;
import com.example.dataadmin.entity.TelemetryParseRuleConfig;
import com.example.dataadmin.entity.ProcessedTelemetryFilterSelection;
import com.example.dataadmin.entity.DeviceSatellite;
import com.example.dataadmin.entity.TelemetrySystemConfig;
import com.example.dataadmin.entity.CollectProtocolConfig;
import com.example.dataadmin.dto.processing.TelemetryParseRuleBatchUpdateRequest;
import com.example.dataadmin.mapper.TelemetrySystemConfigMapper;
import com.example.dataadmin.mapper.CollectProtocolConfigMapper;
import com.example.dataadmin.mapper.ProcessedTelemetryFilterSelectionMapper;
import com.example.dataadmin.mapper.DeviceSatelliteMapper;
import com.example.dataadmin.enums.DeviceSatelliteType;
import com.example.dataadmin.enums.EnumData;
import com.example.dataadmin.enums.BusinessEnums;
import com.example.dataadmin.service.support.ParameterWorkbookParser;
import com.example.dataadmin.service.monitor.support.SystemResourceMetrics;
import com.example.dataadmin.vo.processing.DeviceSatelliteOptionVO;
import com.example.dataadmin.entity.ProcessingRuleConfig;
import com.example.dataadmin.entity.InvalidTelemetryFrame;
import com.example.dataadmin.mapper.DashboardMapper;
import com.example.dataadmin.mapper.CollectInterfaceConfigMapper;
import com.example.dataadmin.mapper.TelemetryParseRuleConfigMapper;
import com.example.dataadmin.mapper.ProcessingRuleConfigMapper;
import com.example.dataadmin.service.DataProcessingService;
import com.example.dataadmin.service.ProcessedTelemetryQueryService;
import com.example.dataadmin.service.support.TelemetryQueryTimeRange;
import com.example.dataadmin.service.CollectInterfaceRuntimeSyncService;
import com.example.dataadmin.service.VisualizationParameterSyncService;
import com.example.dataadmin.vo.processing.DataProcessingOverviewVO;
import com.example.dataadmin.vo.processing.DataProcessingRealtimeVO;
import com.example.dataadmin.vo.processing.CollectInterfaceOptionVO;
import com.example.dataadmin.vo.processing.RealtimeTelemetryFrameVO;
import com.example.dataadmin.vo.processing.ProcessedTelemetryVO;
import com.example.dataadmin.vo.processing.ProcessedTelemetryCurveVO;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.sql.Timestamp;

/**
 * 数据处理页面业务实现。
 *
 * 查询默认使用只读事务，新增、修改和删除操作单独开启写事务。
 */
@Service
@Transactional(readOnly = true)
public class DataProcessingServiceImpl implements DataProcessingService {

    private static final int IMPORT_BATCH_SIZE = 500;
    /** 任务下各采集接口实时处理速率Redis键前缀。 */
    private static final String PROCESSING_CURRENT_PREFIX =
            "dashboard:processing:current:";
    /** 当前任务的五秒滚动处理速率Redis键前缀。 */
    private static final String PROCESSING_WINDOW_RATE_PREFIX =
            "dashboard:processing:window-rate:";

    /** 数据处理统计数据访问组件。 */
    private final DashboardMapper dashboardMapper;

    /** 采集接口筛选项数据访问组件。 */
    private final CollectInterfaceConfigMapper collectInterfaceMapper;

    /** 遥测解析规则数据访问组件。 */
    private final TelemetryParseRuleConfigMapper parseRuleMapper;
    private final ProcessingRuleConfigMapper processingRuleConfigMapper;
    /** 采集接口运行配置同步服务。 */
    private final CollectInterfaceRuntimeSyncService runtimeSyncService;
    /** 独立遥测数据访问组件，不参与金仓事务。 */
    private final GreptimeStore telemetryStore;
    /** 已勾选参数的独立批量查询组件。 */
    private final ProcessedTelemetryQueryService processedTelemetryQueryService;
    /** 可视化参数筛选项同步服务。 */
    private final VisualizationParameterSyncService parameterSyncService;

    /** 设备卫星关联与替换锁。 */
    private final DeviceSatelliteMapper deviceSatelliteMapper;
    /** 所属系统层级访问组件。 */
    private final TelemetrySystemConfigMapper systemMapper;
    /** 导入时核对仍被协议配置引用的设备。 */
    private final CollectProtocolConfigMapper protocolMapper;
    /** 筛选勾选状态在重新导入后按遥测代号保留。 */
    private final ProcessedTelemetryFilterSelectionMapper selectionMapper;
    /** 工作簿读取和字段校验。 */
    private final ParameterWorkbookParser workbookParser;
    /** Redis字符串访问组件。 */
    private final StringRedisTemplate redisTemplate;
    /** 与当前健康查询共用的 CPU 和物理内存指标读取组件。 */
    @Autowired
    private SystemResourceMetrics systemResourceMetrics;
    /** 实时指标JSON读取组件。 */
    private final ObjectMapper objectMapper;

    public DataProcessingServiceImpl(
            DashboardMapper dashboardMapper,
            CollectInterfaceConfigMapper collectInterfaceMapper,
            TelemetryParseRuleConfigMapper parseRuleMapper,
            ProcessingRuleConfigMapper processingRuleConfigMapper,
            CollectInterfaceRuntimeSyncService runtimeSyncService,
            GreptimeStore telemetryStore,
            VisualizationParameterSyncService parameterSyncService,
            DeviceSatelliteMapper deviceSatelliteMapper,
            TelemetrySystemConfigMapper systemMapper,
            CollectProtocolConfigMapper protocolMapper,
            ProcessedTelemetryFilterSelectionMapper selectionMapper,
            ParameterWorkbookParser workbookParser,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            ProcessedTelemetryQueryService processedTelemetryQueryService) {
        this.dashboardMapper = dashboardMapper;
        this.collectInterfaceMapper = collectInterfaceMapper;
        this.parseRuleMapper = parseRuleMapper;
        this.processingRuleConfigMapper = processingRuleConfigMapper;
        this.runtimeSyncService = runtimeSyncService;
        this.telemetryStore = telemetryStore;
        this.parameterSyncService = parameterSyncService;
        this.deviceSatelliteMapper = deviceSatelliteMapper;
        this.systemMapper = systemMapper;
        this.protocolMapper = protocolMapper;
        this.selectionMapper = selectionMapper;
        this.workbookParser = workbookParser;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.processedTelemetryQueryService = processedTelemetryQueryService;
    }

    /** 查询全局配置中页面筛选框使用的未删除采集接口。 */
    @Override
    public List<CollectInterfaceOptionVO> listCollectInterfaceOptions(String taskId, String interfaceName) {
        // 采集接口统一管理，空白名称视为未填写筛选条件。
        return collectInterfaceMapper.findOptions(null, trimToNull(interfaceName));
    }

    /** 查询页面顶部统计卡片。 */
    @Override
    public DataProcessingOverviewVO getOverview(String taskId) {
        // 直接从五秒统计表汇总，空结果由SQL统一转换为零。
        return dashboardMapper.findProcessingOverview(taskId);
    }

    /** 查询实时处理指标。 */
    @Override
    public DataProcessingRealtimeVO getRealtime(String taskId) {
        DataProcessingRealtimeVO result = new DataProcessingRealtimeVO();
        try {
            // 第一步：读取处理服务生成的任务级PDXP帧滚动速率。
            double processRate = processingRate(taskId);
            // 展示时统一四舍五入，整数速率不追加无意义的小数位。
            result.setProcessRate(BigDecimal.valueOf(processRate)
                    .setScale(2, RoundingMode.HALF_UP)
                    .stripTrailingZeros().toPlainString() + " 条/秒");
        } catch (RuntimeException ignored) {
            // Redis暂时不可用或缓存内容异常时返回带单位的零值，保证页面可用。
        }
        // 第二步：独立读取 CPU 和内存，Redis 异常时也返回这两项指标。
        applyRuntimeMetric(result);
        return result;
    }

    /** 优先读取任务级滚动速率，兼容尚未升级的处理服务。 */
    private double processingRate(String taskId) {
        String windowRate = redisTemplate.opsForValue().get(PROCESSING_WINDOW_RATE_PREFIX + "global");
        if (windowRate != null) {
            return Double.parseDouble(windowRate);
        }

        // 旧处理服务还没有滚动快照时，按原口径汇总各接口的最新速率。
        Map<Object, Object> metrics = redisTemplate.opsForHash().entries(
                PROCESSING_CURRENT_PREFIX + "global");
        double total = 0D;
        for (Object value : metrics.values()) {
            try {
                // 每个接口独立解析，单条异常数据不影响其他接口的统计结果。
                JsonNode metric = objectMapper.readTree(String.valueOf(value));
                total += Math.max(0D, metric.path("processRate").asDouble(0D));
            } catch (Exception ignored) {
                // 非当前统计组件写入的无效字段不参与本次汇总。
            }
        }
        return total;
    }

    /** 将处理服务 CPU 和本机内存指标格式化为页面字段。 */
    private void applyRuntimeMetric(DataProcessingRealtimeVO result) {
        // 第一步：复用当前健康查询的 CPU 口径，采样有效时附上百分号。
        Double cpuUsage = systemResourceMetrics.readCurrentCpuUsage(systemResourceMetrics::readCpuUsage);
        result.setCpuUsage(cpuUsage == null ? null : String.format(Locale.ROOT, "%.2f%%", cpuUsage));
        // 第二步：读取机器物理内存使用率，保持与系统告警一致的计算口径。
        result.setMemoryUsage(String.format(
                Locale.ROOT, "%.2f%%", systemResourceMetrics.readMemoryUsage()));
    }

    /** 将时间范围内最新的一百条正常帧转换为数组响应。 */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<RealtimeTelemetryFrameVO> listRealtimeTelemetryFrames(
            String taskId, Long interfaceId, LocalDateTime startTime, LocalDateTime endTime) {
        // 第一步：校验条件，公共映射使用绑定变量限定任务和接口。
        Map<String, Object> query = frameQuery(taskId, interfaceId, TelemetryFrameStatus.NORMAL, startTime, endTime);
        // 第二步：历史与实时接口共用组装逻辑，保留原有字段和中文检查结果。
        return TelemetryFrameAssembler.normal(telemetryStore.frames(query));
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<ProcessedTelemetryVO> listProcessedTelemetry(String taskId,
            Integer selectionType, Long targetId, String telemetryType, LocalDateTime startTime, LocalDateTime endTime) {
        // 将可选协议类型和时间范围传递给单条语句的批量最新值查询。
        return processedTelemetryQueryService.latest(
                null, selectionType, targetId, telemetryType, startTime, endTime);
    }

    /** 使用一条语句读取勾选参数在时间范围内的全部有效曲线点。 */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<ProcessedTelemetryCurveVO> listProcessedTelemetryCurves(String taskId,
            Integer selectionType, Long targetId, String telemetryType, LocalDateTime startTime, LocalDateTime endTime) {
        // 查询组件按参数归属组装时间和数值，保持原有曲线结构。
        return processedTelemetryQueryService.curves(
                null, selectionType, targetId, telemetryType, startTime, endTime);
    }
    /** 异常帧保留记录字段，按时间范围返回最新的一百条。 */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<InvalidTelemetryFrame> listInvalidTelemetryFrames(
            String taskId, Long interfaceId, LocalDateTime startTime, LocalDateTime endTime) {
        // 第一步：正常和异常整帧共用相同的身份与时间范围校验。
        Map<String, Object> query = frameQuery(taskId, interfaceId, TelemetryFrameStatus.ABNORMAL, startTime, endTime);
        // 第二步：复用相同的完整原码转换和中文状态组装，响应结构保持不变。
        return TelemetryFrameAssembler.abnormal(telemetryStore.frames(query));
    }

    /** 构造绑定参数，接口不再接收或暴露数据库路径。 */
    private Map<String, Object> frameQuery(String taskId, Long interfaceId,
            TelemetryFrameStatus status, LocalDateTime startTime, LocalDateTime endTime) {
        // 第一步：固定本次时间范围，四个接口使用相同的十五分钟缺省规则。
        TelemetryQueryTimeRange range = TelemetryQueryTimeRange.resolve(startTime, endTime);
        // 整帧历史查询限定到一个真实接口。
        if (interfaceId == null || interfaceId <= 0) {
            throw new IllegalArgumentException("采集接口主键不能为空且必须大于零");
        }
        Map<String, Object> query = new HashMap<>();
        query.put("interfaceId", interfaceId);
        query.put("checkStatus", status.getValue());
        // 第二步：使用已校验边界绑定时间参数，条数限制由映射固定。
        range.applyTo(query);
        return query;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Override
    @Transactional
    public ProcessingRuleConfig getProcessingRuleConfig(String taskId) {
        // 第一步：读取固定主键的全局开关，不依赖试验任务或范围字段。
        ProcessingRuleConfig config = processingRuleConfigMapper.findGlobal();
        if (config != null) {
            return config;
        }
        config = new ProcessingRuleConfig();
        // 第二步：兼容尚未初始化配置的环境，并发首次访问不覆盖已有值。
        config.setParameterRangeCheckEnabled(0);
        processingRuleConfigMapper.insert(config);
        return processingRuleConfigMapper.findGlobal();
    }

    @Override
    @Transactional
    public ProcessingRuleConfig saveProcessingRuleConfig(ProcessingRuleConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("处理规则配置不能为空");
        }
        // 第一步：复用全局事务锁，并确保并发首次保存也能写入本次开关值。
        deviceSatelliteMapper.lockGlobalConfiguration();
        processingRuleConfigMapper.insert(config);
        processingRuleConfigMapper.update(config);
        // 事务提交后通知数据处理模块刷新当前接口的规则开关快照。
        runtimeSyncService.syncAfterCommit();
        return processingRuleConfigMapper.findGlobal();
    }

    /** 查询当前任务指定类型的设备卫星筛选项。 */
    @Override
    public List<DeviceSatelliteOptionVO> listDeviceSatellites(String taskId, String type) {
        // 类型先去除首尾空白，未传或空字符串时不参与查询筛选。
        String normalizedType = type == null ? null : type.trim();
        if (normalizedType != null && !normalizedType.isEmpty()) {
            DeviceSatelliteType.requireValid(normalizedType);
        }
        return deviceSatelliteMapper.findOptions(taskId, normalizedType);
    }

    /** 参数列表必须同时限定任务与设备卫星。 */
    @Override
    public List<TelemetryParseRuleConfig> listParseRules(String taskId, Long deviceSatelliteId) {
        requireDevice(taskId, deviceSatelliteId);
        return parseRuleMapper.findAllByTaskId(taskId, deviceSatelliteId);
    }

    /** 参数解析配置使用数据库分页，指定系统时只查询该系统直属参数。 */
    @Override
    public PageResult<TelemetryParseRuleConfig> pageParseRules(String taskId,
            Long deviceSatelliteId, Long systemId, Integer pageNum, Integer pageSize) {
        requireDevice(taskId, deviceSatelliteId);
        if (systemId != null && systemMapper.findActive(taskId, deviceSatelliteId, systemId) == null) {
            throw new IllegalArgumentException("当前设备下不存在有效的所属系统");
        }
        int normalizedPageNum = pageNum == null ? 1 : pageNum;
        int normalizedPageSize = pageSize == null ? 20 : pageSize;
        if (normalizedPageNum < 1 || normalizedPageSize < 1 || normalizedPageSize > 200) {
            throw new IllegalArgumentException("页码或每页数量不正确");
        }
        long total = parseRuleMapper.countPage(taskId, deviceSatelliteId, systemId);
        List<TelemetryParseRuleConfig> records = total == 0
                ? new ArrayList<>() : parseRuleMapper.findPage(taskId, deviceSatelliteId,
                        systemId, normalizedPageSize,
                        (long) (normalizedPageNum - 1) * normalizedPageSize);
        return new PageResult<>(normalizedPageNum, normalizedPageSize, total, records);
    }

    /** 先验证整批最终数据，再在同一事务中修改参数和勾选记录。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchUpdateParseRules(TelemetryParseRuleBatchUpdateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("批量修改请求不能为空");
        }
        String taskId = request.getTaskId();
        List<TelemetryParseRuleBatchUpdateRequest.Item> items = request.getItems();
        if (items == null || items.isEmpty() || items.size() > 200) {
            throw new IllegalArgumentException("单次必须修改1到200条遥测参数");
        }
        // 第一步：按任务串行化导入与编辑，并一次加载本批次原始记录。
        deviceSatelliteMapper.lockGlobalConfiguration();
        List<Long> ids = new ArrayList<>(items.size());
        Set<Long> distinctIds = new HashSet<>();
        for (TelemetryParseRuleBatchUpdateRequest.Item item : items) {
            if (item == null || item.getId() == null || item.getDeviceSatelliteId() == null
                    || !distinctIds.add(item.getId())) {
                throw new IllegalArgumentException("参数主键或设备主键无效，或批次中存在重复参数");
            }
            ids.add(item.getId());
        }
        Map<Long, TelemetryParseRuleConfig> originalById = new HashMap<>();
        for (TelemetryParseRuleConfig original : parseRuleMapper.findActiveByIds(taskId, ids)) {
            originalById.put(original.getId(), original);
        }
        if (originalById.size() != items.size()) {
            throw new IllegalArgumentException("批次中存在无效或已删除的参数");
        }

        // 第二步：复用导入校验，并从当前设备系统树生成完整所属系统路径。
        Map<Long, Map<Long, TelemetrySystemConfig>> systemsByDevice = new HashMap<>();
        Map<Long, List<TelemetryParseRuleConfig>> updatesByDevice = new HashMap<>();
        for (TelemetryParseRuleBatchUpdateRequest.Item item : items) {
            TelemetryParseRuleConfig original = originalById.get(item.getId());
            if (!item.getDeviceSatelliteId().equals(original.getDeviceSatelliteId())) {
                throw new IllegalArgumentException("参数不能移动到其他设备卫星：" + item.getId());
            }
            TelemetryParseRuleConfig update = new TelemetryParseRuleConfig();
            BeanUtils.copyProperties(item, update);
            update.setTaskId(taskId);
            update.setSystemName(systemPath(taskId, update.getDeviceSatelliteId(),
                    update.getSystemId(), systemsByDevice));
            workbookParser.validate(update);
            updatesByDevice.computeIfAbsent(update.getDeviceSatelliteId(),
                    ignored -> new ArrayList<>()).add(update);
        }

        // 第三步：仅检查序号冲突，遥测代号允许重复以供处理链路去重。
        for (Map.Entry<Long, List<TelemetryParseRuleConfig>> group : updatesByDevice.entrySet()) {
            List<Long> batchIds = new ArrayList<>();
            List<String> tableIndexes = new ArrayList<>();
            Set<String> uniqueIndexes = new HashSet<>();
            for (TelemetryParseRuleConfig update : group.getValue()) {
                batchIds.add(update.getId());
                tableIndexes.add(update.getTableIndex());
                if (!uniqueIndexes.add(update.getTableIndex())) {
                    throw new IllegalArgumentException("同一设备卫星的序号不能重复");
                }
            }
            if (parseRuleMapper.findBatchConflict(taskId, group.getKey(), batchIds,
                    tableIndexes) != null) {
                throw new IllegalArgumentException("修改后的序号与已有参数重复");
            }
        }

        // 第四步：先为整批记录腾出唯一键，再写入每条记录的最终业务字段。
        Map<Long, List<ProcessedTelemetryFilterSelection>> selectedByDevice = new HashMap<>();
        for (Long deviceId : updatesByDevice.keySet()) {
            selectedByDevice.put(deviceId,
                    selectionMapper.findSelectedByDevice(taskId, deviceId));
        }
        for (TelemetryParseRuleBatchUpdateRequest.Item item : items) {
            TelemetryParseRuleConfig temporary = new TelemetryParseRuleConfig();
            temporary.setId(item.getId());
            temporary.setDeviceSatelliteId(item.getDeviceSatelliteId());
            String suffix = UUID.randomUUID().toString();
            temporary.setTableIndex("__batch_index_" + suffix);
            if (parseRuleMapper.updateTemporaryKeys(taskId, temporary) != 1) {
                throw new IllegalStateException("暂存遥测参数唯一键失败：" + item.getId());
            }
        }
        for (List<TelemetryParseRuleConfig> group : updatesByDevice.values()) {
            for (TelemetryParseRuleConfig update : group) {
                if (parseRuleMapper.updateOne(taskId, update) != 1) {
                    throw new IllegalStateException("修改遥测参数失败：" + update.getId());
                }
            }
        }

        // 第五步：先收集改名记录，不能误清除仍由其他重复参数使用的原代号勾选。
        Map<Long, List<Long>> renamedIdsByDevice = new HashMap<>();
        Map<Long, Set<String>> oldCodesByDevice = new HashMap<>();
        Map<TelemetryParseRuleConfig, List<ProcessedTelemetryFilterSelection>> selectedRenames =
                new LinkedHashMap<>();
        for (List<TelemetryParseRuleConfig> group : updatesByDevice.values()) {
            for (TelemetryParseRuleConfig update : group) {
                String oldCode = originalById.get(update.getId()).getTelemetryCode();
                if (!oldCode.equals(update.getTelemetryCode())) {
                    renamedIdsByDevice.computeIfAbsent(update.getDeviceSatelliteId(),
                            ignored -> new ArrayList<>()).add(update.getId());
                    oldCodesByDevice.computeIfAbsent(update.getDeviceSatelliteId(),
                            ignored -> new HashSet<>()).add(oldCode);
                    for (ProcessedTelemetryFilterSelection selected
                            : selectedByDevice.get(update.getDeviceSatelliteId())) {
                        if (oldCode.equals(selected.getTelemetryCode())) {
                            selectedRenames.computeIfAbsent(update,
                                    ignored -> new ArrayList<>()).add(selected);
                        }
                    }
                }
            }
        }
        // 原代号没有未改名记录时才清理；交换代号仍按原记录迁移已有勾选。
        for (Map.Entry<Long, Set<String>> group : oldCodesByDevice.entrySet()) {
            for (String code : group.getValue()) {
                if (parseRuleMapper.countUnchangedCode(taskId, group.getKey(), code,
                        renamedIdsByDevice.get(group.getKey())) == 0) {
                    selectionMapper.deleteByParameter(taskId, group.getKey(), code);
                }
            }
        }
        for (Map.Entry<TelemetryParseRuleConfig,
                List<ProcessedTelemetryFilterSelection>> rename : selectedRenames.entrySet()) {
            TelemetryParseRuleConfig update = rename.getKey();
            for (ProcessedTelemetryFilterSelection selected : rename.getValue()) {
                selectionMapper.save(selected.getTaskId(), update.getDeviceSatelliteId(),
                        update.getTelemetryCode(), selected.getSelectionType(),
                        selected.getTargetId());
            }
        }
        // 第六步：刷新本批可视化筛选项，并在提交后同步运行快照。
        parameterSyncService.synchronizeChangedParameters(taskId, ids);
        // 参数修改提交后刷新已启用接口的解析快照，无需重启监听。
        runtimeSyncService.syncAfterCommit();
        return items.size();
    }

    /** 根据选中的系统主键恢复从根系统到当前系统的完整名称路径。 */
    private String systemPath(String taskId, Long deviceId, Long systemId,
            Map<Long, Map<Long, TelemetrySystemConfig>> systemsByDevice) {
        if (systemId == null) {
            return null;
        }
        if (systemId <= 0) {
            throw new IllegalArgumentException("所属系统主键不正确");
        }
        Map<Long, TelemetrySystemConfig> systems = systemsByDevice.computeIfAbsent(deviceId,
                id -> {
                    Map<Long, TelemetrySystemConfig> values = new HashMap<>();
                    for (TelemetrySystemConfig system : systemMapper.findByDevice(taskId, id)) {
                        values.put(system.getId(), system);
                    }
                    return values;
                });
        List<String> names = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        long currentId = systemId;
        while (currentId != 0) {
            TelemetrySystemConfig system = systems.get(currentId);
            if (system == null || !visited.add(currentId)) {
                throw new IllegalArgumentException("当前设备下不存在有效的所属系统：" + systemId);
            }
            names.add(system.getSystemName());
            currentId = system.getParentId();
        }
        Collections.reverse(names);
        return String.join("\\", names);
    }

    /** 先校验全部文件内容，再按任务和类型仅替换同名设备的系统及参数。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int importParseRules(
            String taskId,
            String type,
            String fileName,
            byte[] content) {
        DeviceSatelliteType.requireValid(type);
        // 按已校验的类型读取卫星Excel首个工作表，并使用固定列顺序。
        Map<String, List<TelemetryParseRuleConfig>> sheets =
                workbookParser.parse(taskId, fileName, content, DeviceSatelliteType.SATELLITE.getValue().equals(type));
        return persistImportedRules(taskId, type, sheets, null);
    }

    /** 基线查询和校验完成后才开启写事务，避免网络请求持有数据库锁。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int importBaselineRules(String taskId,
            Map<String, List<TelemetryParseRuleConfig>> rules, Map<String, String> names) {
        // 复用现有任务校验、替换锁、系统层级和页面同步逻辑。
        return persistImportedRules(taskId, DeviceSatelliteType.SATELLITE.getValue(), rules, names);
    }

    /** 设备同步沿用文件导入的同名匹配方式，并固定使用设备枚举。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int importBaselineDeviceRules(String taskId,
            Map<String, List<TelemetryParseRuleConfig>> rules) {
        // 远程查询与全部参数校验结束后才加锁，整批设备统一提交。
        return persistImportedRules(taskId, DeviceSatelliteType.DEVICE.getValue(), rules, null);
    }

    /** 文件及设备同步按名称匹配，卫星同步按编码匹配，统一维护参数和所属系统。 */
    private int persistImportedRules(String taskId, String type,
            Map<String, List<TelemetryParseRuleConfig>> sheets, Map<String, String> names) {
        // 第一步：锁定替换过程，防止并发导入或编辑留下多套有效记录。
        deviceSatelliteMapper.lockGlobalConfiguration();
        // 第二步：文件按名称匹配，基线按卫星编码匹配，未返回项保留原有配置。
        boolean deviceImport = DeviceSatelliteType.DEVICE.getValue().equals(type);
        Map<String, DeviceSatellite> existing = new HashMap<>();
        java.util.Set<String> conflicts = new java.util.HashSet<>();
        // 设备按名称和BID定位，卫星继续沿用原匹配规则。
        for (DeviceSatellite device : deviceSatelliteMapper.findByType(taskId, type)) {
            String key = deviceImport ? device.getName() + '\u0000' + device.getCode()
                    : names == null ? device.getName() : device.getCode();
            if (existing.put(key, device) != null && (deviceImport || names != null)) {
                conflicts.add(key);
            }
        }

        int count = 0;
        // 第三步：逐页复用设备主键，按首次出现顺序建立所属系统层级。
        for (Map.Entry<String, List<TelemetryParseRuleConfig>> sheet : sheets.entrySet()) {
            // 设备页签以首个下划线分隔名称和BID，保留前导零。
            String sheetName = sheet.getKey();
            String deviceName = names == null ? sheetName : names.get(sheetName);
            String code = sheetName;
            String sheetKey = sheetName;
            if (deviceImport) {
                int separator = sheetName.indexOf('_');
                if (separator <= 0 || separator == sheetName.length() - 1) {
                    throw new IllegalArgumentException("设备页签名称须为设备名称_BID：" + sheetName);
                }
                deviceName = sheetName.substring(0, separator).trim();
                code = sheetName.substring(separator + 1).trim();
                if (deviceName.isEmpty() || code.isEmpty()) {
                    throw new IllegalArgumentException("设备页签名称或BID为空：" + sheetName);
                }
                sheetKey = deviceName + '\u0000' + code;
            }
            if (conflicts.contains(sheetKey)) {
                throw new IllegalArgumentException("已有多条配置匹配页签：" + sheetName);
            }
            DeviceSatellite device = existing.get(sheetKey);
            if (device == null) {
                device = new DeviceSatellite();
                device.setTaskId(taskId);
                device.setType(type);
                device.setCode(code);
                device.setName(deviceName);
                deviceSatelliteMapper.insert(device);
                existing.put(sheetKey, device);
            } else {
                // 基线卫星改名时保留主键和编码，仅更新显示名称。
                if (names != null) {
                    device.setName(names.get(sheet.getKey()));
                    deviceSatelliteMapper.updateName(device);
                }
                // 匹配成功后保留主键，仅替换该设备或卫星的旧参数和系统。
                parseRuleMapper.deleteByDevice(taskId, device.getId());
                systemMapper.deleteByDevice(taskId, device.getId());
            }
            List<TelemetryParseRuleConfig> rules = sheet.getValue();
            Map<String, Long> systemIds = new HashMap<>();
            int order = 0;
            for (TelemetryParseRuleConfig rule : rules) {
                rule.setDeviceSatelliteId(device.getId());
                // 空所属系统保持空主键，其他路径逐段复用当前父节点下的系统。
                String path = rule.getSystemName();
                if (path == null || path.trim().isEmpty() || "-".equals(path.trim())
                        || "—".equals(path.trim())) {
                    rule.setSystemName(null);
                    continue;
                }
                long parentId = 0L;
                StringBuilder key = new StringBuilder();
                for (String component : path.split("\\\\")) {
                    String name = component.trim();
                    if (name.isEmpty()) {
                        throw new IllegalArgumentException("所属系统路径包含空层级：" + path);
                    }
                    key.append(parentId).append('\u0000').append(name);
                    Long systemId = systemIds.get(key.toString());
                    if (systemId == null) {
                        TelemetrySystemConfig system = new TelemetrySystemConfig();
                        system.setTaskId(taskId);
                        system.setDeviceSatelliteId(device.getId());
                        system.setParentId(parentId);
                        system.setSystemName(name);
                        system.setSortOrder(++order);
                        systemMapper.insert(system);
                        systemId = system.getId();
                        systemIds.put(key.toString(), systemId);
                    }
                    parentId = systemId;
                    key.setLength(0);
                }
                rule.setSystemId(parentId);
            }
            for (int start = 0; start < rules.size(); start += IMPORT_BATCH_SIZE) {
                parseRuleMapper.batchInsert(rules.subList(start, Math.min(start + IMPORT_BATCH_SIZE, rules.size())));
            }
            count += rules.size();
        }
        // 第四步：同步页面参数，并在提交后刷新运行接口快照。
        parameterSyncService.synchronizeTaskParameters(taskId);
        selectionMapper.removeMissing(taskId, type);
        // 导入事务提交后刷新解析与校准快照，既有接口保持监听。
        runtimeSyncService.syncAfterCommit();
        return count;
    }

    /** 按设备卫星主键删除目录及全部参数配置。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteParseRules(Long deviceSatelliteId) {
        // 第一步：校验设备并取得全局事务锁，与上传和参数编辑串行执行。
        if (deviceSatelliteId == null || deviceSatelliteId <= 0) {
            throw new IllegalArgumentException("设备卫星编号必须为正整数");
        }
        DeviceSatellite device = deviceSatelliteMapper.findActiveById(deviceSatelliteId);
        if (device == null) {
            throw new IllegalArgumentException("设备卫星不存在或已删除");
        }
        String taskId = device.getTaskId();
        deviceSatelliteMapper.lockGlobalConfiguration();
        device = deviceSatelliteMapper.findActive(taskId, deviceSatelliteId);
        if (device == null) {
            throw new IllegalArgumentException("设备卫星不存在或已删除");
        }
        // 第二步：复用协议引用保护，仍被本地PDXP协议使用时禁止删除。
        Map<String, DeviceSatellite> deleting = new HashMap<>();
        deleting.put(device.getName(), device);
        assertUnreferencedDevices(taskId, Collections.emptySet(), deleting);
        // 第三步：事务删除参数、系统和目录，并清理页面失效关联。
        parseRuleMapper.deleteByDevice(taskId, deviceSatelliteId);
        systemMapper.deleteByDevice(taskId, deviceSatelliteId);
        deviceSatelliteMapper.deleteByDevice(taskId, deviceSatelliteId);
        parameterSyncService.removeObsoleteParameters(taskId);
        selectionMapper.removeMissing(taskId, device.getType());
        // 删除成功后刷新运行快照，不保留已删除参数的旧解析配置。
        runtimeSyncService.syncAfterCommit();
    }

    /** 删除前检查有效本地PDXP协议的设备引用。 */
    private void assertUnreferencedDevices(String taskId, Set<String> sheets,
                                            Map<String, DeviceSatellite> existing) {
        // 第一步：整理待删除设备或卫星，并保留名称用于引用提示。
        Map<Long, DeviceSatellite> removedDevices = new HashMap<Long, DeviceSatellite>();
        for (Map.Entry<String, DeviceSatellite> entry : existing.entrySet()) {
            if (!sheets.contains(entry.getKey())) {
                DeviceSatellite device = entry.getValue();
                removedDevices.put(device.getId(), device);
            }
        }
        if (removedDevices.isEmpty()) {
            return;
        }
        // 第二步：只检查仍有效的本地PDXP协议配置。
        for (CollectProtocolConfig protocol : protocolMapper.findAllByTaskId(taskId)) {
            // 只有PDXP本地协议关联设备，RPC历史主键不应阻止删除。
            if (!BusinessEnums.ProtocolType.PDXP.getValue().equals(protocol.getProtocolType())) {
                continue;
            }
            if (protocol.getConfigParams() == null || protocol.getConfigParams().trim().isEmpty()) {
                continue;
            }
            try {
                JsonNode root = objectMapper.readTree(protocol.getConfigParams());
                JsonNode id = root == null ? null : root.get("deviceSatelliteId");
                DeviceSatellite removedDevice = id == null ? null : removedDevices.get(id.asLong());
                // 多选协议的任一设备仍被引用时，同样阻止删除。
                JsonNode ids = root == null ? null : root.get("deviceSatelliteIds");
                if (removedDevice == null && ids != null && ids.isArray()) {
                    for (JsonNode selectedId : ids) {
                        removedDevice = removedDevices.get(selectedId.asLong());
                        if (removedDevice != null) {
                            break;
                        }
                    }
                }
                if (removedDevice != null) {
                    // 第三步：用协议名称、已有枚举的中文类型及设备名称说明引用关系。
                    String protocolName = protocol.getConfigName();
                    if (protocolName == null || protocolName.trim().isEmpty()) {
                        protocolName = "未命名协议配置（编号：" + protocol.getId() + "）";
                    }
                    String deviceType = EnumData.labelOf(
                            DeviceSatelliteType.values(), removedDevice.getType());
                    if (deviceType == null) {
                        deviceType = "设备或卫星";
                    }
                    String deviceName = removedDevice.getName();
                    if (deviceName == null || deviceName.trim().isEmpty()) {
                        deviceName = removedDevice.getCode();
                    }
                    if (deviceName == null || deviceName.trim().isEmpty()) {
                        deviceName = "编号：" + removedDevice.getId();
                    }
                    throw new IllegalArgumentException("无法删除协议配置【"
                            + protocolName.trim() + "】正在使用的" + deviceType
                            + "【" + deviceName.trim() + "】");
                }
            } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
                throw new IllegalArgumentException("协议配置参数格式不正确，无法执行删除", exception);
            }
        }
    }

    /** 设备卫星必须属于当前任务且未删除。 */
    private void requireDevice(String taskId, Long deviceSatelliteId) {
        if (deviceSatelliteId == null || deviceSatelliteId <= 0
                || deviceSatelliteMapper.findActive(taskId, deviceSatelliteId) == null) {
            throw new IllegalArgumentException("不存在有效的设备卫星");
        }
    }

}
