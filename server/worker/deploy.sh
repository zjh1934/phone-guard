#!/usr/bin/env bash
# 安守中继一键部署（R24）：把 server/worker/src/index.js 的 /muse/* 端点部署上线。
#
# 用法：
#   CLOUDFLARE_API_TOKEN=<有 Workers 编辑权限的 API Token> ./server/worker/deploy.sh
# 可选：CLOUDFLARE_ACCOUNT_ID=<账号 ID>（不给则从 token 可见账号里取第一个）
#       RELAY_URL=https://anshou-relay.1934074843.workers.dev（部署后自检目标）
#
# 为什么需要这个脚本：/muse/* 的代码一直在仓库里，但线上 Worker 还是旧版，
# 所以「注册到中继」和 Muse 控制链路在真机上不通。跑一次本脚本即接通。
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../" && pwd)"
TOKEN="${CLOUDFLARE_API_TOKEN:-}"
RELAY_URL="${RELAY_URL:-https://anshou-relay.1934074843.workers.dev}"

if [ -z "$TOKEN" ]; then
  echo "[x] 缺 CLOUDFLARE_API_TOKEN：请在 Cloudflare 建一个带「编辑 Cloudflare Workers」权限的 API Token，或在仓库 Secrets 里加同名项由 CI 自动部署。" >&2
  exit 2
fi

api() {
  curl -sS --max-time 30 -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" "$@"
}

# 1) 账号 ID
ACCOUNT="${CLOUDFLARE_ACCOUNT_ID:-}"
if [ -z "$ACCOUNT" ]; then
  ACCOUNT="$(api 'https://api.cloudflare.com/client/v4/accounts?per_page=50' \
    | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const j=JSON.parse(s);if(!j.success)throw new Error(JSON.stringify(j.errors));console.log(j.result[0].id)})')"
fi
echo "[.] account=$ACCOUNT"

# 2) KV namespace（仪表板已绑定 anshou-packs / PACKS，这里取其真实 id；没有就建一个）
KV_ID="$(api "https://api.cloudflare.com/client/v4/accounts/$ACCOUNT/storage/kv/namespaces?per_page=100" \
  | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const j=JSON.parse(s);if(!j.success)throw new Error(JSON.stringify(j.errors));const a=(j.result||[]).find(x=>/anshou-packs|PACKS/i.test(x.title||""));process.stdout.write(a?a.id:"")})')"
if [ -z "$KV_ID" ]; then
  echo "[.] 未找到 anshou-packs，新建 KV namespace"
  KV_ID="$(api -X POST "https://api.cloudflare.com/client/v4/accounts/$ACCOUNT/storage/kv/namespaces" \
    -d '{"title":"anshou-packs"}' \
    | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const j=JSON.parse(s);if(!j.success)throw new Error(JSON.stringify(j.errors));console.log(j.result.id)})')"
fi
echo "[.] KV PACKS=$KV_ID"

# 3) 生成临时部署配置（真实 id 只落在本机临时文件，不进公开仓库）
DEPLOY_TOML="$(mktemp)"
trap 'rm -f "$DEPLOY_TOML"' EXIT
sed "s/REPLACE_WITH_KV_NAMESPACE_ID/$KV_ID/" "$HERE/wrangler.toml" > "$DEPLOY_TOML"

# 4) 部署
echo "[.] 部署 Worker anshou-relay"
cd "$HERE"
CLOUDFLARE_API_TOKEN="$TOKEN" CLOUDFLARE_ACCOUNT_ID="$ACCOUNT" \
  npx --yes wrangler@3.114.0 deploy --config "$DEPLOY_TOML"

# 5) 自检：/muse/status 必须不再是 404（鉴权拒绝 401/403 也说明端点已上线）
echo "[.] 自检 $RELAY_URL/muse/status"
CODE="$(curl -s -o /tmp/anshou-muse-status.json -w '%{http_code}' --max-time 20 \
  "$RELAY_URL/muse/status?device_id=deploy-probe" || echo 000)"
echo "[.] HTTP $CODE · $(head -c 300 /tmp/anshou-muse-status.json)"
if [ "$CODE" = "404" ] || [ "$CODE" = "000" ]; then
  echo "[x] /muse/* 端点仍未上线，请检查 wrangler 输出与 KV 绑定" >&2
  exit 3
fi
echo "[ok] /muse/* 已上线：手机端点「打开控制会话」即可注册并接收命令"
