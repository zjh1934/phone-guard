#!/usr/bin/env node
/**
 * 本地契约自检（v0.1.17）：不依赖 wrangler / 真实 Cloudflare 账号，
 * 直接把 Worker 的 fetch handler 与客户端验签口径放进同一进程跑四个场景：
 * 正常、验签失败、版本未变、包缺失。
 *
 * 数据来源都是仓库真件：docs/examples/anshou-media-v0.1.16.manifest.json（已签发端点形态）、
 * .zip、app/src/main/assets/anshou_public_key.pem（APK 内置信任根）。
 * 签名头用 Node crypto 的 HmacSHA256 生成，与 ChannelConfig.signature() 同口径：
 *   GET  = Base64(HmacSHA256(完整 URL 字符串, REPORT_SIGN_KEY))
 *   POST = Base64(HmacSHA256(JSON body 原文, REPORT_SIGN_KEY))
 *
 * 借鉴：Node 官方 crypto / node:test 断言口径；hono 的 app.fetch(Request, env) 契约。
 */
import assert from 'node:assert/strict'
import { createHash, createHmac, verify as rsaVerify } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { createApp, HEADER_SIGNATURE, HEADER_SCHEMA, SCHEMA_HOT_UPDATE, SCHEMA_INSTRUCTION, SCHEMA_REPORT } from '../src/index.js'

const ROOT = fileURLToPath(new URL('../../../', import.meta.url))
const BASE = 'https://relay.example.workers.dev'
const KEY = 'contract-test-key'
const pub = readFileSync(ROOT + 'app/src/main/assets/anshou_public_key.pem', 'utf8')
const endpointManifest = JSON.parse(readFileSync(ROOT + 'docs/examples/anshou-media-v0.1.16.manifest.json', 'utf8'))
const zipBytes = Uint8Array.from(readFileSync(ROOT + 'docs/examples/anshou-media-v0.1.16.zip'))

const sha256Hex = (b) => createHash('sha256').update(b).digest('hex')
const sign = (body) => createHmac('sha256', KEY).update(body, 'utf8').digest('base64')

/** 与 HotUpdate.canonical() / scripts/verify_sample_media_pack.py 同一 Canonical JSON 口径 */
function canonical(value) {
  if (value === null || value === undefined) return 'null'
  if (typeof value === 'boolean') return value ? 'true' : 'false'
  if (typeof value === 'number') {
    if (!Number.isInteger(value)) throw new Error('浮点数不接受')
    return String(value)
  }
  if (typeof value === 'string') return '"' + value.replace(/\\/g, '\\\\').replace(/"/g, '\\"') + '"'
  if (Array.isArray(value)) return '[' + value.map(canonical).join(',') + ']'
  if (typeof value === 'object') {
    return '{' + Object.keys(value).sort().map((k) => canonical(k) + ':' + canonical(value[k])).join(',') + '}'
  }
  throw new Error('unsupported type')
}

/** 端侧 HotUpdate.canonical(m) 的固定 9 字段签名串，files 按 name 升序 */
function clientCanonical(m) {
  const signed = {
    schema: m.schema, type: m.type, version: m.version, issuedAt: m.issuedAt,
    ttlHours: m.ttlHours, package_sha256: m.package_sha256,
    files: [...m.files].sort((a, b) => a.name.localeCompare(b.name)),
    payload: m.payload, key_id: m.key_id,
  }
  return canonical(signed)
}

const store = new Map([
  ['manifest:media', JSON.stringify(endpointManifest)],
  ['pack:' + endpointManifest.package_sha256, zipBytes],
])
const env = {
  REPORT_SIGN_KEY: KEY,
  ADMIN_SIGN_KEY: 'contract-test-admin-key',
  PACKS: {
    get: async (key, type) => {
      const v = store.get(key)
      if (v === undefined) return null
      if (type === 'arrayBuffer') return Uint8Array.from(v).buffer
      return typeof v === 'string' ? v : JSON.stringify(v)
    },
    put: async (key, value) => { store.set(key, value) },
  },
}
const app = createApp()

/** 按客户端构造 URL 字符串并签名，不另发明协议 */
async function call(path, { method = 'GET', schema = SCHEMA_HOT_UPDATE, body = null, sig = null } = {}) {
  const url = BASE + path
  const signBody = method === 'POST' ? (body ?? '') : url
  const req = new Request(url, {
    method,
    headers: {
      [HEADER_SIGNATURE]: sig === null ? sign(signBody) : sig,
      [HEADER_SCHEMA]: schema,
      ...(method === 'POST' ? { 'content-type': 'application/json; charset=utf-8' } : {}),
    },
    ...(method === 'POST' ? { body: body ?? '' } : {}),
  })
  return app.fetch(req, env)
}

let checks = 0
function ok(msg) { checks++; console.log('OK  ' + msg) }

async function main() {
  console.log('== 场景 1：正常（manifest → 端侧验签 → 按 sha256 取包 → 回传上报） ==')
  const manifestUrl = '/hotupdate/manifest/media'
  let res = await call(manifestUrl)
  assert.equal(res.status, 200, 'manifest 应 200')
  const manifest = await res.json()
  assert.equal(manifest.schema, 'anshou.media.v1')
  assert.equal(manifest.type, 'media')
  assert.ok(manifest.version > 0)
  ok(`GET {base}${manifestUrl} → 200，schema=${manifest.schema} version=${manifest.version}`)

  // 客户端口径：APK 内置公钥 SHA256withRSA 验签 Canonical JSON（Worker 只分发已签发内容）
  assert.equal(
    rsaVerify('RSA-SHA256', Buffer.from(clientCanonical(manifest), 'utf8'), pub, Buffer.from(manifest.signature, 'base64')),
    true,
  )
  ok('端侧 SHA256withRSA 验签通过（Canonical JSON 与内置公钥同根）')

  const shouldDownload = (remote, active) => remote.version > active
  assert.equal(shouldDownload(manifest, 0), true)
  const packUrl = '/hotupdate/package/' + manifest.package_sha256
  res = await call(packUrl)
  assert.equal(res.status, 200, '包体应 200')
  assert.equal(res.headers.get('content-type'), 'application/zip')
  const zip = new Uint8Array(await res.arrayBuffer())
  assert.equal(sha256Hex(zip), manifest.package_sha256, '包体 sha256 必须与 manifest 一致')
  ok(`GET {base}${packUrl} → 200，zip ${zip.length} 字节，sha256 与 manifest 一致`)

  // /config 契约之二：指令通道骨架
  res = await call('/instructions/latest', { schema: SCHEMA_INSTRUCTION })
  assert.equal(res.status, 200)
  assert.equal((await res.json()).schema, SCHEMA_INSTRUCTION)
  ok('GET {base}/instructions/latest → 200（空态占位，端侧识别跳过）')

  // v0.2.0 管理写入面：PUT /instructions/latest（管理 HMAC 对 URL 签名 + X-Anshou-Admin 标记）
  const packetBody = JSON.stringify({
    version: 2, nonce: 'linlin-test-0001', timestamp: 1798340820349, seq: 7,
    payload: { message: { message_id: 'm-t1', kind: 'words', text: '契约自检留言', sent_at: '2026-12-27 21:30' } },
    signature: 'dGVzdA==',
  })
  const putUrl = BASE + '/instructions/latest'
  const adminSign = (s) => createHmac('sha256', 'contract-test-admin-key').update(s, 'utf8').digest('base64')
  const putReq = (headers) => new Request(putUrl, {
    method: 'PUT',
    headers: { [HEADER_SCHEMA]: SCHEMA_INSTRUCTION, 'content-type': 'application/json; charset=utf-8', ...headers },
    body: packetBody,
  })
  res = await app.fetch(putReq({ [HEADER_SIGNATURE]: sign(packetBody) }), env)
  assert.equal(res.status, 403, '缺管理标记应 403')
  ok('PUT /instructions/latest 缺 X-Anshou-Admin → 403')
  res = await app.fetch(putReq({ [HEADER_SIGNATURE]: sign(packetBody), 'X-Anshou-Admin': '1' }), env)
  assert.equal(res.status, 401, '设备侧密钥签的管理请求应 401')
  ok('PUT /instructions/latest 用设备侧密钥签名 → 401（管理密钥独立，设备只有读权限）')
  res = await app.fetch(putReq({ [HEADER_SIGNATURE]: adminSign(putUrl), 'X-Anshou-Admin': '1' }), env)
  assert.equal(res.status, 200, '管理签名正确应 200')
  assert.equal((await res.json()).seq, 7)
  ok('PUT /instructions/latest 管理签名正确 → 200 并写入 KV')
  res = await call('/instructions/latest', { schema: SCHEMA_INSTRUCTION })
  assert.equal(res.status, 200)
  assert.equal((await res.json()).seq, 7, 'GET 应读回刚写入的指令包')
  ok('GET /instructions/latest → 读回 seq=7 的已签发指令包')

  // /report 契约：POST 签名体是 JSON body 原文，schema 头 anshou.report.v1
  const reportBody = JSON.stringify({ schema: SCHEMA_REPORT, installed_count: 3 })
  res = await call('/', { method: 'POST', schema: SCHEMA_REPORT, body: reportBody })
  assert.equal(res.status, 200)
  const receipt = await res.json()
  assert.equal(receipt.ok, true)
  assert.equal(receipt.sha256, sha256Hex(Buffer.from(reportBody)))
  assert.ok([...store.keys()].some((k) => k.startsWith('report:')), '回传应落到 KV 归档键')
  ok('POST {base}（/report 契约）→ 200，HMAC(body) 通过并写边缘归档')

  console.log('== 场景 2：验签失败（通道 HMAC 头错 / manifest 签名坏） ==')
  res = await call(manifestUrl, { sig: 'aW52YWxpZA==' })
  assert.equal(res.status, 401, 'HMAC 头错误应 401')
  ok('GET manifest 带错误 X-Anshou-Signature → 401，不降级为不验签通过')

  res = await call('/', { method: 'POST', schema: SCHEMA_REPORT, body: reportBody, sig: 'aW52YWxpZA==' })
  assert.equal(res.status, 401)
  ok('POST /report 带错误 HMAC 头 → 401')

  const bad = { ...manifest, signature: Buffer.from(manifest.signature, 'base64').map((b, i) => (i === 0 ? b ^ 1 : b)).toString('base64') }
  assert.equal(
    rsaVerify('RSA-SHA256', Buffer.from(clientCanonical(bad), 'utf8'), pub, Buffer.from(bad.signature, 'base64')),
    false,
  )
  store.set('manifest:media', JSON.stringify(bad))
  res = await call(manifestUrl)
  assert.equal(res.status, 200, 'Worker 只分发，验签责任在端侧')
  assert.equal(shouldDownload(await res.clone().json(), 0), true)
  // 端侧验签拒收即不发任何包体请求：契约自检不发 package GET，直接断言判定结果
  assert.equal(
    rsaVerify('RSA-SHA256', Buffer.from(clientCanonical(await res.json()), 'utf8'), pub, Buffer.from(bad.signature, 'base64')),
    false,
  )
  store.set('manifest:media', JSON.stringify(endpointManifest))
  ok('manifest 签名坏：端侧 SHA256withRSA 拒收、不发 package 请求，Worker 不擅自放行')

  console.log('== 场景 3：版本未变（version <= activeVersion，Omaha Update Check 跳过） ==')
  const remoteVersion = endpointManifest.version
  assert.equal(shouldDownload({ version: remoteVersion }, remoteVersion), false)
  assert.equal(shouldDownload({ version: remoteVersion }, remoteVersion + 1), false)
  // 不发起 package GET：此处只做 Update Check 判定，本地版本不变
  res = await call(manifestUrl)
  assert.equal(res.status, 200)
  ok(`activeVersion=${remoteVersion} 等于 manifest version=${remoteVersion} → 跳过包体下载、本地版本不变（不写错误日志，5220397 口径）`)

  console.log('== 场景 4：包缺失 / 非法摘要 ==')
  const missing = '0'.repeat(64)
  res = await call('/hotupdate/package/' + missing)
  assert.equal(res.status, 404)
  assert.equal((await res.json()).ok, false)
  ok(`GET {base}/hotupdate/package/${missing} → 404，包缺失不返回 zip`)

  res = await call('/hotupdate/package/not-a-sha256')
  assert.equal(res.status, 400)
  ok('非法 sha256 路径 → 400，不查 KV')

  res = await call(manifestUrl, { schema: 'wrong.schema.v9' })
  assert.equal(res.status, 400)
  ok('X-Anshou-Schema 不符 → 400')

  console.log(`\n契约自检通过：${checks} 项断言，四场景（正常 / 验签失败 / 版本未变 / 包缺失）全绿`)
}

main().catch((e) => { console.error('FAIL 契约自检：', e); process.exit(1) })
