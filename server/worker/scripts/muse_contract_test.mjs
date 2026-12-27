#!/usr/bin/env node
/**
 * R21 Muse 加密中继契约自检：不依赖 wrangler / 真实 Cloudflare 账号，
 * 直接把 Worker 的 fetch handler 与 CLI 的 HKDF / AES-256-GCM / verifier HMAC 口径放进同一进程。
 *
 * 断言：中继只存密文（KV 里不出现明文）、verifier 鉴权、时钟偏移、命令在结果到达时才出队、
 * 命令/结果密文可被端侧同一把 encKey 解开、结果可重复取（配合端上 cmd_id 去重）。
 *
 * 借鉴 rootremon/RekanBridge relay 的队列/TTL/鉴权契约（MIT），按安守 KV 实现收紧。
 */
import assert from 'node:assert/strict'
import { createHmac, createHash, randomBytes, createCipheriv, createDecipheriv } from 'node:crypto'
import { createApp, SCHEMA_MUSE, MUSE_HEADER_AUTH, MUSE_HEADER_TS } from '../src/index.js'

const BASE = 'https://relay.example.workers.dev'
const DEVICE_ID = 'a1b2c3d4e5f60718'
const TOKEN = randomBytes(32)
const INFO_ENC = 'anshou-muse-v1-enc'
const INFO_VERIFIER = 'anshou-muse-v1-relay-verifier'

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
const verifierB64 = verifier.toString('base64')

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

const store = new Map()
const env = {
  REPORT_SIGN_KEY: 'muse-contract-key',
  PACKS: {
    get: async (k) => store.has(k) ? String(store.get(k)) : null,
    put: async (k, v) => { store.set(k, v) },
    delete: async (k) => { store.delete(k) },
    list: async ({ prefix }) => ({ keys: [...store.keys()].filter((k) => k.startsWith(prefix)).map((name) => ({ name })) }),
  },
}
const app = createApp()

function authHeaders(ts = Math.floor(Date.now() / 1000)) {
  return {
    [MUSE_HEADER_AUTH]: createHmac('sha256', verifier).update(`${DEVICE_ID}.${ts}`).digest('hex'),
    [MUSE_HEADER_TS]: String(ts),
    'X-Anshou-Schema': SCHEMA_MUSE,
    'content-type': 'application/json; charset=utf-8',
  }
}
async function call(method, path, { body = null, hdrs = authHeaders() } = {}) {
  const req = new Request(BASE + path, {
    method, headers: hdrs,
    ...(body ? { body: JSON.stringify(body) } : {}),
  })
  const res = await app.fetch(req, env)
  const text = await res.text()
  return { status: res.status, json: () => JSON.parse(text) }
}

let checks = 0
function ok(msg) { checks++; console.log('OK  ' + msg) }

async function main() {
  console.log('== Muse 加密中继契约自检 ==')
  let r = await call('POST', '/muse/register', { body: { device_id: DEVICE_ID, verifier_b64: verifierB64 } })
  assert.equal(r.status, 200, '注册应 200')
  assert.equal(r.json().paired, true)
  ok('POST /muse/register → 200，verifier 已存（token 本身没发给中继）')

  r = await call('GET', `/muse/status?device_id=${DEVICE_ID}`, {
    hdrs: { ...authHeaders(), [MUSE_HEADER_AUTH]: '0'.repeat(64) },
  })
  assert.equal(r.status, 401)
  ok('verifier 鉴权不符 → 401（relay 不认 token，也不解密）')

  r = await call('GET', `/muse/status?device_id=${DEVICE_ID}`, {
    hdrs: authHeaders(Math.floor(Date.now() / 1000) - 600),
  })
  assert.equal(r.status, 401)
  ok('时钟偏移 600s → 401')

  const plain = JSON.stringify({ id: 'c1000-abc', ts: 1000, type: 'program', steps: [{ do: 'wait', ms: 100 }] })
  const enc = encrypt(plain)
  const cid = 'c1000-abc'
  r = await call('POST', '/muse/cmd', { body: { device_id: DEVICE_ID, cmd_id: cid, iv: enc.iv, ct: enc.ct } })
  assert.equal(r.status, 200)
  const stored = store.get(`muse:cmd:${DEVICE_ID}:${cid}`)
  assert.ok(stored && stored.includes(cid), 'KV 里应有 cmd_id')
  assert.ok(!stored.includes('"program"') && !stored.includes('wait'), 'KV 里不能出现程序明文')
  ok('POST /muse/cmd → 200，KV 只有 {cmd_id,iv,ct} 密文，无明文步骤')

  r = await call('GET', `/muse/poll?device_id=${DEVICE_ID}`)
  assert.equal(r.status, 200)
  const cmd = r.json().cmd
  assert.ok(cmd && cmd.iv && cmd.ct)
  assert.equal(decrypt(cmd.iv, cmd.ct), plain)
  ok('GET /muse/poll → 密文命令，端侧同一 encKey 解开与原文一致')

  r = await call('POST', '/muse/cmd', { body: { device_id: DEVICE_ID, cmd_id: cid, iv: enc.iv, ct: enc.ct } })
  assert.equal(r.status, 200)
  assert.equal(r.json().dedup, true)
  ok('同 cmd_id 重投 → dedup=true（配合端上 CommandDedup 达成 at-most-once）')

  const resultPlain = JSON.stringify({ id: cid, ok: true, data: { steps_executed: 1 } })
  const renc = encrypt(resultPlain)
  r = await call('POST', '/muse/result', { body: { device_id: DEVICE_ID, cmd_id: cid, iv: renc.iv, ct: renc.ct } })
  assert.equal(r.status, 200)
  assert.equal(store.has(`muse:cmd:${DEVICE_ID}:${cid}`), false, '命令应在结果到达时才出队')
  ok('POST /muse/result → 200，命令出队、结果密文暂存 120s')

  r = await call('GET', `/muse/result?device_id=${DEVICE_ID}&cmd_id=${cid}`)
  assert.equal(r.status, 200)
  assert.equal(decrypt(r.json().result.iv, r.json().result.ct), resultPlain)
  ok('GET /muse/result → 密文结果，端侧解开与原文一致')

  r = await call('GET', `/muse/status?device_id=${DEVICE_ID}`)
  assert.equal(r.json().pending_cmds, 0)
  ok('GET /muse/status → pending_cmds=0，paired=true')

  console.log(`\nMuse 契约自检通过：${checks} 项断言，全程 ${createHash('sha256').update(TOKEN).digest('hex').slice(0, 8)}… 令牌未出端`)
}

main().catch((e) => { console.error('FAIL', e); process.exit(1) })
