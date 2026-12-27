-- 秒杀交易系统表结构（MySQL 8，utf8mb4）
-- 用法： mysql -uroot seckill < sql/schema.sql
--        mysql -uroot seckill_test < sql/schema.sql

CREATE TABLE IF NOT EXISTS tb_activity
(
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '场次ID',
    name          VARCHAR(128) NOT NULL COMMENT '场次名称',
    price         DECIMAL(10, 2) NOT NULL COMMENT '票价',
    stock         INT          NOT NULL COMMENT '剩余库存',
    initial_stock INT          NOT NULL COMMENT '初始库存',
    start_time    DATETIME     NOT NULL COMMENT '开抢时间',
    end_time      DATETIME     NOT NULL COMMENT '结束时间',
    version       INT          NOT NULL DEFAULT 0 COMMENT '版本号（每次扣减+1）',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='秒杀场次';

CREATE TABLE IF NOT EXISTS tb_seckill_order
(
    id            BIGINT         NOT NULL AUTO_INCREMENT COMMENT '订单ID',
    order_no      VARCHAR(40)    NOT NULL COMMENT '订单号',
    request_id    VARCHAR(40)    NOT NULL COMMENT '秒杀请求ID',
    user_id       BIGINT         NOT NULL COMMENT '用户ID',
    activity_id   BIGINT         NOT NULL COMMENT '场次ID',
    amount        DECIMAL(10, 2) NOT NULL COMMENT '订单金额',
    state         VARCHAR(20)    NOT NULL COMMENT '订单状态',
    state_version INT            NOT NULL DEFAULT 0 COMMENT '状态版本号（CAS）',
    created_at    DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    paid_at       DATETIME       NULL DEFAULT NULL,
    closed_at     DATETIME       NULL DEFAULT NULL,
    expire_at     DATETIME       NOT NULL COMMENT '支付截止时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_no (order_no),
    UNIQUE KEY uk_request (request_id),
    UNIQUE KEY uk_user_activity (user_id, activity_id),
    KEY idx_activity (activity_id),
    KEY idx_state_expire (state, expire_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='秒杀订单';

CREATE TABLE IF NOT EXISTS tb_seckill_request
(
    request_id  VARCHAR(40) NOT NULL COMMENT '请求ID（客户端幂等键或服务端生成）',
    user_id     BIGINT      NOT NULL COMMENT '用户ID',
    activity_id BIGINT      NOT NULL COMMENT '场次ID',
    status      VARCHAR(20) NOT NULL COMMENT 'PROCESSING/SUCCESS/FAILED/SOLD_OUT/EXPIRED',
    order_no    VARCHAR(40) NULL DEFAULT NULL COMMENT '成功后的订单号',
    message     VARCHAR(255) NULL DEFAULT NULL COMMENT '结果说明/失败原因',
    quantity    INT         NOT NULL DEFAULT 1 COMMENT '购买数量',
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (request_id),
    KEY idx_user_activity (user_id, activity_id),
    KEY idx_status (status)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='秒杀请求流水（幂等＋结果查询）';

CREATE TABLE IF NOT EXISTS tb_stock_log
(
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    activity_id BIGINT      NOT NULL COMMENT '场次ID',
    request_id  VARCHAR(40) NOT NULL COMMENT '请求ID',
    user_id     BIGINT      NOT NULL COMMENT '用户ID',
    type        VARCHAR(16) NOT NULL COMMENT 'RESERVE/ROLLBACK/ORDER',
    qty         INT         NOT NULL COMMENT '数量',
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_request_type (request_id, type),
    KEY idx_activity (activity_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='库存流水（补偿幂等依据）';
