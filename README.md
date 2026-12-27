# seckill-ticket-system

高并发票务/秒杀交易系统：**Redis Lua 原子预扣 + Redis Stream 异步落单 + 本地消息补偿**，在单体内实现"热点库存零超卖、下单链路削峰、全链路可观测"。单体模块化实现（无 Spring Cloud / Nacos / Seata / Docker），压测脚本用 Node 原生 fetch 编写。

---

## 技术栈

| 层次 | 选型 |
| --- | --- |
| 运行时 | JDK 21 |
| 框架 | Spring Boot 3.3.5（Web / AOP / Validation / Actuator） |
| 持久层 | MyBatis-Plus 3.5.7 + MySQL 8（InnoDB、utf8mb4） |
| 缓存/队列 | Spring Data Redis 3.3（Lettuce）+ Lua 脚本 + Redis Stream |
| 分布式能力 | Redisson（仅用于定时任务互斥） |
| 可观测 | Micrometer + Actuator（counter/timer/gauge + P95/P99） |
| 测试 | JUnit 5 + 真实 MySQL（seckill_test）+ 真实 Redis（DB 1） |

---

## 架构

```mermaid
graph TD
    C[客户端 / 压测脚本] -->|POST /api/seckill| GW[SeckillController]
    GW --> RL[RateLimitAspect<br/>滑动窗口 Lua]
    RL --> SVC[SeckillService]
    SVC --> AC[场次缓存<br/>seckill:activity:{id} TTL 5s]
    SVC --> IDEM[幂等 SETNX<br/>seckill:idem:{user}:{activity}]
    IDEM --> LUA[Lua 原子预扣<br/>stock / users]
    LUA --> REQ[(tb_seckill_request<br/>PROCESSING)]
    REQ --> MQ[[Redis Stream<br/>seckill:stream:order]]
    MQ --> CONSUMER[OrderStreamConsumer<br/>手动 XACK]
    CONSUMER --> PROC[OrderProcessor]
    PROC --> CAS[DB CAS 扣库存<br/>stock = stock - 1 WHERE stock > 0]
    CAS --> ORDER[(tb_seckill_order<br/>uk_user_activity)]
    PROC -.失败.-> COMP[补偿服务<br/>Lua 回滚 + tb_stock_log 幂等]
    CONSUMER -.重试超限.-> DLQ[[DLQ Stream<br/>seckill:stream:order:dlq]]
    JOB[定时任务] --> CLOSE[超时关单<br/>CAS + 回滚]
    JOB --> RECON[库存对账<br/>Redis vs DB]
    JOB --> CLAIM[XPENDING/XCLAIM<br/>补偿未 ack 消息]
    CLOSE --> COMP
    PROC --> MET[Metrics<br/>counter / timer / gauge]
```

## 核心下单链路（时序）

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant API as SeckillController
    participant RL as 限流
    participant S as SeckillService
    participant R as Redis
    participant DB as MySQL
    participant MQ as Redis Stream
    participant C as 消费者
    U->>API: POST /api/seckill {activityId,userId}
    API->>RL: 滑动窗口校验（ZSET+Lua）
    RL-->>API: 放行 / 429
    API->>S: seckill()
    S->>R: 读场次缓存（miss 回源 DB，TTL 5s）
    S->>R: SETNX seckill:idem:{userId}:{activityId}
    alt 已存在
        R-->>S: 旧 requestId
        S-->>U: {requestId, 当前状态, duplicate=true}
    else 抢到幂等位
        S->>R: EVAL seckill_reserve.lua（重复检查+库存判断+DECRBY+SADD）
        alt 库存不足
            R-->>S: -1
            S->>DB: 落 request(SOLD_OUT)
            S-->>U: SOLD_OUT
        else 预扣成功
            R-->>S: 剩余库存
            S->>DB: INSERT tb_seckill_request(PROCESSING)
            S->>MQ: XADD seckill:stream:order
            S-->>U: {requestId, PROCESSING}
            MQ->>C: XREADGROUP（手动 ack）
            C->>DB: UPDATE tb_activity SET stock=stock-1 WHERE stock>0
            C->>DB: INSERT tb_seckill_order（uk_user_activity 兜底）
            C->>DB: UPDATE request=SUCCESS + orderNo
            C->>R: HSET seckill:req:{requestId} + XACK
        end
    end
    U->>API: GET /api/seckill/result/{requestId}
    API-->>U: SUCCESS + orderNo
    U->>API: POST /api/orders/{orderNo}/pay
    API->>DB: CAS CREATED -> PAID（校验 expire_at）
```

---

## 关键设计取舍

**1. Lua 预扣 vs DB 行锁**

`UPDATE ... WHERE stock > 0` 依赖行锁串行化，热点行上 QPS 天花板很低（同一行锁排队）。这里把"判重复 + 判库存 + 扣减 + 记录占位用户"收敛进一段 Lua，在 Redis 单线程内原子完成：没有锁等待、没有网络往返，把 99% 的无效流量（重复、售罄）挡在数据库之前。DB 侧仍保留 `stock >= #{qty}` 的 CAS 作为最后一道校验，即使 Redis 丢数据也不会超卖。

**2. Redis Stream vs RocketMQ**

本地环境没有 MQ 中间件，Redis Stream 提供消费组 + ACK + Pending 语义，足够表达"可靠消费"。业务层只依赖 `OrderMessagePublisher` 接口与 `OrderMessage` 消息体，替换 RocketMQ 时只需要新增一个实现类（含 DLQ 主题映射），核心业务代码不需要改。

**3. 为什么不用 Seata/分布式事务，而用本地补偿**

"Redis 扣减 + DB 建单"天然跨存储，两阶段提交/TCC 会引入额外协调者与更多失败点，且热点路径不接受额外 RPC。这里采用 **本地消息表 + 最终一致**：先落 `tb_seckill_request`（本地事实），再投递消息；任何一步失败都用 `tb_stock_log(request_id, type)` 唯一键做幂等补偿，重试与人工介入都以这条流水为依据。

**4. 幂等三级防线**

| 级别 | 手段 | 拦截目标 |
| --- | --- | --- |
| ① | `SETNX seckill:idem:{userId}:{activityId}`（或 `Idempotency-Key`） | 重复提交、连点、脚本重试 |
| ② | `tb_seckill_request` 主键 | 消息重复投递造成的重复落库 |
| ③ | `tb_seckill_order` 唯一键 `uk_user_activity` / `uk_request` | 极端并发下的重复出票 |

**5. 限流维度**

默认 `USER` 维度（`seckill:rl:user:{userId}:{method}`），因为秒杀的公平性诉求是"同一用户不能刷"；接口级全局限流会误伤正常用户，IP 维度只作为 `dimension=IP` 的可选配置保留（应对代理池攻击）。限流实现是 ZSET 滑动窗口，Lua 内完成"清理过期 + 计数 + 写入"，避免固定窗口的临界突刺。

**6. 超时关单如何保证不重复回滚**

关单只认 `state='CREATED'` 的 CAS 更新：`UPDATE ... SET state='TIMEOUT_CLOSED' WHERE id=? AND state='CREATED'`，只有返回 1 的那次才继续归还库存；Redis 侧归还原子的 Lua 之外，还受 `tb_stock_log(request_id,'ROLLBACK')` 唯一键保护。因此定时任务重复触发、支付接口与定时任务并发触发，最多只会有一次真正加库存。

**7. 对账任务 = 最终一致兜底**

`ReconcileJob` 定期比对 Redis 与 DB 库存，不一致时打 WARN + 上报 `seckill.stock.drift` gauge，并在没有在途 `PROCESSING` 请求时以 DB 为准修复 Redis。它不是主链路的一部分，只在"Redis 重启/误删/补偿遗漏"这类异常场景兜底。

---

## API

统一返回：`{ "code": 0, "message": "成功", "data": ..., "traceId": "..." }`，`code=0` 为成功，`429` 为限流（HTTP 状态同为 429），其余为业务错误码。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/activities` | 场次列表（含 redisStock / 是否在窗口 / 是否可抢） |
| GET | `/api/activities/{id}` | 场次详情 |
| GET | `/api/activities/{id}/stat` | 对账视图：redisStock、dbStock、orderCount、reservedUsers、oversell、oversellQty、consistent |
| POST | `/api/seckill` | 下单，body `{activityId,userId,quantity=1}`，可选 header `Idempotency-Key`，返回 `{requestId,status,orderNo,duplicate}` |
| GET | `/api/seckill/result/{requestId}` | 异步结果：PROCESSING / SUCCESS / FAILED / SOLD_OUT / EXPIRED |
| POST | `/api/orders/{orderNo}/pay` | 支付（校验 expire_at，过期先关单再返回 410） |
| POST | `/api/orders/{orderNo}/cancel` | 取消（仅 CREATED） |
| GET | `/api/orders?userId=xxx` | 用户订单列表 |
| GET | `/api/orders/{orderNo}` | 订单详情 |
| GET | `/api/metrics/summary` | 指标：请求结果分布、订单数、补偿数、限流拒绝数、平均/P95/P99 耗时 |

业务错误码：`400` 参数错误、`404` 不存在、`409` 库存不足、`410` 已过期、`429` 限流、`460` 重复请求、`461` 非法状态流转、`500` 系统错误。

> 说明：单场次内一个用户只能有一张票（`uk_user_activity`），因此 `quantity` 目前限制为 1。

---

## 本地启动

### 1. 建库建表

```bash
mysql -uroot -e "CREATE DATABASE IF NOT EXISTS seckill DEFAULT CHARSET utf8mb4;"
mysql -uroot -e "CREATE DATABASE IF NOT EXISTS seckill_test DEFAULT CHARSET utf8mb4;"
mysql -uroot seckill < sql/schema.sql
mysql -uroot seckill < sql/data.sql
mysql -uroot seckill_test < sql/schema.sql   # 测试库也会由 spring.sql.init 自动建表
```

### 2. Redis

默认连接 `127.0.0.1:6379`，正式用 DB 0、测试用 DB 1。
**本机开发实例开了 `requirepass`，默认口令 `123456`（仅本地演示，可用 `REDIS_PASSWORD` 覆盖）；若用无密码实例，把 `REDIS_PASSWORD` 设为空串即可。**

```bash
set REDIS_PASSWORD=123456          # Windows PowerShell: $env:REDIS_PASSWORD="123456"
```

可用环境变量：`REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` / `DB_USERNAME` / `DB_PASSWORD`。

### 3. 启动

```bash
mvn -DskipTests package
java -jar target/seckill-ticket-system.jar
# 或 mvn spring-boot:run
```

健康检查：`http://127.0.0.1:8080/actuator/health`

### 4. 测试

```bash
mvn test
```

集成测试直连真实 MySQL（`seckill_test`）与真实 Redis（DB 1），**不使用 H2、不使用 mock**；每个用例前清表 + 清 Redis + 重新 seed，可重复执行。

| 用例 | 断言要点 |
| --- | --- |
| `SeckillConcurrencyIT` | 100 库存 / 200 用户 / 200 线程：仅 100 单、Redis 库存归零、stat 不超卖 |
| `IdempotencyIT` | 同用户 20 线程、20 个不同 Idempotency-Key：仅 1 单、仅 1 条请求流水 |
| `OrderStateMachineTest` | 合法/非法流转断言；支付过期订单返回 EXPIRED 且状态落为 TIMEOUT_CLOSED |
| `TimeoutCompensationIT` | 关单后 DB/Redis 库存双恢复；重复执行不重复加库存 |

---

## 压测

```bash
node benchmark/benchmark.js \
  --base=http://127.0.0.1:8080 \
  --activity=1 \
  --users=2000 \
  --concurrency=200 \
  --total=20000
```

脚本行为：多并发 worker 随机用户池打 `POST /api/seckill`（每次带不同 `Idempotency-Key`）→ 统计成功/售罄/重复/限流/错误分布、QPS、P50/P95/P99、平均耗时 → 等待异步落库后请求 `/api/activities/{id}/stat` 校验是否超卖 → 打印表格并写入 `benchmark/result-<timestamp>.json`（已在 `.gitignore` 中排除）。

单机小规模验证结果（`--concurrency=50 --total=2000`，库存 200）：

| 指标 | 数值 |
| --- | --- |
| QPS | 663.64 |
| 成功（预扣通过） | 200 |
| 售罄 | 1050 |
| 重复请求 | 750 |
| 错误 / 限流 | 0 / 0 |
| P50 / P95 / P99 | 47.29 / 151.48 / 815.87 ms |
| DB / Redis 库存 | 0 / 0 |
| 有效订单数 | 200 |
| 是否超卖 | false |

## 实测指标

环境：Intel i5-12500H（12 核 16 线程）+ 16G 内存，应用 / MySQL 8.4 / Redis 5 同一台机器，JMH 无、压测客户端为 Node 22 单进程原生 fetch。
方法：先跑 1200 次小流量预热（场次 2），再对场次 1（初始库存 200）发起 200 并发 × 20000 请求（用户池 2000，每个请求带独立 `Idempotency-Key`），结束后用 `/api/activities/1/stat` 对账。

| 口径 | 指标 | 数值 |
| --- | --- | --- |
| 压测客户端 | 总请求 / 耗时 | 20000 / 12.55 s |
| 压测客户端 | **QPS** | **1593** |
| 压测客户端 | P50 / P95 / P99 | 114.3 / 207.2 / 343.7 ms |
| 压测客户端 | 结果分布 | 预扣成功 200、售罄 17736、重复 2064、错误 0 |
| 服务端（Micrometer，含预热共 21200 次） | 平均 / P50 / P95 / P99 | 7.09 / 1.29 / 32.49 / 142.59 ms |
| 数据一致性 | DB 库存 / Redis 库存 / 订单数 | 0 / 0 / 200 |
| 数据一致性 | **是否超卖 / 库存一致** | **false / true** |
| 限流 | 同一用户 1 秒内 60 次请求 | 50 次放行 + 10 次 HTTP 429 |

客户端 P95 明显高于服务端，是因为 Node 单进程 200 并发自身排队（Little 定律：200 并发 / 1593 QPS ≈ 125ms）；服务端 P95 32ms 才反映真实接口耗时。

**一次真实的优化对比**（同一台机器、同一压测参数）：

| 版本 | QPS | P95 | P99 | 说明 |
| --- | --- | --- | --- | --- |
| 优化前 | 889 | 415 ms | 929 ms | 售罄请求也会写 `tb_seckill_request` + Redis 结果缓存，无效流量产生写放大 |
| 优化后 | 1593 | 207 ms | 344 ms | 售罄同步返回、不落库不写缓存；库存 key 预热从每个请求挪到场次缓存回源 |

> 数据可复现：`sql/schema.sql` + `sql/data.sql` 重置库，清空 `seckill:*` 后按上面参数跑 `benchmark/benchmark.js`。

## 目录结构

```
src/main/java/com/seckill
├── common/        Result / ResultCode / BizException / 枚举 / RedisKeys / traceId 过滤器
├── config/        LuaScripts、Redisson 配置
├── domain/entity/ Activity、SeckillOrder、SeckillRequest、StockLog
├── dto/           请求与视图对象
├── mapper/        MyBatis-Plus Mapper（含 CAS 自定义 SQL）
├── service/       场次、秒杀、订单、补偿、订单处理
├── mq/            OrderMessagePublisher 抽象 + Redis Stream 实现与消费者
├── limiter/       @RateLimited + AOP + 滑动窗口 Lua
├── statemachine/  订单状态机（显式流转表 + CAS）
├── job/           超时关单、库存对账、Pending 消息认领、调度器
├── controller/    REST 接口
└── metrics/       Micrometer 指标出口
```

---

## 已知限制

1. **单场次单用户一张票**：受 `uk_user_activity` 约束，`quantity` 固定为 1；支持多张需要扩展订单明细表并把唯一键改为"用户+场次+数量阈值"。
2. **Redis 是强依赖**：预扣、幂等、限流都在 Redis 上，Redis 不可用时接口会快速失败（这是有意为之，避免把压力穿透到 DB），未实现"降级为纯 DB 扣减"的开关。
3. **红包/退款未实现**：`REFUNDED` 只在状态机中保留迁移路径，没有退款金额结算与对账。
4. **单机压测数据**：本机 MySQL/Redis 与应用同机部署，QPS 受限于本机 CPU 与连接池配置，不代表集群水平。
5. **Redis Stream 的 DLQ 仅落库到另一个 Stream**：没有自动消费 DLQ 的补偿程序，靠人工/脚本重放（消息体自带 requestId，可直接重投主 Stream）。
6. **对账修复是"以 DB 为准"**：如果 DB 才是错的（例如误删订单），需要人工介入，任务只负责发现与告警。
