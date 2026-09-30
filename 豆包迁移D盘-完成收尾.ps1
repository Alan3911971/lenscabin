#Requires -Version 5.1
<#
    豆包工作 数据迁移 —— 收尾脚本
    ------------------------------------------------------------------
    背景：豆包是 Electron 应用，用户数据路径硬编码在 %LOCALAPPDATA%，
          没有配置项可改。因此采用「数据搬到 D 盘 + C 盘原位置留 NTFS 目录联接」
          的方式 —— 豆包照常按 C 盘路径访问，但实际数据全部落在 D 盘。
          这样豆包内部 json 里写死的 sandbox_runtime 绝对路径也不会失效。

    已完成（本次会话）：
      C:\Users\Administrator\AppData\Local\DoubaoWork
        -> D:\DoubaoData\AppData\Local\DoubaoWork   13281 个文件 / 2.19 GB
      C:\Users\Administrator\DoubaoWork
        -> D:\DoubaoData\WorkDir                     10 个文件
      两侧字节数已逐目录校验一致。

    本脚本负责剩余三步（需你在自己的 PowerShell 里执行）：
      1) 把 C 盘原目录改名保留为 .bak
      2) 在原位置建 NTFS 目录联接
      3) 验证联接；确认豆包正常后，再删 .bak 真正释放 C 盘空间

    用法：右键「以管理员身份运行」PowerShell，然后
      powershell -ExecutionPolicy Bypass -File ".\豆包迁移D盘-完成收尾.ps1"
#>

$ErrorActionPreference = 'Stop'

# ---- 迁移映射表 ---------------------------------------------------------
$map = @(
    @{ Src = 'C:\Users\Administrator\AppData\Local\DoubaoWork'
       Dst = 'D:\DoubaoData\AppData\Local\DoubaoWork' }
    @{ Src = 'C:\Users\Administrator\DoubaoWork'
       Dst = 'D:\DoubaoData\WorkDir' }
)

function Write-Step($msg) { Write-Host "`n=== $msg ===" -ForegroundColor Cyan }
function Write-Ok($msg)   { Write-Host "  [OK]   $msg" -ForegroundColor Green }
function Write-Warn2($msg){ Write-Host "  [注意] $msg" -ForegroundColor Yellow }
function Write-Err($msg)  { Write-Host "  [失败] $msg" -ForegroundColor Red }

# ---- 步骤 0：前置检查 ---------------------------------------------------
Write-Step '步骤 0：前置检查'

$proc = Get-Process -ErrorAction SilentlyContinue |
        Where-Object { $_.ProcessName -match 'doubao|saman' }
if ($proc) {
    Write-Warn2 "检测到豆包正在运行：$(($proc.ProcessName | Select-Object -Unique) -join ', ')"
    $ans = Read-Host '  是否强制结束豆包进程？(Y/N)'
    if ($ans -match '^[Yy]') {
        $proc | Stop-Process -Force -ErrorAction SilentlyContinue
        Start-Sleep -Seconds 3
        Write-Ok '已结束豆包进程'
    } else {
        Write-Err '请先手动退出豆包，然后重新运行本脚本。'
        exit 1
    }
} else {
    Write-Ok '豆包未在运行'
}

# D 盘必须是本地 NTFS，Junction 不支持网络路径
$vol = Get-Volume -DriveLetter D -ErrorAction SilentlyContinue
if (-not $vol -or $vol.FileSystem -ne 'NTFS') {
    Write-Err "D 盘不是本地 NTFS 卷（当前：$($vol.FileSystem)）。Junction 无法创建，终止。"
    exit 1
}
Write-Ok "D 盘为 NTFS，可用 $([math]::Round($vol.SizeRemaining/1GB,1)) GB"

# 每个映射：D 盘目标必须已存在且有内容
foreach ($m in $map) {
    if (-not (Test-Path $m.Dst)) { Write-Err "目标不存在：$($m.Dst)"; exit 1 }
    $n = (Get-ChildItem $m.Dst -Recurse -Force -File -ErrorAction SilentlyContinue).Count
    if ($n -eq 0) { Write-Err "目标为空：$($m.Dst)"; exit 1 }
    Write-Ok "目标就绪：$($m.Dst)  ($n 个文件)"
}

# ---- 步骤 1：原目录改名保留为 .bak（同盘改名，秒级且不删数据）-----------
Write-Step '步骤 1：C 盘原目录改名保留为 .bak'

foreach ($m in $map) {
    $bak = "$($m.Src).bak"
    if (Test-Path $bak) {
        Write-Warn2 "已存在同名备份，跳过：$bak"
        continue
    }
    if (Test-Path $m.Src) {
        Rename-Item -Path $m.Src -NewName (Split-Path $bak -Leaf) -ErrorAction Stop
        Write-Ok "已改名：$($m.Src)  ->  $bak"
    } else {
        Write-Warn2 "源已不存在（可能已处理过）：$($m.Src)"
    }
}

# ---- 步骤 2：在原位置建 NTFS 目录联接 -----------------------------------
Write-Step '步骤 2：建立 NTFS 目录联接'

foreach ($m in $map) {
    if (Test-Path $m.Src) {
        Write-Warn2 "原路径仍被占用，跳过联接：$($m.Src)"
        continue
    }
    New-Item -ItemType Junction -Path $m.Src -Target $m.Dst -ErrorAction Stop | Out-Null
    Write-Ok "联接已建立：$($m.Src)  =>  $($m.Dst)"
}

# ---- 步骤 3：验证联接可读 -----------------------------------------------
Write-Step '步骤 3：验证联接'

$allGood = $true
foreach ($m in $map) {
    $item = Get-Item $m.Src -Force
    $readable = (Get-ChildItem $m.Src -Force -ErrorAction SilentlyContinue).Count
    if ($item.LinkType -eq 'Junction' -and $readable -gt 0) {
        Write-Ok "$($m.Src)  LinkType=$($item.LinkType)  可列出 $readable 个子项"
    } else {
        Write-Err "$($m.Src) 联接异常（LinkType=$($item.LinkType), 子项=$readable）"
        $allGood = $false
    }
}

if (-not $allGood) {
    Write-Host "`n验证未通过，.bak 备份已保留，未做任何删除。请排查后重试。" -ForegroundColor Red
    exit 1
}

# ---- 步骤 4：清理迁移过程留下的探针文件 ---------------------------------
Write-Step '步骤 4：清理临时探针文件'

foreach ($junk in @('D:\DoubaoData\WorkDir\__probe.txt', 'D:\DoubaoData\__probe.txt')) {
    if (Test-Path $junk) {
        Remove-Item $junk -Force -ErrorAction SilentlyContinue
        Write-Ok "已删除 $junk"
    }
}
if (Test-Path 'D:\DoubaoData\__linktest') {
    Remove-Item 'D:\DoubaoData\__linktest' -Force -Recurse -ErrorAction SilentlyContinue
    Write-Ok '已删除 D:\DoubaoData\__linktest'
}

# ---- 收尾：说明如何释放 C 盘空间 ---------------------------------------
$cBefore = (Get-Volume -DriveLetter C).SizeRemaining

Write-Host @"

========================================================================
 联接已就绪。请现在启动「豆包工作」正常使用几分钟，确认：
   · 历史会话能正常打开
   · 新建会话、技能目录读写正常
   · 沙箱 / 编码环境无报错

 确认无误后，执行下面这条命令真正释放 C 盘约 2.2 GB：

   Remove-Item 'C:\Users\Administrator\AppData\Local\DoubaoWork.bak' -Recurse -Force
   Remove-Item 'C:\Users\Administrator\DoubaoWork.bak' -Recurse -Force

 注意：删掉 .bak 后数据只存在于 D:\DoubaoData，请勿手工改动该目录结构。
 （不放心就先跳过 .bak 删除，联接照常工作，只是 C 盘暂未腾出空间。）
========================================================================
"@ -ForegroundColor Cyan

$cAfter = (Get-Volume -DriveLetter C).SizeRemaining
Write-Host "C 盘当前可用：$([math]::Round($cBefore/1GB,2)) GB（删除 .bak 后将再增加约 2.2 GB）"
