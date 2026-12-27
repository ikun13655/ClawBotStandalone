#!/usr/bin/env node
// ============================================================================
// 微信 ClawBot 桥接 · 独立版  v2.0.6
// ----------------------------------------------------------------------------
// 与 v1.1 的区别：不再依赖 DSH / dsh headless / proot 里的 DSH 环境。
//   - 对话引擎：Node 直接 HTTP 调用模型 API（Node 18+ 自带 fetch）
//       默认 openai-completions（POST {baseURL}/chat/completions）
//       可选 anthropic-messages（POST {baseURL}/messages）
//       可选 google-generative-ai（POST {baseURL}/models/{model}:generateContent?key=）
//   - 多轮上下文：自己维护 sessions.json 里每个 conversationId 的 messages[]
//       （只存 user / assistant 文本；systemPrompt 每次拼在最前；超 20 条或 6000 字裁掉最早）
//   - 思考强度 reasoningEffort（off/low/medium/high）：默认不发；只有 provider.sendReasoningEffort === true
//       才在请求体里带 reasoning_effort；若接口 400 拒绝，会自动去掉重试一次（永不报 UNSUPPORTED_REASONING_EFFORT）
//   - 搜索：v2.0.6 起 = 百度网页搜索 + Bing 网页搜索双引擎（自动过滤门户首页/百科词条）
//       + 直连热点源（百度热搜 / 头条热榜 / B站热搜 / IT之家 / 爱范儿 / 少数派 RSS）
//       普通聊天与定时生成都可用：普通聊天支持系统自动识别搜/查类请求，支持 [SEARCH: 关键词] 和 [HOT: 主题]；
//       每次生成最多搜 2 次；失败就诚实说查不到
//   - 控制接口（仅 127.0.0.1:18022）：全部只认请求头 X-Clawbot-Token（不接受 URL 查询参数，避免 token 进访问日志），缺失/错误 → 401
//       GET  /status  /logs?lines=N  /login/status  /login/qr
//       POST /reload  /send  /trigger  /test  /login/qr  /login/verify  /logout
//   - 定时推送逻辑保留（每半点 / 静音 0–7 / 07:00、19:00 趣事 / 方向 / 条数 / 来源 / 重排）
//   - 配置热加载：CLAWBOT_CONFIG（默认 /root/.clawbot/config.json；测试可用 env 覆盖）
// ============================================================================
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import http from "node:http";
import crypto from "node:crypto";
import { fileURLToPath } from "node:url";
import { start, isLoggedIn, login, logout } from "weixin-agent-sdk";
import qrcode from "qrcode";
import qt from "qrcode-terminal";

const __filename = fileURLToPath(import.meta.url);
const DIR = path.dirname(__filename);
const IS_MAIN = process.argv[1] ? path.resolve(process.argv[1]) === path.resolve(__filename) : false;

const VERSION = "2.0.6";
const CTL_HOST = "127.0.0.1";
const CTL_PORT = Number(process.env.CLAWBOT_CTL_PORT || 18022);
const STATE_PATH = process.env.CLAWBOT_STATE || path.join(DIR, "sessions.json");
const LOG_FILE = process.env.CLAWBOT_LOG || path.join(DIR, "bot.log");
const CONFIG_PATH = process.env.CLAWBOT_CONFIG || path.join(DIR, "config.json");

const CTX_MAX_MESSAGES = 20;
const CTX_MAX_CHARS = 6000;
const SEARCH_MAX_PER_GEN = 2;
const SEARCH_MAX_ITEMS = 10;
const HOT_CACHE_TTL_MS = 5 * 60 * 1000;
const HOT_FETCH_TIMEOUT_MS = 9000;

// ---------------------------------------------------------------------------
// 默认配置（与 App 的 assets/config.default.json 保持一致）
// ---------------------------------------------------------------------------
const DEFAULT_SYSTEM_PROMPT = `你是住在用户手机里的微信聊天 AI 助手「ClawBot」，用轻松、口语化、简洁的中文回复（除非对方用别的语言）。
- 平时聊天直接回答，不要长篇大论，一次回复控制在几百字内最舒服。
- 你有一个内置联网搜索能力（百度/Bing 网页搜索 + 热点榜单：百度热搜、头条热榜、B站热搜、IT之家、爱范儿、少数派）：系统会替你真正执行搜索并把结果作为「搜索参考」发回来。需要查最新信息、核实事实或用户让你搜索时，请单独一行输出 [SEARCH: 搜索关键词]（一次最多 2 个）；想找「最近的热点/趣闻/新鲜事/热搜/大家都在聊什么」时，单独一行输出 [HOT: 主题]，主题可以留空（如 [HOT: 科技]）。系统搜完会再让你根据参考回答。不要让用户自己搜，也不要说自己不能联网或没有搜索工具。
- 不确定或查不到的事情，就老实说「我不确定」「这个我查不到」，绝不编造事实、新闻、链接或来源。
- 消息里如果附带了「搜索参考」，那是真实搜到的网页摘要：只引用你判断真实可靠、而且确实出现在参考里的信息和链接；参考里没有的不要硬编。
- 不要在微信里输出 Markdown 表格或代码块，纯文本分行就好。`;

const DEFAULT_SEARCH_TOPICS =
  "科技圈为主（AI、数码、硬件、游戏、科学、太空、互联网热点），偶尔 cosplay/二次元/动漫，极偶尔生活、宠物、美食等其他领域";

const SCHEDULED_SYSTEM_HINT =
  "接下来是一次「定时主动推送」：用户消息末尾会附上我刚搜到的网页参考。参考可能不完整或过期，只当线索用，不要编造参考里没出现过的新闻、链接或来源；如果参考里没有可靠信息，就老实说今天没查到可靠的新鲜事。输出纯文本，不要用 Markdown。";

const CHAT_SEARCH_HINT =
  "【联网搜索说明】你有内置联网搜索能力：系统会替你执行百度/Bing 网页搜索（或配置的自定义搜索接口），也会直接解析百度热搜、头条热榜、B站热搜、IT之家、爱范儿、少数派等热点源，并把结果作为「搜索参考」发给你。需要查最新信息、核实事实或用户让你搜索时，请单独一行输出 [SEARCH: 具体关键词]（一次最多 2 个）；想找「最近热点/热搜/趣闻/新鲜事/随便看看」时，请单独一行输出 [HOT: 主题]（主题可留空，如 [HOT: 科技]）。系统执行后会再让你回答。不要让用户自己搜，也不要说自己不能联网或没有搜索工具。如果消息里已经附带了「搜索参考」，请直接据此回答；参考里若大多是热点标题，就只根据标题和摘要能确认的内容聊，不要硬编细节，也优先挑有趣、轻松、非政治、非灾难类的内容。";

const DEFAULT_CONFIG = {
  version: 2,
  ctl: { token: "" },
  api: { active: "", providers: [] },
  search: { provider: "builtin", endpoint: "", apiKey: "" },
  wechat: {
    systemPrompt: DEFAULT_SYSTEM_PROMPT,
    replyMaxChars: 3800,
    timeoutMs: 240000,
    scheduled: {
      enabled: true,
      everyHalfHour: true,
      quietStart: 0,
      quietEnd: 7,
      funSlots: ["07:00", "19:00"],
      searchTopics: DEFAULT_SEARCH_TOPICS,
      requireSources: true,
      funCount: [2, 3],
      chatCount: [1, 2],
    },
    context: { enabled: true },
  },
};

// ---------------------------------------------------------------------------
// 小工具
// ---------------------------------------------------------------------------
const pad2 = (n) => String(n).padStart(2, "0");
function nowLabel(d = new Date()) {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}
function dateLabel(d = new Date()) {
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日`;
}
const isObj = (v) => v !== null && typeof v === "object" && !Array.isArray(v);
function clone(v) {
  return v === undefined ? undefined : JSON.parse(JSON.stringify(v));
}
function clampInt(v, min, max, def) {
  const n = Number(v);
  if (!Number.isFinite(n)) return def;
  return Math.min(max, Math.max(min, Math.round(n)));
}
function normRange(v, defMin, defMax) {
  if (!Array.isArray(v) || v.length < 2) return [defMin, defMax];
  let a = clampInt(v[0], 1, 5, defMin);
  let b = clampInt(v[1], 1, 5, defMax);
  if (a > b) { const t = a; a = b; b = t; }
  return [a, b];
}
function parseHHMM(v) {
  const m = /^(\d{1,2}):(\d{2})$/.exec(String(v ?? "").trim());
  if (!m) return null;
  const h = Number(m[1]), mi = Number(m[2]);
  if (h > 23 || mi > 59) return null;
  return h * 60 + mi;
}
function isQuietHour(hour, quietStart, quietEnd) {
  const s = clampInt(quietStart, 0, 23, 0);
  const e = clampInt(quietEnd, 0, 23, 7);
  if (s === e) return false;
  if (s < e) return hour >= s && hour < e;
  return hour >= s || hour < e;
}

// ---------------------------------------------------------------------------
// 日志（自动给已知密钥打码：所有 provider 的 apiKey、search.apiKey、ctl.token）
// ---------------------------------------------------------------------------
let lastGoodConfig = null;
function collectSecrets(cfg) {
  const out = [];
  try {
    for (const p of cfg?.api?.providers || []) {
      const k = p && typeof p.apiKey === "string" ? p.apiKey.trim() : "";
      if (k.length >= 4) out.push(k);
    }
    const sk = typeof cfg?.search?.apiKey === "string" ? cfg.search.apiKey.trim() : "";
    if (sk.length >= 4) out.push(sk);
    const tk = typeof cfg?.ctl?.token === "string" ? cfg.ctl.token.trim() : "";
    if (tk.length >= 4) out.push(tk);
  } catch {}
  return out;
}
function redact(s, cfgOverride) {
  let out = String(s);
  try {
    const secrets = collectSecrets(cfgOverride || lastGoodConfig);
    for (const k of secrets) out = out.split(k).join("***");
  } catch {}
  if (out.length > 3000) out = out.slice(0, 3000) + "…";
  return out;
}
function logLine(msg) {
  const line = `[${nowLabel()}] ${redact(msg)}`;
  try { console.log(line); } catch {}
}

// ---------------------------------------------------------------------------
// 配置：读取 / 归一化 / 合并
// ---------------------------------------------------------------------------
function deepMerge(base, over) {
  if (!isObj(base) || !isObj(over)) return over === undefined ? clone(base) : clone(over);
  const out = clone(base);
  for (const k of Object.keys(over)) {
    if (isObj(over[k]) && isObj(out[k])) out[k] = deepMerge(out[k], over[k]);
    else out[k] = clone(over[k]);
  }
  return out;
}
function normalizeConfig(raw) {
  const merged = deepMerge(clone(DEFAULT_CONFIG), isObj(raw) ? raw : {});
  if (!isObj(merged.wechat)) merged.wechat = clone(DEFAULT_CONFIG.wechat);
  const w = merged.wechat;
  w.systemPrompt = typeof w.systemPrompt === "string" && w.systemPrompt.trim() ? w.systemPrompt : DEFAULT_SYSTEM_PROMPT;
  w.replyMaxChars = clampInt(w.replyMaxChars, 200, 20000, 3800);
  w.timeoutMs = clampInt(w.timeoutMs, 15000, 600000, 240000);
  if (!isObj(w.scheduled)) w.scheduled = clone(DEFAULT_CONFIG.wechat.scheduled);
  const s = w.scheduled;
  s.enabled = s.enabled !== false;
  s.everyHalfHour = s.everyHalfHour !== false;
  s.quietStart = clampInt(s.quietStart, 0, 23, 0);
  s.quietEnd = clampInt(s.quietEnd, 0, 23, 7);
  const slots = Array.isArray(s.funSlots) ? s.funSlots : DEFAULT_CONFIG.wechat.scheduled.funSlots;
  s.funSlots = slots.map((x) => String(x).trim()).filter((x) => parseHHMM(x) !== null);
  s.searchTopics = String(s.searchTopics || "").trim() || DEFAULT_SEARCH_TOPICS;
  s.requireSources = s.requireSources !== false;
  s.funCount = normRange(s.funCount, 2, 3);
  s.chatCount = normRange(s.chatCount, 1, 2);
  if (!isObj(w.context)) w.context = { enabled: true };
  w.context.enabled = w.context.enabled !== false;
  if (!isObj(merged.ctl)) merged.ctl = { token: "" };
  merged.ctl.token = typeof merged.ctl.token === "string" ? merged.ctl.token.trim() : "";
  if (!isObj(merged.search)) merged.search = clone(DEFAULT_CONFIG.search);
  const sp = String(merged.search.provider || "builtin").trim().toLowerCase();
  merged.search.provider = ["builtin", "bing-api", "searxng"].includes(sp) ? sp : "builtin";
  merged.search.endpoint = typeof merged.search.endpoint === "string" ? merged.search.endpoint.trim() : "";
  merged.search.apiKey = typeof merged.search.apiKey === "string" ? merged.search.apiKey.trim() : "";
  if (!isObj(merged.api)) merged.api = { active: "", providers: [] };
  if (!Array.isArray(merged.api.providers)) merged.api.providers = [];
  merged.api.providers = merged.api.providers.filter((p) => isObj(p) && typeof p.id === "string" && p.id.trim());
  merged.api.active = typeof merged.api.active === "string" ? merged.api.active : "";
  return merged;
}

let lastConfigError = null;
let configLoadedFromFile = false;
function readConfig() {
  try {
    if (fs.existsSync(CONFIG_PATH)) {
      const raw = JSON.parse(fs.readFileSync(CONFIG_PATH, "utf8"));
      const cfg = normalizeConfig(raw);
      lastGoodConfig = cfg;
      lastConfigError = null;
      configLoadedFromFile = true;
      return cfg;
    }
    configLoadedFromFile = false;
    lastConfigError = null;
  } catch (e) {
    lastConfigError = `config.json 解析失败: ${e?.message || e}`;
  }
  if (lastGoodConfig) return lastGoodConfig;
  return normalizeConfig({});
}

function activeProvider(cfg) {
  const list = Array.isArray(cfg?.api?.providers) ? cfg.api.providers : [];
  if (!list.length) return null;
  return list.find((p) => p && p.id === cfg.api.active) || list[0];
}
function providerSignature(p) {
  if (!p) return "none";
  return [p.id, normProtocol(p.protocol), String(p.baseURL || "").trim(), resolveDefaultModel(p)?.id || p.defaultModel || ""].join("|");
}
function resolveDefaultModel(p) {
  const models = Array.isArray(p?.models) ? p.models.filter((m) => m && m.id) : [];
  if (!models.length) return null;
  return models.find((m) => m.id === p.defaultModel) || models[0];
}

// ---------------------------------------------------------------------------
// 模型 API 直连（openai-completions / anthropic-messages / google-generative-ai）
// ---------------------------------------------------------------------------
function normProtocol(v) {
  const p = String(v || "").trim().toLowerCase();
  if (["anthropic-messages", "anthropic", "claude"].includes(p)) return "anthropic-messages";
  if (["google-generative-ai", "google", "gemini", "google-gemini"].includes(p)) return "google-generative-ai";
  return "openai-completions";
}
function trimUrl(b) {
  let s = String(b || "").trim();
  while (s.endsWith("/")) s = s.slice(0, -1);
  return s;
}
function clampMaxTokens(model, cap) {
  const v = Number(model?.maxTokens);
  if (Number.isFinite(v) && v > 0) return Math.max(128, Math.min(Math.floor(v), cap));
  return 0;
}

/**
 * 构造一次模型请求（纯函数，不发请求）。
 * opts.reasoning: 是否在请求体带 reasoning_effort（仅 openai-completions 且 provider.sendReasoningEffort=true 时才为 true）
 */
function buildModelRequest(provider, model, messages, opts = {}) {
  const protocol = normProtocol(provider?.protocol);
  const base = trimUrl(provider?.baseURL);
  const key = String(provider?.apiKey || "").trim();
  const modelId = String(model?.id || provider?.defaultModel || "").trim();
  const sys = (Array.isArray(messages) ? messages : []).filter((m) => m.role === "system").map((m) => String(m.content || "")).join("\n\n").trim();
  const dialog = (Array.isArray(messages) ? messages : []).filter((m) => (m.role === "user" || m.role === "assistant") && String(m.content || "").trim());

  if (protocol === "anthropic-messages") {
    let url = base;
    if (!/\/messages$/i.test(url)) url += "/messages";
    const body = {
      model: modelId,
      max_tokens: clampMaxTokens(model, 8192) || 4096,
      messages: dialog.map((m) => ({ role: m.role, content: String(m.content) })),
    };
    if (sys) body.system = sys;
    return {
      protocol, url, model: modelId,
      headers: { "content-type": "application/json", "x-api-key": key, "anthropic-version": "2023-06-01", "accept": "application/json" },
      body, hasReasoning: false,
    };
  }

  if (protocol === "google-generative-ai") {
    let url = base;
    const m = /\/models\/[^/]+:(generateContent|streamGenerateContent)$/i.exec(url);
    if (!m) url = `${url}/models/${encodeURIComponent(modelId)}:generateContent`;
    url += (url.includes("?") ? "&" : "?") + "key=" + encodeURIComponent(key);
    const body = {
      contents: dialog.map((m2) => ({ role: m2.role === "assistant" ? "model" : "user", parts: [{ text: String(m2.content) }] })),
    };
    if (sys) body.systemInstruction = { parts: [{ text: sys }] };
    const mt = clampMaxTokens(model, 8192);
    if (mt) body.generationConfig = { maxOutputTokens: mt };
    return { protocol, url, model: modelId, headers: { "content-type": "application/json", "accept": "application/json" }, body, hasReasoning: false };
  }

  // openai-completions
  let url = base;
  if (!/\/chat\/completions$/i.test(url)) url += "/chat/completions";
  const body = {
    model: modelId,
    messages: (Array.isArray(messages) ? messages : []).map((m) => ({ role: m.role, content: String(m.content ?? "") })),
  };
  const effort = String(provider?.reasoningEffort || "").trim().toLowerCase();
  // 默认只看 provider.sendReasoningEffort === true；opts.reasoning === false 仅用于「被 400 拒绝后去掉重试」
  const hasReasoning = opts.reasoning !== false && provider?.sendReasoningEffort === true && ["off", "low", "medium", "high"].includes(effort);
  if (hasReasoning) body.reasoning_effort = effort;
  return {
    protocol, url, model: modelId,
    headers: { "content-type": "application/json", "authorization": "Bearer " + key, "accept": "application/json" },
    body, hasReasoning,
  };
}

function extractModelText(protocol, json) {
  if (!isObj(json)) return "";
  if (protocol === "anthropic-messages") {
    const arr = Array.isArray(json.content) ? json.content : [];
    return arr.map((b) => (b && typeof b.text === "string" ? b.text : "")).join("").trim();
  }
  if (protocol === "google-generative-ai") {
    const cand = Array.isArray(json.candidates) ? json.candidates[0] : null;
    const parts = Array.isArray(cand?.content?.parts) ? cand.content.parts : [];
    return parts.map((p) => (p && typeof p.text === "string" ? p.text : "")).join("").trim();
  }
  const choice = Array.isArray(json.choices) ? json.choices[0] : null;
  let c = choice?.message?.content ?? choice?.text ?? json.message?.content ?? "";
  if (Array.isArray(c)) c = c.map((p) => (typeof p === "string" ? p : (p?.text || ""))).join("");
  return String(c ?? "").trim();
}

function httpErrorText(status, json, raw) {
  let detail = "";
  try {
    const e = json?.error;
    detail = typeof e === "string" ? e : (e?.message || json?.message || json?.msg || "");
    if (!detail && isObj(e) && e.code) detail = String(e.code);
  } catch {}
  if (!detail) detail = String(raw || "").replace(/\s+/g, " ").slice(0, 200);
  const head = status === 400 ? "请求被拒绝（HTTP 400，检查模型 ID 或请求参数）"
    : status === 401 ? "API Key 无效或没有权限（HTTP 401）"
    : status === 403 ? "没有权限（HTTP 403，可能是 Key 权限或地区限制）"
    : status === 404 ? "接口地址或模型名不对（HTTP 404，检查 Base URL 和模型 ID）"
    : status === 408 ? "模型服务端等待超时（HTTP 408）"
    : status === 429 ? "请求太频繁或额度用完（HTTP 429）"
    : status >= 500 ? `模型服务端出错（HTTP ${status}）`
    : `请求失败（HTTP ${status}）`;
  return detail ? `${head}：${detail}` : head;
}

function networkErrorText(e, timeoutMs) {
  const name = String(e?.name || "");
  const msg = String(e?.message || e);
  if (name === "TimeoutError" || name === "AbortError" || /timeout|aborted/i.test(msg)) {
    return `请求超时（${Math.round(timeoutMs / 1000)} 秒内模型没有返回）`;
  }
  const cause = e?.cause || {};
  const code = String(cause.code || cause.errno || cause.name || "");
  if (/ENOTFOUND|EAI_AGAIN/i.test(code)) return `域名解析失败（检查 Base URL 或网络连接）[${code}]`;
  if (/ECONNREFUSED/i.test(code)) return `连接被拒绝（检查 Base URL 的地址和端口）[ECONNREFUSED]`;
  if (/ECONNRESET|EPIPE|UND_ERR_SOCKET/i.test(code)) return `网络连接被重置（${code}）`;
  if (/CERT|SSL|TLS|EPROTO/i.test(code)) return `HTTPS/TLS 出错（${code}）`;
  return `网络请求失败：${msg}${code ? "（" + code + "）" : ""}`;
}

async function doFetchJson(url, headers, bodyObj, timeoutMs, method = "POST") {
  const init = { method, headers, signal: AbortSignal.timeout(timeoutMs) };
  if (method !== "GET") init.body = JSON.stringify(bodyObj);
  const res = await fetch(url, init);
  const raw = await res.text().catch(() => "");
  let json = null;
  try { json = raw ? JSON.parse(raw) : null; } catch {}
  return { status: res.status, ok: res.ok, json, raw };
}

/**
 * 调用模型：返回 { ok, text, error, elapsedMs, protocol, status? }
 * 不抛异常；所有错误都翻成中文短句。
 */
async function callModel(provider, model, messages, opts = {}) {
  const timeoutMs = clampInt(opts.timeoutMs, 5000, 600000, 240000);
  const t0 = Date.now();
  if (!isObj(provider)) return { ok: false, error: "没有可用的 API 配置" };
  const protocol = normProtocol(provider.protocol);
  const base = String(provider.baseURL || "").trim();
  if (!/^https?:\/\//i.test(base)) return { ok: false, error: "API 配置的 Base URL 需要以 http:// 或 https:// 开头" };
  const key = String(provider.apiKey || "").trim();
  if (!key) return { ok: false, error: "还没有填写 API Key，请到控制台「API 配置」里补上" };
  if (!model || !String(model.id || "").trim()) return { ok: false, error: "API 配置里还没有模型，请到「API 配置」里添加" };

  let req = buildModelRequest(provider, model, messages, { reasoning: true });
  let resp;
  try {
    resp = await doFetchJson(req.url, req.headers, req.body, timeoutMs);
  } catch (e) {
    return { ok: false, error: networkErrorText(e, timeoutMs), elapsedMs: Date.now() - t0, protocol, code: "NETWORK" };
  }
  if (!resp.ok && resp.status === 400 && req.hasReasoning) {
    logLine("[llm] 接口拒绝了 reasoning_effort，已自动去掉该参数重试一次");
    req = buildModelRequest(provider, model, messages, { reasoning: false });
    try {
      resp = await doFetchJson(req.url, req.headers, req.body, timeoutMs);
    } catch (e) {
      return { ok: false, error: networkErrorText(e, timeoutMs), elapsedMs: Date.now() - t0, protocol, code: "NETWORK" };
    }
  }
  const elapsedMs = Date.now() - t0;
  if (!resp.ok) {
    return { ok: false, status: resp.status, error: httpErrorText(resp.status, resp.json, resp.raw), elapsedMs, protocol, code: "HTTP_" + resp.status };
  }
  const text = extractModelText(req.protocol, resp.json);
  if (!text) {
    let em = "";
    try { em = resp.json?.error?.message || (typeof resp.json?.error === "string" ? resp.json.error : ""); } catch {}
    return { ok: false, error: em ? "接口返回错误：" + String(em).slice(0, 200) : "模型返回了空内容（可能被安全策略拦截或 max_tokens 太小）", elapsedMs, protocol, code: "EMPTY" };
  }
  return { ok: true, text, elapsedMs, protocol };
}

// ---------------------------------------------------------------------------
// 多轮上下文：sessions.json = { [conversationId]: { messages: [{role, content}], sig } }
// ---------------------------------------------------------------------------
function trimHistory(messages, maxCount = CTX_MAX_MESSAGES, maxChars = CTX_MAX_CHARS) {
  let arr = (Array.isArray(messages) ? messages : [])
    .filter((m) => m && (m.role === "user" || m.role === "assistant") && typeof m.content === "string" && m.content.trim())
    .map((m) => ({ role: m.role, content: m.content }));
  arr = arr.slice(-maxCount);
  const total0 = arr.length;
  let total = 0, start = arr.length;
  for (let i = arr.length - 1; i >= 0; i--) {
    const len = arr[i].content.length;
    if (total + len > maxChars && start < arr.length) break; // 至少保留最新一条
    total += len;
    start = i;
  }
  // 截断后如果开头是 assistant，把紧邻的前一条 user 也带上（略超字符预算也要保证一问一答成对）
  if (start < total0 && arr[start].role !== "user") {
    let j = start - 1;
    while (j >= 0 && arr[j].role !== "user") j--;
    start = j >= 0 ? j : total0; // 前面找不到 user 就不要这段孤立的 assistant
  }
  return arr.slice(start);
}

let sessions = {};
try {
  const raw = JSON.parse(fs.readFileSync(STATE_PATH, "utf8"));
  if (isObj(raw)) sessions = raw;
} catch {}
const saveSessions = () => {
  try { fs.writeFileSync(STATE_PATH, JSON.stringify(sessions, null, 2), "utf8"); } catch (e) { logLine("[wechat] 保存 sessions.json 失败: " + (e?.message || e)); }
};

let lastMessageAt = null;
const processStartedAt = nowLabel();

const convChains = new Map();
function enqueueConv(conv, fn) {
  const prev = convChains.get(conv) || Promise.resolve();
  const run = prev.then(() => fn(), () => fn());
  const tail = run.catch(() => {});
  convChains.set(conv, tail);
  tail.then(() => { if (convChains.get(conv) === tail) convChains.delete(conv); });
  return run;
}

async function chatWithModel(cfg, conv, userText) {
  const prov = activeProvider(cfg);
  if (!prov) return { ok: false, error: "还没有配置模型 API：请到控制台「API 配置」页添加一套并设为默认" };
  const model = resolveDefaultModel(prov);
  if (!model) return { ok: false, error: "API 配置里还没有模型，请到「API 配置」页添加模型" };

  const ctxOn = cfg.wechat.context.enabled !== false;
  const sig = providerSignature(prov);
  let history = [];
  if (ctxOn && isObj(sessions[conv]) && Array.isArray(sessions[conv].messages)) {
    // 换了 provider / 协议 / baseURL / 模型：旧上下文不续用，自动新开
    if (!sessions[conv].sig || sessions[conv].sig === sig) history = trimHistory(sessions[conv].messages);
  }
  // v2.0.6：普通聊天也接入联网搜索 + 热点源。
  //   a) 用户消息明显是搜/查/热点类请求 → 先自动搜一次（“再搜一下/什么都搜”会结合上一轮主题），把「搜索参考」附在 user 消息里；
  //   b) 模型也可以输出 [SEARCH: 关键词] / [HOT: 主题]（最多 2 次）要求系统搜索，搜完再让模型整理回答。
  let userContent = userText;
  let searchesUsed = 0;
  if (looksLikeSearchRequest(userText)) {
    const sr = await searchForChat(cfg, [resolveChatSearchQuery(userText, history)], SEARCH_MAX_PER_GEN);
    searchesUsed += sr.queries.length;
    userContent = userText + buildChatSearchBlock(sr, cfg, true);
  }
  const messages = [
    { role: "system", content: String(cfg.wechat.systemPrompt || "") + "\n\n" + CHAT_SEARCH_HINT },
    ...history,
    { role: "user", content: userContent },
  ];
  let r = await callModel(prov, model, messages, { timeoutMs: cfg.wechat.timeoutMs });
  if (!r.ok) return { ok: false, error: r.error };
  let finalText = String(r.text || "");
  for (let round = 0; round < 2; round++) {
    const remaining = Math.max(0, SEARCH_MAX_PER_GEN - searchesUsed);
    const wanted = extractSearchDirectives(finalText).slice(0, remaining);
    if (!wanted.length) break;
    const sr = await searchForChat(cfg, wanted, remaining);
    searchesUsed += sr.queries.length;
    const block = buildChatSearchBlock(sr, cfg, false);
    const convo = messages.concat([
      { role: "assistant", content: finalText },
      { role: "user", content: `${block}\n\n请根据上面的「搜索参考」直接回答我最初的问题。不要输出 [SEARCH: ...] 或 [HOT: ...] 指令，不要编造参考里没有的链接、数据或事实。` },
    ]);
    const r2 = await callModel(prov, model, convo, { timeoutMs: cfg.wechat.timeoutMs });
    if (!r2.ok) {
      logLine(`[wechat] 搜索结果整理失败: ${r2.error}`);
      const fallback = stripSearchDirectives(finalText);
      finalText = fallback || `搜索完成了，但整理回答时模型调用失败：${r2.error}`;
      break;
    }
    finalText = String(r2.text || "");
    r = r2;
  }
  finalText = stripSearchDirectives(finalText);
  if (!finalText) return { ok: false, error: "模型没有返回内容" };
  if (ctxOn) {
    // 存进历史的是用户原始消息与最终回答（不把临时「搜索参考」塞进上下文，避免越滚越大）
    const next = trimHistory([...history, { role: "user", content: userText }, { role: "assistant", content: finalText }]);
    sessions[conv] = { messages: next, sig, updatedAt: new Date().toISOString() };
    saveSessions();
  } else {
    delete sessions[conv];
    saveSessions();
  }
  return { ok: true, text: finalText, elapsedMs: r.elapsedMs };
}

const agent = {
  chat(req) {
    const conv = String(req?.conversationId || "");
    return enqueueConv(conv, async () => {
      try {
        const text = String(req?.text || "").trim();
        lastMessageAt = nowLabel();
        if (!text) return { text: "收到空消息，没法处理" };
        if (text === "/new" || text === "/reset") {
          delete sessions[conv];
          saveSessions();
          return { text: "已开启新对话" };
        }
        const cfg = readConfig();
        const prov = activeProvider(cfg);
        const model = prov ? resolveDefaultModel(prov) : null;
        logLine(`[wechat] 收到消息(conv=${conv.slice(0, 8)}…, len=${text.length}) provider=${prov ? prov.id : "none"} model=${model ? model.id : "-"}`);
        const r = await chatWithModel(cfg, conv, text);
        let reply = "";
        if (r.ok) {
          reply = r.text;
        } else {
          logLine(`[wechat] 模型调用失败: ${r.error}`);
          reply = `唔，刚才没能拿到模型回复：${r.error}\n（可以去控制台「API 配置」点「测试连接」看看）`;
        }
        const max = clampInt(cfg.wechat.replyMaxChars, 200, 20000, 3800);
        if (reply.length > max) reply = reply.slice(0, max) + "\n…（已截断）";
        lastMessageAt = nowLabel();
        return { text: reply };
      } catch (e) {
        logLine("[wechat] chat 处理异常: " + (e?.stack || e));
        return { text: "处理消息时出了点问题：" + String(e?.message || e).slice(0, 200) };
      }
    });
  },
  // SDK 内置 /clear 命令会调用它
  clearSession(conversationId) {
    delete sessions[conversationId || ""];
    saveSessions();
  },
};

// ---------------------------------------------------------------------------
// 搜索：百度 + Bing 双引擎 + 热点源直连 + 可选自定义搜索 API（bing-api / searxng）
// ---------------------------------------------------------------------------
function decodeEntities(s) {
  return String(s ?? "")
    .replace(/<[^>]+>/g, "")
    .replace(/&nbsp;/g, " ")
    .replace(/&amp;/g, "&")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&quot;/g, '"')
    .replace(/&#39;|&apos;/g, "'")
    .replace(/&#x([0-9a-fA-F]+);/g, (_, h) => { try { return String.fromCodePoint(parseInt(h, 16)); } catch { return ""; } })
    .replace(/&#(\d+);/g, (_, d) => { try { return String.fromCodePoint(Number(d)); } catch { return ""; } })
    .replace(/\s+/g, " ")
    .trim();
}

// --- v2.0.6 搜索结果过滤：门户首页/频道目录/百科词条对“找新鲜事”没有帮助 -------------
const SEARCH_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";

function isPortalHomepageUrl(rawUrl) {
  try {
    const u = new URL(String(rawUrl || ""));
    const p = u.pathname.replace(/\/+$/, "");
    if (!p) return true; // 根路径：https://tech.sina.com.cn/
    if (/^\/(index|default)\.(s?html?|php|aspx?)$/i.test(p)) return true;
    const segs = p.split("/").filter(Boolean);
    // 常见门户频道目录：/tech/、/news/tech/ 之类
    if (segs.length === 1 && /^(tech|news|china|world|finance|sports|ent|mil|game|games|keji|kj|yule|auto|edu|health|history|photo|video|v|wap|mobile|channel|zhuanti)$/i.test(segs[0])) return true;
    return false;
  } catch { return true; }
}

function isEncyclopediaUrl(rawUrl) {
  try {
    const host = new URL(String(rawUrl || "")).hostname.toLowerCase().replace(/^www\./, "");
    return /(^|\.)(baike\.baidu\.com|baike\.sogou\.com|baike\.so\.com|baike\.com|wikipedia\.org|wikiwand\.com)$/i.test(host);
  } catch { return true; }
}

function filterSearchItems(items, query) {
  const q = String(query || "");
  const allowBaike = /(什么是|是什么|含义|定义|意思|原理|区别|怎么读|是谁|哪一年|历史|简介|解释|百科)/.test(q);
  const out = [];
  for (const it of Array.isArray(items) ? items : []) {
    if (!it || !it.title || !/^https?:\/\//i.test(String(it.url || ""))) continue;
    if (isPortalHomepageUrl(it.url)) continue;
    if (!allowBaike && isEncyclopediaUrl(it.url)) continue;
    if (/^(.*官方网站|.*官网)$/i.test(String(it.title).trim())) continue;
    if (!allowBaike && /^(百度百科|维基百科|360百科|搜狗百科)$/i.test(String(it.title).trim())) continue;
    out.push(it);
  }
  return out;
}

/** 解析百度移动版搜索结果页（data-log 里的 mu 是真实文章地址） */
function parseBaiduHtml(html) {
  const out = [];
  const seen = new Set();
  if (typeof html !== "string" || !html) return out;
  const re = /<div[^>]*data-log='([^']+)'[^>]*>/g;
  let m;
  while ((m = re.exec(html)) && out.length < 10) {
    let log;
    try { log = JSON.parse(m[1].replace(/&quot;/g, '"')); } catch { continue; }
    const url = decodeEntities(log.mu || log.url || "");
    if (!/^https?:\/\//i.test(url)) continue;
    const blk = html.slice(m.index, m.index + 7000);
    const tm = /<h3[^>]*>([\s\S]*?)<\/h3>/i.exec(blk);
    const title = decodeEntities(tm ? tm[1] : "").slice(0, 160);
    if (!title) continue;
    let snippet = "";
    const rest = tm ? blk.slice(tm.index + tm[0].length) : blk;
    const sm = /<(?:span|div|p)[^>]+class="[^"]*(?:cos-text-body|content-right|c-abstract|summary|text_|desc|c-color-text)[^"]*"[^>]*>([\s\S]{12,700}?)<\/(?:span|div|p)>/i.exec(rest)
      || /<p[^>]*>([\s\S]{12,500}?)<\/p>/i.exec(rest);
    if (sm) snippet = decodeEntities(sm[1]).slice(0, 260);
    const key = url + "|" + title.slice(0, 30);
    if (seen.has(key)) continue;
    seen.add(key);
    out.push({ title, url, snippet });
  }
  return out;
}

async function baiduWebSearch(query, timeoutMs = 15000) {
  const url = `https://www.baidu.com/s?wd=${encodeURIComponent(query)}`;
  try {
    const res = await fetch(url, {
      method: "GET",
      redirect: "follow",
      signal: AbortSignal.timeout(timeoutMs),
      headers: { "user-agent": SEARCH_UA, "accept": "text/html,application/xhtml+xml", "accept-language": "zh-CN,zh;q=0.9" },
    });
    const html = await res.text().catch(() => "");
    if (!res.ok) return { ok: false, items: [], source: "baidu-web", error: `HTTP ${res.status}` };
    if (/百度安全验证|请输入验证码|网络不给力/.test(html.slice(0, 4000))) return { ok: false, items: [], source: "baidu-web", error: "百度触发安全验证" };
    const items = filterSearchItems(parseBaiduHtml(html), query);
    if (items.length) return { ok: true, items: items.slice(0, 8), source: "baidu-web" };
    return { ok: false, items: [], source: "baidu-web", error: "百度结果里没解析出可用条目" };
  } catch (e) {
    return { ok: false, items: [], source: "baidu-web", error: networkErrorText(e, timeoutMs) };
  }
}

// --- v2.0.6 热点源直连：百度热搜 / 头条热榜 / B站热搜 / IT之家 / 爱范儿 / 少数派 --------
function plainFeedText(raw) {
  let s = String(raw ?? "").replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, "$1");
  s = decodeEntities(s); // 去掉真实 HTML 标签并解码一次
  s = decodeEntities(s); // 兼容 &lt;p&gt; 这种二次转义
  return s.replace(/\s+/g, " ").trim();
}

function rssTagValue(block, tag) {
  const m = new RegExp(`<${tag}(?:\\s[^>]*)?>([\\s\\S]*?)<\\/${tag}>`, "i").exec(block);
  return m ? m[1] : "";
}

function parseRssItems(xml, sourceName) {
  const out = [];
  const s = String(xml || "");
  let blocks = [...s.matchAll(/<item\b[^>]*>([\s\S]*?)<\/item>/gi)].map((m) => m[1]);
  if (!blocks.length) blocks = [...s.matchAll(/<entry\b[^>]*>([\s\S]*?)<\/entry>/gi)].map((m) => m[1]);
  for (const b of blocks.slice(0, 40)) {
    const title = plainFeedText(rssTagValue(b, "title")).slice(0, 160);
    let link = rssTagValue(b, "link");
    if (link) link = link.replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, "$1").trim();
    if (!/^https?:\/\//i.test(link)) {
      const am = /<link[^>]+href=["']([^"']+)["']/i.exec(b);
      if (am) link = am[1];
    }
    link = plainFeedText(link);
    if (!title || !/^https?:\/\//i.test(link)) continue;
    const descRaw = rssTagValue(b, "description") || rssTagValue(b, "summary") || rssTagValue(b, "content:encoded") || rssTagValue(b, "content");
    let snippet = plainFeedText(descRaw).replace(/#欢迎关注爱范儿[\s\S]*$/, "").replace(/查看全文\s*$/, "").trim();
    if (snippet.length >= 180) snippet = snippet.slice(0, 179) + "…";
    if (!snippet && descRaw) snippet = "";
    out.push({ title, url: link, snippet, source: sourceName });
  }
  return out;
}

function parseBaiduHot(json) {
  const out = [];
  const seen = new Set();
  const visit = (arr) => {
    for (const it of Array.isArray(arr) ? arr : []) {
      if (!it || typeof it !== "object") continue;
      const title = plainFeedText(it.word || it.title || it.query || it.name || "");
      if (title && !seen.has(title)) {
        seen.add(title);
        const url = String(it.url || it.rawUrl || it.appUrl || `https://www.baidu.com/s?wd=${encodeURIComponent(title)}`);
        out.push({ title: title.slice(0, 160), url, snippet: plainFeedText(it.desc || it.description || "").slice(0, 160), hot: Number(it.hotScore) || 0, rank: out.length + 1, source: "百度热搜" });
      }
      if (Array.isArray(it.content)) visit(it.content);
    }
  };
  for (const card of Array.isArray(json?.data?.cards) ? json.data.cards : []) {
    if (Array.isArray(card?.content)) visit(card.content);
  }
  return out.slice(0, 50);
}

function parseToutiaoHot(json) {
  const arr = Array.isArray(json?.data) ? json.data : [];
  return arr.map((x, i) => ({
    title: plainFeedText(x?.Title || "").slice(0, 160),
    url: String(x?.Url || ""),
    snippet: "",
    hot: Number(x?.HotValue) || 0,
    rank: i + 1,
    source: "头条热榜",
  })).filter((x) => x.title && /^https?:\/\//i.test(x.url)).slice(0, 50);
}

function parseBilibiliHot(json) {
  const arr = Array.isArray(json?.list) ? json.list : [];
  return arr.map((x, i) => {
    const title = plainFeedText(x?.show_name || x?.keyword || "");
    return { title: title.slice(0, 160), url: `https://search.bilibili.com/all?keyword=${encodeURIComponent(title)}`, snippet: "", hot: Number(x?.heat_score) || 0, rank: i + 1, source: "B站热搜" };
  }).filter((x) => x.title).slice(0, 30);
}

const HOT_SOURCES = [
  { id: "baidu", name: "百度热搜", url: "https://top.baidu.com/api/board?platform=wise&tab=realtime", parse: (txt) => parseBaiduHot(JSON.parse(txt)) },
  { id: "toutiao", name: "头条热榜", url: "https://www.toutiao.com/hot-event/hot-board/?origin=toutiao_pc", parse: (txt) => parseToutiaoHot(JSON.parse(txt)) },
  { id: "bilibili", name: "B站热搜", url: "https://s.search.bilibili.com/main/hotword?limit=30", parse: (txt) => parseBilibiliHot(JSON.parse(txt)) },
  { id: "ithome", name: "IT之家", url: "https://www.ithome.com/rss/", parse: (txt) => parseRssItems(txt, "IT之家") },
  { id: "ifanr", name: "爱范儿", url: "https://www.ifanr.com/feed", parse: (txt) => parseRssItems(txt, "爱范儿") },
  { id: "sspai", name: "少数派", url: "https://sspai.com/feed", parse: (txt) => parseRssItems(txt, "少数派") },
];
const TECH_SOURCE_IDS = ["ithome", "ifanr", "sspai"];

let hotCache = { at: 0, items: [], sources: [] };
function clearHotCache() { hotCache = { at: 0, items: [], sources: [] }; }

function normTitleKey(title) {
  return String(title || "").toLowerCase().replace(/[\s\p{P}\p{S}]+/gu, "").slice(0, 36);
}

async function loadHotItems(force = false) {
  if (!force && hotCache.items.length && Date.now() - hotCache.at < HOT_CACHE_TTL_MS) return hotCache;
  const settled = await Promise.all(HOT_SOURCES.map(async (src) => {
    try {
      const res = await fetch(src.url, {
        method: "GET",
        redirect: "follow",
        signal: AbortSignal.timeout(HOT_FETCH_TIMEOUT_MS),
        headers: { "user-agent": SEARCH_UA, "accept": "application/json,text/html,application/xml,text/xml,*/*", "accept-language": "zh-CN,zh;q=0.9" },
      });
      if (!res || !res.ok) return { id: src.id, name: src.name, items: [], error: `HTTP ${res?.status || "?"}` };
      const txt = await res.text();
      const items = src.parse(txt).map((it) => ({ ...it, sourceId: src.id })).filter((it) => it.title && /^https?:\/\//i.test(it.url));
      return { id: src.id, name: src.name, items };
    } catch (e) {
      return { id: src.id, name: src.name, items: [], error: e?.message || String(e) };
    }
  }));
  const items = [];
  const seenUrl = new Set();
  const seenTitle = new Set();
  for (const s of settled) {
    for (const it of s.items) {
      const uk = String(it.url).slice(0, 220);
      const tk = normTitleKey(it.title);
      if (seenUrl.has(uk) || (tk && seenTitle.has(tk))) continue;
      seenUrl.add(uk);
      if (tk) seenTitle.add(tk);
      items.push(it);
    }
  }
  const sources = settled.filter((s) => s.items.length).map((s) => s.name);
  hotCache = { at: Date.now(), items, sources };
  return hotCache;
}

const QUERY_STOPWORDS = new Set([
  "最新", "最近", "今天", "今日", "现在", "热点", "热搜", "热榜", "热门", "新闻", "趣闻", "新鲜事", "新鲜", "有趣", "好玩", "什么", "有什么", "都", "一下", "再", "搜", "搜索", "搜一下", "查", "查一下", "帮我", "给我", "你", "我", "的", "了", "吗", "呢", "呀", "吧", "呗", "喵", "啊", "哦", "啦", "消息", "快讯", "实时", "排行", "榜单", "发生", "事情", "事", "有", "和", "与", "及", "或者", "随便", "看看", "多", "点", "些", "来点", "吃瓜", "瓜", "关于", "圈", "不要", "按照", "按", "发的",
]);
const TOPIC_ALIASES = [
  ["人工智能", "人工智能"], ["大模型", "大模型"], ["机器人", "机器人"], ["科技圈", "科技"], ["科技", "科技"],
  ["数码", "数码"], ["硬件", "硬件"], ["游戏", "游戏"], ["科学", "科学"], ["太空", "太空"], ["互联网", "互联网"],
  ["手机", "手机"], ["电脑", "电脑"], ["芯片", "芯片"], ["二次元", "二次元"], ["动漫", "动漫"], ["cosplay", "cosplay"],
  ["宠物", "宠物"], ["美食", "美食"], ["汽车", "汽车"], ["电影", "电影"], ["音乐", "音乐"], ["体育", "体育"],
  ["财经", "财经"], ["国际", "国际"], ["军事", "军事"], ["ai", "ai"],
];

function extractKnownTerms(text) {
  const s = String(text || "").toLowerCase();
  const found = [];
  for (const [alias, canonical] of TOPIC_ALIASES) {
    if (s.includes(alias) && !found.includes(canonical)) found.push(canonical);
  }
  const tokens = s.split(/[^\p{L}\p{N}]+/u).filter(Boolean);
  if (tokens.length > 1) {
    for (const tok of tokens) {
      if (tok.length < 2 || /^\d+$/.test(tok) || QUERY_STOPWORDS.has(tok)) continue;
      if (found.some((t) => tok === t || tok.includes(t))) continue;
      let rest = tok;
      for (const t of [...found].sort((a, b) => b.length - a.length)) rest = rest.split(t).join("");
      if (!rest || rest.length > 8 || QUERY_STOPWORDS.has(rest)) continue;
      if (/^(最近|最新|今天|热点|热搜|新闻|趣闻|新鲜事|什么|怎么|哪里|哪个|有哪些|有什么|一些|一点|点|搜|查|看看|说说|讲讲|一下|多|再|都|呗|吧|呀|吗|呢|喵|的|了|消息|快讯|实时|热门|排行|榜单|发生|事情|事|吃瓜|瓜)+$/.test(rest)) continue;
      if (!found.includes(rest)) found.push(rest);
    }
  }
  return found;
}

function isPeripheralTechDesc(term) {
  return /(科技|人工智能|ai|机器人|大模型|数码|硬件|手机|电脑|芯片|游戏|科学|太空|互联网|二次元|动漫|cosplay)/i.test(String(term || ""));
}

function isHotDirectiveQuery(text) {
  return /^(?:热点|热搜|热榜)(?:\s|$)/.test(String(text || "").trim());
}

function isBroadHotQuery(text) {
  const t = String(text || "").trim();
  if (isHotDirectiveQuery(t)) return true;
  return /(热点|热搜|热榜|热门|趣闻|新鲜事|新闻|吃瓜|有什么.{0,4}(趣事|新鲜事|瓜)|最近.{0,6}(发生|事)|今天.{0,6}(发生|事)|科技圈|随便搜|什么都搜|多搜|来点.{0,4}(新闻|趣闻|新鲜事))/i.test(t);
}

function isWebLookupQuery(text) {
  return /(怎么|如何|教程|下载|安装|是什么|是谁|天气|气温|股价|汇率|价格|多少钱|区别|原理|定义|含义|哪年|什么时候|几号|星期几)/i.test(String(text || ""));
}

function termHit(text, term) {
  const t = String(text || "").toLowerCase();
  const w = String(term || "").toLowerCase();
  if (!w) return false;
  if (/^[a-z0-9]+$/i.test(w)) {
    const esc = w.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    return new RegExp(`(^|[^a-z0-9])${esc}([^a-z0-9]|$)`, "i").test(t);
  }
  return t.includes(w);
}

function scoreHotItem(it, terms) {
  let score = 0;
  for (const term of terms) {
    if (termHit(it.title, term)) score += 4;
    if (it.snippet && termHit(it.snippet, term)) score += 1.5;
  }
  return score;
}

function pickDiverse(items, limit, perSource = 2) {
  const groups = new Map();
  for (const it of items) {
    const k = it.sourceId || it.source || "?";
    if (!groups.has(k)) groups.set(k, []);
    groups.get(k).push(it);
  }
  const picked = [];
  const counts = new Map();
  let added = true;
  while (picked.length < limit && added) {
    added = false;
    for (const [k, arr] of groups) {
      if (!arr.length) continue;
      if ((counts.get(k) || 0) >= perSource) continue;
      picked.push(arr.shift());
      counts.set(k, (counts.get(k) || 0) + 1);
      added = true;
      if (picked.length >= limit) break;
    }
  }
  return picked;
}

/** 直接从热点源里挑内容：query 为空/泛化时按多源热榜轮流取；带主题时按关键词匹配 */
async function hotFeedSearch(query, opts = {}) {
  const q = String(query || "").trim();
  const extraTerms = Array.isArray(opts.extraTerms) ? opts.extraTerms : [];
  const terms = [...new Set([...extractKnownTerms(q), ...extraTerms])];
  const cache = await loadHotItems();
  const all = Array.isArray(cache.items) ? cache.items : [];
  const techPreferred = opts.techPreferred === true || terms.some((t) => isPeripheralTechDesc(t));
  const funBoost = opts.kind === "fun" || /(趣闻|新鲜事|好玩|有趣|吃瓜)/.test(q);
  const techBroad = techPreferred && (opts.scheduled === true || opts.broad === true || isHotDirectiveQuery(q) || (isBroadHotQuery(q) && terms.length <= 1));
  const includeBiliFun = funBoost && (techBroad || terms.length === 0 || opts.kind === "fun");
  let pool = all.map((it) => {
    const score = scoreHotItem(it, terms);
    const techBoost = techBroad && TECH_SOURCE_IDS.includes(it.sourceId) ? (score > 0 ? 0 : 0.5) : 0;
    const biliBoost = includeBiliFun && it.sourceId === "bilibili" ? (score > 0 ? 0 : 0.4) : 0;
    return { it, score: score + techBoost + biliBoost };
  }).filter((x) => terms.length === 0 || x.score > 0 || (techBroad && TECH_SOURCE_IDS.includes(x.it.sourceId)) || (includeBiliFun && x.it.sourceId === "bilibili"));
  pool.sort((a, b) => b.score - a.score || (a.it.rank || 99) - (b.it.rank || 99));
  let picked = pickDiverse(pool.map((x) => x.it), SEARCH_MAX_ITEMS, terms.length ? 3 : 2);
  if (picked.length < SEARCH_MAX_ITEMS) {
    let fill = [];
    if (techPreferred) fill = all.filter((it) => TECH_SOURCE_IDS.includes(it.sourceId));
    else if (terms.length === 0 || isHotDirectiveQuery(q)) fill = [...all].sort((a, b) => (a.rank || 99) - (b.rank || 99));
    if (fill.length) {
      const seen = new Set(picked.map((it) => (it.url || it.title) + "|" + normTitleKey(it.title)));
      const more = fill.filter((it) => !seen.has((it.url || it.title) + "|" + normTitleKey(it.title)));
      picked = picked.concat(pickDiverse(more, SEARCH_MAX_ITEMS - picked.length, 2));
    }
  }
  picked = picked.slice(0, SEARCH_MAX_ITEMS);
  const usedSources = [...new Set(picked.map((it) => it.source).filter(Boolean))];
  const sourceLabel = usedSources.length ? "热点源（" + usedSources.join(" / ") + "）" : "热点源";
  const notes = picked.length
    ? [`热点源 ${usedSources.join("、")} 共 ${picked.length} 条`]
    : ["热点源暂时不可用或没有可解析的条目"];
  return { ok: picked.length > 0, items: picked, notes, queries: q ? [q] : [], sourceLabel };
}

function deriveSearchTopicFromHistory(history) {
  const userMsgs = (Array.isArray(history) ? history : [])
    .filter((m) => m && m.role === "user" && typeof m.content === "string" && !m.content.includes("【搜索参考】"))
    .map((m) => m.content).reverse().slice(0, 6);
  for (const msg of userMsgs) {
    const terms = extractKnownTerms(msg);
    if (terms.length) return terms.slice(0, 3).join(" ");
  }
  return "";
}

function resolveChatSearchQuery(userText, history) {
  const raw = String(userText || "");
  let q = searchQueryFromText(raw);
  const rawTerms = extractKnownTerms(raw);
  const qTerms = extractKnownTerms(q);
  const followUp = /不要按照|什么都搜|多搜|随便搜|重新搜|换个搜|再搜|再查|再找/.test(raw);
  const instructionOnly = /不要按照|什么都搜/.test(raw);
  const genericOnly = !q || (!qTerms.length && q.length <= 10 && /^(热点|热搜|热榜|新闻|趣闻|新鲜事|随便|都|多|再|看看|找找|搜搜|搜点|呗|你)/.test(q));
  if (genericOnly || instructionOnly || (followUp && !rawTerms.length)) {
    const topic = deriveSearchTopicFromHistory(history);
    return topic ? "热点 " + topic : "热点";
  }
  return q;
}

/** 从 Bing 搜索结果页 HTML 里提取 { title, url, snippet }（最多 6 条） */
function parseBingHtml(html) {
  const out = [];
  if (typeof html !== "string" || !html) return out;
  const chunks = html.split(/<li[^>]+class="[^"]*b_algo[^"]*"/i).slice(1);
  for (const full of chunks) {
    const blk = full.slice(0, 6000);
    // 两种真实布局都兼容：
    //   经典版：<h2><a href="URL">标题</a></h2>
    //   2026 网页版：<div class="b_algoheader"><a href="URL"><h2>标题</h2></a></div>
    const m = /<h2[^>]*>\s*<a[^>]+href="([^"]+)"[^>]*>([\s\S]*?)<\/a>\s*<\/h2>/i.exec(blk)
      || /<a[^>]+href="([^"]+)"[^>]*>\s*<h2[^>]*>([\s\S]*?)<\/h2>\s*<\/a>/i.exec(blk);
    if (!m) continue;
    const url = decodeEntities(m[1]);
    if (!/^https?:\/\//i.test(url)) continue;
    if (/^(https?:\/\/)?(www\.)?bing\.com\//i.test(url)) continue;
    const title = decodeEntities(m[2]).slice(0, 160);
    let snippet = "";
    const sm = /<p[^>]*>([\s\S]*?)<\/p>/i.exec(blk) || /<div[^>]+class="[^"]*b_lineclamp[^"]*"[^>]*>([\s\S]*?)<\/div>/i.exec(blk);
    if (sm) snippet = decodeEntities(sm[1]).slice(0, 300);
    if (title) out.push({ title, url, snippet });
    if (out.length >= 6) break;
  }
  // 兜底：有的页面没有 b_algo 类名，就找所有 h2>a 链接
  if (!out.length) {
    const re = /<h2[^>]*>\s*<a[^>]+href="(https?:\/\/[^"]+)"[^>]*>([\s\S]*?)<\/a>\s*<\/h2>/gi;
    let mm;
    while ((mm = re.exec(html)) && out.length < 6) {
      const url = decodeEntities(mm[1]);
      if (/bing\.com|microsoft\.com\/zh-cn\/(search|rewards)/i.test(url)) continue;
      out.push({ title: decodeEntities(mm[2]).slice(0, 160), url, snippet: "" });
    }
  }
  return out;
}

async function bingWebSearch(query, timeoutMs = 15000) {
  const q = encodeURIComponent(query);
  const hosts = [`https://www.bing.com/search?q=${q}&setlang=zh-Hans&cc=cn`, `https://cn.bing.com/search?q=${q}&setlang=zh-Hans&cc=cn`];
  let lastErr = "";
  for (const url of hosts) {
    try {
      const res = await fetch(url, {
        method: "GET",
        redirect: "follow",
        signal: AbortSignal.timeout(timeoutMs),
        headers: {
          "user-agent": SEARCH_UA,
          "accept": "text/html,application/xhtml+xml",
          "accept-language": "zh-CN,zh;q=0.9,en;q=0.6",
        },
      });
      const html = await res.text().catch(() => "");
      if (!res.ok) { lastErr = `HTTP ${res.status}`; continue; }
      const raw = parseBingHtml(html);
      const items = filterSearchItems(raw, query);
      if (items.length) return { ok: true, items, source: "bing-web", url };
      lastErr = raw.length ? "结果全是门户首页或百科词条" : "页面里没解析出结果";
    } catch (e) {
      lastErr = networkErrorText(e, timeoutMs);
    }
  }
  return { ok: false, items: [], source: "bing-web", error: lastErr || "搜索失败" };
}

async function bingApiSearch(query, sc, timeoutMs = 15000) {
  const key = String(sc.apiKey || "").trim();
  if (!key) throw new Error("没填 Bing API Key");
  let base = trimUrl(sc.endpoint) || "https://api.bing.microsoft.com/v7.0/search";
  const url = base + (base.includes("?") ? "&" : "?") + `q=${encodeURIComponent(query)}&count=6&mkt=zh-CN`;
  const res = await fetch(url, { method: "GET", signal: AbortSignal.timeout(timeoutMs), headers: { "Ocp-Apim-Subscription-Key": key, "accept": "application/json" } });
  const json = await res.json().catch(() => null);
  if (!res.ok) throw new Error(httpErrorText(res.status, json, ""));
  const vals = Array.isArray(json?.webPages?.value) ? json.webPages.value : [];
  const items = vals.map((v) => ({ title: decodeEntities(v?.name || "").slice(0, 160), url: String(v?.url || ""), snippet: decodeEntities(v?.snippet || "").slice(0, 300) })).filter((x) => x.title && /^https?:\/\//i.test(x.url)).slice(0, 6);
  return { ok: items.length > 0, items, source: "bing-api", error: items.length ? "" : "Bing API 没有返回结果" };
}

async function searxngSearch(query, sc, timeoutMs = 15000) {
  let base = trimUrl(sc.endpoint);
  if (!base) throw new Error("没填 SearXNG 地址");
  const url = (/\/search$/i.test(base) ? base : base + "/search") + `?q=${encodeURIComponent(query)}&format=json&language=zh-CN`;
  const headers = { "accept": "application/json" };
  if (sc.apiKey) headers["authorization"] = "Bearer " + sc.apiKey;
  const res = await fetch(url, { method: "GET", signal: AbortSignal.timeout(timeoutMs), headers });
  const json = await res.json().catch(() => null);
  if (!res.ok) throw new Error(httpErrorText(res.status, json, ""));
  const arr = Array.isArray(json?.results) ? json.results : [];
  const items = arr.map((v) => ({ title: decodeEntities(v?.title || "").slice(0, 160), url: String(v?.url || ""), snippet: decodeEntities(v?.content || "").slice(0, 300) })).filter((x) => x.title && /^https?:\/\//i.test(x.url)).slice(0, 6);
  return { ok: items.length > 0, items, source: "searxng", error: items.length ? "" : "SearXNG 没有返回结果" };
}

function searchSourceLabel(cfg, source) {
  const s = String(source || "").trim();
  if (s === "baidu-web") return "百度网页搜索";
  if (s === "bing-web") return "Bing 网页搜索";
  if (s === "bing-api") return "Bing Web Search API";
  if (s === "searxng") return "SearXNG";
  if (s) return s;
  const p = cfg?.search?.provider || "builtin";
  if (p === "bing-api") return "Bing Web Search API";
  if (p === "searxng") return "SearXNG";
  return "内置搜索（百度 + Bing 网页）";
}

/** 按配置选搜索后端：自定义（bing-api / searxng）优先；内置时先百度网页搜索，再 Bing 网页搜索 */
async function webSearch(query, cfg) {
  const q = String(query || "").trim();
  const sc = isObj(cfg?.search) ? cfg.search : {};
  const provider = String(sc.provider || "builtin").trim().toLowerCase();
  if (q) {
    if (provider === "bing-api") {
      try {
        const r = await bingApiSearch(q, sc);
        if (r.ok) return { ...r, sourceLabel: "Bing Web Search API" };
      } catch (e) { logLine("[search] Bing API 失败，改用内置网页搜索: " + (e?.message || e)); }
    } else if (provider === "searxng") {
      try {
        const r = await searxngSearch(q, sc);
        if (r.ok) return { ...r, sourceLabel: "SearXNG" };
      } catch (e) { logLine("[search] SearXNG 失败，改用内置网页搜索: " + (e?.message || e)); }
    }
  }
  // 内置：先百度（中文结果更懂“最新/趣闻”，且直接给真实文章 URL），失败或全是门户/百科再换 Bing
  const bd = await baiduWebSearch(q);
  if (bd.ok) return { ...bd, sourceLabel: "百度网页搜索" };
  const bg = await bingWebSearch(q);
  if (bg.ok) return { ...bg, sourceLabel: "Bing 网页搜索" };
  return { ...bg, sourceLabel: "内置搜索（百度 + Bing）", error: bg.error || bd.error || "搜索失败" };
}

/** 解析模型回复里的搜索/热点指令：[SEARCH: 关键词] / [HOT: 主题] / [搜索: ...]（最多 2 个） */
function extractSearchDirectives(text) {
  const out = [];
  const seen = new Set();
  const re = /\[(SEARCH|HOT|搜索|搜|热点|热榜)\s*[:：]\s*([^\]\n]{0,80})\]/gi;
  let m;
  while ((m = re.exec(String(text || ""))) && out.length < SEARCH_MAX_PER_GEN) {
    const kind = m[1].toUpperCase();
    let q = m[2].trim().replace(/\s+/g, " ");
    if (!q) {
      if (/^(HOT|热点|热榜)$/i.test(kind)) q = "热点";
      else continue;
    }
    if (/^(HOT|热点|热榜)$/i.test(kind) && !/^(热点|热搜|热榜)/.test(q)) q = "热点 " + q;
    if (q && !seen.has(q)) { seen.add(q); out.push(q); }
  }
  return out;
}

/** 去掉回复里的搜索/热点指令，避免把 [SEARCH: ...] / [HOT: ...] 原样发给用户 */
function stripSearchDirectives(text) {
  return String(text || "")
    .replace(/\[(?:SEARCH|HOT|搜索|搜|热点|热榜)\s*[:：]\s*[^\]\n]{0,80}\]/gi, "")
    .replace(/[ \t]+\n/g, "\n")
    .replace(/\n{3,}/g, "\n\n")
    .trim();
}

/** 判断普通聊天消息是否明显在让 AI 搜索/查最新信息 */
function looksLikeSearchRequest(text) {
  const t = String(text || "").trim();
  if (!t || t.startsWith("/")) return false;
  if (/(搜一下|搜一搜|搜搜|搜下|搜点|搜个|搜索|联网|上网查|网上查|帮我查|查一下|查一查|查查|查下|核实|求证|再搜|重新搜|换个搜|来点.*(新闻|趣闻|新鲜事))/.test(t)) return true;
  const fresh = /(最新|实时|最近|近期|今天|今日|本周|热点|热搜|热榜|新闻|趣闻|新鲜事|快讯|天气|气温|股价|汇率|价格|多少钱|发生了什么|是哪天|什么时候)/.test(t);
  const questionish = /(什么|哪|谁|多少|怎么|如何|吗|么|呢|？|\?|发生|消息|情况|新闻|热点|趣闻|新鲜事|天气|股价|价格|最新|最近|来点|搜)/.test(t);
  return fresh && questionish;
}

/** 从用户消息里提取搜索关键词（去掉“帮我搜一下/再搜一下”等前缀，最多 80 字） */
function searchQueryFromText(text) {
  let q = String(text || "").trim()
    .replace(/^(请|麻烦)?(你)?(再|重新|继续)?(帮我|给我|去|能不能|可以)?\s*(联网|上网|网上)?\s*(搜一下|搜一搜|搜搜|搜下|搜点|搜个|搜索一下|搜索|查一下|查一查|查查|查下|核实一下|核实)\s*/, "")
    .replace(/^(一下|下|点|些)\s*/, "")
    .replace(/^[：:，,\s]+/, "")
    .replace(/(呗|吧|呀|啊|嘛|喵|哦|啦)+$/, "")
    .replace(/[。！？!?～~…\s]+$/g, "")
    .trim();
  if (!q) q = String(text || "").trim();
  return q.slice(0, 80);
}

/** 普通聊天执行搜索：最多 remaining 条查询词；热点/趣闻类直连热点源，具体问题走百度/Bing 网页搜索 */
async function searchForChat(cfg, queries, remaining, opts = {}) {
  const max = Math.max(0, Math.min(Number(remaining) || 0, SEARCH_MAX_PER_GEN));
  const unique = [];
  for (const q0 of Array.isArray(queries) ? queries : [queries]) {
    const q = String(q0 || "").trim().replace(/\s+/g, " ").slice(0, 80);
    if (q && !unique.includes(q) && unique.length < max) unique.push(q);
  }
  const items = [];
  const notes = [];
  const srcLabels = [];
  const seen = new Set();
  const seenTitle = new Set();
  const pushItems = (arr, maxAdd = SEARCH_MAX_ITEMS) => {
    let added = 0;
    for (const it of Array.isArray(arr) ? arr : []) {
      if (items.length >= SEARCH_MAX_ITEMS || added >= maxAdd) break;
      const k = it.url || it.title;
      const tk = normTitleKey(it.title);
      if (!k || seen.has(k) || (tk && seenTitle.has(tk))) continue;
      seen.add(k);
      if (tk) seenTitle.add(tk);
      items.push(it);
      added++;
    }
  };
  const addSource = (label) => { if (label && !srcLabels.includes(label)) srcLabels.push(label); };
  for (const q of unique) {
    if (items.length >= SEARCH_MAX_ITEMS) break;
    const hotDirective = isHotDirectiveQuery(q);
    const broadHot = isBroadHotQuery(q);
    const lookup = isWebLookupQuery(q);
    const terms = extractKnownTerms(q);
    const genericHot = broadHot && terms.length <= 1;
    const fallbackHotOnly = hotDirective || genericHot; // 泛热点/热搜：热点源优先，拿不到才退回网页搜索
    const hotWanted = hotDirective || (!lookup && (broadHot || terms.length > 0));
    const webWanted = !fallbackHotOnly;
    let hotRes = null, webRes = null;
    if (hotWanted && webWanted) {
      [hotRes, webRes] = await Promise.all([
        hotFeedSearch(q).catch((e) => ({ ok: false, items: [], error: String(e?.message || e) })),
        webSearch(q, cfg).catch((e) => ({ ok: false, items: [], error: String(e?.message || e) })),
      ]);
    } else if (hotWanted) {
      hotRes = await hotFeedSearch(q).catch((e) => ({ ok: false, items: [], error: String(e?.message || e) }));
    } else {
      webRes = await webSearch(q, cfg).catch((e) => ({ ok: false, items: [], error: String(e?.message || e) }));
    }
    const qHot = hotRes?.ok && hotRes.items?.length ? hotRes.items : [];
    const qWeb = webRes?.ok && webRes.items?.length ? webRes.items : [];
    if (qHot.length) {
      notes.push(`「${q}」热点源 ${qHot.length} 条`);
      addSource(hotRes.sourceLabel);
    } else if (hotWanted) {
      notes.push(`「${q}」热点源没查到${hotRes?.error ? "（" + hotRes.error + "）" : ""}`);
    }
    if (qWeb.length) {
      notes.push(`「${q}」网页搜索 ${qWeb.length} 条`);
      addSource(webRes.sourceLabel || searchSourceLabel(cfg, webRes.source));
    } else if (webWanted) {
      notes.push(`「${q}」网页搜索没查到${webRes?.error ? "（" + webRes.error + "）" : ""}`);
    }
    if (qHot.length && qWeb.length) {
      // 泛热点/趣闻类以热点源为主（留出 4 条给网页搜索补充），“AI 机器人 翻车”这种具体事件以网页搜索为主
      if (broadHot || hotDirective) { pushItems(qHot, 6); pushItems(qWeb); }
      else { pushItems(qWeb, 6); pushItems(qHot); }
    } else {
      if (qHot.length) pushItems(qHot);
      if (qWeb.length) pushItems(qWeb);
    }
    // 泛热点/热搜但热点源没拿到内容 → 退回网页搜索兜底
    if (fallbackHotOnly && (!hotRes || !hotRes.ok || !hotRes.items?.length)) {
      const wr = await webSearch(q, cfg).catch((e) => ({ ok: false, items: [], error: String(e?.message || e) }));
      if (wr.ok && wr.items?.length) {
        notes.push(`「${q}」网页兜底 ${wr.items.length} 条`);
        addSource(wr.sourceLabel || searchSourceLabel(cfg, wr.source));
        pushItems(wr.items);
      } else {
        notes.push(`「${q}」网页兜底也没查到${wr?.error ? "（" + wr.error + "）" : ""}`);
      }
    }
  }
  logLine(`[search] 普通聊天搜索完成：${notes.join("；") || "没有查询词"}`);
  return { queries: unique, items, notes, sourceLabel: srcLabels.join(" + ") };
}

/** 把普通聊天搜索结果拼成给模型看的「搜索参考」段落 */
function buildChatSearchBlock(sr, cfg, auto) {
  const src = sr?.sourceLabel || searchSourceLabel(cfg);
  const queries = Array.isArray(sr?.queries) ? sr.queries : [];
  const items = Array.isArray(sr?.items) ? sr.items : [];
  if (items.length) {
    const lines = items.map((it, i) => `${i + 1}. ${it.source ? "[" + it.source + "] " : ""}${it.title}${it.snippet ? " — " + it.snippet : ""}${it.url ? " (" + it.url + ")" : ""}`);
    return `\n\n【搜索参考】来源：${src}；${auto ? "系统已根据你的消息自动执行联网搜索" : "系统已执行你请求的联网搜索"}；搜索词：${queries.join(" / ")}；共 ${items.length} 条（可能不完整或过期，请自行判断，只引用你确信真实且出现在下面的链接）：\n${lines.join("\n")}`;
  }
  return `\n\n【搜索参考】系统尝试联网搜索（${queries.join(" / ") || "无查询词"}），但没有拿到可用结果（${(sr?.notes || []).join("；") || "搜索失败"}）。如果查不到就如实说明，不要编造新闻、链接或来源。`;
}

// ---------------------------------------------------------------------------
// 定时主动消息（由 config.wechat.scheduled 驱动）
// ---------------------------------------------------------------------------
function buildScheduledPrompt(kind, cfg, now = new Date()) {
  const s = cfg.wechat.scheduled;
  const range = kind === "fun" ? s.funCount : s.chatCount;
  const [a, b] = normRange(range, kind === "fun" ? 2 : 1, kind === "fun" ? 3 : 2);
  const count = a === b ? `${a}` : `${a} 到 ${b}`;
  const topics = String(s.searchTopics || "").trim() || DEFAULT_SEARCH_TOPICS;
  const req = s.requireSources !== false;
  const src = req ? "，每条附上真实来源（媒体名或链接，必须来自参考里出现过的）" : "";
  const pick = req ? "今天或近期发生、而且参考里确实有可靠来源的有趣事情" : "今天或近期发生、而且参考里确实提到的有趣事情";
  const maxChars = kind === "fun" ? 300 : 200;
  const dl = dateLabel(now);
  if (kind === "fun") {
    return `现在是 ${nowLabel(now)}（${dl}）。根据下面附带的「搜索参考」，挑 ${count} 件${pick}，用轻松可爱的口吻在微信里列出来，并简单解释每件为什么有趣${src}。方向偏好：${topics}。不要用 Markdown，可以分行，不超过 ${maxChars} 字。如果参考里找不到可靠的新鲜事，就老实说今天没查到，不要编造。只输出消息正文，不要解释你在做什么。`;
  }
  return `现在是 ${nowLabel(now)}（${dl}）。根据下面附带的「搜索参考」，挑 ${count} 件${pick}，用轻松可爱的口吻在微信里列出来，并简单解释一下为什么有趣${src}。方向偏好：${topics}。不要用 Markdown，可以分行，不超过 ${maxChars} 字。如果参考里找不到可靠的新鲜事，就老实说今天没查到，不要编造。只输出消息正文，不要解释你在做什么。`;
}

/** 从 searchTopics 里抽出搜索关键词（纯函数） */
function topicKeywords(topics) {
  const t = String(topics || "").trim() || DEFAULT_SEARCH_TOPICS;
  const inside = /[（(]([^）)]+)[）)]/.exec(t);
  const head = t.split(/[（(，,。；;]/)[0].replace(/为主.*$/, "").trim();
  const kw = [];
  if (head) kw.push(head);
  if (inside) for (const x of inside[1].split(/[、,，/]/)) { const s2 = x.trim(); if (s2 && s2.length <= 12) kw.push(s2); }
  const clean = [...new Set(kw.filter(Boolean))];
  return clean.length ? clean.slice(0, 6) : ["科技", "新闻"];
}

/** 每次生成最多 2 条搜索词（纯函数）：热点源失败时给网页搜索兜底用 */
function buildSearchQueries(kind, cfg, now = new Date()) {
  const kw = topicKeywords(cfg?.wechat?.scheduled?.searchTopics);
  const a = kw[0], b = kw[1] || "科技";
  if (kind === "fun") {
    return [`${a} 最新 趣闻 新鲜事`, `${a} ${b} 最新 热点 新闻`];
  }
  return [`${a} 最新 消息 热点`, `${a} ${b} 最新 新闻 快讯`];
}

function buildScheduledUserPrompt(kind, cfg, now, queries, picked, notes, srcLabel) {
  const head = buildScheduledPrompt(kind, cfg, now);
  let block;
  if (Array.isArray(picked) && picked.length) {
    const lines = picked.map((it, i) => `${i + 1}. ${it.source ? "[" + it.source + "] " : ""}${it.title}${it.snippet ? " — " + it.snippet : ""}${it.url ? " (" + it.url + ")" : ""}`);
    block = `\n\n【搜索参考】来源：${srcLabel || searchSourceLabel(cfg)}；搜索词：${(queries || []).join(" / ")}；共 ${picked.length} 条（可能不完整或过期，请自行判断，只引用你确信真实且出现在下面的链接）：\n${lines.join("\n")}`;
  } else {
    block = `\n\n【搜索参考】这次搜索没有拿到可用结果（${(notes || []).join("；") || "搜索失败"}）。如果没有办法确认近期的新鲜事，请直接如实说没查到，不要编造新闻、链接或来源。`;
  }
  return head + block;
}

function computeNextSlot(cfg, now = new Date()) {
  const s = cfg?.wechat?.scheduled;
  if (!s || s.enabled === false) return null;
  const funSet = new Set((Array.isArray(s.funSlots) ? s.funSlots : []).map(parseHHMM).filter((v) => v !== null));
  const all = new Set(funSet);
  if (s.everyHalfHour !== false) for (let m = 0; m < 1440; m += 30) all.add(m);
  const minutes = [...all].sort((a, b) => a - b);
  if (!minutes.length) return null;
  for (let d = 0; d < 3; d++) {
    const dayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate() + d, 0, 0, 0, 0);
    for (const m of minutes) {
      const t = new Date(dayStart.getTime() + m * 60000);
      if (t.getTime() <= now.getTime()) continue;
      if (isQuietHour(Math.floor(m / 60), s.quietStart, s.quietEnd)) continue;
      const hh = pad2(Math.floor(m / 60));
      const mm = pad2(m % 60);
      return {
        time: t,
        minuteOfDay: m,
        kind: funSet.has(m) ? "fun" : "chat",
        label: `${t.getFullYear()}-${pad2(t.getMonth() + 1)}-${pad2(t.getDate())} ${hh}:${mm}`,
      };
    }
  }
  return null;
}

let schedTimer = null;
let nextSlotInfo = null;
let schedulerRunning = false;

function clearScheduleTimer() {
  if (schedTimer) { clearTimeout(schedTimer); schedTimer = null; }
}

function refreshSchedule() {
  clearScheduleTimer();
  const cfg = readConfig();
  nextSlotInfo = computeNextSlot(cfg, new Date());
  if (!nextSlotInfo) return;
  if (!bridgeStarted || !bot) return; // 未登录 / 桥接没跑：只更新展示，不设定时器
  const delay = Math.max(500, nextSlotInfo.time.getTime() - Date.now());
  const target = nextSlotInfo;
  schedTimer = setTimeout(async () => {
    schedTimer = null;
    try {
      await fireScheduled(target.kind);
    } catch (e) {
      logLine("[wechat] 定时任务异常: " + (e?.message || e));
    }
    refreshSchedule();
  }, delay);
  logLine(`[wechat] 下一条定时消息: ${target.label} (${target.kind === "fun" ? "今日趣事" : "闲聊"})，${Math.round(delay / 1000)}s 后`);
}

async function generateScheduledText(kind, cfg) {
  const prov = activeProvider(cfg);
  if (!prov) throw new Error("还没有配置模型 API（去控制台「API 配置」页添加）");
  const model = resolveDefaultModel(prov);
  if (!model) throw new Error("API 配置里还没有模型");
  const now = new Date();
  const queries = buildSearchQueries(kind, cfg, now).slice(0, SEARCH_MAX_PER_GEN);
  const picked = [];
  const notes = [];
  const seen = new Set();
  const srcLabels = [];
  const pushItems = (arr) => {
    for (const it of Array.isArray(arr) ? arr : []) {
      if (picked.length >= SEARCH_MAX_ITEMS) break;
      const k = it.url || it.title;
      if (!k || seen.has(k)) continue;
      seen.add(k);
      picked.push(it);
    }
  };
  const addSource = (label) => { if (label && !srcLabels.includes(label)) srcLabels.push(label); };
  // v2.0.6：定时趣事先直接读热点源（IT之家/爱范儿/少数派 RSS + 百度/头条/B站热榜），比 Bing 抓门户首页可靠得多
  let hot = null;
  try {
    const topicTerms = [...new Set(topicKeywords(cfg?.wechat?.scheduled?.searchTopics).flatMap((k) => extractKnownTerms(k)))];
    hot = await hotFeedSearch(kind === "fun" ? "热点 科技 趣闻" : "热点 科技 新闻", {
      scheduled: true,
      techPreferred: true,
      kind,
      extraTerms: topicTerms,
    });
    if (hot.ok && hot.items.length) {
      notes.push(`热点源 ${hot.items.length} 条`);
      addSource(hot.sourceLabel);
      pushItems(hot.items);
    } else {
      notes.push(...(hot.notes || ["热点源为空"]));
    }
  } catch (e) {
    notes.push("热点源失败（" + String(e?.message || e).slice(0, 80) + "）");
  }
  // 兜底：热点源拿不到足够内容时再走网页搜索（百度优先）
  if (picked.length < 3) {
    for (const q of queries) {
      const r = await webSearch(q, cfg);
      if (r.ok && r.items.length) {
        notes.push(`「${q}」网页搜索 ${r.items.length} 条`);
        addSource(r.sourceLabel || searchSourceLabel(cfg, r.source));
        pushItems(r.items);
      } else {
        notes.push(`「${q}」网页搜索没查到（${r.error || "空结果"}）`);
      }
      if (picked.length >= SEARCH_MAX_ITEMS) break;
    }
  }
  logLine(`[search] ${kind} 搜索完成：${notes.join("；")}`);
  const userPrompt = buildScheduledUserPrompt(kind, cfg, now, queries, picked, notes, srcLabels.join(" + ") || searchSourceLabel(cfg));
  const messages = [
    { role: "system", content: cfg.wechat.systemPrompt + "\n\n" + SCHEDULED_SYSTEM_HINT },
    { role: "user", content: userPrompt },
  ];
  const r = await callModel(prov, model, messages, { timeoutMs: 150000 });
  if (!r.ok) throw new Error(r.error);
  let text = String(r.text || "").trim();
  if (!text) throw new Error("模型没有返回内容");
  if (text.length > 900) text = text.slice(0, 900) + "…";
  return text;
}

async function fireScheduled(kind) {
  if (schedulerRunning) { logLine("[wechat] 上一条定时消息还在生成，跳过本次"); return; }
  const cfg = readConfig();
  const s = cfg.wechat.scheduled;
  if (!s.enabled) { logLine("[wechat] 定时推送已关闭，跳过"); return; }
  const now = new Date();
  if (isQuietHour(now.getHours(), s.quietStart, s.quietEnd)) { logLine("[wechat] 安静时段，跳过 " + nowLabel(now)); return; }
  schedulerRunning = true;
  try {
    const text = await generateScheduledText(kind, cfg);
    if (!bot) throw new Error("桥接未运行（未登录？）");
    await bot.sendMessage(text);
    logLine(`[wechat] 定时消息(${kind})已发送 @ ${nowLabel()}: ${text.slice(0, 60).replace(/\s+/g, " ")}`);
  } catch (e) {
    logLine(`[wechat] 定时消息发送失败 @ ${nowLabel()}: ${e?.message || e}`);
  } finally {
    schedulerRunning = false;
  }
}

// ---------------------------------------------------------------------------
// 微信账号 / 登录管理
// ---------------------------------------------------------------------------
function stateDir() {
  return process.env.OPENCLAW_STATE_DIR?.trim() || path.join(process.env.HOME || "/root", ".openclaw");
}
function listAccounts() {
  try {
    const p = path.join(stateDir(), "openclaw-weixin", "accounts.json");
    const arr = JSON.parse(fs.readFileSync(p, "utf8"));
    return Array.isArray(arr) ? arr.filter((x) => typeof x === "string" && x.trim()) : [];
  } catch { return []; }
}
function currentAccount() {
  const ids = listAccounts();
  if (ids.length) return ids[0];
  return loginState.account || null;
}
function safeIsLoggedIn() {
  try { return !!isLoggedIn(); } catch { return false; }
}

const loginState = {
  status: "idle", // idle | wait | scaned | need_verifycode | connected | expired | error
  message: "还没有登录微信 ClawBot",
  account: null,
  qrPng: null, // base64 (不带 data: 前缀)
  qrUrl: null,
  qrVersion: 0,
  updatedAt: Date.now(),
};
function setLogin(status, message, extra) {
  const changed = loginState.status !== status || loginState.message !== message;
  loginState.status = status;
  loginState.message = message || "";
  if (extra && typeof extra === "object") Object.assign(loginState, extra);
  loginState.updatedAt = Date.now();
  if (changed) logLine(`[login] 状态: ${status}${message ? " - " + message : ""}`);
}

let loginAbort = null;
let loginRunning = false;
let pendingVerify = null; // { retry, resolve, reject }

// 拦截 SDK 内部的 qrcode-terminal 输出 -> 生成 PNG 给 App 显示
function installQrHook() {
  qt.generate = function (text, opts, cb) {
    if (typeof opts === "function") { cb = opts; opts = {}; }
    captureQr(String(text)).catch((e) => logLine("[login] 生成二维码图片失败: " + (e?.message || e)));
    // 不往终端/日志打印 ASCII 二维码；回调里回空串，避免 SDK 等待
    if (typeof cb === "function") { try { cb(""); } catch {} return; }
    return undefined;
  };
}
async function captureQr(url) {
  const buf = await qrcode.toBuffer(url, { width: 480, margin: 2 });
  loginState.qrPng = buf.toString("base64");
  loginState.qrUrl = url;
  loginState.qrVersion = (loginState.qrVersion || 0) + 1;
  loginState.updatedAt = Date.now();
  if (loginState.status === "expired" || loginState.status === "idle" || loginState.status === "error") {
    setLogin("wait", "二维码已更新，请用微信扫码");
  } else if (loginState.status === "wait") {
    loginState.message = "等待扫码…（二维码约 1 分钟有效，过期会自动刷新）";
  }
  logLine(`[login] 二维码已生成/刷新 v${loginState.qrVersion}`);
}

// 拦截 fetch 响应，读取 SDK 轮询二维码状态的原始 status（wait/scaned/need_verifycode/...）
function installFetchSniffer() {
  if (globalThis.__clawbotFetchPatched) return;
  const orig = globalThis.fetch;
  globalThis.fetch = async function (input, init) {
    const res = await orig.call(this, input, init);
    try {
      const url = typeof input === "string" ? input : (input && input.url) || String(input || "");
      if (url.includes("get_qrcode_status")) {
        res.clone().json().then((j) => { try { onQrPollStatus(j && j.status); } catch {} }).catch(() => {});
      }
    } catch {}
    return res;
  };
  globalThis.__clawbotFetchPatched = true;
}
function onQrPollStatus(s) {
  if (!s || !loginRunning) return;
  if (s === "wait") {
    if (loginState.status === "wait" && !loginState.message) loginState.message = "等待扫码…";
  } else if (s === "scaned" || s === "scaned_but_redirect") {
    if (loginState.status !== "connected") setLogin("scaned", "已扫码，请在手机微信上确认");
  } else if (s === "need_verifycode") {
    if (loginState.status !== "need_verifycode") setLogin("need_verifycode", pendingVerify?.retry ? "验证码不匹配，请重新输入" : "请输入手机微信上显示的数字验证码");
  } else if (s === "expired") {
    setLogin("wait", "二维码已过期，正在自动刷新…");
  } else if (s === "verify_code_blocked") {
    setLogin("wait", "验证码错误次数过多，正在刷新二维码…");
  } else if (s === "confirmed") {
    setLogin("connected", "已确认登录，正在保存账号…");
  } else if (s === "binded_redirect") {
    setLogin("connected", "该微信已经连接过本项目");
  }
}

function makeVerifyHandler() {
  return ({ retry, signal }) => new Promise((resolve, reject) => {
    if (signal?.aborted) { reject(signal.reason || new Error("aborted")); return; }
    setLogin("need_verifycode", retry ? "验证码不匹配，请重新输入" : "请输入手机微信上显示的数字验证码");
    const cleanup = () => { if (pendingVerify) pendingVerify = null; };
    const timer = setTimeout(() => { cleanup(); reject(new Error("等待验证码超时")); }, 120_000);
    const onAbort = () => { clearTimeout(timer); cleanup(); reject(signal.reason || new Error("aborted")); };
    try { signal?.addEventListener("abort", onAbort, { once: true }); } catch {}
    pendingVerify = {
      retry: !!retry,
      resolve: (code) => { clearTimeout(timer); try { signal?.removeEventListener("abort", onAbort); } catch {} cleanup(); resolve(code); },
      reject: (e) => { clearTimeout(timer); try { signal?.removeEventListener("abort", onAbort); } catch {} cleanup(); reject(e); },
    };
  });
}

async function beginLogin() {
  if (loginAbort) {
    const old = loginAbort;
    loginAbort = null;
    loginRunning = false;
    try { old.abort(new Error("restarted")); } catch {}
  }
  if (pendingVerify) { try { pendingVerify.reject(new Error("restarted")); } catch {} pendingVerify = null; }
  const ac = new AbortController();
  loginAbort = ac;
  loginRunning = true;
  loginState.qrPng = null;
  loginState.qrUrl = null;
  setLogin("wait", "正在获取登录二维码…");
  logLine("[login] 开始扫码登录流程");
  try {
    const accountId = await login({
      timeoutMs: 480_000,
      abortSignal: ac.signal,
      log: (m) => {
        const t = String(m ?? "").trim();
        if (t) logLine("[login] " + t.replace(/\n+/g, " "));
      },
      onVerifyCode: makeVerifyHandler(),
    });
    if (loginAbort !== ac) return; // 已被新的登录/退出取代
    loginAbort = null;
    loginRunning = false;
    loginState.account = accountId;
    setLogin("connected", `已连接：${accountId}`, { account: accountId });
    logLine(`[login] 登录成功: ${accountId}`);
    startBridge();
    refreshSchedule();
  } catch (e) {
    if (loginAbort !== ac) return;
    loginAbort = null;
    loginRunning = false;
    const msg = String(e?.message || e || "登录失败");
    if (ac.signal.aborted || /timeout|abort|超时|过期/i.test(msg)) setLogin("expired", "登录超时或二维码已失效，请重新获取二维码");
    else setLogin("error", msg.slice(0, 300));
    logLine("[login] 登录失败: " + msg);
  }
}

function doLogout() {
  if (loginAbort) {
    const ac = loginAbort;
    loginAbort = null;
    loginRunning = false;
    try { ac.abort(new Error("logout")); } catch {}
  }
  if (pendingVerify) { try { pendingVerify.reject(new Error("logout")); } catch {} pendingVerify = null; }
  stopBridge();
  try {
    logout({ log: (m) => logLine("[logout] " + String(m ?? "").trim()) });
  } catch (e) {
    logLine("[logout] SDK logout 出错: " + (e?.message || e));
  }
  loginState.qrPng = null;
  loginState.qrUrl = null;
  loginState.account = null;
  setLogin("idle", "已退出登录（本机保存的 ClawBot 微信登录凭据已清空，需要重新扫码）");
  refreshSchedule();
}

// ---------------------------------------------------------------------------
// 桥接生命周期（支持进程内停止 / 重启，不退出进程）
// ---------------------------------------------------------------------------
let bot = null;
let bridgeAbort = null;
let bridgeStarted = false;
let bridgeStartedAt = null;
let bridgeRestartTimer = null;

function stopBridge() {
  if (bridgeRestartTimer) { clearTimeout(bridgeRestartTimer); bridgeRestartTimer = null; }
  if (bridgeAbort) {
    const ac = bridgeAbort;
    bridgeAbort = null;
    try { ac.abort(new Error("stop")); } catch {}
  }
  bot = null;
  bridgeStarted = false;
  clearScheduleTimer();
}
function scheduleBridgeRestart() {
  if (bridgeRestartTimer) return;
  bridgeRestartTimer = setTimeout(() => {
    bridgeRestartTimer = null;
    if (!bridgeAbort && safeIsLoggedIn()) startBridge();
  }, 8000);
}
function startBridge() {
  if (bridgeAbort) return;
  if (!safeIsLoggedIn()) return;
  const ac = new AbortController();
  bridgeAbort = ac;
  try {
    const b = start(agent, { abortSignal: ac.signal, log: (...a) => logLine("[weixin] " + a.map(String).join(" ")) });
    bot = b;
    bridgeStarted = true;
    bridgeStartedAt = nowLabel();
    logLine(`[wechat] ClawBot 桥接已启动 (account=${currentAccount() || "?"})`);
    b.wait()
      .then(() => logLine("[wechat] 桥接监控已结束"))
      .catch((e) => logLine("[wechat] 桥接监控异常: " + (e?.message || e)))
      .finally(() => {
        if (bridgeAbort === ac) {
          bridgeAbort = null;
          bot = null;
          bridgeStarted = false;
          clearScheduleTimer();
          if (safeIsLoggedIn()) scheduleBridgeRestart();
        }
      });
    refreshSchedule();
  } catch (e) {
    logLine("[wechat] 启动桥接失败: " + (e?.message || e));
    bridgeAbort = null;
    bot = null;
    bridgeStarted = false;
    scheduleBridgeRestart();
  }
}

// ---------------------------------------------------------------------------
// 控制接口（全部只认请求头 X-Clawbot-Token，不接受 ?token=，避免 token 出现在 URL / 访问日志里）
// ---------------------------------------------------------------------------
let warnedNoToken = false;
function currentCtlToken() {
  const envTok = String(process.env.CLAWBOT_CTL_TOKEN || "").trim();
  if (envTok) return envTok;
  const cfg = lastGoodConfig || readConfig();
  const t = String(cfg?.ctl?.token || "").trim();
  if (!t && !warnedNoToken) {
    warnedNoToken = true;
    logLine("[wechat] 警告：未配置 ctl.token，控制接口将对所有请求返回 401（请在 App 里保存一次配置以生成 token）");
  }
  return t;
}
function tokenOk(req) {
  const expected = currentCtlToken();
  if (!expected) return false;
  let got = req.headers["x-clawbot-token"];
  if (Array.isArray(got)) got = got[0];
  // 只认请求头：不接受 ?token= 查询参数（token 进 URL 可能被本机日志/代理记录）
  const a = Buffer.from(String(got || ""));
  const b = Buffer.from(expected);
  if (!a.length || a.length !== b.length) return false;
  try { return crypto.timingSafeEqual(a, b); } catch { return false; }
}

function buildStatus() {
  const cfg = readConfig();
  const prov = activeProvider(cfg);
  const info = computeNextSlot(cfg, new Date());
  const dm = prov ? resolveDefaultModel(prov) : null;
  return {
    ok: true,
    running: true,
    pid: process.pid,
    version: VERSION,
    engine: "direct-api",
    account: currentAccount(),
    loggedIn: safeIsLoggedIn(),
    bridge: bridgeStarted,
    bridgeStartedAt,
    lastMessageAt,
    nextSlot: info ? info.label : null,
    nextSlotKind: info ? info.kind : null,
    schedulerRunning,
    startedAt: processStartedAt,
    configPath: CONFIG_PATH,
    configFileExists: configLoadedFromFile,
    configError: lastConfigError,
    activeProvider: prov
      ? {
          id: prov.id,
          name: prov.name || prov.id,
          protocol: normProtocol(prov.protocol),
          baseURL: String(prov.baseURL || "").trim(),
          model: dm ? dm.id : (prov.defaultModel || ""),
          reasoningEffort: prov.reasoningEffort || "",
          sendReasoningEffort: prov.sendReasoningEffort === true,
        }
      : null,
    search: { provider: cfg.search.provider },
    scheduled: {
      enabled: !!cfg.wechat.scheduled.enabled,
      everyHalfHour: !!cfg.wechat.scheduled.everyHalfHour,
    },
    login: {
      status: loginState.status,
      message: loginState.message,
      account: loginState.account,
      qrVersion: loginState.qrVersion || 0,
      hasQr: !!loginState.qrPng,
    },
    sessions: Object.keys(sessions).length,
  };
}

function tailLogs(lines) {
  const n = clampInt(lines, 1, 500, 200);
  try {
    const st = fs.statSync(LOG_FILE);
    const maxBytes = 512 * 1024;
    const start = Math.max(0, st.size - maxBytes);
    const fd = fs.openSync(LOG_FILE, "r");
    const len = st.size - start;
    const buf = Buffer.alloc(len);
    fs.readSync(fd, buf, 0, len, start);
    fs.closeSync(fd);
    const arr = buf.toString("utf8").split(/\r?\n/).filter((x) => x.length);
    return arr.slice(-n).map((x) => (x.length > 500 ? x.slice(0, 500) + "…" : x));
  } catch (e) {
    return [`(读不到 bot.log：${e?.code || e?.message || e})`];
  }
}

function sendJson(res, code, obj) {
  let body;
  try { body = JSON.stringify(obj); } catch { body = '{"ok":false,"error":"json stringify failed"}'; }
  res.writeHead(code, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
  res.end(body);
}
async function readJsonBody(req) {
  let body = "";
  for await (const chunk of req) {
    body += chunk;
    if (body.length > 2_000_000) throw new Error("请求体太大");
  }
  if (!body.trim()) return {};
  try {
    const v = JSON.parse(body);
    return isObj(v) ? v : {};
  } catch {
    throw new Error("请求体不是合法 JSON");
  }
}

function loginPublic() {
  return {
    ok: true,
    status: loginState.status,
    message: loginState.message,
    account: loginState.account,
    loggedIn: safeIsLoggedIn(),
    qrVersion: loginState.qrVersion || 0,
    hasQr: !!loginState.qrPng,
  };
}
async function waitForQr(timeoutMs = 6000) {
  const t0 = Date.now();
  while (Date.now() - t0 < timeoutMs) {
    if (loginState.qrPng) return true;
    if (!loginRunning) return false;
    await new Promise((r) => setTimeout(r, 120));
  }
  return !!loginState.qrPng;
}

async function handleTest(providerId) {
  const cfg = readConfig();
  const list = cfg.api.providers || [];
  const prov = providerId ? list.find((p) => p.id === providerId) : activeProvider(cfg);
  if (!prov) return { ok: true, success: false, error: "没有找到对应的 API 配置，请先在「API 配置」页添加" };
  const model = resolveDefaultModel(prov);
  if (!model) return { ok: true, success: false, error: "这套 API 配置里还没有模型" };
  const t0 = Date.now();
  const r = await callModel(prov, model, [{ role: "user", content: "请只回复四个字：连接成功" }], { timeoutMs: 60000 });
  const elapsedMs = r.elapsedMs || Date.now() - t0;
  if (!r.ok) return { ok: true, success: false, error: r.error || "测试失败", elapsedMs };
  return { ok: true, success: true, text: String(r.text || "").trim().slice(0, 200), elapsedMs, protocol: r.protocol };
}

async function handleRequest(req, res) {
  const u = new URL(req.url || "/", "http://127.0.0.1");
  const p = u.pathname;
  const method = req.method || "GET";

  if (!tokenOk(req)) {
    return sendJson(res, 401, { ok: false, error: "unauthorized：缺少或错误的 X-Clawbot-Token" });
  }

  if (method === "GET" && p === "/status") return sendJson(res, 200, buildStatus());
  if (method === "GET" && p === "/logs") return sendJson(res, 200, { ok: true, lines: tailLogs(u.searchParams.get("lines")) });
  if (method === "GET" && p === "/login/status") return sendJson(res, 200, loginPublic());
  if (method === "GET" && p === "/login/qr") {
    return sendJson(res, 200, { ...loginPublic(), qrPng: loginState.qrPng || null });
  }
  if (method === "POST") {
    let body;
    try { body = await readJsonBody(req); } catch (e) { return sendJson(res, 200, { ok: false, error: String(e?.message || e) }); }

    try {
      if (p === "/reload") {
        const cfg = readConfig();
        refreshSchedule();
        const prov = activeProvider(cfg);
        const dm = prov ? resolveDefaultModel(prov) : null;
        logLine("[wechat] 收到 /reload：配置已重新读取并重排定时器");
        return sendJson(res, 200, {
          ok: true,
          configError: lastConfigError,
          activeProvider: prov ? { id: prov.id, name: prov.name || prov.id, model: dm ? dm.id : prov.defaultModel, reasoningEffort: prov.reasoningEffort || "", sendReasoningEffort: prov.sendReasoningEffort === true } : null,
          nextSlot: nextSlotInfo ? nextSlotInfo.label : null,
          nextSlotKind: nextSlotInfo ? nextSlotInfo.kind : null,
          scheduled: { enabled: !!cfg.wechat.scheduled.enabled },
          search: { provider: cfg.search.provider },
        });
      }
      if (p === "/send") {
        const text = String(body.text ?? "");
        if (!text.trim()) return sendJson(res, 200, { ok: false, error: "text 不能为空" });
        if (!bot) return sendJson(res, 200, { ok: false, error: "桥接未运行（还没登录微信？）" });
        await bot.sendMessage(text.slice(0, 4000));
        logLine(`[wechat] /send 手动发送成功 (${text.length} 字)`);
        return sendJson(res, 200, { ok: true });
      }
      if (p === "/trigger") {
        const kind = body.kind === "fun" ? "fun" : "chat";
        const cfg = readConfig();
        const text = await generateScheduledText(kind, cfg);
        if (!bot) return sendJson(res, 200, { ok: false, error: "桥接未运行（还没登录微信？）", kind, text });
        try {
          await bot.sendMessage(text);
        } catch (e) {
          logLine(`[wechat] /trigger ${kind} 生成成功但发送失败: ${e?.message || e}`);
          return sendJson(res, 200, { ok: false, kind, text, error: "生成成功但发送失败：" + String(e?.message || e) });
        }
        logLine(`[wechat] /trigger ${kind} 已发送 @ ${nowLabel()}: ${text.slice(0, 60).replace(/\s+/g, " ")}`);
        return sendJson(res, 200, { ok: true, kind, text });
      }
      if (p === "/test") {
        const r = await handleTest(body.providerId ? String(body.providerId) : undefined);
        return sendJson(res, 200, r);
      }
      if (p === "/login/qr") {
        beginLogin(); // 不 await：登录流程在后台跑
        await waitForQr(6000);
        return sendJson(res, 200, { ...loginPublic(), qrPng: loginState.qrPng || null });
      }
      if (p === "/login/verify") {
        const code = String(body.code ?? "").trim();
        if (!/^\d{1,12}$/.test(code)) return sendJson(res, 200, { ok: false, error: "验证码应为纯数字" });
        if (!pendingVerify) return sendJson(res, 200, { ok: false, error: "当前不需要输入验证码" });
        const pv = pendingVerify;
        pv.resolve(code);
        setLogin("scaned", "验证码已提交，等待确认…");
        return sendJson(res, 200, { ok: true, ...loginPublic() });
      }
      if (p === "/logout") {
        doLogout();
        return sendJson(res, 200, { ok: true, ...loginPublic() });
      }
      return sendJson(res, 404, { ok: false, error: "not found" });
    } catch (e) {
      logLine(`[wechat] 控制接口 ${p} 出错: ${e?.message || e}`);
      return sendJson(res, 200, { ok: false, error: String(e?.message || e) });
    }
  }
  return sendJson(res, 404, { ok: false, error: "not found" });
}

function startControlServer() {
  const ctl = http.createServer((req, res) => {
    Promise.resolve(handleRequest(req, res)).catch((e) => {
      try { sendJson(res, 200, { ok: false, error: String(e?.message || e) }); } catch {}
    });
  });
  ctl.on("error", (e) => {
    logLine("[wechat] 控制接口监听失败: " + (e?.message || e));
    // 端口被占用：直接退出，交给 guardian 重启
    setTimeout(() => process.exit(1), 200);
  });
  ctl.listen(CTL_PORT, CTL_HOST, () => logLine(`[wechat] 控制接口已监听 http://${CTL_HOST}:${CTL_PORT}`));
  return ctl;
}

// ---------------------------------------------------------------------------
// 入口
// ---------------------------------------------------------------------------
async function main() {
  logLine(`[wechat] ===== ClawBot 独立版 bridge v${VERSION} 启动 pid=${process.pid} config=${CONFIG_PATH} =====`);
  installQrHook();
  installFetchSniffer();

  readConfig();
  if (lastConfigError) logLine("[wechat] 配置警告: " + lastConfigError);
  currentCtlToken(); // 提前检查一次，没有 token 会打警告
  if (safeIsLoggedIn()) {
    const acc = currentAccount();
    loginState.account = acc;
    setLogin("connected", acc ? `已连接：${acc}` : "已登录");
  } else {
    logLine("[wechat] 尚未登录微信 ClawBot，等待通过 App / 控制接口扫码登录…");
  }

  startBridge();
  refreshSchedule();
  const ctl = startControlServer();

  const shutdown = (sig) => {
    logLine(`[wechat] 收到 ${sig}，退出`);
    try { stopBridge(); } catch {}
    try { ctl.close(); } catch {}
    setTimeout(() => process.exit(0), 150);
  };
  process.on("SIGTERM", () => shutdown("SIGTERM"));
  process.on("SIGINT", () => shutdown("SIGINT"));
  process.on("uncaughtException", (e) => {
    logLine("[wechat] uncaughtException: " + (e?.stack || e));
    process.exit(1);
  });
  process.on("unhandledRejection", (e) => {
    logLine("[wechat] unhandledRejection: " + (e?.stack || e || ""));
  });
}

if (IS_MAIN) {
  main().catch((e) => {
    console.error("[wechat] 启动失败:", e?.stack || e);
    process.exit(1);
  });
}

export {
  VERSION,
  DEFAULT_CONFIG,
  DEFAULT_SYSTEM_PROMPT,
  normalizeConfig,
  computeNextSlot,
  buildScheduledPrompt,
  buildScheduledUserPrompt,
  buildSearchQueries,
  topicKeywords,
  parseHHMM,
  isQuietHour,
  providerSignature,
  resolveDefaultModel,
  activeProvider,
  deepMerge,
  normProtocol,
  trimHistory,
  buildModelRequest,
  extractModelText,
  callModel,
  parseBingHtml,
  parseBaiduHtml,
  parseBaiduHot,
  parseToutiaoHot,
  parseBilibiliHot,
  parseRssItems,
  filterSearchItems,
  decodeEntities,
  baiduWebSearch,
  bingWebSearch,
  webSearch,
  hotFeedSearch,
  loadHotItems,
  clearHotCache,
  extractKnownTerms,
  isBroadHotQuery,
  isHotDirectiveQuery,
  deriveSearchTopicFromHistory,
  resolveChatSearchQuery,
  extractSearchDirectives,
  stripSearchDirectives,
  looksLikeSearchRequest,
  searchQueryFromText,
  searchForChat,
  buildChatSearchBlock,
  redact,
  agent,
  _test,
};
const _test = { readConfig, generateScheduledText, handleTest, loginState, chatWithModel, clearHotCache, loadHotItems, baiduWebSearch, bingWebSearch, searchForChat, resolveChatSearchQuery };