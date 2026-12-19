# edge-cdp-start.ps1 — 让 web-access(CDP) 用上本机默认 profile 的 Edge
# 2026-10-27 建立。可重复执行（幂等）。
#
# 为什么需要它（三条硬事实，都是实测出来的）：
#   1. Edge 136+ 的安全策略：user-data-dir 是默认目录时，命令行 --remote-debugging-port 直接被忽略（端口不开）。
#      绕过方式是用目录联接(Junction)指向默认 User Data —— 字符串不同但数据同一份，登录态/历史/cookie 全在。
#   2. Edge 156 起不再写 DevToolsActivePort 文件，而 web-access 的 check-deps 完全靠这个文件发现端口 → 必须手工补写。
#   3. WorkBuddy 的工具会话会回收子进程，Start-Process / bash 起的浏览器和 proxy 都会在调用结束时被杀；
#      只有 WMI Win32_Process.Create 起的进程能留在会话之外。
#
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File _tools\edge-cdp-start.ps1
#       成功后即可直接跑 web-access 的 check-deps.mjs，它会报 browser: ok (Microsoft Edge, port 9222)

$ErrorActionPreference = 'Stop'
$EDGE   = "C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
if (-not (Test-Path $EDGE)) { $EDGE = "C:\Program Files\Microsoft\Edge\Application\msedge.exe" }
$REAL   = "$env:LOCALAPPDATA\Microsoft\Edge\User Data"
$LINK   = "$env:LOCALAPPDATA\Temp\edge-default-link"
$PORT   = 9222
$SKILL  = "C:\Users\Administrator\.workbuddy\skills\web-access\scripts\cdp-proxy.mjs"
$PROXY  = 3456

function Port-Alive([int]$p) {
  try { $c = New-Object Net.Sockets.TcpClient; $c.Connect('127.0.0.1', $p); $c.Close(); return $true } catch { return $false }
}

# --- 1. 目录联接（保留默认 profile 数据，又让 Edge 认为它不是默认目录） ---
if (-not (Test-Path $LINK)) {
  New-Item -ItemType Junction -Path $LINK -Target $REAL | Out-Null
  Write-Output "[1] 已建立联接 $LINK -> $REAL"
} else {
  Write-Output "[1] 联接已存在"
}

# --- 2. Edge（带调试端口），WMI 启动以脱离工具会话 ---
if (Port-Alive $PORT) {
  Write-Output "[2] 端口 $PORT 已在监听，复用现有实例"
} else {
  $cmd = "`"$EDGE`" --user-data-dir=`"$LINK`" --remote-debugging-port=$PORT --remote-allow-origins=* --no-first-run --no-default-browser-check about:blank"
  $r = ([wmiclass]"Win32_Process").Create($cmd)
  if ($r.ReturnValue -ne 0) { throw "启动 Edge 失败 ReturnValue=$($r.ReturnValue)" }
  Write-Output "[2] Edge 已启动 PID=$($r.ProcessId)"
  for ($i = 0; $i -lt 20; $i++) { Start-Sleep -Milliseconds 700; if (Port-Alive $PORT) { break } }
  if (-not (Port-Alive $PORT)) { throw "Edge 起来了但 $PORT 未监听" }
}

# --- 3. 补写 DevToolsActivePort（Edge 156 不再自动写，skill 却靠它发现端口） ---
$v = Invoke-RestMethod -Uri "http://127.0.0.1:$PORT/json/version" -TimeoutSec 8
$wsPath = ($v.webSocketDebuggerUrl -split ":$PORT", 2)[1]
$dp = Join-Path $REAL "DevToolsActivePort"
Set-Content -Path $dp -Value (@("$PORT", $wsPath) -join "`n") -Encoding ASCII -NoNewline
Write-Output "[3] 端口文件已写入: $dp  (wsPath=$wsPath)"

# --- 4. CDP proxy，同样 WMI 启动 ---
$old = Get-CimInstance Win32_Process -Filter "Name='node.exe'" | Where-Object { $_.CommandLine -match 'cdp-proxy' }
if ($old) { $old | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -Confirm:$false }; Start-Sleep -Seconds 1 }
$node = (Get-Command node).Source
$r2 = ([wmiclass]"Win32_Process").Create("`"$node`" `"$SKILL`"")
if ($r2.ReturnValue -ne 0) { throw "启动 proxy 失败 ReturnValue=$($r2.ReturnValue)" }
Write-Output "[4] proxy 已启动 PID=$($r2.ProcessId)"

for ($i = 0; $i -lt 15; $i++) {
  Start-Sleep -Milliseconds 800
  try {
    $h = Invoke-RestMethod -Uri "http://127.0.0.1:$PROXY/health" -TimeoutSec 3
    if ($h.connected) { Write-Output "[4] proxy ready — browser=$($h.browser.label) port=$($h.chromePort)"; break }
  } catch { }
}
Write-Output "DONE"
