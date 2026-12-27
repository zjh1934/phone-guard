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
export const PACK_TYPES = ['rules', 'media', 'dialogue']
export const KEY_ID = 'hotupdate-signing-01'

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

/** /config 契约之一：指令通道骨架（客户端 InstructionChannel.pull 只记响应码，不解析响应体） */
async function getInstructions(request, env) {
  const text = await kvText(env, 'instructions/latest')
  return new Response(text || JSON.stringify({ schema: SCHEMA_INSTRUCTION, seq: 0, instructions: [] }), {
    status: 200,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  })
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

/** 官方模块 Worker 入口：fetch(request, env, ctx)，契约自检用同一对象调用 app.fetch */
export function createApp() {
  return {
    async fetch(request, env) {
      const guard = await channelGuard(request, env)
      if (guard instanceof Response) return guard
      const { pathname, rawBody } = guard
      if (request.method === 'GET' && pathname.startsWith('/hotupdate/manifest/')) return getManifest(request, env, pathname)
      if (request.method === 'GET' && pathname.startsWith('/hotupdate/package/')) return getPackage(request, env, pathname)
      if (request.method === 'GET' && pathname === '/instructions/latest') return getInstructions(request, env)
      if (request.method === 'GET' && pathname === '/fallback/mail') return fallbackStatus(env, 'mail')
      if (request.method === 'GET' && pathname === '/wake/ntfy') return fallbackStatus(env, 'ntfy')
      if (request.method === 'POST' && (pathname === '/' || pathname === '/report')) return postReport(request, env, rawBody)
      return json({ ok: false, reason: '未知端点' }, 404)
    },
  }
}

export default createApp()
