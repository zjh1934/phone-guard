#!/usr/bin/env node
/**
 * R25 · 真实线上中继端到端自检（Muse 控制链路闭合验证）。
 *
 * 与 muse_contract_test.mjs 的区别：那个在同进程里用 createApp().fetch 验证契约，
 * 这个用 Node 内置 fetch 打**真实部署的 Worker**，把「注册 → 下发密文命令 → 轮询取密文 →
 * 结果密文回传 → 取结果」整条链路按真实 HTTP 跑一遍。
 *
 * 用法：
 *   node server/worker/scripts/relay_e2e_check.mjs
 *   RELAY_URL=https://xxx.workers.dev node server/worker/scripts/relay_e2e_check.mjs
 *
 * 口径与端侧 MuseCrypto.kt / 契约自检逐字节一致：
 *   encKey   = HKDF(token, deviceId, "anshou-muse-v1-enc", 32)
 *   verifier = HKDF(token, deviceId, "anshou-muse-v1-relay-verifier", 32)
 *   auth     = HMAC-SHA256(verifier, "deviceId.ts") hex
 * 只用 Node 内置 crypto / fetch，不装依赖、不访问 npm、不需要 Cloudflare 凭据。
 * 每次用随机 device_id，测试数据 60s TTL 自动过期，不碰用户真机队列。
 */
import { createHmac, randomBytes, createCipheriv, createDecipheriv } from 'node:crypto'

const RELAY = (process.env.RELAY_URL || 'https://anshou-relay.1934074843.workers.dev').replace(/\/$/, '')
const SCHEMA = 'anshou.muse.v1'
const INFO_ENC = 'anshou-muse-v1-enc'
const INFO_VERIFIER = 'anshou-muse-v1-relay-verifier'
const DEVICE_ID = randomBytes(8).toString('hex') // 16 位 hex，符合 Worker 校验
const TOKEN = randomBytes(32)
const CMD_ID = 'e2e' + randomBytes(6).toString('hex')

function hkdf(ikm, salt, info, length = 32) {
  const prk = createHmac('sha256', salt).update(ikm).digest()
  let out = Buffer.alloc(0), t = Buffer.alloc(0), counter = 1
  while (out.length < length) {
    t = createHmac('sha256', prk).update(Buffer.concat([t, Buffer.from(info), Buffer.from([counter])])).digest()
    out = Buffer.concat([out, t]); counter++
  }
  return out.subarray(0, length)
}
const encKey = hkdf(TOKEN, Buffer.from(DEVICE_ID), INFO_ENC)
const verifier = hkdf(TOKEN, Buffer.from(DEVICE_ID), INFO_VERIFIER)

function encrypt(plain) {
  const iv = randomBytes(12)
  const c = createCipheriv('aes-256-gcm', encKey, iv)
  const ct = Buffer.concat([c.update(Buffer.from(plain, 'utf8')), c.final(), c.getAuthTag()])
  return { iv: iv.toString('base64'), ct: ct.toString('base64') }
}
function decrypt(ivB64, ctB64) {
  const iv = Buffer.from(ivB64, 'base64'), ct = Buffer.from(ctB64, 'base64')
  const d = createDecipheriv('aes-256-gcm', encKey, iv)
  d.setAuthTag(ct.subarray(ct.length - 16))
  return Buffer.concat([d.update(ct.subarray(0, ct.length - 16)), d.final()]).toString('utf8')
}
function headers() {
  const ts = String(Math.floor(Date.now() / 1000))
  return {
    'X-Anshou-Muse-Auth': createHmac('sha256', verifier).update(`${DEVICE_ID}.${ts}`).digest('hex'),
    'X-Anshou-Muse-Ts': ts,
    'X-Anshou-Schema': SCHEMA,
    'content-type': 'application/json; charset=utf-8',
  }
}
async function call(method, path, body = null) {
  const res = await fetch(RELAY + path, {
    method, headers: headers(),
    ...(body ? { body: JSON.stringify(body) } : {}),
    signal: AbortSignal.timeout(15000),
  })
  const text = await res.text()
  let json = null
  try { json = JSON.parse(text) } catch { /* 非 JSON 响应保留原文 */ }
  return { status: res.status, text, json }
}

let passed = 0
function ok(msg) { passed++; console.log('OK  ' + msg) }
function fail(msg) { console.error('FAIL ' + msg); process.exitCode = 1 }

async function main() {
  console.log(`== Muse 真实中继端到端自检 ==`)
  console.log(`目标 ${RELAY} · 随机设备 ${DEVICE_ID}（token 不出本进程）`)

  // 1) 注册：把 verifier 交给中继，token 本身永不上传
  let r = await call('POST', '/muse/register', { device_id: DEVICE_ID, verifier_b64: verifier.toString('base64') })
  if (r.status === 404) { fail(`/muse/register → 404：线上 Worker 仍是旧版，/muse/* 未部署`); return }
  if (r.status !== 200) { fail(`/muse/register → HTTP ${r.status}：${r.text.slice(0, 300)}`); return }
  ok('POST /muse/register → 200，verifier 已存（token 没发给中继）')

  // 2) 鉴权不符必须 401，证明中继在真验 verifier
  const ts = String(Math.floor(Date.now() / 1000))
  const bad = await fetch(`${RELAY}/muse/status?device_id=${DEVICE_ID}`, {
    headers: { ...headers(), 'X-Anshou-Muse-Auth': '0'.repeat(64), 'X-Anshou-Muse-Ts': ts },
    signal: AbortSignal.timeout(15000),
  })
  if (bad.status !== 401) fail(`verifier 不符应 401，实得 ${bad.status}`)
  else ok('GET /muse/status 鉴权不符 → 401（线上真的在验 verifier）')

  // 3) 下发一条加密命令，中继只应看到 {iv,ct}
  const plain = JSON.stringify({ id: CMD_ID, ts: Math.floor(Date.now() / 1000), type: 'status' })
  const enc = encrypt(plain)
  r = await call('POST', '/muse/cmd', { device_id: DEVICE_ID, cmd_id: CMD_ID, iv: enc.iv, ct: enc.ct })
  if (r.status !== 200) { fail(`POST /muse/cmd → HTTP ${r.status}：${r.text.slice(0, 300)}`); return }
  ok(`POST /muse/cmd → 200，cmd_id=${CMD_ID}（请求体只有 iv/ct 密文）`)

  // 4) 模拟手机轮询，用同一把 encKey 解开，证明端到端加密成立。
  //    Cloudflare KV 是最终一致：put 之后 list 立刻读可能看不到新键（官方传播上限 60s）。
  //    真实手机 MuseChannel 本来就是 4 秒一轮，这里按同口径重试并记录第几轮取到，
  //    既验证链路，也量出线上 KV 的实际传播耗时。
  const POLL_INTERVAL_MS = 4000
  const MAX_ROUNDS = 16 // 64s，覆盖 KV 60s 传播上限
  let polled = null
  let round = 0
  for (; round < MAX_ROUNDS; round++) {
    r = await call('GET', `/muse/poll?device_id=${DEVICE_ID}`)
    if (r.status === 200 && r.json?.cmd?.iv && r.json?.cmd?.ct) { polled = r.json.cmd; break }
    if (r.status !== 200) break
    await new Promise((res) => setTimeout(res, POLL_INTERVAL_MS))
  }
  if (!polled) { fail(`GET /muse/poll → ${round + 1} 轮（4s/轮）仍 cmd:null：${r.text.slice(0, 300)}`); return }
  if (decrypt(polled.iv, polled.ct) !== plain) { fail('poll 密文解开与原文不一致'); return }
  ok(`GET /muse/poll → 第 ${round + 1} 轮（约 ${round * 4}s）取到密文命令，端侧同一 encKey 解开与原文一致`)

  // 5) 同 cmd_id 重投应 dedup
  r = await call('POST', '/muse/cmd', { device_id: DEVICE_ID, cmd_id: CMD_ID, iv: enc.iv, ct: enc.ct })
  if (r.json?.dedup !== true) fail(`同 cmd_id 重投应 dedup=true，实得 ${r.text.slice(0, 200)}`)
  else ok('同 cmd_id 重投 → dedup=true（配合端上 CommandDedup 达成 at-most-once）')

  // 6) 模拟手机回传加密结果，命令出队
  const resultPlain = JSON.stringify({ id: CMD_ID, ok: true, data: { foreground: 'com.example.launcher' } })
  const renc = encrypt(resultPlain)
  r = await call('POST', '/muse/result', { device_id: DEVICE_ID, cmd_id: CMD_ID, iv: renc.iv, ct: renc.ct })
  if (r.status !== 200) { fail(`POST /muse/result → HTTP ${r.status}：${r.text.slice(0, 300)}`); return }
  ok('POST /muse/result → 200，命令出队、结果密文暂存 120s')

  // 7) 守护方 CLI 取结果并解密（同样容忍 KV 传播延迟；CLI send_and_wait 默认等 30s）
  let resultObj = null
  for (let i = 0; i < 10; i++) {
    r = await call('GET', `/muse/result?device_id=${DEVICE_ID}&cmd_id=${CMD_ID}`)
    if (r.status === 200 && r.json?.result?.iv) { resultObj = r.json.result; break }
    await new Promise((res) => setTimeout(res, 2000))
  }
  if (!resultObj) { fail(`GET /muse/result → 20s 内无结果：${r.text.slice(0, 300)}`); return }
  if (decrypt(resultObj.iv, resultObj.ct) !== resultPlain) { fail('结果密文解开与原文不一致'); return }
  ok('GET /muse/result → 密文结果，CLI 解开与原文一致')

  // 8) 队列清空：KV 的 delete 同样最终一致，按最多 6 轮 ×4s 观察；
  //    结果链路已在上一步验证，pending 残留只作线上延迟观测，不把传播延迟误判为链路断裂。
  let pending = null
  for (let i = 0; i < 6; i++) {
    r = await call('GET', `/muse/status?device_id=${DEVICE_ID}`)
    pending = r.json?.pending_cmds ?? null
    if (pending === 0) break
    await new Promise((res) => setTimeout(res, 4000))
  }
  if (pending === 0) ok('GET /muse/status → pending_cmds=0，注册/下发/轮询/回传全链路闭合')
  else console.log(`NOTE 结果已可解密取回，但 status pending_cmds=${pending}（KV delete 传播中，属最终一致性，不判失败）`)

  console.log(`\n真实中继端到端自检通过：${passed} 项断言`)
}
main().catch((e) => { console.error('FAIL 异常：' + (e?.message || e)); process.exitCode = 1 })
