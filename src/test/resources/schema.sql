-- 测试库表结构（每次测试启动时由 spring.sql.init 执行，幂等）
CREATE TABLE IF NOT EXISTS tb_activity
(
    id            BIGINT         NOT NULL AUTO_INCREMENT,
    name          VARCHAR(128)   NOT NULL,
    price         DECIMAL(10, 2) NOT NULL,
    stock         INT            NOT NULL,
    initial_stock INT            NOT NULL,
    start_time    DATETIME       NOT NULL,
    end_time      DATETIME       NOT NULL,
    version       INT            NOT NULL DEFAULT 0,
    created_at    DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS tb_seckill_order
(
    id            BIGINT         NOT NULL AUTO_INCREMENT,
    order_no      VARCHAR(40)    NOT NULL,
    request_id    VARCHAR(40)    NOT NULL,
    user_id       BIGINT         NOT NULL,
    activity_id   BIGINT         NOT NULL,
    amount        DECIMAL(10, 2) NOT NULL,
    state         VARCHAR(20)    NOT NULL,
    state_version INT            NOT NULL DEFAULT 0,
    created_at    DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    paid_at       DATETIME       NULL DEFAULT NULL,
    closed_at     DATETIME       NULL DEFAULT NULL,
    expire_at     DATETIME       NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_no (order_no),
    UNIQUE KEY uk_request (request_id),
    UNIQUE KEY uk_user_activity (user_id, activity_id),
    KEY idx_activity (activity_id),
    KEY idx_state_expire (state, expire_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS tb_seckill_request
(
    request_id  VARCHAR(40)  NOT NULL,
    user_id     BIGINT       NOT NULL,
    activity_id BIGINT       NOT NULL,
    status      VARCHAR(20)  NOT NULL,
    order_no    VARCHAR(40)  NULL DEFAULT NULL,
    message     VARCHAR(255) NULL DEFAULT NULL,
    quantity    INT          NOT NULL DEFAULT 1,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (request_id),
    KEY idx_user_activity (user_id, activity_id),
    KEY idx_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS tb_stock_log
(
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    activity_id BIGINT      NOT NULL,
    request_id  VARCHAR(40) NOT NULL,
    user_id     BIGINT      NOT NULL,
    type        VARCHAR(16) NOT NULL,
    qty         INT         NOT NULL,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_request_type (request_id, type),
    KEY idx_activity (activity_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;
