# 接口入参与出参示例

2026-11-27：配置、参数勾选、实时与历史查询均取消任务参数和任务筛选；只有遥测和FEP文件在写入时记录最新运行中任务，无运行中任务不保存。完整接口变更、WebSocket及数据库升级见[全局配置与任务归属](前端对接-全局配置与任务归属.md)，导入文件使用 `docs/apifox-openapi.yaml` 2.9.0。

本文档与 `API.md` 配套使用，示例依据当前源码中的 Controller、DTO、Entity 和 VO 编写。

## 阅读说明

遥测存储使用GreptimeDB的sjcl专用数据库。每个设备分别使用telemetry_parameter_device_设备ID和telemetry_frame_device_设备ID；每个卫星分别使用telemetry_parameter_sat_编码和telemetry_frame_sat_编码，编码为去掉两端空白后的sat_code按UTF-8字节转小写十六进制。例如SAT01对应5341543031。表内保留task_id隔离任务。启动自动初始化数据库和telemetry_table_registry分表目录，对象两张表在首次写入时创建。旧public库和旧公共表不迁移、不查询、不清理。

设备参数按资料主键定位分表；卫星参数通过勾选记录的device_satellite_id关联当前任务device_satellite.code，再按与RPC写入相同的规则编码定位分表。勾选表不新增code字段，关联编码仅供后端内部使用。多个对象使用UNION ALL合并为一条数据查询，每个分支均包含任务、对象、代号、时间范围及可选telemetryType条件。未创建分表的勾选参数返回空值或空曲线；不同卫星的同代号不再混合。

四个遥测查询接口均支持可选startTime、endTime，格式为2026-11-06T10:00:00，按source_time包含起止边界筛选。都不传时固定本次请求当前时间并向前查询15分钟；只传startTime时endTime取当前时间；只传endTime时startTime取endTime前15分钟；开始时间晚于结束时间返回中文提示。

示例：`GET /processing/processed/curve?taskId=TASK-20260908-001&startTime=2026-11-06T10:00:00&endTime=2026-11-06T10:15:00`。最新值和曲线各用一条GreptimeDB SQL查询全部勾选参数；最新值每参数一条，曲线全部有效点按参数归组，返回结构保持不变。

`GET /processing/processed` 的 `parameterValue` 支持字符串或数值：`VALUE_TYPE_TEXT` 从 `value_text` 返回，例如 `{"telemetryCode":"FKT007","parameter":"字符串类","parameterValue":"T001"}`；其他类型继续返回数值，无记录时为空。曲线接口保持原有数值格式。

两个接口均可增加 `telemetryType` 筛选，例如：

```text
GET /processing/processed?taskId=TASK-20260908-001&selectionType=1&targetId=0&telemetryType=TM_TYPE_REAL_TM
GET /processing/processed/curve?taskId=TASK-20260908-001&selectionType=2&targetId=0&telemetryType=TM_TYPE_DELAY_TM
```

前端先调用 `GET /processing/findData`，新增选项如下（其他枚举继续返回）：

```json
{
  "telemetryType": [
    { "value": "TM_TYPE_UNSPECIFIED", "label": "未指定" },
    { "value": "TM_TYPE_REAL_TM", "label": "实时遥测" },
    { "value": "TM_TYPE_DELAY_TM", "label": "延时遥测" },
    { "value": "TM_TYPE_MEMORY_TM", "label": "存储遥测" },
    { "value": "TM_TYPE_DEVICE_TM", "label": "设备遥测" }
  ]
}
```

以上对象位于统一响应的 `data` 中。筛选参数传选项的英文 `value`，对应 Proto 的 `tm_type`，不传或留空表示全部；`TM_TYPE_UNSPECIFIED` 仅筛选未指定类型。非法类型返回“遥测类型不正确”。无匹配数据时保留勾选参数，最新值为空，曲线时间和数值数组为空。类型条件在取所选时间范围内最新记录或全部有效曲线点之前生效。

`GET /visualization/widgets/{widgetId}/files` 返回的 `fileUrl` 是临时签名读取地址，默认3600秒有效，完整参数必须保留，过期后重新查询列表。前端调用及部署配置见[图片与文件访问地址](前端对接-图片与文件访问地址.md)。MQ文件消息中的持久地址沿用原有格式。

可视化配置导入导出新增三个接口：`GET /visualization/config/export`、`POST /visualization/config/import/preview`和`POST /visualization/config/import`。导出成功返回JSON附件本身，检查和导入按`multipart/form-data`上传`file`并通过查询参数提供`taskId`，成功结果使用统一响应。完整配置文件、检查结果及前端调用流程见[可视化配置导入导出对接](前端对接-可视化配置导入导出.md)。

除登录接口外，请求都需携带：

```http
Authorization: Bearer <token>
```

所有出参示例均展示后端实际的统一响应结构：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": {} // 接口返回的业务数据
}
```

没有业务数据时，`data` 为 `null`，由于 Jackson 配置会省略空字段，
实际响应只包含 `code` 和 `message`。

示例代码使用 JSONC 格式，每个字段后通过 `//` 标注字段含义；枚举字段同时列出全部枚举值。实际调用接口时，请去掉 `//` 后面的注释并发送标准 JSON。
字段备注和枚举值也已在 `apifox-openapi.yaml` 的请求、响应 Schema 中逐项定义。

## 总览

### `GET /dashboard/collection?taskId=TASK-20260908-001&range=3h`

```jsonc
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "taskId": "TASK-20260908-001", // 外部试验任务编号
    "range": "3h", // 查询时间范围
    "sampleTime": "2026-08-27T10:30:01", // Redis实时指标最后更新时间
    "summary": { "onlineAgentCount": 6, "senderCount": 7, "collectionCount": 12500, "interfaceRateKbps": "7.81 KB/s" },
    "lineChart": { "timePoints": ["10:29:50"], "latestWindowStartTime": "2026-08-27T10:24:50", "latestWindowEndTime": "2026-08-27T10:29:50", "series": [{ "systemName": "实验综合控制系统", "values": [12500] }] }, // 仅展示最新点，实际近3小时返回36点
    "table": [{ "systemName": "实验综合控制系统", "interfaceCount": 3, "protocols": ["UDP", "TCP"], "collectionCount": 12500, "percentage": 100.0, "interfaceRateKbps": "7.81 KB/s", "statusName": "在线" }]
  }
}
```

### `GET /dashboard/collection?taskId=TASK-20260908-001&range=24h`

返回结构与近3小时查询一致，`range` 返回 `24h`，折线图共48点，历史点按完整30分钟固定区间聚合，最新点滚动统计最近30分钟。所有曲线点的横轴表示区间结束时间。

### `GET /dashboard/processing?taskId=TASK-20260908-001&range=3h`

返回 `taskId`、`range`、`sampleTime`、`summary`、`lineChart` 和 `table`；处理曲线和处理表格均按发送方系统名称分类。

```jsonc
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "taskId": "TASK-20260908-001", // 外部试验任务编号
    "range": "3h", // 查询时间范围
    "sampleTime": "2026-08-27T10:30:01", // Redis实时指标最后更新时间
    "summary": { "unhandledAlarmCount": 30, "processedCount": 12480, "abnormalCount": 20 },
    "lineChart": { "timePoints": ["10:29:50"], "latestWindowStartTime": "2026-08-27T10:24:50", "latestWindowEndTime": "2026-08-27T10:29:50", "series": [{ "systemName": "实验综合控制系统", "values": [12480] }] }, // 仅展示最新点，实际近3小时返回36点
    "table": [{ "systemName": "实验综合控制系统", "processedCount": 12480, "deduplicatedCount": 8, "abnormalCount": 20 }]
  }
}
```

### `GET /dashboard/processing?taskId=TASK-20260908-001&range=24h`

返回结构与近3小时查询一致，`range` 返回 `24h`，折线图共48点，历史点按完整30分钟固定区间聚合，最新点滚动统计最近30分钟。所有曲线点的横轴表示区间结束时间。

### `GET /dashboard/collection?taskId=TASK-20260908-001&range=7d` 与 `GET /dashboard/processing?taskId=TASK-20260908-001&range=7d`

返回结构与近3小时查询一致，`range` 返回 `7d`。折线图共42点，历史点按完整4小时固定区间聚合，最新点滚动统计最近4小时。历史标签为 `MM-dd HH:mm`，最新标签保留秒数，格式为 `MM-dd HH:mm:ss`。

三个范围的曲线均先扣除10秒落库缓冲，再向下对齐5秒统计窗口。例如10:07:03查询近3小时，最新点覆盖 `[10:01:50, 10:06:50)`；查询近24小时则覆盖 `[09:36:50, 10:06:50)`；查询近7天则覆盖 `[06:06:50, 10:06:50)`。最新区间与历史区间可能重叠，不能累加曲线值计算总量；卡片和表格保持原有汇总口径。缓冲仅覆盖正常落库延迟，数据库故障或积压时最新点仍可能随后补入迟到数据。

## 1. 登录认证

### 浏览器跨域预检

两个服务的 Nacos 配置均通过以下配置允许任意前端来源：

```yaml
auth:
  # 允许任意前端来源跨域访问。
  allowed-origin-patterns:
    - "*"
```

将仓库中的配置项合并到线上 Nacos 对应的 `data-admin-service.yaml`、`data-process-service.yaml`，保留其他配置，并重启对应服务，使跨域过滤器加载新配置。

以登录接口为例，浏览器发送的预检请求如下，`Origin` 请替换为实际前端页面的协议、主机和端口：

```http
OPTIONS /auth/login HTTP/1.1
Host: 192.168.112.55:8082
Origin: http://192.168.112.55:5173
Access-Control-Request-Method: POST
Access-Control-Request-Headers: content-type
```

预期响应状态为 `200`，响应头 `Access-Control-Allow-Origin` 为 `http://192.168.112.55:5173`，`Access-Control-Allow-Methods` 包含 `POST`，`Access-Control-Allow-Headers` 包含 `content-type`，`Access-Control-Allow-Credentials` 为 `true`。预检通过后，浏览器才会发送正式登录请求。Apifox 可手动发送上述预检请求检查响应头。

### `POST /auth/login`

入参：

```jsonc
{
  "username": "admin", // 登录用户名
  "password": "admin123" // 登录密码
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "token": "eyJhbGciOiJIUzI1NiJ9...", // 登录成功后签发的 JWT 访问令牌
    "tokenType": "Bearer", // 访问令牌类型。枚举：Bearer Bearer 令牌
    "expiresIn": 0 // 0表示访问令牌永不过期
  }
}
```

### `POST /auth/sso/login`

入参：

```jsonc
{
  "clientId": "SJJH_CLIENT_ID", // 可选；传入时必须与服务端配置一致
  "tokenId": "BASELINE_TOKEN_ID", // 基线平台签发的登录Token
  "remoteIp": "127.0.0.1" // 可选；原样传给基线平台校验接口
}
```

后台校验平台 Token 后同步本地用户和角色，再返回与本地密码登录相同的本系统 JWT。角色只按平台用户的 `roleIds` 匹配，不检查 `systemPermissions`。普通用户首次登录时自动创建同名账号和八位随机密码；平台 `admin` 固定复用本地 `admin` 和超级管理员角色。

出参：

```jsonc
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "token": "eyJhbGciOiJIUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresIn": 0
  }
}
```

### `POST /auth/logout`

入参：

无。

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `GET /auth/user-info`

入参：

无。

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "user": { // 当前登录用户信息
      "id": 1, // 业务数据主键 ID
      "username": "admin", // 登录用户名
      "nickname": "管理员", // 用户昵称
      "phone": "13800000000", // 联系电话
      "email": "admin@example.com", // 联系邮箱
      "status": 1 // 启用状态。枚举：0 停用，1 启用
    },
    "roles": [ // 当前用户拥有的角色标识集合
      "admin"
    ]
  }
}
```

### `GET /auth/routes`

入参：

无。

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": [ // 接口返回的业务数据
    {
      "label": "系统配置", // 菜单显示名称
      "icon": "setting", // 菜单图标
      "hidden": false, // 是否隐藏菜单
      "children": [ // 子菜单列表
        {
          "label": "用户管理", // 菜单显示名称
          "icon": "user", // 菜单图标
          "path": "/system/user", // 页面访问路径
          "hidden": false // 是否隐藏菜单
        }
      ]
    }
  ]
}
```

## 子系统集成

### `GET /integration/menu-config`

入参：

查询参数：

```text
roleIds=20,21
```

`roleIds` 必填，填写基线平台角色编号；多个编号使用英文逗号分隔。接口无需登录令牌。

出参：

```jsonc
{
  "systemKey": "data-processing", // 子系统唯一标识
  "label": "数据处理软件", // 子系统显示名称
  "icon": "system", // 子系统图标
  "baseUrl": "http://192.168.1.20:8080", // 子系统前端访问根地址
  "defaultPath": "/dashboard", // 默认页面路径
  "origin": "http://192.168.1.20:8080", // iframe消息来源校验地址
  "menus": [ // 从本地dp_menu表生成的完整菜单树
    {
      "label": "总览",
      "icon": "dashboard",
      "path": "/dashboard"
    },
    {
      "label": "系统配置",
      "icon": "setting",
      "children": [
        {
          "label": "用户管理",
          "icon": "user",
          "path": "/system/user"
        }
      ]
    }
  ]
}
```

## 2. 用户管理

### `GET /system/users`

入参：

无。

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": [ // 接口返回的业务数据
    {
      "id": 1, // 业务数据主键 ID
      "username": "admin", // 登录用户名
      "nickname": "管理员", // 用户昵称
      "phone": "13800000000", // 联系电话
      "email": "admin@example.com", // 联系邮箱
      "status": 1, // 启用状态。枚举：0 停用，1 启用
      "deleted": 0, // 逻辑删除标记。枚举：0 未删除，1 已删除
      "createTime": "2026-07-30T09:00:00", // 记录创建时间
      "updateTime": "2026-07-30T09:00:00" // 记录最后更新时间
    }
  ]
}
```

### `GET /system/users/1`

入参：

路径：id=1

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": { // 接口返回的业务数据
    "id": 1, // 业务数据主键 ID
    "username": "admin", // 登录用户名
    "nickname": "管理员", // 用户昵称
    "phone": "13800000000", // 联系电话
    "email": "admin@example.com", // 联系邮箱
    "status": 1, // 服务健康状态。枚举：UP 正常，DOWN 不可用
    "deleted": 0, // 逻辑删除标记。枚举：0 未删除，1 已删除
    "createTime": "2026-07-30T09:00:00", // 记录创建时间
    "updateTime": "2026-07-30T09:00:00" // 记录最后更新时间
  }
}
```

### `POST /system/users/create`

入参：

```jsonc
{
  "username": "operator", // 登录用户名
  "password": "Test@123", // 登录密码
  "nickname": "操作员", // 用户昵称
  "phone": "13800000001", // 联系电话
  "email": "operator@example.com", // 联系邮箱
  "status": 1, // 启用状态。枚举：0 停用，1 启用
  "roleIds": [2, 3] // 完整角色编号列表，空数组清空，未传保留原关联
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "id": 2, // 业务数据主键 ID
    "username": "operator", // 登录用户名
    "nickname": "操作员", // 用户昵称
    "phone": "13800000001", // 联系电话
    "email": "operator@example.com", // 联系邮箱
    "status": 1 // 启用状态。枚举：0 停用，1 启用
  }
}
```

### `POST /system/users/update`

本例将登录用户名从 `operator` 改为 `operator_shift`。未传 `username` 时保留原值；传入时去除首尾空格，不能为空或超过64个字符，不能与其他用户重名。管理员用户名不能修改，其他账号不能改名为 `admin`（不区分大小写）。改名后使用新用户名和原密码登录。

入参：

```jsonc
{
  "id": 2, // 业务数据主键 ID
  "username": "operator_shift", // 修改后的登录用户名
  "nickname": "值班操作员", // 用户昵称
  "phone": "13800000002", // 联系电话
  "email": "operator@example.com", // 联系邮箱
  "status": 1, // 启用状态。枚举：0 停用，1 启用
  "roleIds": [2, 3] // 完整角色编号列表，空数组清空，未传保留原关联
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "id": 2, // 业务数据主键 ID
    "username": "operator_shift", // 已保存的新登录用户名
    "nickname": "值班操作员", // 用户昵称
    "phone": "13800000002", // 联系电话
    "email": "operator@example.com", // 联系邮箱
    "status": 1 // 启用状态。枚举：0 停用，1 启用
  }
}
```

### `POST /system/users/delete`

入参：

```jsonc
{
  "id": 2 // 业务数据主键 ID
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `POST /system/users/status`

当前登录用户不能禁用自己，ID 为 1 的保底管理员也不能禁用。

入参：

```jsonc
{
  "id": 2, // 用户主键
  "status": 0 // 用户状态：0 禁用，1 启用
}
```

出参：

```jsonc
{
  "code": 200,
  "message": "操作成功"
}
```

### `POST /system/users/reset-password`

入参：

```jsonc
{
  "id": 2, // 业务数据主键 ID
  "password": "NewTest@123" // 登录密码
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```


### 2.1 角色与页面权限管理

菜单数据来自 `sql/system.sql` 对 `dp_menu` 的预置，本项目目前没有菜单增删改查接口。以下菜单接口只负责读取菜单以及为角色绑定菜单。

### `GET /system/roles`

入参：

无。

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": [ // 接口返回的业务数据
    {
      "id": 1, // 业务数据主键 ID
      "roleName": "超级管理员", // 角色名称
      "roleKey": "admin", // 本地角色标识
      "status": 1, // 启用状态。枚举：0 停用，1 启用
      "deleted": 0, // 逻辑删除标记。枚举：0 未删除，1 已删除
      "createTime": "2026-07-30T09:00:00" // 记录创建时间
    },
    {
      "id": 2, // 业务数据主键 ID
      "roleName": "操作员", // 角色名称
      "roleKey": "operator", // 本地角色标识
      "status": 1, // 启用状态。枚举：0 停用，1 启用
      "deleted": 0, // 逻辑删除标记。枚举：0 未删除，1 已删除
      "createTime": "2026-07-30T10:00:00" // 记录创建时间
    }
  ]
}
```

### `GET /system/roles/2`

入参：

路径：id=2

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": { // 接口返回的业务数据
    "id": 2, // 业务数据主键 ID
    "roleName": "操作员", // 角色名称
    "roleKey": "operator", // 本地角色标识
    "status": 1, // 启用状态。枚举：0 停用，1 启用
    "deleted": 0, // 逻辑删除标记。枚举：0 未删除，1 已删除
    "createTime": "2026-07-30T10:00:00" // 记录创建时间
  }
}
```

### `POST /system/roles/create`

入参：

```jsonc
{
  "roleName": "操作员", // 角色名称
  "roleKey": "operator", // 本地角色标识
  "status": 1 // 启用状态。枚举：0 停用，1 启用
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "id": 2, // 业务数据主键 ID
    "roleName": "操作员", // 角色名称
    "roleKey": "operator", // 本地角色标识
    "status": 1, // 启用状态。枚举：0 停用，1 启用
    "deleted": 0, // 逻辑删除标记。枚举：0 未删除，1 已删除
    "createTime": "2026-07-30T10:00:00" // 记录创建时间
  }
}
```

### `POST /system/roles/update`

入参：

```jsonc
{
  "id": 2, // 业务数据主键 ID
  "roleName": "值班操作员", // 角色名称
  "roleKey": "operator", // 本地角色标识
  "status": 1 // 启用状态。枚举：0 停用，1 启用
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "id": 2, // 业务数据主键 ID
    "roleName": "值班操作员", // 角色名称
    "roleKey": "operator", // 本地角色标识
    "status": 1, // 启用状态。枚举：0 停用，1 启用
    "deleted": 0, // 逻辑删除标记。枚举：0 未删除，1 已删除
    "createTime": "2026-07-30T10:00:00" // 记录创建时间
  }
}
```

### `POST /system/roles/delete`

入参：

```jsonc
{
  "id": 2 // 业务数据主键 ID
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `POST /system/roles/status`

入参：

```jsonc
{
  "id": 2, // 业务数据主键 ID
  "status": 0 // 启用状态。枚举：0 停用，1 启用
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `GET /system/menus`

入参：

无。

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": [ // 接口返回的业务数据
    {
      "id": 1, // 业务数据主键 ID
      "parentId": 0, // 父级菜单 ID，顶级节点为 0
      "label": "系统配置", // 菜单显示名称
      "icon": "setting", // 前端菜单图标标识
      "path": null, // 页面访问路径，分组菜单可以为空
      "hidden": false, // 是否隐藏菜单
      "sortOrder": 8, // 同级节点显示顺序，数值越小越靠前
    },
    {
      "id": 7, // 业务数据主键 ID
      "parentId": 1, // 父级菜单 ID，顶级节点为 0
      "label": "角色管理", // 菜单显示名称
      "icon": "peoples", // 前端菜单图标标识
      "path": "/system/role", // 页面访问路径
      "hidden": false, // 是否隐藏菜单
      "sortOrder": 2, // 同级节点显示顺序，数值越小越靠前
    }
  ]
}
```

### `GET /system/roles/2/menus`

入参：

路径：id=2

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": [ // 接口返回的业务数据
    1,
    10,
    20,
    40
  ]
}
```

### `POST /system/roles/menus`

入参：

```jsonc
{
  "roleId": 2, // 分配给用户或权限关系的角色 ID
  "menuIds": [ // 分配给角色的目录和页面 ID 集合
    10,
    20,
    40
  ]
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```


用户列表、详情及保存结果返回 `roleIds`、`roles` 完整集合。旧 `roleId`、`roleName`、`roleKey` 仅表示按编号升序的首个角色，不用于多角色编辑。

## 3. 数据采集

### `GET /collection/overview`

入参：

查询参数：`taskId`，必填，表示外部试验任务编号。

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "interfaceTotal": 6, // 采集接口总数
    "onlineTotal": 5, // 当前已启用采集接口数量
    "todayCollectionCount": 128000 // 今日采集数据总量
  }
}
```

### `GET /collection/interfaces`

排除卫星接口：`GET /collection/interfaces?excludeRpcEnabled=1&pageNum=1&pageSize=10`，返回除卫星以外的所有类型。原单选 `rpcEnabled` 和多选 `rpcEnabledList` 仍支持，多选非空时优先，排除条件与其他条件同时生效。

入参：

查询参数见 URL。可传 `interfaceName=遥测` 按接口名称包含筛选；首尾空格自动去除，空白时不限名称。分页列表和总数使用相同条件。

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "pageNum": 1, // 当前页码，从 1 开始
    "pageSize": 10, // 每页记录数量，最大 100 条
    "total": 1, // 符合查询条件的记录总数
    "records": [ // 当前页数据列表
      {
        "id": 11, // 业务数据主键 ID
        "taskId": "TASK-20260908-001", // 外部试验任务编号
        "interfaceName": "遥测 UDP 接口", // 采集接口名称
        "interfaceType": 1, // 接口类型：1外部接口 2内部接口。枚举：1 外部接口，2 内部接口
        "sendFrom": "测控中心", // 数据发送来源
        "messageContent": "实时遥测", // 采集消息内容或格式说明
        "transferType": 1, // 传输方式：1UDP 2TCP 3HTTP。枚举：1 UDP，2 TCP，3 HTTP
        "transferProtocol": 2, // 传输协议：1 JSON、2 PDXP、3 FEP
        "transferProtocolName": "PDXP", // 传输协议名称
        "protocolConfigId": 21, // 非HTTP、非FEP的本地处理和RPC处理都必须关联协议配置
        "host": "192.168.1.10", // 数据处理服务本机监听网卡IP地址
        "port": 9001, // 数据处理服务本机监听端口
        "multicastIp": "239.1.1.1", // UDP组播地址；为空时按单播接收
        "status": 1, // 由enabled决定的在线状态：0 离线，1 在线
        "statusName": "在线", // 中文在线状态
        "enabled": 1, // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
        "rpcEnabled": 1, // 是否启用RPC处理：0否 1是
        "rpcEnabledName": "是", // 是否启用RPC处理中文名称
        "dataPacketCount": 25600, // 仍保留的统计记录累计接收数据包数量
        "interfaceRateKbps": "128.5 KB/s", // 速率直接包含单位，达到1024 KB/s后自动换算为MB/s，缺失时为0 KB/s
        "remark": "主链路" // 备注信息
      }
    ]
  }
}
```

### `GET /collection/interfaces/11`

入参：

路径：id=11

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": { // 接口返回的业务数据
    "id": 11, // 业务数据主键 ID
    "interfaceName": "遥测 UDP 接口", // 采集接口名称
    "interfaceType": 1, // 接口类型：1外部接口 2内部接口。枚举：1 外部接口，2 内部接口
    "sendFrom": "测控中心", // 数据发送来源
    "messageContent": "实时遥测", // 采集消息内容或格式说明
    "transferType": 1, // 传输方式：1UDP 2TCP 3HTTP。枚举：1 UDP，2 TCP，3 HTTP
    "transferProtocol": 2, // 传输协议：1 JSON、2 PDXP、3 FEP
    "transferProtocolName": "PDXP", // 传输协议名称
    "protocolConfigId": 21, // HTTP选JSON；其他非FEP协议的两种方式都关联的协议配置
    "protocolConfigName": "遥测RPC协议配置", // 详情展示名称，未关联或协议已删除时为空
    "host": "192.168.1.10", // 数据处理服务本机监听网卡IP地址
    "port": 9001, // 数据处理服务本机监听端口
    "multicastIp": "239.1.1.1", // UDP组播地址；为空时按单播接收
    "status": 1, // 由enabled决定的在线状态：0 离线，1 在线
    "statusName": "在线", // 中文在线状态
    "enabled": 1, // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
    "rpcEnabled": 1, // 是否启用RPC处理：0否 1是
    "rpcEnabledName": "是", // 是否启用RPC处理中文名称
    "dataPacketCount": 25600, // 仍保留的统计记录累计接收数据包数量
    "remark": "主链路" // 备注信息
  }
}
```

### `POST /collection/interfaces/create`

入参：

```jsonc
{
  "taskId": "TASK-20260908-001", // 外部试验任务编号
  "interfaceName": "遥测 UDP 接口", // 采集接口名称
  "interfaceType": 1, // 接口类型：1外部接口 2内部接口。枚举：1 外部接口，2 内部接口
  "sendFrom": "测控中心", // 数据发送来源
  "messageContent": "实时遥测", // 采集消息内容或格式说明
  "transferType": 1, // 传输方式：1UDP 2TCP 3HTTP。枚举：1 UDP，2 TCP，3 HTTP
  "transferProtocol": 2, // 传输协议：1 JSON、2 PDXP、3 FEP
  "protocolConfigId": 21, // 非HTTP、非FEP的本地处理和RPC处理都必须关联协议配置
  "host": "192.168.1.10", // 数据处理服务本机监听网卡IP地址
  "port": 9001, // 数据处理服务本机监听端口
  "multicastIp": "239.1.1.1", // UDP组播地址；为空时按单播接收
  "enabled": 1, // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
  "rpcEnabled": 1, // 是否启用RPC处理：0否 1是
  "remark": "主链路" // 备注信息
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": 11 // 接口返回的业务数据
}
```

### `POST /collection/interfaces/update`

入参：

```jsonc
{
  "id": 11, // 业务数据主键 ID
  "taskId": "TASK-20260908-001", // 外部试验任务编号
  "interfaceName": "遥测 UDP 主接口", // 采集接口名称
  "interfaceType": 1, // 接口类型：1外部接口 2内部接口。枚举：1 外部接口，2 内部接口
  "sendFrom": "测控中心", // 数据发送来源
  "messageContent": "实时遥测", // 采集消息内容或格式说明
  "transferType": 1, // 传输方式：1UDP 2TCP 3HTTP。枚举：1 UDP，2 TCP，3 HTTP
  "transferProtocol": 2, // 传输协议：1 JSON、2 PDXP、3 FEP
  "protocolConfigId": 21, // 非HTTP、非FEP的本地处理和RPC处理都必须关联协议配置
  "host": "192.168.1.11", // 数据处理服务本机监听网卡IP地址
  "port": 9001, // 数据处理服务本机监听端口
  "multicastIp": "239.1.1.1", // UDP组播地址；为空时按单播接收
  "enabled": 1, // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
  "rpcEnabled": 1, // 是否启用RPC处理：0否 1是
  "remark": "主链路" // 备注信息
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

处理（`rpcEnabled=0`）只能选择PDXP配置（`protocolType=2`）；转发（`rpcEnabled=1`）只能选择RPC配置（`protocolType=4`）。HTTP固定JSON并选择当前任务下已启用JSON配置；非HTTP、非FEP的两种方式必须选择对应协议配置，类型不匹配时后端拒绝保存。
UDP接口填写 `multicastIp` 时通过 `host` 指定的本机网卡加入该组播地址；`multicastIp` 为空时使用 `host` 和 `port` 接收单播数据。TCP接口不允许填写 `multicastIp`。

UDP单播的 `host` 支持 `0.0.0.0`，表示监听服务所在运行环境的全部IPv4网卡，不依赖容器当前IP；组播仍填写实际网卡地址。已启用的UDP单播接口跨任务检查冲突：端口相同且地址相同或任意一方为 `0.0.0.0` 时禁止重复启用，不同具体地址或不同端口允许；TCP和组播规则保持原样。禁用配置允许重复保存。编辑已启用的采集接口时，显式传 `enabled=0` 可一次保存禁用状态和其他配置。传 `enabled=1` 或省略该字段会被拒绝。已禁用接口编辑时可按 `enabled` 决定是否重新启用。Docker桥接部署仍需映射实际使用的UDP端口。

```json
{
  "taskId": "TASK-20260908-001",
  "interfaceName": "遥测本地采集接口",
  "interfaceType": 1,
  "transferType": 1,
  "transferProtocol": 2,
  "host": "0.0.0.0",
  "port": 9001,
  "multicastIp": null,
  "rpcEnabled": 0,
  "protocolConfigId": 21
}
```

FEP（`transferProtocol=3`）创建和修改时无需提交处理方式、协议配置；后端固定保存 `rpcEnabled=0`、`protocolConfigId=null`，提交旧值或切换到FEP时也会清理。创建示例：

```json
{
  "taskId": "TASK-20260908-001",
  "interfaceName": "文件TCP采集接口",
  "interfaceType": 1,
  "transferType": 2,
  "transferProtocol": 3,
  "host": "0.0.0.0",
  "port": 19003,
  "enabled": 1
}
```

修改时在上述请求中增加 `id`。
HTTP创建与修改的地址、路径及JSON配置规则见[完整前端对接文档](前端对接-HTTP采集与协议配置变更.md)。HTTP创建示例：

```json
{
  "taskId": "TASK-20260908-001",
  "interfaceName": "HTTP遥测采集接口",
  "interfaceType": 1,
  "transferType": 3,
  "transferProtocol": 1,
  "protocolConfigId": 23,
  "host": "192.168.1.10",
  "port": 8083,
  "receivePath": "/collection/receive/telemetry",
  "enabled": 1
}
```

修改时增加顶层 `id`，仍提交完整配置。列表、详情的 `receiveUrl` 是只读计算字段，统一HTTP入口收到合法JSON后，按路径为已启用且未删除的HTTP采集接口累计一次。

### `POST /collection/interfaces/delete`

入参：

```jsonc
{
  "id": 11 // 业务数据主键 ID
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `POST /collection/interfaces/enabled`

成功仅表示启用或禁用设置已保存，后台同步不阻塞响应。前端提示“启用设置已保存”或“禁用设置已保存”，实际运行结果从运行日志和采集告警查看。请求、响应字段保持不变。

入参：

```jsonc
{
  "id": 11, // 业务数据主键 ID
  "enabled": 1 // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `GET /collection/protocols`

查询参数：`taskId=TASK-20260908-001&protocolType=4&configName=遥测&pageNum=1&pageSize=10`。名称按包含关系模糊匹配，三个筛选条件可组合使用。分页默认第1页、每页10条，每页最大100条。

出参：

```jsonc
{
  "code": 200, // 业务状态码
  "message": "操作成功", // 响应提示
  "data": {
    "pageNum": 1, // 当前页码
    "pageSize": 10, // 每页记录数
    "total": 1, // 符合筛选条件的总数
    "records": [ // 当前页配置
      {
        "id": 22, // 协议配置主键
        "taskId": "TASK-20260908-001", // 所属任务
        "configName": "遥测RPC处理配置", // 配置名称
        "protocolType": 4, // 协议类型编码，用于筛选和提交
        "protocolTypeName": "RPC", // 协议类型展示名称
        "configDesc": "卫星遥测RPC请求参数", // 配置说明
        "configParams": {
          "fields": [
            { "field": "sat_code", "fieldName": "卫星代号", "value": "SAT-001" },
            { "field": "channel", "fieldName": "通道代号", "value": "CH-01" },
            { "field": "data_source", "fieldName": "数据源", "value": "telemetry" },
            { "field": "descramble", "fieldName": "是否解扰", "value": false },
            { "field": "station_code", "fieldName": "站点代号", "value": "ST-01" }
          ]
        },
        "parserClass": null, // 自定义解析器
        "enabled": 1, // 启用状态编码
        "enabledName": "启用" // 启用状态中文名称
      }
    ]
  }
}
```

自定义字段仅保存和回显，当前不发送远程RPC。前端改为读取`data.records`；超出末页返回空数组并保留`total`。

### `GET /collection/protocols/21`

入参：

路径：id=21

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": { // 接口返回的业务数据
    "id": 21, // 业务数据主键 ID
    "taskId": "TASK-20260908-001", // 外部试验任务编号
    "configName": "遥测 JSON 协议", // 协议配置名称
    "protocolType": 1, // 协议类型：1JSON 2PDXP 3Protobuf 4RPC。枚举：1 JSON，2 PDXP，3 Protobuf，4 RPC
    "configDesc": "标准遥测格式", // 协议配置说明
    "configParams": { // 协议解析使用的动态配置参数
      "encoding": "UTF-8" // 协议字符编码
    },
    "parserClass": "com.example.JsonParser", // 协议解析器实现类的全限定名
    "enabled": 1 // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
  }
}
```

### `POST /collection/protocols/create`

协议配置的数据源分类已删除；`configParams` 由普通大文本框中的标准JSON解析为对象后提交，编辑时格式化回填。RPC内部业务字段 `data_source` 继续保留。


入参：

```jsonc
{
  "taskId": "TASK-20260908-001", // 外部试验任务编号
  "configName": "遥测 JSON 协议", // 协议配置名称
  "protocolType": 1, // 协议类型：1JSON 2PDXP 3Protobuf 4RPC。枚举：1 JSON，2 PDXP，3 Protobuf，4 RPC
  "configDesc": "标准遥测格式", // 协议配置说明
  "configParams": { // 协议解析使用的动态配置参数
    "encoding": "UTF-8" // 协议字符编码
  },
  "parserClass": "com.example.JsonParser", // 协议解析器实现类的全限定名
  "enabled": 1 // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": 21 // 接口返回的业务数据
}
```

PDXP协议配置示例，不提交`fields`，参数由后端按设备加载：

```jsonc
{
  "taskId": "TASK-20260908-001", // 所属任务
  "configName": "遥测PDXP解析配置", // 配置名称
  "protocolType": 2, // PDXP类型
  "configDesc": "按设备加载本地参数解析配置", // 配置说明
  "configParams": {
    "deviceSatelliteId": 12 // 当前任务下有效设备卫星主键
  },
  "parserClass": null, // 自定义解析器
  "enabled": 1 // 启用
}
```

RPC协议的`configParams`示例，不提交`deviceSatelliteId`，不要求本地设备或参数导入：

```jsonc
{
  "taskId": "TASK-20260908-001",
  "configName": "遥测RPC处理配置",
  "protocolType": 4,
  "configDesc": "卫星遥测RPC请求参数",
  "configParams": {
    "fields": [
      {
        "field": "sat_code",
        "fieldName": "卫星代号",
        "value": "SAT-001"
      },
      {
        "field": "channel",
        "fieldName": "通道代号",
        "value": "CH-01"
      },
      {
        "field": "data_source",
        "fieldName": "数据源",
        "value": "telemetry"
      },
      {
        "field": "descramble",
        "fieldName": "是否解扰",
        "value": false
      }
    ]
  },
  "parserClass": null,
  "enabled": 1
}
```

FEP文件上传对象存储后发送的文件完成消息：

```json
{
  "requirementId": "",
  "requirementName": "",
  "requirementDesc": "",
  "version": "",
  "fileUrl": "http://192.168.2.4:9002/ekbs/2026/09/02/b14cfe8d4d9d4f668f8f5bcaafb0aa4b.docx",
  "fileType": "docx",
  "baseInfo": {
    "businessName": "",
    "senderId": "",
    "senderName": "",
    "receiverId": "",
    "receiverName": "",
    "time": "2026-09-02 16:35:28.123"
  }
}
```

### `POST /collection/protocols/update`

编辑已启用的协议配置时，显式传 `enabled: 0` 可在一次请求中禁用并保存其他修改。存在已启用的 HTTP 采集接口绑定时，须先禁用绑定的接口。

入参：

```jsonc
{
  "id": 21, // 业务数据主键 ID
  "taskId": "TASK-20260908-001", // 外部试验任务编号
  "configName": "遥测 JSON V2", // 协议配置名称
  "protocolType": 1, // 协议类型：1JSON 2PDXP 3Protobuf 4RPC。枚举：1 JSON，2 PDXP，3 Protobuf，4 RPC
  "configDesc": "升级版格式", // 协议配置说明
  "configParams": { // 协议解析使用的动态配置参数
    "encoding": "UTF-8" // 协议字符编码
  },
  "parserClass": "com.example.JsonParser", // 协议解析器实现类的全限定名
  "enabled": 0 // 禁用协议配置并保存其他修改
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `POST /collection/protocols/delete`

协议配置已启用时禁止删除，提示：`请先禁用协议配置，再执行删除`。禁用后检查所有未删除采集接口的绑定关系，不区分接口启用状态。存在绑定时不删除，提示例如：`协议配置已被采集接口【接口A、接口B】绑定，不能删除`。已删除的采集接口不阻止删除。

存在绑定时返回 HTTP 400：

```json
{
  "code": 400,
  "message": "协议配置已被采集接口【接口A、接口B】绑定，不能删除"
}
```

入参：

```jsonc
{
  "id": 21 // 业务数据主键 ID
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `POST /collection/protocols/enabled`

入参：

```jsonc
{
  "id": 21, // 业务数据主键 ID
  "enabled": 0 // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

## 4. 数据可视化

### `GET /visualization/widgets`

入参：

查询：taskId=TASK-20260908-001

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": [ // 接口返回的业务数据
    {
      "id": 41, // 业务数据主键 ID
      "taskId": "TASK-20260908-001", // 外部试验任务编号
      "userId": 1, // 用户主键 ID
      "widgetKey": "telemetry_curve", // 可视化组件唯一标识
      "widgetType": 1, // 组件类型：1实时曲线 2实时数据 3实时告警 4载荷图像。枚举：1 实时曲线，2 实时数据，3 实时告警，4 载荷图像
      "widgetTitle": "遥测实时曲线", // 可视化组件显示标题
      "gridX": 0, // 组件左上角横向网格坐标，从 0 开始
      "gridY": 0, // 组件左上角纵向网格坐标，从 0 开始
      "gridWidth": 6, // 组件占用的网格列数
      "gridHeight": 4, // 组件占用的网格行数
      "enabled": 1 // 组件是否显示。枚举：0 隐藏，1 显示
    }
  ]
}
```

### `GET /visualization/widgets/41`

入参：

路径：id=41

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": { // 接口返回的业务数据
    "id": 41, // 业务数据主键 ID
    "taskId": "TASK-20260908-001", // 外部试验任务编号
    "userId": 1, // 用户主键 ID
    "widgetKey": "telemetry_curve", // 可视化组件唯一标识
    "widgetType": 1, // 组件类型：1实时曲线 2实时数据 3实时告警 4载荷图像。枚举：1 实时曲线，2 实时数据，3 实时告警，4 载荷图像
    "widgetTitle": "遥测实时曲线", // 可视化组件显示标题
    "gridX": 0, // 组件左上角横向网格坐标，从 0 开始
    "gridY": 0, // 组件左上角纵向网格坐标，从 0 开始
    "gridWidth": 6, // 组件占用的网格列数
    "gridHeight": 4, // 组件占用的网格行数
    "enabled": 1 // 组件是否显示。枚举：0 隐藏，1 显示
  }
}
```

### `POST /visualization/widgets/create`

入参：

```jsonc
{
  "taskId": "TASK-20260908-001", // 外部试验任务编号
  "widgetKey": "telemetry_curve", // 可视化组件唯一标识
  "widgetType": 1, // 组件类型：1实时曲线 2实时数据 3实时告警 4载荷图像。枚举：1 实时曲线，2 实时数据，3 实时告警，4 载荷图像
  "widgetTitle": "遥测实时曲线", // 可视化组件显示标题
  "gridX": 0, // 组件左上角横向网格坐标，从 0 开始
  "gridY": 0, // 组件左上角纵向网格坐标，从 0 开始
  "gridWidth": 6, // 组件占用的网格列数
  "gridHeight": 4, // 组件占用的网格行数
  "enabled": 1 // 组件是否显示。枚举：0 隐藏，1 显示
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": 41 // 接口返回的业务数据
}
```

### `POST /visualization/widgets/update`

入参：

```jsonc
{
  "id": 41, // 业务数据主键 ID
  "taskId": "TASK-20260908-001", // 外部试验任务编号
  "widgetKey": "telemetry_curve", // 可视化组件唯一标识
  "widgetType": 1, // 组件类型：1实时曲线 2实时数据 3实时告警 4载荷图像。枚举：1 实时曲线，2 实时数据，3 实时告警，4 载荷图像
  "widgetTitle": "遥测趋势", // 可视化组件显示标题
  "gridX": 0, // 组件左上角横向网格坐标，从 0 开始
  "gridY": 0, // 组件左上角纵向网格坐标，从 0 开始
  "gridWidth": 8, // 组件占用的网格列数
  "gridHeight": 4, // 组件占用的网格行数
  "enabled": 1 // 组件是否显示。枚举：0 隐藏，1 显示
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `POST /visualization/widgets/delete`

入参：

```jsonc
{
  "id": 41 // 业务数据主键 ID
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `GET /visualization/widgets/41/items`

返回组件的全部参数筛选项，`isSelected` 表示是否勾选。由参数解析配置自动同步的记录不绑定单一采集接口或协议，因此两个关联ID为 `null`。

入参：

路径：widgetId=41

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": [ // 接口返回的业务数据
    {
      "id": 51, // 业务数据主键 ID
      "widgetId": 41, // 可视化组件 ID
      "parseRuleId": 81, // 参数解析配置 ID
      "interfaceId": null, // 自动同步项不绑定单一采集接口
      "protocolConfigId": null, // 自动同步项不绑定单一协议配置
      "itemCode": "TEMP_01", // 组件数据项编码
      "itemName": "温度1", // 组件数据项名称
      "isSelected": 1, // 是否勾选：0未勾选 1已勾选。枚举：0 未选中，1 已选中
    }
  ]
}
```

### `GET /visualization/items/51`

入参：

路径：id=51

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": { // 接口返回的业务数据
    "id": 51, // 业务数据主键 ID
    "widgetId": 41, // 可视化组件 ID
    "parseRuleId": 81, // 参数解析配置 ID
    "interfaceId": null, // 自动同步项不绑定单一采集接口
    "protocolConfigId": null, // 自动同步项不绑定单一协议配置
    "itemCode": "TEMP_01", // 组件数据项编码
    "itemName": "温度1", // 组件数据项名称
    "isSelected": 1, // 是否勾选：0未勾选 1已勾选。枚举：0 未选中，1 已选中
  }
}
```

### `POST /visualization/items/create`

入参：

```jsonc
{
  "widgetId": 41, // 可视化组件 ID
  "parseRuleId": 81, // 参数解析配置 ID
  "interfaceId": 11, // 采集接口 ID
  "protocolConfigId": 21, // 协议配置 ID
  "itemCode": "TEMP_01", // 组件数据项编码
  "itemName": "温度1", // 组件数据项名称
  "isSelected": 1 // 是否勾选：0未勾选 1已勾选。枚举：0 未选中，1 已选中
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": 51 // 接口返回的业务数据
}
```

### `POST /visualization/items/update`

入参：

```jsonc
{
  "id": 51, // 业务数据主键 ID
  "widgetId": 41, // 可视化组件 ID
  "parseRuleId": 81, // 参数解析配置 ID
  "interfaceId": 11, // 采集接口 ID
  "protocolConfigId": 21, // 协议配置 ID
  "itemCode": "TEMP_01", // 组件数据项编码
  "itemName": "舱内温度", // 组件数据项名称
  "isSelected": 1 // 是否勾选：0未勾选 1已勾选。枚举：0 未选中，1 已选中
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `POST /visualization/items/delete`

入参：

```jsonc
{
  "id": 51 // 业务数据主键 ID
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `POST /visualization/items/selected`

入参：

```jsonc
{
  "id": 51, // 业务数据主键 ID
  "status": 0 // 启用状态。枚举：0 停用，1 启用
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```


## 5. 数据处理

### `GET /processing/rule-config?taskId=TASK-20260908-001`

如果任务尚无处理规则配置，查询会自动插入参数值范围检查关闭的默认配置后返回。

出参：

```jsonc
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "parameterRangeCheckEnabled": 1 // 参数值范围检查
  }
}
```

### `POST /processing/rule-config/update`

入参：

```jsonc
{
  "taskId": "TASK-20260908-001",
  "parameterRangeCheckEnabled": 1
}
```

出参为保存后的完整配置，结构同查询接口。

### `GET /processing/overview`

入参：

查询：taskId=TASK-20260908-001

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "todayProcessedCount": 128000, // 今日成功处理的数据数量
    "deduplicatedCount": 320 // 当前任务仍保留的处理统计记录累计去重数量
  }
}
```

### `GET /processing/realtime`

入参：

查询：taskId=TASK-20260908-001

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "processRate": "2400 条/秒", // 当前任务所有接口的PDXP帧处理速率之和，按各接口实际采样间隔计算
    "cpuUsage": "36.50%", // 管理服务所在机器整体CPU使用率，与系统告警同口径
    "memoryUsage": "23.50%" // 管理服务所在机器物理内存使用率，与系统告警同口径
  }
}
```

### `GET /processing/device-satellites`

`taskId` 必填，`type` 可选。示例：`taskId=TASK-20260908-001&type=1` 查询卫星；只传 `taskId=TASK-20260908-001` 时查询该任务下全部设备和卫星，不分页。

```json
{"code":200,"message":"操作成功","data":[{"id":12,"code":"卫星一号","name":"卫星一号","type":"1"}]}
```

### `GET /processing/rules`

必填查询参数：`taskId=TASK-20260908-001&deviceSatelliteId=12`。

```json
{
  "code": 200,
  "message": "操作成功",
  "data": [
    {
      "id": 81,
      "taskId": "TASK-20260908-001",
      "deviceSatelliteId": 12,
      "tableIndex": "1",
      "bitWidth": "32",
      "telemetryName": "电压",
      "telemetryCode": "FKT001",
      "formulaType": "109",
      "formulaDesc": null,
      "processParam": null,
      "decimalPlaces": "5",
      "alarmFlag": "1",
      "normalValue": "加电:[41,43]/断电:[-1,1]/过程:[1,41]",
      "warningValue": null,
      "stateChangeInfo": null,
      "commandCode": null,
      "systemName": "发控台",
      "controlChannel": null,
      "mergeChannelCount": "0",
      "delayChannel": "0",
      "storeFlag": "1",
      "calibrationFormula": "x*0.1",
      "alarmFlagName": "是",
      "storeFlagName": "是",
      "isDeleted": 0,
      "createTime": "2026-09-11T10:00:00",
      "updateTime": "2026-09-11T10:00:00"
    }
  ]
}
```

### 基线同步接口路径配置

卫星列表路径配置项为 `baseline.sso.satellite-list-path`，管理服务与处理服务均需配置。

### `POST /processing/rules/sync-baseline-devices`

同步设备遥测参数，沿用现有Excel导入的Sheet设备身份规则：

```http
POST /processing/rules/sync-baseline-devices
Authorization: Bearer <登录令牌>
```

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "queriedTableCount": 2,
    "syncedDeviceCount": 3,
    "skippedTableCount": 1,
    "importedParameterCount": 150
  }
}
```

基线设备接口路径配置项为 `baseline.sso.trial-param-table-list-path`，请求仍使用POST JSON分页，不传额外筛选，兼容最外层及data内的rows/total。按 `fileUrl` 下载原始表格到内存，按 `fileName` 识别文件格式，不读取 `paramData`，不保存下载文件。复用手动导入的前19列固定顺序，跳过首行且不匹配表头名称，第10列为正常值范围，第11列为预警值范围。Excel读取全部非空Sheet，每个Sheet识别一个设备，Sheet名必须为 `通道名称_业务标识`；TXT使用不带扩展名的文件名作为设备名称和编码，并使用同样的名称格式。位宽、遥测名称、遥测代号等必填字段仍校验，缺少校准公式允许留空，公式类型允许为空；指令表不能作为遥测参数导入。不同表出现同名设备时，按基线分页及每页记录返回顺序，最后一份同名Sheet的全部参数覆盖前表，前表独有参数不保留；每份Sheet内仍要求序号唯一。查询表数统计原始记录，设备数按最终名称去重，参数数仅统计最后生效的集合；同名覆盖不计入跳过数。fileUrl为空时跳过并保留已有数据，计入skippedTableCount；paramData为空不影响同步。下载或校验失败整批不提交，全部校验成功后事务入库，不删除未返回设备，不修改卫星；提交后刷新运行接口快照。

例如：基线依次返回表A和表B，两张表都包含 `测试测量分系统_05040005`，表A有48条参数，表B只有1条参数。最终仅导入表B的1条参数，该设备原有的其余参数被替换；响应统计为 `queriedTableCount=2`、`syncedDeviceCount=1`、`skippedTableCount=0`、`importedParameterCount=1`。

### `POST /processing/rules/sync-baseline`

同步基线全部卫星参数，无需任务编号或上传文件：

```http
POST /processing/rules/sync-baseline
Authorization: Bearer <登录令牌>
```

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "queriedSatelliteCount": 2,
    "syncedSatelliteCount": 1,
    "skippedSatelliteCount": 1,
    "importedParameterCount": 30201
  }
}
```

基线分页兼容最外层的rows/total和data.rows/data.total两种结构，使用telemetryUrl下载Excel到内存，不保存下载文件，不读取satelliteParameterTableUrl；telemetryName和satelliteParameterTableName为空不影响同步。按工作簿页签顺序仅解析第一个Sheet作为A表，跳过首行且不匹配表头名称，固定按前19列读取，第10列为正常值范围，第11列为预警值范围。按satelliteCode全局匹配卫星并替换参数，缺少校准公式按空值处理；所属系统连续反斜线统一为单个层级分隔符。telemetryUrl为空、下载失败或参数表校验失败时仅跳过当前卫星，计入skippedSatelliteCount并保留已有参数。完整分页校验通过后，有效卫星在同一事务内入库；入库失败整体回滚，提交后刷新运行接口快照。

### `POST /processing/rules/import`

```http
POST /processing/rules/import
Content-Type: multipart/form-data

type=1
file=@设备卫星参数.xlsx
```

也可以上传制表符TXT：

```http
POST /processing/rules/import
Content-Type: multipart/form-data

type=2
file=@TMtable-A.txt
```

支持.xls、.xlsx和.txt文件（最大20MB）。Excel和TXT均跳过首行，不匹配表头名称，按前19列固定顺序读取，中间空列保留位置，19列之后不参与解析，第10列为正常值范围，第11列为预警值范围。设备Excel按全部非空Sheet分别创建设备，完全空白的Sheet跳过；卫星Excel只读取第一个Sheet。TXT一次表示一个设备卫星，使用去掉扩展名的文件名填写code和name，首行至少19列，自动兼容UTF-8和GBK编码。第19列内容为反斜线时按空校准公式处理。每个有效设备卫星至少有一条有效数据，空行忽略，序号不能重复。完整校验后在同一事务中替换同类型同名配置，任意失败整体回滚。

上传仅替换同类型同名设备卫星的系统和参数，文件未包含的设备卫星及其配置全部保留。

示例：设备工作簿含“设备一号”和“设备二号”两页，使用 `type=2` 导入后分别创建设备，参数关联各自的ID；再次导入时只替换文件中同名设备的系统和参数，保留设备主键及未上传设备。使用 `type=1` 导入卫星时仅解析第一个Sheet。

```json
{"code":200,"message":"操作成功","data":5}
```

## 6. 数据校准

### `GET /calibration/channels`

入参：

查询：taskId=TASK-20260908-001

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": [ // 接口返回的业务数据
    {
      "id": 91, // 业务数据主键 ID
      "taskId": "TASK-20260908-001", // 外部试验任务编号
      "channelName": "温度通道1", // 校准通道名称
      "calibrationFormula": "CH01", // 校准公式
      "normalRange": "-20~80", // 正常数值范围，仅阈值法必填；其他算法可不填
      "detectMethod": 3, // 野值检测方法：1莱特准则 2阈值法 3肖维涅法。枚举：1 莱特准则，2 阈值法，3 肖维涅法
      "detectMethodName": "肖维涅法", // 野值检测方法中文名称
      "sigmaValue": 3, // 莱特准则使用的 Sigma 检测阈值
      "fluctuationRate": 10, // 阈值法使用的阈值百分比
      "chauvenetCoef": 0.5, // 肖维涅法判别常数，固定为0.5
      "minSampleCount": 10, // 肖维涅法参与计算的最近样本数
      "iterateCount": 1, // 肖维涅法迭代次数
      "sampleWindow": 100, // 莱特准则使用的最近样本窗口
      "dynamicUpdate": 1, // 是否动态更新：0否 1是。枚举：0 否，1 是
      "dynamicUpdateName": "是", // 动态更新状态中文名称
      "autoClean": 1, // 是否自动排除异常值：0否 1是。枚举：0 否，1 是
      "autoCleanName": "是", // 自动排除状态中文名称
      "enabled": 1, // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
      "enabledName": "启用" // 启用状态中文名称
    }
  ]
}
```

### `GET /calibration/channels/91`

入参：

路径：id=91

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": { // 接口返回的业务数据
    "id": 91, // 业务数据主键 ID
    "taskId": "TASK-20260908-001", // 外部试验任务编号
    "channelName": "温度通道1", // 校准通道名称
    "calibrationFormula": "CH01", // 校准公式
    "normalRange": "-20~80", // 正常数值范围，仅阈值法必填；其他算法可不填
    "detectMethod": 3, // 野值检测方法：1莱特准则 2阈值法 3肖维涅法。枚举：1 莱特准则，2 阈值法，3 肖维涅法
    "detectMethodName": "肖维涅法", // 野值检测方法中文名称
    "sigmaValue": 3, // 莱特准则使用的 Sigma 检测阈值
    "fluctuationRate": 10, // 阈值法使用的阈值百分比
    "chauvenetCoef": 0.5, // 肖维涅法判别常数，固定为0.5
    "minSampleCount": 10, // 肖维涅法参与计算的最近样本数
    "iterateCount": 1, // 肖维涅法迭代次数
    "sampleWindow": 100, // 莱特准则使用的最近样本窗口
    "dynamicUpdate": 1, // 是否动态更新：0否 1是。枚举：0 否，1 是
    "dynamicUpdateName": "是", // 动态更新状态中文名称
    "autoClean": 1, // 是否自动排除异常值：0否 1是。枚举：0 否，1 是
    "autoCleanName": "是", // 自动排除状态中文名称
    "enabled": 1, // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
    "enabledName": "启用" // 启用状态中文名称
  }
}
```

### `GET /calibration/overview`

入参：查询参数 `taskId=TASK-20260908-001`

统计说明：`calibrationCount` 累计完成校准处理的遥测参数数量，包含正常值和野值，同一参数多次参与分别计数；未匹配启用通道、未开启参数范围检查或校准处理失败时不计数。`cleanedCount` 直接复用 `outlierCount` 的值。三项按当前任务未删除的校准记录汇总，无记录时均为 0。数量及野值详情先进入 Redis 队列，默认每轮落库结束后等待 5 秒再处理下一轮，总览读取已落库的数量；样本及详情过期清理不减少累计值。已有数据库的校准总量从执行升级脚本并更新服务后开始累计，历史总量不补算。

出参：

```jsonc
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "calibrationCount": 10000, // 当前任务累计参与校准的遥测参数数量，包含正常值和野值
    "cleanedCount": 320, // 清洗数量，与 outlierCount 完全相同
    "outlierCount": 320 // 当前任务历史累计野值数量，详情过期清理不减少累计值
  }
}
```

### `POST /calibration/channels/create`

入参：

```jsonc
{
  "taskId": "TASK-20260908-001", // 外部试验任务编号
  "channelName": "温度通道1", // 校准通道名称
  "calibrationFormula": "CH01", // 校准公式
  "normalRange": "-20~80", // 正常数值范围，仅阈值法必填；其他算法可不填
  "detectMethod": 3, // 野值检测方法：1莱特准则 2阈值法 3肖维涅法。枚举：1 莱特准则，2 阈值法，3 肖维涅法
  "sigmaValue": 3, // 莱特准则使用的 Sigma 检测阈值
  "fluctuationRate": 10, // 阈值法使用的阈值百分比
  "chauvenetCoef": 0.5, // 肖维涅法判别常数，固定为0.5
  "minSampleCount": 10, // 肖维涅法参与计算的最近样本数
  "iterateCount": 1, // 肖维涅法迭代次数
  "sampleWindow": 100, // 莱特准则使用的最近样本窗口
  "dynamicUpdate": 1, // 是否动态更新：0否 1是。枚举：0 否，1 是
  "autoClean": 1, // 是否自动排除异常值：0否 1是。枚举：0 否，1 是
  "enabled": 1 // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": 91 // 接口返回的业务数据
}
```

### `POST /calibration/channels/update`

入参：

```jsonc
{
  "id": 91, // 业务数据主键 ID
  "taskId": "TASK-20260908-001", // 外部试验任务编号
  "channelName": "温度通道1", // 校准通道名称
  "calibrationFormula": "CH01", // 校准公式
  "normalRange": "-30~90", // 正常数值范围，仅阈值法必填；其他算法可不填
  "detectMethod": 3, // 野值检测方法：1莱特准则 2阈值法 3肖维涅法。枚举：1 莱特准则，2 阈值法，3 肖维涅法
  "sigmaValue": 3, // 莱特准则使用的 Sigma 检测阈值
  "fluctuationRate": 10, // 阈值法使用的阈值百分比
  "chauvenetCoef": 0.5, // 肖维涅法判别常数，固定为0.5
  "minSampleCount": 10, // 肖维涅法参与计算的最近样本数
  "iterateCount": 1, // 肖维涅法迭代次数
  "sampleWindow": 100, // 莱特准则使用的最近样本窗口
  "dynamicUpdate": 1, // 是否动态更新：0否 1是。枚举：0 否，1 是
  "autoClean": 1, // 是否自动排除异常值：0否 1是。枚举：0 否，1 是
  "enabled": 1 // 是否启用通道：0否 1是。枚举：0 禁用，1 启用
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `POST /calibration/channels/enabled`

入参（三个字段均必填）：

```json
{
  "taskId": "TASK-20260908-001",
  "id": 91,
  "enabled": 1
}
```

`taskId` 为外部试验任务编号，`id` 为该任务下未删除的校准通道主键；`enabled` 为 0 禁用、1 启用。只修改启用开关，其他配置和历史校准记录不变。保存后通知处理模块刷新内存配置，同步成功后无需重启采集接口；野值检测还需开启任务的 `parameterRangeCheckEnabled`。

出参：

```json
{
  "code": 200,
  "message": "操作成功"
}
```

### `POST /calibration/channels/delete`

入参：

```jsonc
{
  "id": 91 // 业务数据主键 ID
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `GET /calibration/records`

入参：

查询：taskId=TASK-20260908-001&pageNum=1&pageSize=20

列表每条记录新增 `calibrationCount`，表示当前校准通道累计参与校准的遥测参数数量，包含正常值和野值；复用总览的累计字段，只返回已落库数量，历史总量从升级后开始累计。前端列表增加“校准数量”列，绑定 `row.calibrationCount`。本次记录详情接口不增加该字段。

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": { // 接口返回的业务数据
    "pageNum": 1, // 当前页码，从 1 开始
    "pageSize": 20, // 每页记录数量，最大 100 条
    "total": 1, // 符合查询条件的记录总数
    "records": [ // 当前页数据列表
      {
        "id": 101, // 业务数据主键 ID
        "taskId": "TASK-20260908-001", // 外部试验任务编号
        "channelId": 91, // 校准通道 ID
        "channelName": "温度通道1", // 校准通道名称
        "calibrationCount": 1000, // 当前通道累计参与校准的遥测参数数量，包含正常值和野值
        "outlierCount": 3 // 历史累计野值数量，可能大于保留的详情总数
      }
    ]
  }
}
```

### `GET /calibration/records/101`

入参：

路径：id=101；查询：taskId=TASK-20260908-001&pageNum=1&pageSize=20

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": { // 接口返回的业务数据
    "record": {
      "id": 101,
      "taskId": "TASK-20260908-001",
      "channelId": 91,
      "channelName": "温度通道1",
      "outlierCount": 3
    },
    "details": {
      "pageNum": 1,
      "pageSize": 20,
      "total": 1,
      "records": [
        {
          "id": 501,
          "taskId": "TASK-20260908-001",
          "channelId": 91,
          "interfaceId": 1,
          "channelName": "设备A",
          "parameterName": "母线电压",
          "tmSymbol": "VOLT_01",
          "telemetryValue": 45.0,
          "detail": "遥测值45超出正常范围上限43，超出2，判定为野值",
          "createTime": "2026-09-15T14:01:00"
        }
      ]
    }
  }
}
```


## 7. 告警管理

### `GET /alarms/system-monitor/current`

采集节点总数查询全部未删除接口，在线数表示已启用接口数；服务状态实时查询注册中心，消息消费积压本次保持原逻辑。

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "sampleTime": "2026-10-09T12:00:00",
    "serviceStatus": "RUNNING",
    "serviceStatusName": "运行中",
    "uptimeSeconds": 86400,
    "onlineNodeCount": 3,
    "totalNodeCount": 5,
    "databaseLatencyMs": 12,
    "messageQueueDepth": null,
    "heartbeatStatus": "WAITING",
    "heartbeatStatusName": "等待心跳",
    "lastHeartbeatTime": null,
    "cpuUsagePercent": 36.5,
    "memoryUsagePercent": 58.2,
    "diskUsagePercent": 42.1,
    "healthScore": 42
  }
}
```

### `GET /alarms/system-monitor/history`

入参：

查询参数见 URL

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": [ // 接口返回的业务数据
    {
      "id": 110, // 业务数据主键 ID
      "taskId": "TASK-20260908-001", // 外部试验任务编号
      "sampleTime": "2026-07-30T14:20:00", // 数据采样时间
      "cpuUsagePercent": 30.1, // CPU 使用率，单位为百分比
      "memoryUsagePercent": 55.4, // 内存使用率，单位为百分比
      "diskUsagePercent": 42.0, // 磁盘使用率，单位为百分比
      "healthScore": 97 // 系统综合健康评分，范围 0～100
    },
    {
      "id": 111, // 业务数据主键 ID
      "taskId": "TASK-20260908-001", // 外部试验任务编号
      "sampleTime": "2026-07-30T15:20:00", // 数据采样时间
      "cpuUsagePercent": 36.5, // CPU 使用率，单位为百分比
      "memoryUsagePercent": 58.2, // 内存使用率，单位为百分比
      "diskUsagePercent": 42.1, // 磁盘使用率，单位为百分比
      "healthScore": 96 // 系统综合健康评分，范围 0～100
    }
  ]
}
```

### `GET /alarms/data`

来源筛选使用 `/alarms/findData` 返回的英文编码，参数名为 `sourceCode`；查询结果中的 `sourceName` 是中文展示名称。数据告警仅使用2一般、4严重。

```http
GET /alarms/data?taskId=TASK-20260908-001&sourceCode=PROCESSING&pageNum=1&pageSize=20
```

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "pageNum": 1,
    "pageSize": 20,
    "total": 1,
    "records": [
      {
        "id": 121,
        "taskId": "TASK-20260908-001",
        "alarmTime": "2026-10-09T12:00:00",
        "sourceCode": "PROCESSING",
        "sourceName": "数据处理",
        "eventType": "PARAMETER_RANGE",
        "eventTypeName": "遥测参数越限",
        "alarmMsg": "遥测参数越限；接口：遥测采集（ID：11）；参数：温度（TM001）；判定原码值：120；未命中允许范围",
        "alarmLevel": 2,
        "alarmLevelName": "一般",
        "alarmStatus": 0,
        "alarmStatusName": "未处理",
        "interfaceId": 11,
        "processTaskId": null,
        "calibChannelId": null,
        "tmSymbol": "TM001",
        "parameterName": "温度",
        "triggerRule": "正常(0~100)",
        "alarmDetail": "事件：遥测参数越限；接口：遥测采集（ID：11）；监听地址：127.0.0.1:9001；参数：温度（TM001）；判定原码值：120；规则：正常(0~100)",
        "triggerCount": 3,
        "lastTriggerTime": "2026-10-09T12:00:10",
        "recoverTime": null
      }
    ]
  }
}
```

### `GET /alarms/data/131`

入参：

路径：id=131

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 响应提示信息
  "data": { // 接口返回的业务数据
    "id": 131, // 业务数据主键 ID
    "taskId": "TASK-20260908-001", // 外部试验任务编号
    "alarmTime": "2026-07-30T15:20:00", // 告警触发时间
    "sourceCode": "PROCESSING", // 告警来源英文编码
    "sourceName": "数据处理", // 告警来源中文名称，仅用于展示
    "alarmMsg": "温度超上限", // 数据监测告警内容
    "alarmLevel": 4, // 数据监测告警级别。枚举：2 一般，4 严重
    "alarmStatus": 0, // 数据告警处理状态。枚举：0 未处理，1 已处理
    "taskName": "任务A", // 试验任务或数据处理任务名称
    "channelCode": "TEMP_01", // 触发告警的通道编码
    "triggerRule": "> 80℃" // 告警触发规则说明
  }
}
```

### `POST /alarms/data/status`

只修改人工处理状态，不改变告警内容及自动恢复时间；操作记录到系统日志。

入参：

```jsonc
{
  "id": 131, // 业务数据主键 ID
  "status": 1 // 人工处理状态。枚举：0 未处理，1 已处理
}
```

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功" // 业务处理结果提示信息
}
```

### `GET /alarms/system`

可选查询参数：`status=0`（未恢复）或 `status=1`（已恢复）。系统告警统一自动入库，不再提供人工写入接口。

```json
{
  "code": 200,
  "message": "操作成功",
  "data": [
    {
      "id": 141,
      "alarmTime": "2026-10-09T12:00:00",
      "objName": "计算服务CPU",
      "alarmType": "cpu_usage",
      "alarmTypeName": "CPU使用率",
      "alarmContent": "CPU使用率为92，持续超过阈值85",
      "alarmLevel": 2,
      "alarmLevelName": "一般",
      "alarmStatus": 0,
      "alarmStatusName": "未恢复",
      "isDeleted": 0,
      "metricCode": "cpu_usage",
      "metricName": "CPU使用率",
      "currentValue": 92,
      "thresholdValue": 85,
      "firstAlarmTime": "2026-10-09T12:00:00",
      "lastAlarmTime": "2026-10-09T12:00:10",
      "recoverTime": null,
      "triggerCount": 3
    }
  ]
}
```

## 8. 系统日志

### `GET /system/logs`

入参：

```http
GET /system/logs?taskId=TASK-20260908-001&logLevel=ERROR&logSource=COLLECTION&operatorId=admin&keyword=创建采集接口失败&startTime=2026-08-06T00:00:00&endTime=2026-08-06T23:59:59&pageNum=1&pageSize=20
```

日志级别枚举：`INFO` 信息、`WARN` 警告、`ERROR` 错误。

出参：

```jsonc
{
  "code": 200, // 业务状态码，200 表示操作成功
  "message": "操作成功", // 业务处理结果提示信息
  "data": {
    "pageNum": 1, // 当前页码，从1开始
    "pageSize": 20, // 每页记录数，最大100
    "total": 1, // 符合条件的日志总数
    "records": [
      {
        "id": 201, // 日志主键ID
        "taskId": "TASK-20260908-001", // 外部试验任务编号
        "logTime": "2026-08-06T14:39:14", // 日志发生时间
        "logLevel": "ERROR", // 日志级别：INFO信息 WARN警告 ERROR错误
        "logLevelName": "错误", // 日志级别中文名称，前端可直接展示
        "logSource": "COLLECTION", // 日志来源英文编码
        "logSourceName": "数据采集", // 日志来源中文名称
        "operatorId": "admin", // 操作人标识
        "logContent": "创建采集接口失败", // 日志内容
        "logDetail": "操作人：admin；接口名称：遥测接收接口；接口ID：101；结果：创建失败；原因：后台异常" // 完整详情
      }
    ]
  }
}
```

### `GET /system/logs/201`

出参：

```jsonc
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "id": 201,
    "taskId": "TASK-20260908-001",
    "logTime": "2026-08-06T14:39:14",
    "logLevel": "ERROR", // 日志级别：INFO信息 WARN警告 ERROR错误
    "logLevelName": "错误", // 日志级别中文名称，前端可直接展示
    "logSource": "COLLECTION",
    "logSourceName": "数据采集",
    "operatorId": "admin",
    "logContent": "创建采集接口失败",
    "logDetail": "操作人：admin；接口名称：遥测接收接口；接口ID：101；结果：创建失败；原因：后台异常"
  }
}
```

## 9. 异常响应示例

业务校验失败：

```jsonc
{
  "code": 400, // 业务状态码，200 表示操作成功
  "message": "业务主键不能为空" // 业务处理结果提示信息
}
```

未登录或 Token 无效：

```jsonc
{
  "code": 401, // 业务状态码，200 表示操作成功
  "message": "登录状态已失效" // 业务处理结果提示信息
}
```

### `GET /experiment/tasks`

入参：无

出参：

```jsonc
{
  "code": 200,
  "message": "操作成功",
  "data": [
    {
      "taskId": "TASK-20260908-001", // 外部试验任务编号
      "requirementId": "REQ-20260908-001", // 关联需求业务编号
      "taskName": "遥测试验任务", // 试验任务名称
      "taskEvaluation": "试验数据完整，任务执行符合预期。", // 手动评估内容，未评估时为null
      "taskPriority": 5, // 任务优先级
      "planId": "b38cb6f7-7cb6-4fae-bbb5-d5b55c808143", // 试验方案内部编号
      "planCode": "PLAN-001", // 试验方案业务编码
      "flowInstanceId": "c88bd453-3c47-4499-8940-642fbe09b6c1", // 流程实例编号
      "executionAttempt": 1, // 执行轮次
      "taskStatus": 1, // 任务状态编码
      "taskStatusName": "运行中", // 任务状态中文名称
      "endReason": null, // 结束原因
      "endReasonName": "", // 结束原因中文名称，运行中任务为空字符串
      "eventTime": "2026-09-16T18:00:00" // 最近生命周期事件时间
    }
  ]
}
```
### `POST /experiment/tasks/evaluate`

手动提交评估，不限制任务状态，重复提交覆盖原内容。任务编号和评估内容不能为空白，任务编号最多100个字符，保存时去除两端空白。任务不存在时返回中文错误提示。

入参：

```json
{
  "taskId": "TASK-20260908-001",
  "taskEvaluation": "试验数据完整，任务执行符合预期。"
}
```

成功出参：

```json
{
  "code": 200,
  "message": "操作成功"
}
```

保存后通过 `GET /experiment/tasks` 获取 `taskEvaluation`。已有数据库先执行 `sql/20261029_add_task_evaluation.sql`。

## PDXP本地参数解析示例

采集接口选择 `rpcEnabled=0` 时，通过 `protocolConfigId` 取得协议配置，将 `configParams.fields` 按 `tableIndex` 数字升序排列，再按 `bitWidth` 连续解码并组装遥测Protobuf消息。

当字段的 `alarmFlag` 为 `"1"` 时，优先使用 `warningValue` 状态范围，为空时使用 `normalValue`。命中范围后写入 `STATE_TYPE_NORMAL`、从零开始的 `stateIndex` 和范围中文名称 `stateName`；未命中时只写入 `STATE_TYPE_ALARM`。本地处理统一按 `formulaType` 匹配已导入Lua脚本，结果类型由脚本返回，300至303不再内置。公式为空或未找到对应脚本时，统一输出 `VALUE_TYPE_RAW` 原码数值和精确文本，不因缺少脚本产生参数处理告警；已找到脚本但执行失败时只保留 `VALUE_TYPE_BINARY` 原码并产生参数处理告警，其他参数继续。状态范围按处理后的数值判断，文本不参与数值范围判定。

| tableIndex | telemetryCode | bitWidth | 读取位置 | 原始值 |
| --- | --- | --- | --- | --- |
| 1 | TM001 | 3 | 第0～2位 | 5 |
| 2 | TM002 | 9 | 第3～11位 | 377 |
| 3 | TM003 | 4 | 第12～15位 | 10 |

上述示例的数据域在去掉前5字节自定义数据和末尾4字节遥测帧头后为十六进制 `CD AB`。每字节低位先读，跨字节连续读取，该取位示例未配置公式类型，按无符号小端整数解释；配置公式编号时将字段字节交给对应Lua脚本，数值结果按小数位数四舍五入。

每行生成一个 `Telemetry`，汇总为一帧 `TelemetryMessage`：`table_index` 对应 `tableIndex`，`tm_symbol` 和字典键对应 `telemetryCode`，`tm_name` 对应 `telemetryName`。该未配置公式类型的示例中，`value_type` 使用原码枚举；`value_text` 保存精确十进制值，`value` 使用协议的双精度数值（大整数可能产生舍入）；`raw_data` 保存低位对齐的小端字段原码，末字节高位补零。TM002的原码为 `79 01`。

每个字段必须携带参数解析配置 `id`，处理时据此关联当前任务下的设备卫星信息；设备卫星 `code` 写入 `sat_code`，`name` 第一个 `_` 前写入 `channel_name`，后面写入 `bussiness_id`。每个字段自己的 `calibrationFormula` 写入对应遥测参数的 `calibration_formula`，不再作为帧级通道编号使用。消息头主题固定为试验数据，子主题固定为遥测物理值，消息来源为“数据处理”，任务主键来自当前采集接口，遥测类型固定为设备遥测。本地参数配置或解析失败时停止本帧后续处理；身份完整且数据域已成功拆分时只保存包含各类头的异常整帧，否则不写GreptimeDB。同一帧存在相同遥测代号时保留最后一项，并把该参数的 `is_dep_value` 设置为 `true`。`frame_raw_data` 只保存去掉自定义头和遥测头后的中间遥测原码，时间使用PDXP发送时间，配置未覆盖的尾部位不生成参数。

正常帧的参数分批写入所属对象参数分表后，再写入该对象整帧分表，两张表使用相同入库时间和身份。GreptimeDB不支持跨表事务，写入失败按相同主键和时间有限重试，最终失败沿用异步入库告警。参数同时保存value、value_text、value_type、raw、state_name、state_type、state_index和processed_at；新增存储字段不改变页面响应。

### 本地公式与类型示例

原始字段字节统一交给Lua公式，解码方式由公式决定。先导入本项目提供的300脚本，再使用以下配置：

```json
{"id":81,"tableIndex":1,"bitWidth":32,"telemetryCode":"TM001","formulaType":"300","formulaDesc":"y=a*x+b","processParam":"0.02/1","decimalPlaces":"2"}
```

300示例脚本将字节按小端无符号整数解码为x；当x=100时，a=0.02、b=1，得到y=3，Proto的value为3，valueText为“3.00”，valueType为VALUE_TYPE_FLOAT。formulaDesc不再执行，仅保留历史描述。处理参数依次传入脚本params数组，由各公式处理默认值。公式类型为空才直接输出RAW；横线不是空公式，会按未匹配编号告警。calibrationFormula仍独立用于野值检测。

302示例脚本：例如bitWidth=24、字节41 42 43，valueText为“ABC”，valueType为VALUE_TYPE_TEXT；按UTF-8解码，位宽必须为8的整数倍。文本无有效数值，数据库value存NULL，消息使用方须按value_type读取文本，不能使用默认数值零。

303示例脚本：value保存从2000-01-01 12:00:00开始的0.1毫秒整数计数，valueType为VALUE_TYPE_TIME；计数10001对应valueText“2000-01-01 12:00:01.0001”。时间行为由脚本调用工具选择，不由Java按303编号硬编码，不按decimalPlaces舍入，不作时区偏移。

找不到公式时，按未配置公式处理，保留原始字节并输出RAW原码数值和精确文本，沿用原码状态检查、校准和入库流程。已找到脚本但参数无效、执行失败或结果不合法时，仅将当前参数保留为BINARY原码，不生成计算值，并写参数处理失败告警；同帧其他参数继续。BINARY不参与数值校准，数据库value存NULL。导入、覆盖或修正配置后由内部同步机制更新运行快照，后续数值或文本参数正常处理不再自动恢复PROCESS_CONFIG告警；故障记录和人工处理功能保留，历史失败数据不自动补算。完整规范及文件见docs/lua-formulas/README.md。
### 遥测整帧检查结果与查询

`GET /processing/realtime/telemetry?taskId=728101&interfaceId=14` 查询最近15分钟的正常整帧，按时间倒序最多100条，data直接返回数组。当前记录示例：

```json
{"deviceSatelliteId":11,"time":"2026-10-13T10:00:00","deviceSatelliteName":"设备通道_001","channelName":"设备通道","rawLength":46,"rawFrame":"34 12 80 01 00 01 00 00 00 01 00 00 00 01 00 00 00 00 00 00 00 00 00 00 00 00 37 26 00 2A 75 15 0C 00 05 04 03 02 01 41 42 43 01 00 00 00","checkResultName":"正常"}
```

RPC消息的frame_check_status=false时，checkResultName写“异常”；true时写“正常”。本地成功解析的整帧写“正常”，参数越限或校准野值不会把整帧改为异常。

本地参数解析失败时，只要PDXP包和去头数据域已提取、任务编号和设备卫星ID有效、设备名称符合“通道名称_业务标识”，便通过已有入库线程池保存异常_frame。设备名称来自接口配置，通道名称取首个下划线前缀，raw保存传输头、PDXP包头、自定义数据、遥测数据和遥测帧头组成的完整帧，时间使用PDXP发送时间；不写参数、不发送遥测消息、不计入成功处理量。不能拆分数据域或缺少有效身份时，不创建占位路径；该回退仍要求报文和数据域可正确拆分。

`GET /processing/realtime/invalid?taskId=728101&interfaceId=14` 查询最近15分钟check_status为abnormal的异常帧，按时间倒序最多100条，data直接返回数组，记录示例：

```json
{"deviceSatelliteId":11,"receiveTime":"2026-10-13T10:00:00","deviceSatelliteName":"设备通道_001","channelName":"设备通道","rawLength":46,"rawFrame":"34 12 80 01 00 01 00 00 00 01 00 00 00 01 00 00 00 00 00 00 00 00 00 00 00 00 37 26 00 2A 75 15 0C 00 05 04 03 02 01 41 42 43 01 00 00 00","checkResultName":"异常"}
```

遥测存储使用GreptimeDB的sjcl专用数据库。每个设备分别使用telemetry_parameter_device_设备ID和telemetry_frame_device_设备ID；每个卫星分别使用telemetry_parameter_sat_编码和telemetry_frame_sat_编码，编码为去掉两端空白后的sat_code按UTF-8字节转小写十六进制。例如SAT01对应5341543031。表内保留task_id隔离任务。启动自动初始化数据库和telemetry_table_registry分表目录，对象两张表在首次写入时创建。旧public库和旧公共表不迁移、不查询、不清理。整帧以task_id、interface_id、source_type、source_identity、telemetry_type和毫秒source_time区分；参数以task_id、source_type、source_identity、telemetry_type、telemetry_code和毫秒source_time区分。完整原码保存为BINARY，原码、设备身份和中文检查结果记录字段保持不变；整帧接口取消分页，直接返回最多100条记录的数组。

两张遥测表的 `source_identity` 在本地处理时保存设备卫星主键，在RPC处理时仅保存返回消息的 `sat_code` 并去掉两端空白，不再拼接 `channel_code` 或编码长度，卫星代号为空时拒绝入库。例如返回 `sat_code=SAT01`、`channel_code=CH01` 时，整帧和参数均保存 `source_identity=SAT01`。旧公共表不参与查询，卫星参数按所属资料code精确路由，接口入参和出参结构保持不变。同一任务、卫星、遥测类型、遥测代号和毫秒时间的参数记录不再区分通道，重复写入按现有规则保留最后一条。

### `GET /alarms/findData`

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "dataAlarmSource": [
      {
        "value": "COLLECTION",
        "label": "数据采集"
      },
      {
        "value": "PROCESSING",
        "label": "数据处理"
      },
      {
        "value": "CALIBRATION",
        "label": "数据校准"
      }
    ],
    "dataAlarmEventType": [
      {
        "value": "INTERFACE_SYNC",
        "label": "采集运行状态同步失败"
      },
      {
        "value": "INTERFACE_START",
        "label": "接口启动失败"
      },
      {
        "value": "INTERFACE_STOP",
        "label": "采集接口停止接收"
      },
      {
        "value": "COLLECTION_RECEIVE",
        "label": "接口接收异常"
      },
      {
        "value": "PACKET_PARSE",
        "label": "报文解析失败"
      },
      {
        "value": "FILE_RECEIVE",
        "label": "文件接收失败"
      },
      {
        "value": "PROCESS_QUEUE",
        "label": "处理队列已满"
      },
      {
        "value": "PROCESS_CONFIG",
        "label": "参数处理失败"
      },
      {
        "value": "RPC_FAILURE",
        "label": "远程处理失败"
      },
      {
        "value": "SATELLITE_TASK_UNMATCHED",
        "label": "卫星遥测未匹配试验任务"
      },
      {
        "value": "PARAMETER_RANGE",
        "label": "遥测参数越限"
      },
      {
        "value": "STORAGE_FAILURE",
        "label": "数据存储失败"
      },
      {
        "value": "MESSAGE_FAILURE",
        "label": "结果消息发送失败"
      },
      {
        "value": "FILE_RESULT",
        "label": "文件结果处理失败"
      },
      {
        "value": "CALIBRATION_OUTLIER",
        "label": "校准野值"
      },
      {
        "value": "CALIBRATION_RULE",
        "label": "校准规则异常"
      },
      {
        "value": "CALIBRATION_CACHE",
        "label": "校准缓存失败"
      },
      {
        "value": "CALIBRATION_PERSIST",
        "label": "校准记录落库失败"
      }
    ],
    "dataAlarmLevel": [
      {
        "value": 2,
        "label": "一般"
      },
      {
        "value": 4,
        "label": "严重"
      }
    ],
    "dataAlarmStatus": [
      {
        "value": 0,
        "label": "未处理"
      },
      {
        "value": 1,
        "label": "已处理"
      }
    ],
    "systemAlarmLevel": [
      {
        "value": 2,
        "label": "一般"
      },
      {
        "value": 3,
        "label": "严重"
      }
    ],
    "systemAlarmStatus": [
      {
        "value": 0,
        "label": "未恢复"
      },
      {
        "value": 1,
        "label": "已恢复"
      }
    ],
    "serviceStatus": [
      {
        "value": "RUNNING",
        "label": "运行中"
      },
      {
        "value": "DOWN",
        "label": "停止"
      },
      {
        "value": "ERROR",
        "label": "查询异常"
      }
    ],
    "metricCode": [
      {
        "value": "cpu_usage",
        "label": "CPU使用率"
      },
      {
        "value": "memory_usage",
        "label": "内存使用率"
      },
      {
        "value": "disk_usage",
        "label": "磁盘使用率"
      },
      {
        "value": "queue_depth",
        "label": "消息积压数量"
      }
    ],
    "heartbeatStatus": [
      {
        "value": "NORMAL",
        "label": "正常"
      },
      {
        "value": "WAITING",
        "label": "等待心跳"
      }
    ],
    "changeType": [
      {
        "value": "CREATED",
        "label": "新增"
      },
      {
        "value": "UPDATED",
        "label": "持续触发"
      },
      {
        "value": "RECOVERED",
        "label": "已恢复"
      }
    ],
    "systemAlarmType": [
      {
        "value": "cpu_usage",
        "label": "CPU使用率"
      },
      {
        "value": "memory_usage",
        "label": "内存使用率"
      },
      {
        "value": "disk_usage",
        "label": "磁盘使用率"
      },
      {
        "value": "queue_depth",
        "label": "消息积压数量"
      }
    ]
  }
}
```

### `GET /system/logs/findData`

无需入参。来源选项固定返回，不依赖任务或已有日志；筛选日志时使用选项中的英文 `value`，`label` 仅用于展示。

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "logLevel": [
      {
        "value": "INFO",
        "label": "信息"
      },
      {
        "value": "WARN",
        "label": "警告"
      },
      {
        "value": "ERROR",
        "label": "错误"
      }
    ],
    "logSource": [
      {
        "value": "COLLECTION",
        "label": "数据采集"
      },
      {
        "value": "PROCESSING",
        "label": "数据处理"
      },
      {
        "value": "CALIBRATION",
        "label": "数据校准"
      },
      {
        "value": "VISUALIZATION",
        "label": "数据可视化"
      },
      {
        "value": "TELEMETRY_FILTER",
        "label": "遥测参数筛选"
      },
      {
        "value": "ALARM_MANAGEMENT",
        "label": "告警管理"
      },
      {
        "value": "USER_MANAGEMENT",
        "label": "用户管理"
      },
      {
        "value": "ROLE_MANAGEMENT",
        "label": "角色管理"
      },
      {
        "value": "SATELLITE_CATALOG",
        "label": "卫星目录"
      },
      {
        "value": "AUTHENTICATION",
        "label": "用户认证"
      }
    ]
  }
}
```

### PDXP接收附加头长度

本文已有PDXP整帧示例使用默认2字节传输头、5字节自定义数据、4字节遥测帧头。现在这些长度读取处理服务的 `data-processing.pdxp` 配置，三个字段依次为 `transport-header-length`、`custom-data-length`、`telemetry-header-length`，0表示没有。配置变化后，rawLength和rawFrame仍由实际完整接收帧计算，不按默认长度补头或截断；旧记录字节不变，接口请求和返回字段不变。RPC的data仍按实际遥测帧头加遥测数据还原，遥测帧头为0时只发送遥测数据。


### RPC完整帧查询说明

查询 `GET /processing/realtime/telemetry?taskId=TASK-20260908-001&interfaceId=14&startTime=2026-10-14T09:45:00&endTime=2026-10-14T10:00:00`，按指定接口查询范围内的正常帧，最多100条。查询异常帧时使用相同参数调用 `/processing/realtime/invalid`。RPC帧的设备主键为 `null`。

```jsonc
{
  "code": 200, // 查询成功
  "message": "操作成功", // 提示信息
  "data": [
      {
        "deviceSatelliteId": null, // RPC按卫星code分表，没有本地设备主键
        "time": "2026-10-14T10:00:00", // 消息时间
        "deviceSatelliteName": "卫星一号", // RPC卫星名称，缺失时显示代号
        "channelName": "通道一号", // RPC通道名称，缺失时显示代号
        "rawLength": 2, // 完整采集帧长度；此处仅为结构示例
        "rawFrame": "01 02", // 原码展示格式示例
        "checkResultName": "正常" // 帧检查结果
      }
  ]
}
```

RPC存储身份只保存返回的卫星代号；卫星代号为空时拒绝入库。旧RPC设备节点数据保留，不自动迁移。


### `POST /collection/receive/**`（数据处理服务）

请求地址示例：`http://localhost:8083/collection/receive/telemetry`。请求头使用 `Content-Type: application/json`，现有鉴权启用且未豁免时携带Bearer Token。业务结构暂未固定，例如：

```json
{
  "source": "测试发送端",
  "payload": { "value": 123 }
}
```

响应：

```json
{
  "code": 200,
  "message": "操作成功"
}
```

当路径精确匹配已启用且未删除的HTTP接口时，请求成功后可用采集接口列表或详情查看 `dataPacketCount` 增加1。未配置、已禁用或已删除的路径仍返回成功，但不计数。请求正文不保存，也不写入五秒统计。

## 采集接口接收限速字段片段

POST /collection/interfaces/create 和 POST /collection/interfaces/update 在原完整请求中增加：

```json
{
  "receiveRateLimit": 100,
  "receiveRateLimitUnit": "kilobytes_per_second"
}
```

表示100 KB/s，单位选项从 GET /collection/findData 的 data.receiveRateLimitUnit 获取。列表与详情返回 receiveRateLimit、receiveRateLimitUnit、receiveRateLimitUnitName。取消时把两个字段置为null；更新时不传上限也会清除旧配置。仅UDP和TCP支持，HTTP切换时前端清空。TCP等待额度后读取，UDP超限整包丢弃，允许有限突发。完整页面说明见[前端对接文档](前端对接-任务评估与遥测筛选及采集限速.md)。

## 图片接收分辨率返回字段

GET /visualization/widgets/{widgetId}/files 的 data.records 每项新增 resolution，例如：

```json
{
  "fileName": "载荷图像001.png",
  "fileType": "png",
  "fileLength": 245760,
  "resolution": "1920×1080"
}
```

以上为字段片段，其他返回字段不变。尺寸单位为像素，普通文件、识别失败或历史未识别记录返回null，前端显示“—”；无需增加请求参数。已有数据库执行 sql/20261029_add_file_resolution.sql。

### Lua公式分页、覆盖与批量删除

查询：GET /processing/formulas?pageNum=1&pageSize=20&code=109，支持name按名称模糊匹配。响应示例：

```json
{"code":200,"message":"操作成功","data":{"pageNum":1,"pageSize":20,"total":1,"records":[{"code":"109","name":"浮点源码线性转换","createTime":"2026-10-30T10:00:00","updateTime":"2026-10-30T10:00:00"}]}}
```

同编号Lua再次导入会覆盖当前源码，保留createTime并更新updateTime，不再有history或version入参、出参。同源码重复导入不改变更新时间。导入、覆盖成功后自动提交后台配置同步，完成后后续帧使用更新脚本；前端没有独立的手动同步或试算入口。单脚本导出GET /processing/formulas/export?code=109，文件名109.lua。

批量删除：POST /processing/formulas/batch-delete。

```json
{"codes":["100","109"]}
```

成功响应data为删除条数。单次1到100项，重复编号只计一次；任一编号不存在或被任意任务的有效参数配置引用时，返回400并整批不删，错误消息列出对应编号。删除成功后自动提交后台同步，响应并不表示同步已经完成。

### 遥测 WebSocket

曲线先调用 `GET /processing/processed/curve?taskId=TASK001&selectionType=2&targetId=0`，再连接 `/ws/telemetry`。表格与两类帧直接订阅缓存快照。

```json
{"accessToken":"登录令牌","taskId":"TASK001","stream":"curve","selectionType":2,"targetId":0}
```

正常帧和异常帧订阅必传采集接口。示例使用正常帧，异常帧改用 `stream=abnormal`。

```json
{"accessToken":"登录令牌","taskId":"TASK001","stream":"normal","interfaceId":11}
```

服务端先发快照，再发送新增帧或参数增量。完整消息示例见 [前端对接文档](前端对接-遥测实时轮询.md)。

### 关联遥测原码相加

导入400_关联遥测原码相加.lua，目标遥测的参数配置片段：

```json
{"formulaType":"400","processParam":"TM002/TM003"}
```

这是字段片段，不能代替参数编辑接口所需完整请求。公式400声明前两个参数均为telemetry_raw；若同帧TM002的原始字节为05、TM003为0A 00，分别解析为5、10，计算结果为15，与这两个遥测自己的公式结果无关。目标字段仍按原配置占用位宽，但此公式不使用目标字段的原码。

同帧所有原码先提取再计算，引用不依赖字段先后顺序。processParam为空、只有一个代号、空项或代号不在当前帧中时，当前参数没有计算结果，保留BINARY原码并产生参数处理失败告警；不默认补0，不读取历史值。关联值真实为0时正常参与计算。
正常值范围与预警值范围仅用于遥测参数状态判定，由参数表的“是否报警”控制；优先采用预警值范围，未配置时回退到正常值范围，两者均未配置时不生成状态。参数越限不新增或恢复告警管理记录，本地及远程结果均适用。任务参数范围检查开关仅控制校准野值检测，校准野值告警保持原有逻辑。历史参数越限告警记录保留供查询。
