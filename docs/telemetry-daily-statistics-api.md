# 每日遥测统计接口文档

所属服务：`data-admin-service`  
更新时间：2026-12-02

## 1. 每日遥测统计分页查询

统计维度为统计日期、任务ID、卫星代号、遥测代号、原始参数 `state_index` 和 `state_name`。`telemetry_status` 存储状态名称，不再存储 `state_type`。旧统计表需保留备份并按新结构重新建表，再补算历史日期。

- 请求方式：GET
- 请求地址：`/processing/telemetry/daily-statistics`
- 参数位置：Query
- 数据来源：GreptimeDB 的 `telemetry_daily_statistics` 表

### 请求参数

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| taskId | String | 否 | 任务ID，不传查询全部任务 |
| telemetryCode | String | 否 | 遥测代号，不传查询全部遥测参数 |
| status | String | 否 | 遥测状态名称（state_name）；不传查询全部状态 |
| startTime | String | 否 | 开始日期，格式 yyyy-MM-dd，包含当天；不传则不限下界 |
| endTime | String | 否 | 结束日期，格式 yyyy-MM-dd，包含当天；不传则不限上界 |
| pagenum | Integer | 否 | 页码，默认1，必须大于0 |
| pagesize | Integer | 否 | 每页条数，默认10，必须大于0 |

### 请求示例

```http
GET /processing/telemetry/daily-statistics?taskId=728101&telemetryCode=TM001&status=A&startTime=2026-11-01&endTime=2026-11-29&pagenum=1&pagesize=10
```

### 响应示例

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "pageNum": 1,
    "pageSize": 10,
    "total": 1,
    "records": [
      {
        "taskId": "728101",
        "satelliteCode": "SAT001",
        "telemetryCode": "TM001",
        "telemetryName": "温度",
        "telemetryStatus": "A",
        "stateIndex": 0,
        "statDate": "2026-11-29",
        "maxValue": 100.0,
        "minValue": 80.0,
        "avgValue": 90.0,
        "variance": 25.0
      }
    ]
  }
}
```

### 响应字段

| 字段 | 类型 | 说明 |
|---|---|---|
| code | Integer | 响应状态码 |
| message | String | 响应消息 |
| data.pageNum | Integer | 当前页码 |
| data.pageSize | Integer | 每页条数 |
| data.total | Long | 符合条件的总记录数 |
| data.records | Array | 当前页统计记录 |
| records[].taskId | String | 任务ID |
| records[].satelliteCode | String | 卫星代号，设备数据为空字符串 |
| records[].telemetryCode | String | 遥测代号 |
| records[].telemetryName | String | 遥测名称 |
| records[].telemetryStatus | String | 遥测状态名称，对应原始参数 state_name |
| records[].stateIndex | Integer | 遥测状态索引，对应 state_index；缺失为 -1 |
| records[].statDate | String | 统计日期，yyyy-MM-dd |
| records[].maxValue | Double | 最大值 |
| records[].minValue | Double | 最小值 |
| records[].avgValue | Double | 平均值 |
| records[].variance | Double | 总体方差 |

说明：查询已生成的统计结果，不重新计算。没有匹配记录时，total 为 0，records 为空数组；超出末页时 records 为空数组，total 保留实际总数。入参分页名称为小写，响应分页字段为驼峰命名。统计值没有有效数值时可能为空。

## 2. 手动触发每日遥测统计

- 请求方式：POST
- 请求地址：`/processing/telemetry/daily-statistics/trigger`
- 参数位置：Query，无需 JSON 请求体

### 请求参数

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| date | String | 否 | 统计日期，yyyy-MM-dd；默认昨日，不允许未来日期 |

### 请求示例

```http
POST /processing/telemetry/daily-statistics/trigger?date=2026-11-29
```

### 响应示例

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "statDate": "2026-11-29",
    "count": 1000
  }
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| data.statDate | String | 实际统计日期 |
| data.count | Integer | 本次生成的统计记录数 |

### 业务说明

- 管理服务直接复用 common 模块的 GreptimeStore.calculateDailyStatistics()，目前不远程调用处理服务。
- 遍历遥测参数分表，按任务、卫星、遥测代号、状态分组，计算最大值、最小值、平均值和总体方差，批量写入统计表。
- 相同日期及统计主键的结果覆盖写入；当天补算只包含执行时已入库的数据。
- 不受自动统计任务启用开关限制。接口同步执行，耗时取决于数据量；前端应避免重复点击，并等待结果返回。
- 默认业务时区为 Asia/Shanghai，管理服务与处理服务应保持一致。

## 3. 错误响应

参数缺失、日期格式不正确、页码或页大小不合法时返回参数错误，例如：

```json
{
  "code": 400,
  "message": "pagenum和pagesize必须大于0"
}
```

## 4. 鉴权

通过系统网关调用时，按现有系统鉴权规则传递 `Authorization: Bearer <token>`，网关路由前缀以实际部署配置为准。
