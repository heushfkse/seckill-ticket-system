-- 初始化演示数据：2 个场次，时间窗口覆盖当前时间
-- 用法： mysql -uroot seckill < sql/data.sql
USE seckill;

DELETE FROM tb_stock_log WHERE activity_id IN (1, 2);
DELETE FROM tb_seckill_order WHERE activity_id IN (1, 2);
DELETE FROM tb_seckill_request WHERE activity_id IN (1, 2);
DELETE FROM tb_activity WHERE id IN (1, 2);

INSERT INTO tb_activity (id, name, price, stock, initial_stock, start_time, end_time, version)
VALUES (1, '周杰伦「嘉年华」巡回演唱会-上海站', 680.00, 200, 200,
        DATE_SUB(NOW(), INTERVAL 1 DAY), DATE_ADD(NOW(), INTERVAL 7 DAY), 0),
       (2, '国家大剧院新年音乐会 VIP 票', 1280.00, 50, 50,
        DATE_SUB(NOW(), INTERVAL 1 HOUR), DATE_ADD(NOW(), INTERVAL 3 DAY), 0);
