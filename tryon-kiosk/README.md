# LensCabin AI Glasses Try-On Kiosk

门店触摸屏 AI 试戴眼镜设备。

## Windows 触摸屏部署

### 一键安装

```bash
# 在 Windows 触摸屏设备上运行:
tryon-kiosk\install-kiosk.bat
```

脚本会：
1. 检测 Chrome 浏览器路径
2. 配置后端 API 地址（默认 NAS: `http://192.168.31.228:8081`）
3. 输入设备 SN + Key
4. 安装开机自启动（`shell:startup`）
5. 生成 `start-kiosk.bat` / `stop-kiosk.bat`

### 手动安装

```bash
"C:\Program Files\Google\Chrome\Application\chrome.exe" ^
  --kiosk ^
  --disable-features=Translate ^
  --no-first-run --disable-sync --no-default-browser-check ^
  --disable-infobars --disable-session-crashed-bubble ^
  --noerrdialogs --disable-prompt-on-repost ^
  http://192.168.31.228:8081/tryon/kiosk?sn=TC-KIOSK001
```

开机自启: 快捷方式放入 `shell:startup`

### 前置条件

- 后端服务运行中（`mod-site-api` 8081 端口）
- 设备已在管理后台注册（生成 SN + Key）
- 有网络连接 NAS 服务器（192.168.31.228）

## 顾客使用流程

```
1. 开机 → 自动全屏打开 Kiosk
2. 输入设备 SN + 密钥 → 激活
3. 正面面对摄像头 → 点击拍照
4. AI 分析脸型 → 推荐适合镜框
5. 点击推荐镜框 → AI 试戴合成
6. 查看效果 → 继续试戴下一款
```

## 管理后台

| 功能 | 路径 | 说明 |
|------|------|------|
| 设备管理 | `/admin/store/tryon` | 注册/查看/删除设备 |
| 试戴看板 | `/admin/store/tryon/dashboard` | 统计数据+脸型分布+热门排行 |
| 试戴记录 | `/admin/store/tryon/records` | 按设备/脸型筛选 |
| 脸型配置 | `/factory/products` | 为镜框设置适合脸型 |

## 文件结构

```
tryon-kiosk/
├── index.html            ← Kiosk 主页面
├── css/kiosk.css         ← 触摸屏样式
├── js/kiosk.js           ← 完整交互逻辑
├── install-kiosk.bat     ← Windows 一键安装
├── start-kiosk.bat       ← 手动启动
├── stop-kiosk.bat        ← 停止
└── README.md             ← 本文件
```
