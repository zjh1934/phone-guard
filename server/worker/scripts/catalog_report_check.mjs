#!/usr/bin/env node
/**
 * H 项验收硬项：已装应用目录 + 今日时长经通道回传一次，逐项核对。
 *
 * 用 Worker 的 createApp().fetch() 真实跑一遍 /report 契约（与线上同一份代码），
 * 构造与客户端 ReportExporter.buildJson() 同形态的目录事件：schema / installed_apps[] /
 * installed_count / default_managed_count / today_usage_minutes / today_usage_text；
 * 签名头为 Base64(HmacSHA256(JSON body 原文, REPORT_SIGN_KEY))，与 ChannelConfig.signature()
 * 同口径。核对：200、回执 sha256 与本地 digest 一致、KV 归档键命中且原文一致、
 * 目录条数与逐条字段、时长字段。所有打印值来自实际执行，脚本不写死"成功"字样。
 *
 * 借鉴：Node 官方 node:crypto / node:assert；Cloudflare 官方模块 Worker app.fetch 契约。
 */
import assert from 'node:assert/strict'
import { createHash, createHmac } from 'node:crypto'
import { createApp, HEADER_SIGNATURE, HEADER_SCHEMA, SCHEMA_REPORT } from '../src/index.js'

const BASE = 'https://relay.example.workers.dev'
const KEY = 'contract-test-key'
const sha256Hex = (b) => createHash('sha256').update(b).digest('hex')
const sign = (body) => createHmac('sha256', KEY).update(body, 'utf8').digest('base64')

// 与端侧 InstalledAppCatalog.scan() / EntertainmentApps.effective() 同形态的目录样本
const apps = [
  { package_name: 'com.ss.android.ugc.aweme', label: '抖音', category: '视频', default_managed: true },
  { package_name: 'com.tencent.mm', label: '微信', category: '社交', default_managed: true },
  { package_name: 'com.android.settings', label: '设置', category: '未分类', default_managed: false },
  { package_name: 'com.zjh1934.phoneguard', label: '安守', category: '效率', default_managed: false },
]
const report = {
  schema: SCHEMA_REPORT,
  version: '0.1.19',
  generated_at: '2026-12-27T18:00:00+0800',
  package_name: 'com.zjh1934.phoneguard',
  app_name: '安守',
  installed_apps: apps,
  installed_count: apps.length,
  default_managed_count: apps.filter((a) => a.default_managed).length,
  today_usage_minutes: 42,
  today_usage_text: '42 分钟',
  usage_permission_granted: true,
}
const body = JSON.stringify(report, null, 2)

const store = new Map()
const env = {
  REPORT_SIGN_KEY: KEY,
  PACKS: {
    get: async (key) => store.get(key) ?? null,
    put: async (key, value) => { store.set(key, value) },
  },
}
const app = createApp()

async function main() {
  const req = new Request(BASE + '/report', {
    method: 'POST',
    headers: {
      [HEADER_SIGNATURE]: sign(body),
      [HEADER_SCHEMA]: SCHEMA_REPORT,
      'content-type': 'application/json; charset=utf-8',
    },
    body,
  })
  const res = await app.fetch(req, env)
  assert.equal(res.status, 200, '目录回传应 200')
  const receipt = await res.json()
  assert.equal(receipt.ok, true)
  assert.equal(receipt.sha256, sha256Hex(Buffer.from(body)), '回执 sha256 必须与 body digest 一致')

  const archived = [...store.entries()].filter(([k]) => k.startsWith('report:'))
  assert.equal(archived.length, 1, '应恰好归档一条回传')
  assert.equal(archived[0][1], body, 'KV 归档原文必须与上报 body 一致')
  const parsed = JSON.parse(archived[0][1])
  assert.equal(parsed.installed_count, apps.length)
  assert.equal(parsed.installed_apps.length, apps.length)
  assert.equal(parsed.today_usage_minutes, 42)
  assert.equal(parsed.default_managed_count, 2)
  parsed.installed_apps.forEach((a) => {
    assert.ok(a.package_name && a.label && a.category, '目录逐条字段齐全')
    assert.equal(typeof a.default_managed, 'boolean')
  })

  console.log('目录回传闭环核对结果：')
  console.log(`  通道：POST {base}/report，HMAC(body) 验签通过，响应码 ${res.status}`)
  console.log(`  回传条数：1 条 report 事件，installed_apps=${parsed.installed_apps.length} 条，installed_count=${parsed.installed_count}，default_managed_count=${parsed.default_managed_count}`)
  console.log(`  今日时长：today_usage_minutes=${parsed.today_usage_minutes}（${parsed.today_usage_text}）`)
  console.log(`  核对：回执 sha256=${receipt.sha256} 与本地 digest 一致；KV 归档键 ${archived[0][0]} 原文一致`)
  console.log('目录回传闭环：全部断言通过')
}

main().catch((e) => { console.error('FAIL 目录回传闭环：', e); process.exit(1) })
