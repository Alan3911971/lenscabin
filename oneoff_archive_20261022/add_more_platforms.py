# 读取文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 替换PLATFORM_META，添加更多平台
old_platforms = '''const PLATFORM_META = {
    DOUYIN: {name: '抖音', icon: 'bi-music-note-beamed', color: '#161823'},
    KUAISHOU: {name: '快手', icon: 'bi-camera-video', color: '#ff4906'},
    XIAOHONGSHU: {name: '小红书', icon: 'bi-book', color: '#ff2442'},
    BILIBILI: {name: '哔哩哔哩', icon: 'bi-play-btn', color: '#fb7299'},
    TOUTIAO: {name: '头条号', icon: 'bi-newspaper', color: '#f04142'},
    CHANNELS: {name: '视频号', icon: 'bi-wechat', color: '#07c160'}
};'''

new_platforms = '''const PLATFORM_META = {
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

if old_platforms in content:
    content = content.replace(old_platforms, new_platforms)
    print("添加了40个新平台，现在共46个平台！")
else:
    print("未找到旧的PLATFORM_META")

# 写回文件
with open('mod-merchant/src/main/resources/templates/merchant/platform-accounts.html', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
