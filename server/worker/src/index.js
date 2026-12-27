/**
 * 安守 Cloudflare Worker 实时指令中继（v0.1.17）。
 *
 * 契约来源（先读 docs 与客户端代码，不另发明协议）：
 * - 客户端 ChannelConfig.kt：端点拼接、X-Anshou-Signature / X-Anshou-Schema 头、
 *   HmacSHA256(签名体, upload_sign_key) 的 Base64 口径；GET 签名体为完整 URL 字符串，
 *   POST /report 签名体为 JSON body 原文。
 * - docs/HOT_UPDATE.md：{base}/hotupdate/manifest/{type} 与 {base}/hotupdate/package/{sha256}
 *   的 Omaha 三段式会话、manifest 信封、package_sha256 寻址、版本单调防回滚。
 * - docs/COMMAND_PACKET.md：指令包 SHA256withRSA 信任根（验签在端侧，Worker 只分发已签发内容）。
 * - docs/SERVER_DEPLOY.md：/config、/pack、/report 三类契约到真实端点的映射表与环境变量名。
 *
 * 借鉴成熟开源（不手搓协议、签名算法与网络层）：
 * - cloudflare/workers-examples（MIT）与 wrangler 官方 templates 的 ES module Worker 入口：
 *   `export default { async fetch(request, env, ctx) { ... } }`；本文件 createApp() 返回同样形态，
 *   契约自检可直接 app.fetch(Request, env) 调用，无需额外运行时框架。
 * - Cloudflare 官方 Web Crypto（HMAC / SHA-256）、KV namespace 绑定与 wrangler secret 文档口径。
 * - Chromium Omaha protocol_3.1 的 Update Check → Download → Ping-back 三段式（见 HotUpdate.kt）。
 * 采用官方模块 Worker 范式而非第三方路由框架，是为了让契约自检、CI 与边缘运行同一份代码，
 * 且不依赖 npm registry（本地契约自检只需 Node 内置模块与仓库真件）。
 */
export const HEADER_SIGNATURE = 'X-Anshou-Signature'
export const HEADER_SCHEMA = 'X-Anshou-Schema'
export const SCHEMA_HOT_UPDATE = 'anshou.hotupdate.v1'
export const SCHEMA_INSTRUCTION = 'anshou.instruction.v1'
export const SCHEMA_REPORT = 'anshou.report.v1'
export const SCHEMA_MUSE = 'anshou.muse.v1'
export const MUSE_HEADER_AUTH = 'X-Anshou-Muse-Auth'
export const MUSE_HEADER_TS = 'X-Anshou-Muse-Ts'
export const PACK_TYPES = ['rules', 'media', 'dialogue']
export const KEY_ID = 'anshou-root-02'

/** R21：命令 60s / 结果 120s 过期，队列上限 20，与 RekanBridge 的 relay TTL 口径一致 */
const MUSE_CMD_TTL = 60
const MUSE_RESULT_TTL = 120
const MUSE_QUEUE_MAX = 20

const textEncoder = new TextEncoder()

/** Base64(HmacSHA256(签名体, REPORT_SIGN_KEY))，与 ChannelConfig.signature() 完全同口径（Web Crypto） */
async function hmacBase64(secret, body) {
  const key = await crypto.subtle.importKey(
    'raw', textEncoder.encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign'],
  )
  const sig = new Uint8Array(await crypto.subtle.sign('HMAC', key, textEncoder.encode(body)))
  let binary = ''
  for (const b of sig) binary += String.fromCharCode(b)
  return btoa(binary)
}

/** 常量时间比较，避免签名头逐字节早退 */
function constantTimeEqual(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || a.length !== b.length) return false
  let diff = 0
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i)
  return diff === 0
}

function json(body, status = 200, headers = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', ...headers },
  })
}

/** 期望的 X-Anshou-Schema：按客户端实际发出的头逐一对应 */
function expectedSchema(pathname, method) {
  if (pathname.startsWith('/muse/')) return SCHEMA_MUSE
  if (pathname.startsWith('/hotupdate/')) return SCHEMA_HOT_UPDATE
  if (pathname === '/instructions/latest') return SCHEMA_INSTRUCTION
  if (pathname === '/fallback/mail' || pathname === '/wake/ntfy') return SCHEMA_HOT_UPDATE
  if (method === 'POST' && (pathname === '/' || pathname === '/report')) return SCHEMA_REPORT
  return null
}

/** KV 读取：绑定名 PACKS，键名口径见 docs/SERVER_DEPLOY.md */
async function kvText(env, key) {
  if (!env.PACKS) return null
  return await env.PACKS.get(key, 'text')
}

/**
 * 统一中间件：先验通道 HMAC 与 schema，再进路由。
 * 密钥未配置时不降级为不验签通过（与客户端「缺地址跳过」同一纪律口径）。
 */
async function channelGuard(request, env) {
  const url = new URL(request.url)
  const pathname = url.pathname
  const schema = expectedSchema(pathname, request.method)
  if (!schema) return json({ ok: false, reason: '未知端点' }, 404)
  const secret = env.REPORT_SIGN_KEY
  if (!secret) return json({ ok: false, reason: '通道签名密钥未配置，拒绝放行（不降级为不验签通过）' }, 503)
  const schemaHeader = request.headers.get(HEADER_SCHEMA) || ''
  if (schemaHeader !== schema) {
    return json({ ok: false, reason: `X-Anshou-Schema 不符，应为 ${schema}` }, 400)
  }
  // R21：Muse 控制面不用 REPORT_SIGN_KEY，改用配对令牌派生的 verifier 做鉴权，
  // 且中继只存 AES-GCM 密文（{iv, ct}）。verifier 与 encKey 的 HKDF info 不同，泄露 verifier 不能解密。
  if (pathname.startsWith('/muse/')) {
    return {
      schema, pathname, muse: true,
      rawBody: request.method === 'POST' ? await request.clone().text() : null,
    }
  }
  // 管理写入面 PUT /instructions/latest 的 HMAC 鉴权整段交给 putInstructions（管理密钥 + URL 签名），
  // 这里只校验 schema 头；PUT 的 rawBody 在路由层重新读取
  if (request.method === 'PUT' && pathname === '/instructions/latest') {
    return { schema, rawBody: null, pathname }
  }
  // GET 的签名体是客户端构造的完整 URL 字符串；POST 是 JSON body 原文
  const rawBody = request.method === 'POST' ? await request.clone().text() : null
  const signBody = request.method === 'POST' ? rawBody : request.url
  const expected = await hmacBase64(secret, signBody)
  const provided = request.headers.get(HEADER_SIGNATURE) || ''
  if (!constantTimeEqual(expected, provided)) {
    return json({ ok: false, reason: 'X-Anshou-Signature 验签失败' }, 401)
  }
  return { schema, rawBody, pathname }
}

/** /config 契约之一：热更新 manifest（Omaha Update Check） */
async function getManifest(request, env, pathname) {
  const type = pathname.slice('/hotupdate/manifest/'.length)
  if (!PACK_TYPES.includes(type)) return json({ ok: false, reason: `不支持的包类型 ${type}` }, 400)
  const text = await kvText(env, `manifest:${type}`)
  if (!text) return json({ ok: false, reason: `manifest:${type} 未下发` }, 404)
  return new Response(text, {
    status: 200,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  })
}

/** /pack 契约：按内容摘要取 zip 包体（Omaha Download） */
async function getPackage(request, env, pathname) {
  const sha256 = pathname.slice('/hotupdate/package/'.length)
  if (!/^[0-9a-fA-F]{64}$/.test(sha256)) {
    return json({ ok: false, reason: 'sha256 必须是 64 位十六进制' }, 400)
  }
  const data = env.PACKS ? await env.PACKS.get(`pack:${sha256.toLowerCase()}`, 'arrayBuffer') : null
  if (!data) return json({ ok: false, reason: `pack:${sha256} 不存在` }, 404)
  return new Response(data, {
    status: 200,
    headers: { 'content-type': 'application/zip', 'cache-control': 'public, max-age=31536000, immutable' },
  })
}

/** /config 契约之一：指令通道（v0.2.0 起端侧解析响应体、验签落地；空态占位端侧识别跳过） */
async function getInstructions(request, env) {
  const text = await kvText(env, 'instructions/latest')
  return new Response(text || JSON.stringify({ schema: SCHEMA_INSTRUCTION, seq: 0, instructions: [] }), {
    status: 200,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  })
}

/**
 * 管理写入面：PUT /instructions/latest（v0.2.0）。
 * 只接受带 X-Anshou-Admin: 1 的写入，且 HMAC 必须用独立的管理密钥 ADMIN_SIGN_KEY 计算
 * （签名体 = 请求 URL，与签发工具 issue.py --put 同口径）；设备侧的 REPORT_SIGN_KEY 只有读权限。
 * 写入内容必须是带 RSA 签名的指令包 JSON（version/nonce/timestamp/seq/payload/signature 齐备），
 * Worker 只做结构校验，RSA 验签责任在端侧。写后顺手向 ntfy 主题发一条空唤醒信号（只唤醒、不传内容），
 * 未配置 NTFY_TOPIC 时静默跳过，主拉取不受影响。
 */
async function putInstructions(request, env, rawBodyArg) {
  const rawBody = rawBodyArg ?? await request.clone().text()
  if (request.headers.get('X-Anshou-Admin') !== '1') {
    return json({ ok: false, reason: '缺少管理写入标记' }, 403)
  }
  const adminSecret = env.ADMIN_SIGN_KEY
  if (!adminSecret) return json({ ok: false, reason: '管理密钥未配置，写入面关闭' }, 503)
  const expected = await hmacBase64(adminSecret, request.url)
  const provided = request.headers.get(HEADER_SIGNATURE) || ''
  if (!constantTimeEqual(expected, provided)) {
    return json({ ok: false, reason: '管理签名不符' }, 401)
  }
  let packet
  try {
    packet = JSON.parse(rawBody || '')
  } catch {
    return json({ ok: false, reason: '指令包不是合法 JSON' }, 400)
  }
  const fieldsOk = (packet.version === 1 || packet.version === 2) &&
    typeof packet.nonce === 'string' && packet.nonce.length > 0 &&
    typeof packet.timestamp === 'number' && packet.timestamp > 0 &&
    typeof packet.seq === 'number' && packet.seq >= 0 &&
    typeof packet.signature === 'string' && packet.signature.length > 0 &&
    typeof packet.payload === 'object' && packet.payload !== null
  if (!fieldsOk) return json({ ok: false, reason: '指令包字段不齐（version/nonce/timestamp/seq/payload/signature）' }, 400)
  if (!env.PACKS) return json({ ok: false, reason: 'KV 未绑定' }, 503)
  await env.PACKS.put('instructions/latest', rawBody)
  let woke = false
  if (env.NTFY_TOPIC) {
    try {
      const r = await fetch(`https://ntfy.sh/${env.NTFY_TOPIC}`, {
        method: 'POST',
        body: 'anshou-instruction',
        headers: { Title: 'anshou', Tags: 'bell' },
      })
      woke = r.ok
    } catch { woke = false }
  }
  return json({ ok: true, seq: packet.seq, woke })
}

/** /report 契约：客户端 HttpsUploader.submit() POST 到配置的 URL 本身，另留 /report 别名 */
async function postReport(request, env, rawBody) {
  const body = rawBody ?? await request.clone().text()
  let report
  try {
    report = JSON.parse(body)
  } catch {
    return json({ ok: false, reason: '回传不是合法 JSON' }, 400)
  }
  if (report.schema !== SCHEMA_REPORT) {
    return json({ ok: false, reason: `回传 schema 不符，应为 ${SCHEMA_REPORT}` }, 400)
  }
  const digest = await crypto.subtle.digest('SHA-256', textEncoder.encode(body))
  const hex = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('')
  if (env.PACKS) await env.PACKS.put(`report:${Date.now()}:${hex}`, body)
  // 只接收与边缘归档；GitHub 私有仓状态归档需总工配合，本轮不接真实账号
  return json({ ok: true, schema: SCHEMA_REPORT, sha256: hex })
}

/** 邮件兜底 / ntfy 唤醒：本轮只做接口预埋，未配置即明确返回未配置，不接真实账号 */
function fallbackStatus(env, which) {
  const configured = which === 'mail' ? Boolean(env.MAIL_WEBHOOK_URL) : Boolean(env.NTFY_TOPIC)
  const reason = which === 'mail'
    ? '邮件兜底接口预埋，真实账号待总工下发'
    : 'ntfy 唤醒接口预埋，真实账号待总工下发'
  return json({ ok: false, configured, reason }, 503)
}

/**
 * R21：Muse 控制面中继（借鉴 RekanBridge relay 的「只转密文 + verifier 鉴权 + 命令/结果 TTL + 队列上限」，MIT）。
 *
 * 与 RekanBridge 的差别：安守守护一位用户、且已有 KV 绑定的 Worker，故用 KV + expirationTtl
 * 实现队列，不引入 Durable Object；命令在「收到结果」时才从队列删除，配合端上 cmd_id 去重达成 at-most-once。
 * 中继全程不解密：iv/ct 只是透传与暂存，任何端点都不出现 token 或明文。
 */
async function museHmacHex(verifierB64, msg) {
  const raw = Uint8Array.from(atob(verifierB64), (c) => c.charCodeAt(0))
  const key = await crypto.subtle.importKey('raw', raw, { name: 'HMAC', hash: 'SHA-256' }, false, ['sign'])
  const sig = new Uint8Array(await crypto.subtle.sign('HMAC', key, textEncoder.encode(msg)))
  return [...sig].map((b) => b.toString(16).padStart(2, '0')).join('')
}

async function museAuthenticate(request, env, deviceId, rawBody) {
  const tsText = request.headers.get(MUSE_HEADER_TS) || ''
  const ts = Number(tsText)
  if (!Number.isFinite(ts) || Math.abs(Date.now() / 1000 - ts) > 120) return '时钟偏移超过 120 秒'
  let verifierB64 = await kvText(env, `muse:verifier:${deviceId}`)
  if (request.url.includes('/muse/register')) {
    // 注册请求自带 verifier，用「自证」方式鉴权；verifier 不能推导 encKey
    try { verifierB64 = JSON.parse(rawBody || '').verifier_b64 } catch { /* 下行统一拒绝 */ }
  }
  if (typeof verifierB64 !== 'string' || verifierB64.length < 20) return '设备未注册或 verifier 缺失'
  const expected = await museHmacHex(verifierB64, `${deviceId}.${tsText}`)
  const provided = request.headers.get(MUSE_HEADER_AUTH) || ''
  if (!constantTimeEqual(expected, provided)) return 'Muse 鉴权失败'
  return null
}

async function handleMuse(request, env, pathname, rawBody) {
  const url = new URL(request.url)
  let body = null
  if (request.method === 'POST') {
    try { body = JSON.parse(rawBody || '') } catch { return json({ ok: false, reason: '不是合法 JSON' }, 400) }
  }
  const deviceId = (body?.device_id || url.searchParams.get('device_id') || '').toString()
  if (!/^[0-9a-f]{16}$/.test(deviceId)) return json({ ok: false, reason: 'device_id 必须是 16 位十六进制' }, 400)
  const authError = await museAuthenticate(request, env, deviceId, rawBody)
  if (authError) return json({ ok: false, reason: authError }, 401)
  if (!env.PACKS) return json({ ok: false, reason: 'KV 未绑定' }, 503)

  const queuePrefix = `muse:cmd:${deviceId}:`
  const resultKey = (cmdId) => `muse:result:${deviceId}:${cmdId}`

  if (request.method === 'POST' && pathname === '/muse/register') {
    const v = body.verifier_b64
    if (typeof v !== 'string' || v.length < 20) return json({ ok: false, reason: 'verifier_b64 缺失' }, 400)
    await env.PACKS.put(`muse:verifier:${deviceId}`, v)
    return json({ ok: true, paired: true, version: 3 })
  }

  if (request.method === 'POST' && pathname === '/muse/cmd') {
    const cmdId = (body.cmd_id || '').toString()
    const iv = (body.iv || '').toString()
    const ct = (body.ct || '').toString()
    if (!/^[A-Za-z0-9_-]{1,64}$/.test(cmdId)) return json({ ok: false, reason: 'cmd_id 非法' }, 400)
    if (!iv || !ct) return json({ ok: false, reason: '缺 iv/ct 密文' }, 400)
    if (iv.length + ct.length > 1_500_000) return json({ ok: false, reason: '密文超过 1,500,000 字节上限' }, 413)
    const existing = await env.PACKS.list({ prefix: queuePrefix })
    const queued = existing?.keys || []
    if (queued.some((k) => k.name === queuePrefix + cmdId)) return json({ ok: true, dedup: true })
    if (queued.length >= MUSE_QUEUE_MAX) return json({ ok: false, reason: '命令队列已满（20）' }, 429)
    await env.PACKS.put(queuePrefix + cmdId, JSON.stringify({ cmd_id: cmdId, iv, ct }), { expirationTtl: MUSE_CMD_TTL })
    return json({ ok: true, cmd_id: cmdId })
  }

  if (request.method === 'GET' && pathname === '/muse/poll') {
    const list = await env.PACKS.list({ prefix: queuePrefix })
    const keys = (list?.keys || []).map((k) => k.name).sort()
    await env.PACKS.put(`muse:seen:${deviceId}`, String(Date.now()), { expirationTtl: 3600 })
    if (keys.length === 0) return json({ cmd: null })
    const cmd = await kvText(env, keys[0])
    if (!cmd) return json({ cmd: null })
    return new Response(`{"cmd":${cmd}}`, {
      status: 200,
      headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
    })
  }

  if (request.method === 'POST' && pathname === '/muse/result') {
    const cmdId = (body.cmd_id || '').toString()
    const iv = (body.iv || '').toString()
    const ct = (body.ct || '').toString()
    if (!/^[A-Za-z0-9_-]{1,64}$/.test(cmdId)) return json({ ok: false, reason: 'cmd_id 非法' }, 400)
    if (!iv || !ct) return json({ ok: false, reason: '缺 iv/ct 密文' }, 400)
    if (iv.length + ct.length > 1_500_000) return json({ ok: false, reason: '密文超过上限' }, 413)
    await env.PACKS.put(resultKey(cmdId), JSON.stringify({ iv, ct }), { expirationTtl: MUSE_RESULT_TTL })
    // 命令在结果到达时才出队；配合端上 CommandDedup 达成 at-most-once
    if (env.PACKS.delete) await env.PACKS.delete(queuePrefix + cmdId)
    return json({ ok: true })
  }

  if (request.method === 'GET' && pathname === '/muse/result') {
    const cmdId = (url.searchParams.get('cmd_id') || '').toString()
    if (!/^[A-Za-z0-9_-]{1,64}$/.test(cmdId)) return json({ ok: false, reason: 'cmd_id 非法' }, 400)
    const text = await kvText(env, resultKey(cmdId))
    if (!text) return json({ result: null })
    return new Response(`{"result":${text}}`, {
      status: 200,
      headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
    })
  }

  if (request.method === 'GET' && pathname === '/muse/status') {
    const list = await env.PACKS.list({ prefix: queuePrefix })
    const seen = await kvText(env, `muse:seen:${deviceId}`)
    return json({
      paired: true,
      pending_cmds: (list?.keys || []).length,
      last_seen: seen ? Number(seen) : null,
      version: 3,
    })
  }
  return json({ ok: false, reason: '未知 Muse 端点' }, 404)
}

/** 官方模块 Worker 入口：fetch(request, env, ctx)，契约自检用同一对象调用 app.fetch */
export function createApp() {
  return {
    async fetch(request, env) {
      const guard = await channelGuard(request, env)
      if (guard instanceof Response) return guard
      const { pathname, rawBody } = guard
      if (guard.muse) return handleMuse(request, env, pathname, rawBody)
      if (request.method === 'GET' && pathname.startsWith('/hotupdate/manifest/')) return getManifest(request, env, pathname)
      if (request.method === 'GET' && pathname.startsWith('/hotupdate/package/')) return getPackage(request, env, pathname)
      if (request.method === 'PUT' && pathname === '/instructions/latest') return putInstructions(request, env, rawBody)
      if (request.method === 'GET' && pathname === '/instructions/latest') return getInstructions(request, env)
      if (request.method === 'GET' && pathname === '/fallback/mail') return fallbackStatus(env, 'mail')
      if (request.method === 'GET' && pathname === '/wake/ntfy') return fallbackStatus(env, 'ntfy')
      if (request.method === 'POST' && (pathname === '/' || pathname === '/report')) return postReport(request, env, rawBody)
      return json({ ok: false, reason: '未知端点' }, 404)
    },
  }
}

export default createApp()
