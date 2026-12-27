#!/usr/bin/env node
/**
 * 秒杀接口压测脚本（Node 原生 fetch，无第三方依赖）
 *
 * 用法：
 *   node benchmark/benchmark.js --base=http://127.0.0.1:8080 --activity=1 --users=2000 --concurrency=200 --total=20000
 *
 * 产出：
 *   - 控制台表格：成功/售罄/重复/限流/错误分布，QPS，P50/P95/P99，平均耗时
 *   - 结束时请求 /api/activities/{id}/stat 校验是否超卖
 *   - benchmark/result-<timestamp>.json（已加入 .gitignore）
 */

const fs = require('node:fs');
const path = require('node:path');

function parseArgs(argv) {
  const args = {};
  for (const item of argv.slice(2)) {
    if (!item.startsWith('--')) continue;
    const idx = item.indexOf('=');
    if (idx === -1) {
      args[item.slice(2)] = true;
    } else {
      args[item.slice(2, idx)] = item.slice(idx + 1);
    }
  }
  return args;
}

const args = parseArgs(process.argv);
const BASE = (args.base || 'http://127.0.0.1:8080').replace(/\/$/, '');
const ACTIVITY = Number(args.activity || 1);
const USERS = Number(args.users || 2000);
const CONCURRENCY = Number(args.concurrency || 200);
const TOTAL = Number(args.total || 20000);
const TIMEOUT_MS = Number(args.timeout || 10000);
const SETTLE_MS = Number(args.settle || 2000);

const buckets = {
  accepted: 0,
  soldOut: 0,
  duplicate: 0,
  rateLimited: 0,
  error: 0,
};
const errors = [];
const latencies = [];

async function one(seq) {
  const userId = 1 + Math.floor(Math.random() * USERS);
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  const startedAt = performance.now();
  try {
    const res = await fetch(`${BASE}/api/seckill`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Idempotency-Key': `bench-${seq}-${Math.random().toString(36).slice(2, 10)}`,
      },
      body: JSON.stringify({ activityId: ACTIVITY, userId, quantity: 1 }),
      signal: controller.signal,
    });
    const text = await res.text();
    const cost = performance.now() - startedAt;
    latencies.push(cost);

    let body = null;
    try {
      body = JSON.parse(text);
    } catch {
      /* 非 JSON 响应按错误统计 */
    }
    if (res.status === 429 || (body && body.code === 429)) {
      buckets.rateLimited += 1;
      return;
    }
    if (!body) {
      buckets.error += 1;
      recordError(`HTTP ${res.status} 非 JSON 响应: ${text.slice(0, 120)}`);
      return;
    }
    if (body.code === 0) {
      const data = body.data || {};
      if (data.duplicate) buckets.duplicate += 1;
      else if (data.status === 'PROCESSING' || data.status === 'SUCCESS') buckets.accepted += 1;
      else if (data.status === 'SOLD_OUT') buckets.soldOut += 1;
      else buckets.error += 1;
      return;
    }
    if (body.code === 409) {
      buckets.soldOut += 1;
      return;
    }
    if (body.code === 410) {
      buckets.soldOut += 1;
      return;
    }
    buckets.error += 1;
    recordError(`HTTP ${res.status} code=${body.code} message=${body.message}`);
  } catch (e) {
    latencies.push(performance.now() - startedAt);
    buckets.error += 1;
    recordError(`${e.name}: ${e.message}`);
  } finally {
    clearTimeout(timer);
  }
}

function recordError(message) {
  if (errors.length < 10) errors.push(message);
}

function percentile(sorted, p) {
  if (sorted.length === 0) return 0;
  const idx = Math.min(sorted.length - 1, Math.max(0, Math.ceil((p / 100) * sorted.length) - 1));
  return sorted[idx];
}

function fmt(v) {
  return Number.isInteger(v) ? String(v) : v.toFixed(2);
}

async function fetchStat() {
  try {
    const res = await fetch(`${BASE}/api/activities/${ACTIVITY}/stat`);
    const body = await res.json();
    return body.data;
  } catch (e) {
    return { error: e.message };
  }
}

async function main() {
  console.log(`压测目标: ${BASE}  场次: ${ACTIVITY}  用户池: ${USERS}  并发: ${CONCURRENCY}  总请求: ${TOTAL}`);

  let cursor = 0;
  const beganAt = performance.now();
  const workers = Array.from({ length: CONCURRENCY }, async () => {
    while (true) {
      const seq = cursor;
      cursor += 1;
      if (seq >= TOTAL) return;
      await one(seq);
    }
  });
  await Promise.all(workers);
  const elapsedMs = performance.now() - beganAt;

  latencies.sort((a, b) => a - b);
  const sum = latencies.reduce((acc, v) => acc + v, 0);
  const qps = (TOTAL / elapsedMs) * 1000;

  const summary = {
    timestamp: new Date().toISOString(),
    config: { base: BASE, activity: ACTIVITY, users: USERS, concurrency: CONCURRENCY, total: TOTAL },
    elapsedMs: Number(elapsedMs.toFixed(2)),
    qps: Number(qps.toFixed(2)),
    total: TOTAL,
    distribution: { ...buckets },
    latencyMs: {
      avg: Number((sum / Math.max(1, latencies.length)).toFixed(2)),
      p50: Number(percentile(latencies, 50).toFixed(2)),
      p95: Number(percentile(latencies, 95).toFixed(2)),
      p99: Number(percentile(latencies, 99).toFixed(2)),
      max: Number((latencies[latencies.length - 1] || 0).toFixed(2)),
    },
    sampleErrors: errors,
  };

  // 异步下单需要一点时间落库，读 stat 前先等一小会儿，避免把中间态误判成不一致
  if (SETTLE_MS > 0) {
    await new Promise((resolve) => setTimeout(resolve, SETTLE_MS));
  }
  const stat = await fetchStat();
  summary.stat = stat;
  summary.oversell = stat && typeof stat.oversell === 'boolean' ? stat.oversell : null;

  printTable(summary);

  const outDir = path.join(__dirname);
  const outFile = path.join(outDir, `result-${Date.now()}.json`);
  fs.writeFileSync(outFile, JSON.stringify(summary, null, 2), 'utf8');
  console.log(`\n结果已写入: ${outFile}`);
}

function printTable(s) {
  const rows = [
    { 指标: '总请求', 数值: fmt(s.total) },
    { 指标: '耗时(ms)', 数值: fmt(s.elapsedMs) },
    { 指标: 'QPS', 数值: fmt(s.qps) },
    { 指标: '成功(预扣通过)', 数值: fmt(s.distribution.accepted) },
    { 指标: '售罄', 数值: fmt(s.distribution.soldOut) },
    { 指标: '重复请求', 数值: fmt(s.distribution.duplicate) },
    { 指标: '限流拒绝', 数值: fmt(s.distribution.rateLimited) },
    { 指标: '错误', 数值: fmt(s.distribution.error) },
    { 指标: '平均耗时(ms)', 数值: fmt(s.latencyMs.avg) },
    { 指标: 'P50(ms)', 数值: fmt(s.latencyMs.p50) },
    { 指标: 'P95(ms)', 数值: fmt(s.latencyMs.p95) },
    { 指标: 'P99(ms)', 数值: fmt(s.latencyMs.p99) },
    { 指标: 'DB库存', 数值: s.stat ? fmt(s.stat.dbStock) : 'N/A' },
    { 指标: 'Redis库存', 数值: s.stat && s.stat.redisStock !== null ? fmt(s.stat.redisStock) : 'N/A' },
    { 指标: '有效订单数', 数值: s.stat ? fmt(s.stat.orderCount) : 'N/A' },
    { 指标: '占位用户数', 数值: s.stat ? fmt(s.stat.reservedUsers) : 'N/A' },
    { 指标: '是否超卖', 数值: s.oversell === null ? 'N/A' : String(s.oversell) },
    { 指标: '库存一致性', 数值: s.stat && s.stat.consistent !== undefined ? String(s.stat.consistent) : 'N/A' },
  ];
  console.table(rows);
  if (s.sampleErrors.length > 0) {
    console.log('错误样例:');
    s.sampleErrors.forEach((e) => console.log(`  - ${e}`));
  }
  if (s.oversell === true) {
    console.error('!!! 检测到超卖，请检查库存扣减与补偿链路 !!!');
  }
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});
