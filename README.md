# 航空订票管理系统

前后端分离的航空订票课程项目。支持乘客注册登录、航班查询、购票、模拟支付、订单查看、改签和退票；管理员可管理用户、航班与订单。

## 技术栈

- 前端：Vue 3 + TypeScript + Vite + Element Plus + Vue Router + Pinia + Axios + Vitest + Playwright
- 后端：Java 21（虚拟线程）+ Spring Boot 3.4 + Spring Modulith + Spring Security + JWT + Resilience4j
- 数据与消息：MySQL 8 + Flyway（V1~V4）+ Caffeine/Redis 7 两级缓存 + RabbitMQ 延时死信队列（支持优雅降级）
- 智能与观测：OpenAI 兼容 AI 航旅助手（含内置实时工具路由降级）+ Micrometer Tracing / OpenTelemetry + Prometheus + Swagger OpenAPI
- 测试：JUnit 5 + Mockito + Testcontainers（真实 MySQL 8 容器集成测试）+ Vitest + Playwright

## 目录结构

```
air-ticket-system
├── backend      Spring Boot 后端
├── frontend     Vue 3 前端
└── README.md
```

## 环境要求

- JDK 17，通过 `JAVA_HOME` 指定
- Maven 3.9+，通过 `MAVEN_HOME` 指定
- MySQL 8，默认连接 `localhost:3306`，可用 `DB_*` 环境变量覆盖
- Redis 7（可选，默认 `localhost:6379`，可用 `REDIS_*` 覆盖，设置 `APP_REDIS_ENABLED=false` 或 Redis 不可用时自动降级到数据库）
- Node.js 20+

仓库不保存本机绝对路径。启动脚本会检查 `JAVA_HOME`、`MAVEN_HOME`、`APP_JWT_SECRET`，缺失时直接报错退出。

**JWT 密钥必须自行提供**，仓库不提供可用的默认值：

```powershell
$env:APP_JWT_SECRET = [Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Max 256 }))
```

## 启动步骤

### 1. 启动 MySQL 与 Redis

推荐使用根目录的 `docker-compose.yml` 一键启动 MySQL 8 与 Redis 7：

```powershell
docker compose up -d
```

或自行确保 MySQL 在 `3306`、Redis 在 `6379` 端口运行。首次启动后端时，Flyway 会自动创建 `airline_ticket` 库并导入演示数据。

可通过环境变量覆盖数据库与 Redis 配置：

```
DB_HOST=localhost
DB_PORT=3306
DB_NAME=airline_ticket
DB_USER=root
DB_PASSWORD=
REDIS_HOST=localhost
REDIS_PORT=6379
REDIS_PASSWORD=
APP_REDIS_ENABLED=true
```

### 2. 启动后端

```powershell
.\start-backend.ps1
```

或手动启动（需已设置 `JAVA_HOME` 与 `MAVEN_HOME`）：

```powershell
cd backend
& "$env:MAVEN_HOME\bin\mvn.cmd" spring-boot:run
```

后端地址：http://localhost:8080

Swagger 文档：http://localhost:8080/swagger-ui.html

### 3. 启动前端

```powershell
.\start-frontend.ps1
```

或手动启动：

```powershell
cd frontend
npm install
npm run dev
```

前端地址：http://localhost:5173

## 演示账号

| 角色 | 账号 | 密码 | 说明 |
|------|------|------|------|
| 管理员 | admin | Admin123 | 用户/VIP等级/航班/订单/趋势报表 |
| 值机代理 | agent | Agent123 | 选乘客代订、指定 VIP 折扣、协助改签退票（自带 ¥20000 初始钱包） |
| 乘客 | user | User123 | 银卡会员（95 折），自带 ¥5000 初始航空钱包 |

新注册账号默认为乘客角色。

## 核心功能

### 乘客端

- 注册 / 登录 / 修改资料
- 按出发地、目的地、日期查询航班
- 选择舱位并填写乘机人信息
- 创建订单并模拟支付
- 查看订单与机票
- 改签、退票
- 待支付订单超时自动取消并释放余票

### 管理员端

- 用户查询、启用 / 禁用
- 航班新增、修改、停飞
- 订单查询
- 销售统计（订单数、营收、热门航线）

## 业务规则

- 下单时立即锁定余票，支付超时 15 分钟自动释放（定时任务由 Redis 分布式锁互斥执行）
- 购票使用 MySQL 条件更新防超卖，外层叠加 Redis 下单防重锁与用户级滑动窗口限流
- 航班查询与详情接入 Redis Cache-Aside 缓存（事务提交后失效 + 搜索版本号 + 空值防穿透 + 随机 TTL 防雪崩）
- JWT 引入 `jti` 配合 Redis 黑名单与 `revoked-before` 时间戳，支持主动登出、改密及禁用账号即时踢下线
- 起飞前 24 小时以上退票全额退款；2 至 24 小时退 80%；不足 2 小时退 50%
- 起飞前 2 小时以上允许改签，系统自动计算差价并模拟补差或退差
- 已退票、已取消订单不可重复操作

## API 前缀

- `/api/auth` 注册登录
- `/api/users` 当前用户
- `/api/flights` 航班查询
- `/api/orders` 订单、支付、取消
- `/api/tickets` 改签、退票
- `/api/admin` 管理端接口
