# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 在PLATFORM_META里添加status字段，显示每个平台的接入状态
old_meta = '''const PLATFORM_META = {
    DOUYIN: {name: '抖音', icon: 'bi-music-note-beamed', color: '#161823'},
    KUAISHOU: {name: '快手', icon: 'bi-camera-video', color: '#ff4906'},
    XIAOHONGSHU: {name: '小红书', icon: 'bi-book', color: '#ff2442'},
    BILIBILI: {name: '哔哩哔哩', icon: 'bi-play-btn', color: '#fb7299'},
    TOUTIAO: {name: '头条号', icon: 'bi-newspaper', color: '#f04142'},
    CHANNELS: {name: '视频号', icon: 'bi-wechat', color: '#07c160'},
    WEIBO: {name: '微博', icon: 'bi-sina-weibo', color: '#e6162d'},
    WECHAT_OA: {name: '微信公众号', icon: 'bi-wechat', color: '#07c160'},
    ZHIHU: {name: '知乎', icon: 'bi-question-circle', color: '#0066ff'},
    BAIJIAHAO: {name: '百家号', icon: 'bi-google', color: '#4e6ef2'},
    XIGUA: {name: '西瓜视频', icon: 'bi-play-circle', color: '#ff6022'},
    HUOSHAN: {name: '火山引擎', icon: 'bi-fire', color: '#ff5722'},
    QIEHAO: {name: '企鹅号', icon: 'bi-tencent-qq', color: '#12b7f5'},
    DAYUHAO: {name: '大鱼号', icon: 'bi-fish', color: '#ff9500'},
    WANGYIHAO: {name: '网易号', icon: 'bi-music-note', color: '#e60026'},
    SOHUHAO: {name: '搜狐号', icon: 'bi-suit-heart', color: '#ff3333'},
    JIANSHU: {name: '简书', icon: 'bi-pen', color: '#ea6f5a'},
    DOUBAN: {name: '豆瓣', icon: 'bi-book-half', color: '#2e963d'},
    DIANPING: {name: '大众点评', icon: 'bi-star', color: '#ff6633'},
    MEITUAN: {name: '美团', icon: 'bi-shop', color: '#ffd100'},
    TAOBAOLIVE: {name: '淘宝直播', icon: 'bi-bag', color: '#ff4400'},
    JDLIVE: {name: '京东直播', icon: 'bi-bag-check', color: '#e1251b'},
    DEWU: {name: '得物', icon: 'bi-box-seam', color: '#f04b4c'},
    XIANYU: {name: '闲鱼', icon: 'bi-recycle', color: '#ffcc00'},
    PDD: {name: '拼多多', icon: 'bi-shopping-cart', color: '#e02e24'},
    VIPSHOP: {name: '唯品会', icon: 'bi-gem', color: '#f10180'},
    HUYA: {name: '虎牙直播', icon: 'bi-broadcast', color: '#00ffcc'},
    DOUYU: {name: '斗鱼直播', icon: 'bi-tv', color: '#ff6600'},
    YY: {name: 'YY直播', icon: 'bi-mic', color: '#9900ff'},
    QQZONE: {name: 'QQ空间', icon: 'bi-stars', color: '#12b7f5'},
    MOMO: {name: '陌陌', icon: 'bi-people', color: '#4cd964'},
    SOUL: {name: 'Soul', icon: 'bi-heart', color: '#ffb6c1'},
    LISHIPIN: {name: '梨视频', icon: 'bi-play-btn-fill', color: '#ff6600'},
    MIAOPAI: {name: '秒拍', icon: 'bi-lightning', color: '#ff9500'},
    MEIPAI: {name: '美拍', icon: 'bi-camera', color: '#ff3399'},
    DINGTALK: {name: '钉钉', icon: 'bi-pin-map', color: '#1677ff'},
    WECOM: {name: '企业微信', icon: 'bi-building', color: '#07c160'},
    FEISHU: {name: '飞书', icon: 'bi-chat', color: '#3370ff'},
    QQKD: {name: 'QQ看点', icon: 'bi-eye', color: '#12b7f5'},
    WANGYIYUN: {name: '网易云音乐', icon: 'bi-music-note-beamed', color: '#c20c0c'},
    KUGOU: {name: '酷狗音乐', icon: 'bi-music-note', color: '#22d4b6'},
    QQYINYUE: {name: 'QQ音乐', icon: 'bi-music-note', color: '#31c27c'},
    XIMALAYA: {name: '喜马拉雅', icon: 'bi-headphones', color: '#ff6600'},
    DOUYINSHOP: {name: '抖音小店', icon: 'bi-shop-window', color: '#161823'},
    KUAISHOUSHOP: {name: '快手小店', icon: 'bi-shop', color: '#ff4906'},
    XHSSHOP: {name: '小红书店铺', icon: 'bi-shop', color: '#ff2442'}
};'''

new_meta = '''const PLATFORM_META = {
    DOUYIN: {name: '抖音', icon: 'bi-music-note-beamed', color: '#161823', status: 'ready'},
    KUAISHOU: {name: '快手', icon: 'bi-camera-video', color: '#ff4906', status: 'ready'},
    XIAOHONGSHU: {name: '小红书', icon: 'bi-book', color: '#ff2442', status: 'ready'},
    BILIBILI: {name: '哔哩哔哩', icon: 'bi-play-btn', color: '#fb7299', status: 'ready'},
    TOUTIAO: {name: '头条号', icon: 'bi-newspaper', color: '#f04142', status: 'ready'},
    CHANNELS: {name: '视频号', icon: 'bi-wechat', color: '#07c160', status: 'ready'},
    WEIBO: {name: '微博', icon: 'bi-sina-weibo', color: '#e6162d', status: 'pending'},
    WECHAT_OA: {name: '微信公众号', icon: 'bi-wechat', color: '#07c160', status: 'pending'},
    ZHIHU: {name: '知乎', icon: 'bi-question-circle', color: '#0066ff', status: 'pending'},
    BAIJIAHAO: {name: '百家号', icon: 'bi-google', color: '#4e6ef2', status: 'pending'},
    XIGUA: {name: '西瓜视频', icon: 'bi-play-circle', color: '#ff6022', status: 'pending'},
    HUOSHAN: {name: '火山引擎', icon: 'bi-fire', color: '#ff5722', status: 'pending'},
    QIEHAO: {name: '企鹅号', icon: 'bi-tencent-qq', color: '#12b7f5', status: 'pending'},
    DAYUHAO: {name: '大鱼号', icon: 'bi-fish', color: '#ff9500', status: 'pending'},
    WANGYIHAO: {name: '网易号', icon: 'bi-music-note', color: '#e60026', status: 'pending'},
    SOHUHAO: {name: '搜狐号', icon: 'bi-suit-heart', color: '#ff3333', status: 'pending'},
    JIANSHU: {name: '简书', icon: 'bi-pen', color: '#ea6f5a', status: 'pending'},
    DOUBAN: {name: '豆瓣', icon: 'bi-book-half', color: '#2e963d', status: 'pending'},
    DIANPING: {name: '大众点评', icon: 'bi-star', color: '#ff6633', status: 'pending'},
    MEITUAN: {name: '美团', icon: 'bi-shop', color: '#ffd100', status: 'pending'},
    TAOBAOLIVE: {name: '淘宝直播', icon: 'bi-bag', color: '#ff4400', status: 'pending'},
    JDLIVE: {name: '京东直播', icon: 'bi-bag-check', color: '#e1251b', status: 'pending'},
    DEWU: {name: '得物', icon: 'bi-box-seam', color: '#f04b4c', status: 'pending'},
    XIANYU: {name: '闲鱼', icon: 'bi-recycle', color: '#ffcc00', status: 'pending'},
    PDD: {name: '拼多多', icon: 'bi-shopping-cart', color: '#e02e24', status: 'pending'},
    VIPSHOP: {name: '唯品会', icon: 'bi-gem', color: '#f10180', status: 'pending'},
    HUYA: {name: '虎牙直播', icon: 'bi-broadcast', color: '#00ffcc', status: 'pending'},
    DOUYU: {name: '斗鱼直播', icon: 'bi-tv', color: '#ff6600', status: 'pending'},
    YY: {name: 'YY直播', icon: 'bi-mic', color: '#9900ff', status: 'pending'},
    QQZONE: {name: 'QQ空间', icon: 'bi-stars', color: '#12b7f5', status: 'pending'},
    MOMO: {name: '陌陌', icon: 'bi-people', color: '#4cd964', status: 'pending'},
    SOUL: {name: 'Soul', icon: 'bi-heart', color: '#ffb6c1', status: 'pending'},
    LISHIPIN: {name: '梨视频', icon: 'bi-play-btn-fill', color: '#ff6600', status: 'pending'},
    MIAOPAI: {name: '秒拍', icon: 'bi-lightning', color: '#ff9500', status: 'pending'},
    MEIPAI: {name: '美拍', icon: 'bi-camera', color: '#ff3399', status: 'pending'},
    DINGTALK: {name: '钉钉', icon: 'bi-pin-map', color: '#1677ff', status: 'pending'},
    WECOM: {name: '企业微信', icon: 'bi-building', color: '#07c160', status: 'pending'},
    FEISHU: {name: '飞书', icon: 'bi-chat', color: '#3370ff', status: 'pending'},
    QQKD: {name: 'QQ看点', icon: 'bi-eye', color: '#12b7f5', status: 'pending'},
    WANGYIYUN: {name: '网易云音乐', icon: 'bi-music-note-beamed', color: '#c20c0c', status: 'pending'},
    KUGOU: {name: '酷狗音乐', icon: 'bi-music-note', color: '#22d4b6', status: 'pending'},
    QQYINYUE: {name: 'QQ音乐', icon: 'bi-music-note', color: '#31c27c', status: 'pending'},
    XIMALAYA: {name: '喜马拉雅', icon: 'bi-headphones', color: '#ff6600', status: 'pending'},
    DOUYINSHOP: {name: '抖音小店', icon: 'bi-shop-window', color: '#161823', status: 'pending'},
    KUAISHOUSHOP: {name: '快手小店', icon: 'bi-shop', color: '#ff4906', status: 'pending'},
    XHSSHOP: {name: '小红书店铺', icon: 'bi-shop', color: '#ff2442', status: 'pending'}
};'''

if old_meta in content:
    content = content.replace(old_meta, new_meta)
    print("添加了平台状态字段！")
else:
    print("未找到旧的PLATFORM_META")

# 在卡片模板里添加右上角状态标志
old_card = '''        return `
        <div class="col-md-4 col-lg-4">
            <div class="card platform-card p-3 h-100">
                <div class="d-flex align-items-center mb-2">
                    <div class="plat-icon me-2" style="background:${meta.color}"><i class="bi ${meta.icon}"></i></div>
                    <div class="flex-grow-1">
                        <div class="fw-bold">${meta.name}</div>
                        <div class="small text-secondary">${isBound ? a.accountName : '未绑定'}</div>
                    </div>
                    ${badgeHtml}
                </div>'''

new_card = '''        const statusBadge = meta.status === 'ready' 
            ? '<span class="badge bg-success" style="position:absolute;top:12px;right:12px;">已接入</span>'
            : '<span class="badge bg-secondary" style="position:absolute;top:12px;right:12px;">待接入</span>';
        return `
        <div class="col-md-4 col-lg-4">
            <div class="card platform-card p-3 h-100" style="position:relative;">
                ${statusBadge}
                <div class="d-flex align-items-center mb-2">
                    <div class="plat-icon me-2" style="background:${meta.color}"><i class="bi ${meta.icon}"></i></div>
                    <div class="flex-grow-1">
                        <div class="fw-bold">${meta.name}</div>
                        <div class="small text-secondary">${isBound ? a.accountName : '未绑定'}</div>
                    </div>
                    ${badgeHtml}
                </div>'''

if old_card in content:
    content = content.replace(old_card, new_card)
    print("添加了右上角状态标志！")
else:
    print("未找到旧的卡片模板")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
