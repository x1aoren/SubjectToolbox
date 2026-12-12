// 真机 / 模拟器上跑一段脚本：连 WebView 的 DevTools 协议，求值后把结果打出来。
//
// 前置：debug 包（WebView.setWebContentsDebuggingEnabled），
//   adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>
// 用法：
//   node tools/perf/cdp.mjs 'return 1+1'
//   node tools/perf/cdp.mjs --file tools/perf/probe.js
import fs from "node:fs";

const args = process.argv.slice(2);
const fileIdx = args.indexOf("--file");
const expr = fileIdx >= 0 ? fs.readFileSync(args[fileIdx + 1], "utf8") : args[0];
const matchArg = args.indexOf("--match");
const match = matchArg >= 0 ? args[matchArg + 1] : "content/";

const list = await (await fetch("http://127.0.0.1:9222/json/list")).json();
const page = list.find((p) => (p.url || "").includes(match)) || list[0];
if (!page) {
  console.error("没有找到页面", JSON.stringify(list.map((p) => p.url)));
  process.exit(1);
}
console.error("[cdp] target:", page.url);

const ws = new WebSocket(page.webSocketDebuggerUrl);
let id = 0;
const pending = new Map();

function send(method, params) {
  return new Promise((resolve, reject) => {
    const msgId = ++id;
    pending.set(msgId, { resolve, reject });
    ws.send(JSON.stringify({ id: msgId, method, params }));
  });
}

ws.addEventListener("message", (ev) => {
  const msg = JSON.parse(ev.data);
  if (msg.id && pending.has(msg.id)) {
    const { resolve, reject } = pending.get(msg.id);
    pending.delete(msg.id);
    msg.error ? reject(new Error(JSON.stringify(msg.error))) : resolve(msg.result);
  }
});

ws.addEventListener("open", async () => {
  try {
    await send("Runtime.enable", {});
    const res = await send("Runtime.evaluate", {
      expression: `(function(){${expr}})()`,
      returnByValue: true,
      awaitPromise: true,
      userGesture: true,
    });
    const out = res.result?.value !== undefined ? res.result.value : res.result;
    console.log(typeof out === "string" ? out : JSON.stringify(out, null, 2));
    if (res.exceptionDetails) console.error("[exception]", JSON.stringify(res.exceptionDetails));
  } catch (e) {
    console.error("[error]", e.message);
    process.exitCode = 1;
  } finally {
    ws.close();
  }
});
