// pages/store-admin/friend/index.js  帮朋友配镜 · 话术与发布包
// 全部内容为可直接使用的成稿：门店现场话术 / 微信话术 / 短视频脚本 / 六平台发布包
// 不接自动发布：复制走店主自己的账号发，平台不替人发

var API = 'https://lenscabin.com/merchant/api/app';

function tk() {
  try { return wx.getStorageSync('lc_admin_token') || ''; } catch (e) { return ''; }
}

function toLogin() {
  try {
    wx.removeStorageSync('lc_admin_token');
    wx.removeStorageSync('lc_admin_profile');
  } catch (e) { /* ignore */ }
  wx.redirectTo({ url: '/pages/store-admin/login/index' });
}

function get(path) {
  return new Promise(function (resolve) {
    wx.request({
      url: API + path,
      header: { Authorization: 'Bearer ' + tk() },
      success: function (res) {
        if (res.statusCode === 401) { toLogin(); resolve({}); return; }
        resolve(res.data || {});
      },
      fail: function () { resolve({}); }
    });
  });
}

var QA = [
  {
    id: 'q1',
    q: '「我朋友把验光单拍给我了，上面写的啥我看不懂」',
    pts: [
      '别一上来解释术语，先把三件事问清：这张单子是不是半年内测的、测的时候有没有戴试戴架走过几步、上面有没有瞳距（PD）那一栏。',
      '超过半年的单子只能当参考，度数会变；没有瞳距的单子配不了，光学中心偏了再准的度数也别扭。'
    ],
    say: '单子我先看下。先跟你确认三件事：这是最近半年测的吗？配镜的时候有没有戴试戴架走几步？上面「PD」那栏是多少？这三样齐了我就能按他的度数配。'
  },
  {
    id: 'q2',
    q: '「他说近视 300 度，直接配就行吧」',
    pts: [
      '300 度只是球镜（SPH），也就是离焦的量。还要看散光（CYL）和轴位（AXIS）。',
      '散光不矫正，看久了会累、会重影；轴位错了几度，戴上就头晕。两只眼度数不一样，必须分开配，不能取平均。'
    ],
    say: '300 度是球镜，还得一起看散光和轴位。少看一项，配出来都可能戴着头晕。你把单子拍给我，我按三项一起算。'
  },
  {
    id: 'q3',
    q: '「镜片几十的和几百的，到底差在哪」',
    pts: [
      '只讲三样可验证的差别：薄厚（折射率 1.56 / 1.60 / 1.67 / 1.74）、边缘变形（球面 vs 非球面）、膜层（加硬 / 防污 / 防蓝光）。',
      '折射率不是越高越好——600 度以下用高折射率，薄是薄了，色散也上来了。低度数不必追高。'
    ],
    say: '主要差三样：薄厚、边缘变形、膜层。你朋友多少度？600 度以下用 1.60 就够，再往上才值得考虑更薄的。'
  },
  {
    id: 'q4',
    q: '「网上配便宜一半，我在网上配行不行」',
    pts: [
      '不贬低同行，只讲三件可逆性的事：瞳距是量出来的还是估的、镜架到手谁给你调、戴着不舒服找谁改。',
      '实体店贵在「测、调、改」这三件人力活，不是贵在镜片本身。'
    ],
    say: '网上便宜是真的。差别在三件事：瞳距是量的还是估的、镜架到了谁给你调、戴着不舒服找谁改。这三件我们店里当天能做，网上得寄。'
  },
  {
    id: 'q5',
    q: '「他脸宽（或者脸小），我该挑哪个框」',
    pts: [
      '让顾客把旧镜拍来，看镜腿内侧那串数字，比如 52□18-140：52 是镜圈宽，18 是鼻梁宽，140 是镜腿长。',
      '脸宽往 52 以上挑，脸窄往 48 以下挑；鼻梁低的鼻距别太大，镜腿短了会夹太阳穴。'
    ],
    say: '你把他现在戴的框拍给我，内侧有「52□18-140」这样的数字，三个数我一看就知道该往大还是往小挑。'
  },
  {
    id: 'q6',
    q: '「他人不在本地，配好能寄吗」',
    pts: [
      '能寄，但寄之前说清两件事：一是先按他旧镜的弯度、鼻托位置调好再打包；二是收到不合适怎么处理、运费谁出。',
      '把「寄回来免费调」这句话提前说，比事后解释省事得多。'
    ],
    say: '可以寄。寄之前我按他旧镜的弯度和鼻托位置先调好。收到让他戴两天走走看，哪块压耳朵、压鼻梁，拍照给我，我教他调或者寄回来我调。'
  }
];

var WX = [
  {
    id: 'w1',
    tag: '收到验光单照片',
    text: '单子收到了。先跟你确认三件事：这张是最近半年测的吗？测的时候有没有戴试戴架走几步？上面「PD」那栏是多少？\n这三样齐了，我就能按他的度数配；差一样，我先帮你补测，或者让他去医院补一张再发我。'
  },
  {
    id: 'w2',
    tag: '顾客问「网上便宜」',
    text: '网上确实便宜。差别在三件事：瞳距是量的还是估的、镜架到手谁给你调、戴着不舒服找谁改。\n我们这边配完当场调，戴一周不舒服随时回来改，不收钱。你朋友的度数发我，我先看看适合哪一档。'
  },
  {
    id: 'w3',
    tag: '帮外地朋友配',
    text: '可以配。我按他旧镜的弯度先调好再寄。\n收到让他先戴两天走走看，哪块压耳朵、压鼻梁，拍张照给我，我教他调；实在不行寄回来我免费调。\n寄之前我把度数再对一遍，对完拍照发你确认。'
  },
  {
    id: 'w4',
    tag: '配好了通知取镜',
    text: '他这副配好了：镜片是按单子的散光和轴位做的，镜框按他脸宽选的。\n到店的话今天下午就能取，取的时候我帮他调一下鼻托和镜腿；要寄的话我打包前再对一遍度数，拍给你看。'
  },
  {
    id: 'w5',
    tag: '朋友戴着不舒服',
    text: '先别急着摘，戴着走 20 分钟适应一下。如果还是头晕、看地面不平，一般是两个原因：散光轴位或瞳距偏了，或者镜架没调平。\n你拍张正面和侧面的照片给我，我先看框有没有歪，再看鼻托是不是一边高一边低。'
  },
  {
    id: 'w6',
    tag: '朋友圈（店主发）',
    text: '今天有位顾客来帮朋友配镜，拿着朋友的验光单，问得特别细：度数、散光、瞳距，一样不落。\n外行帮朋友配镜最容易漏瞳距——单子上那个 PD。少了这一项，度数再准，戴上也可能头晕。\n带单子来，缺哪项我帮你补齐再配。'
  }
];

var VIDEO = {
  title: '帮朋友配眼镜，别只看度数',
  dur: '30-45 秒，竖屏 9:16，门店实拍',
  lines: [
    '帮朋友配眼镜，最怕的不是贵，是配错。',
    '很多人只看到度数这一行，漏了下面这个——瞳距。',
    '度数、散光轴位、瞳距，三样齐了才能配。',
    '镜架内侧这串数字，52 是框宽，18 是鼻距，140 是镜腿长。',
    '脸宽往 52 以上挑，鼻梁窄的鼻距别超 18。',
    '帮朋友配，把单子和旧镜照片拍给我，十分钟给你配好。'
  ],
  shots: [
    { t: '0-3s', shot: '手持验光单怼镜头，手指点在单子上', line: '帮朋友配眼镜，最怕的不是贵，是配错。' },
    { t: '3-10s', shot: '单子特写，手指划到 PD 那一栏', line: '很多人只看到度数，漏了这行——瞳距。' },
    { t: '10-22s', shot: '三个镜头快切：单子 / 镜架内侧 / 戴上试戴架走两步', line: '度数、散光轴位、瞳距，三样齐了才能配。' },
    { t: '22-32s', shot: '店员拿一副镜架，指着镜腿内侧数字', line: '52 是框宽，18 是鼻距，140 是镜腿长。脸宽往 52 以上挑。' },
    { t: '32-40s', shot: '店员在柜台前抬头看镜头，身后是镜架墙', line: '把单子和旧镜照片拍给我，十分钟给你配好。' }
  ],
  prod: '拍摄要点：自然光，不要滤镜；单子拍清楚能看清字；口播用方言或普通话都行，别念稿感。'
};

var PACKS = [
  {
    id: 'p1',
    name: '微信视频号',
    title: '帮朋友配眼镜，这行字 90% 的人没看',
    body: '有位顾客来帮朋友配镜，拿着验光单，只看到「近视 300 度」，下面那栏瞳距根本没注意。\n度数只是三项里的一项，散光轴位和瞳距缺一样，配出来都可能戴着头晕。\n帮朋友配，把单子和旧镜照片一起拍给店里，能少走一趟。',
    tags: '#配眼镜 #瞳距 #帮朋友配镜',
    tip: '竖屏 9:16，40 秒内；开头 3 秒必须出现「帮朋友配眼镜」这句，视频号靠熟人转发，别用营销腔。'
  },
  {
    id: 'p2',
    name: '抖音',
    title: '帮朋友配眼镜，只报度数等于白配',
    body: '「他近视 300 度，直接配就行吧」——这句话每天都能听到。\n300 度只是球镜，还要看散光和轴位。缺一项，戴上就晕。\n镜架内侧 52□18-140，三个数分别管框宽、鼻距、镜腿长。\n把单子和旧镜拍给店里，比自己在网上猜靠谱。',
    tags: '#眼镜 #配镜知识 #验光单怎么看 #帮朋友配镜',
    tip: '前 3 秒抛冲突（只报度数＝白配），配大字幕；结尾留一句「单子发我看看」，引导私信。'
  },
  {
    id: 'p3',
    name: '快手',
    title: '帮朋友配眼镜，这三样不问清别付钱',
    body: '帮人配镜，别只问多少度。\n一问：单子是不是半年内的；二问：散光多少、轴位多少；三问：瞳距有没有量。\n三样齐了再配，不然白花钱还得重配。\n拿不准就把单子拍给我，我帮你对一遍。',
    tags: '#配眼镜 #眼镜店 #验光',
    tip: '口语、直给，别用专业词堆砌；语速可以快一点，字幕加大加粗，快手用户吃「教你避坑」这一套。'
  },
  {
    id: 'p4',
    name: '小红书',
    title: '帮朋友配镜必看｜这 3 项不看，配了也白配',
    body: '帮朋友配眼镜，最容易被忽略的三件事👇\n\n1️⃣ 单子是不是半年内的\n超过半年度数可能变了，只能当参考。\n\n2️⃣ 散光和轴位看了没\n只报「近视 300 度」不够，散光不矫正，看久了累、有重影。\n\n3️⃣ 瞳距（PD）有没有\n这栏最常被漏。瞳距不对，光学中心偏了，度数再准也晕。\n\n还有个小技巧：旧镜镜腿内侧有「52□18-140」，三个数分别是框宽、鼻距、镜腿长，拍给店里就能判断该挑大还是挑小。\n\n带单子来，缺哪项当场补。',
    tags: '#配眼镜 #验光单 #眼镜店 #帮朋友配镜 #配镜攻略',
    tip: '图文笔记更好发：单子实拍 + 镜架内侧数字特写 + 试戴照，三张图起；正文分点、留白，别写成广告。'
  },
  {
    id: 'p5',
    name: '哔哩哔哩',
    title: '验光单上这行字，一半人看不懂：SPH / CYL / AXIS / PD 到底啥意思',
    body: '帮朋友配眼镜，最难的不是挑框，是看懂那张单子。\n这期把验光单拆开讲：\n· SPH 球镜——近视或远视的量\n· CYL 柱镜——散光多少\n· AXIS 轴位——散光的方向，错几度就晕\n· PD 瞳距——两眼瞳孔的距离，最常被漏\n· ADD 下加光——四十岁后看近用的\n还会讲镜架内侧 52□18-140 这三个数怎么用。\n看完你帮朋友配镜，至少不会被一句「300 度」糊弄过去。',
    tags: '#眼镜 #验光 #科普 #配镜',
    tip: '横屏 16:9，3-5 分钟，标题带「看不懂」；封面用单子截图打红圈，B 站吃信息密度，讲慢一点没关系。'
  },
  {
    id: 'p6',
    name: '今日头条',
    title: '帮朋友配眼镜只报度数？这三项缺一项都可能配错',
    body: '不少人帮亲友配镜时，只拿到一句「他近视 300 度」就去下单。实际上，一副能戴得住的眼镜，至少要三项数据齐备：球镜度数、散光度数与轴位、瞳距。\n球镜决定离焦量，散光决定清晰度与舒适度，瞳距决定光学中心是否对准瞳孔。三项里缺任何一项，都可能出现戴着头晕、看久了累的情况。\n此外，镜架内侧通常标有类似「52□18-140」的尺寸，分别对应镜圈宽度、鼻梁宽度与镜腿长度，可作为挑选框型的依据。\n建议帮他人配镜时，先确认验光单是否为半年内、项目是否完整，再决定配镜方案。',
    tags: '#健康 #视力 #配眼镜',
    tip: '资讯体，标题不夸张；段落短、每段一个信息点；头条偏中老年读者，「帮亲友配镜」这个场景比「年轻人买眼镜」更容易被推荐。'
  }
];

var BAD = [
  { t: '别说「戴这个度数会降」', d: '度数变化跟用眼习惯、生长发育有关，任何镜片都不能承诺降度数。说了就是虚假宣传。' },
  { t: '别说「包治」「恢复视力」', d: '医疗器械和镜片都不能这么讲，被投诉一次就够麻烦。' },
  { t: '别替顾客拍板', d: '「这个就行」这种话不要说。给两档方案，把差别讲清，让他自己选。' },
  { t: '别报没有的价格', d: '不编折扣、不编赠品、不说「最后一天」。价格以门店实际为准。' },
  { t: '别承诺「保证舒服」', d: '改成「戴一周不舒服随时回来调」——这是能兑现的承诺。' }
];

/** 安全取数组第 i 项 */
function g(arr, i, dft) {
  if (!arr || !arr.length) return dft || '';
  return arr[i] || arr[i % arr.length] || dft || '';
}

/** 把卖点句改成能念出口的话：去掉「滤眩光：」这种前缀，给人群句加个引子 */
function speak(s) {
  var t = String(s || '');
  var i = t.indexOf('：');
  if (i > 0 && i <= 6) t = t.substring(i + 1);
  t = t.trim();
  if (/^(天天|平时|夏天|经常|预算|学生|上班)/.test(t)) t = '最适合' + t;
  return t;
}

/** 按已生成的认货卡拼一条竖屏短视频（分镜 + 口播），内容全部取自该款的 AI 卖点 */
function buildVideo(card, prod) {
  var no = prod.no || '';
  var one = card.oneLine || '';
  var lines = [];
  lines.push(one);
  lines.push(speak(g(card.function, 0)));
  lines.push(speak(g(card.suits, 0)));
  lines.push(speak(g(card.howToTell, 0)));
  lines.push('想看自己合不合适，带上你平时的用眼情况来店里试。');

  var shots = [
    { t: '0-3s', shot: '手持这副镜架怼镜头，背景是货架虚化', line: one },
    { t: '3-12s', shot: '镜片特写：手指顺着镜片边缘划过', line: speak(g(card.function, 0)) },
    { t: '12-22s', shot: '店员把镜架递到镜头前，展示框型和颜色', line: speak(g(card.suits, 0)) },
    { t: '22-32s', shot: '当场演示分辨方法（两片镜片叠十字 / 对手机屏）', line: speak(g(card.howToTell, 0)) },
    { t: '32-40s', shot: '店员抬头看镜头，身后是镜架墙', line: '想看自己合不合适，带上你平时的用眼情况来店里试。' }
  ];

  return {
    title: no + '｜' + one,
    dur: '30-45 秒，竖屏 9:16，门店实拍',
    lines: lines,
    shots: shots,
    prod: '拍摄要点：自然光不滤镜；开头 3 秒必须出现型号；演示分辨方法时手要稳、镜头凑近；全程不报价格。'
  };
}

/** 按认货卡拼六平台发布包：句子取自 AI 对该款的卖点，只做结构与平台语气适配 */
function buildPacks(card, prod) {
  var no = prod.no || '';
  var cat = prod.cat || '眼镜';
  var mat = (prod.material || '').replace(/\s+/g, '');
  var one = card.oneLine || '';
  var pitch = card.pitch || '';
  var tags = '#' + cat + ' #' + (prod.lensFn || '配镜') + (mat ? (' #' + mat) : '');

  return [
    {
      id: 'p1',
      name: '微信视频号',
      title: one,
      body: pitch,
      tags: tags,
      tip: '竖屏 9:16，40 秒内。开头 3 秒把型号和场景一起说出来。视频号靠熟人转发，用店员本人的口气，别改成广告腔。'
    },
    {
      id: 'p2',
      name: '抖音',
      title: no + '｜' + one,
      body: '「' + one + '」\n\n' + g(card.function, 0) + '\n' + g(card.function, 1) + '\n\n' + g(card.suits, 0) + '，戴着最明显。\n\n想看自己合不合适，把平时用眼的情况发我，我帮你对一下。',
      tags: tags + ' #眼镜知识',
      tip: '前 3 秒先抛场景（开车被晃眼 / 户外怕晒），配大字幕。结尾留一句引导私信，不要在视频里报价。'
    },
    {
      id: 'p3',
      name: '快手',
      title: no + ' 值不值，看这两点就够',
      body: '别听人吹，自己动手试：\n① ' + g(card.howToTell, 0) + '\n② ' + g(card.howToTell, 1) + '\n\n' + g(card.function, g(card.function.length - 1, 0)) + '\n\n就这两条，谁来都一样。拿不准的拍给我，我帮你看。',
      tags: tags,
      tip: '口语直给，语速快一点，字幕加大。快手吃「教你怎么验」这一套，别用书面语。'
    },
    {
      id: 'p4',
      name: '小红书',
      title: '「' + no + '」到底适合谁｜一篇讲清',
      body: '最近问这款的人多，统一说一下 👇\n\n它是啥：' + (card.what || one) + '\n\n适合谁：\n· ' + g(card.suits, 0) + '\n· ' + g(card.suits, 1) + '\n· ' + g(card.suits, 2) + '\n\n怎么自己验：\n· ' + g(card.howToTell, 0) + '\n· ' + g(card.howToTell, 1) + '\n\n想试的来店里，同型号还有别的色，戴上再定。',
      tags: tags + ' #配镜攻略',
      tip: '图文笔记更好发：一张型号特写 + 一张戴上的场景照 + 一张细节图。正文分点、留白，别写成硬广。'
    },
    {
      id: 'p5',
      name: '哔哩哔哩',
      title: no + '：' + cat + '里的这类工艺，到底解决什么问题',
      body: '这一期拆一副具体的：' + no + '。\n\n' + (card.what || '') + '\n\n它解决的三件事：\n· ' + g(card.function, 0) + '\n· ' + g(card.function, 1) + '\n· ' + g(card.function, 2) + '\n\n怎么分辨：\n· ' + g(card.howToTell, 0) + '\n· ' + g(card.howToTell, 1) + '\n\n这类产品的边界也说清楚：' + g(card.function, card.function.length - 1, '') + '\n看完你就知道该不该买这类。',
      tags: tags + ' #科普',
      tip: '横屏 16:9，3-5 分钟。封面用型号特写打红圈，B 站吃信息密度，讲慢一点没关系，别剪成带货。'
    },
    {
      id: 'p6',
      name: '今日头条',
      title: no + ' 这类' + cat + '，买之前先弄清三件事',
      body: '不少人挑' + cat + '只看外观和价格，其实更要紧的是三件事。\n\n第一，它到底是什么。' + (card.what || '') + '\n\n第二，解决什么问题。\n' + g(card.function, 0) + '\n' + g(card.function, 1) + '\n\n第三，怎么当面分辨。\n' + g(card.howToTell, 0) + '\n' + g(card.howToTell, 1) + '\n\n建议到店实际试戴，同型号不同色号戴着效果差别不小。',
      tags: tags,
      tip: '资讯体，段落短、每段一个信息点。头条偏中老年读者，用「买之前先弄清」这种实用标题更容易被推荐。'
    }
  ];
}

Page({
  data: {
    tab: 'q',
    tabs: [
      { k: 'q', t: '顾客怎么问' },
      { k: 'wx', t: '微信话术' },
      { k: 'v', t: '短视频' },
      { k: 'p', t: '六个平台' },
      { k: 'bad', t: '别这么说' }
    ],
    qa: QA,
    wx: WX,
    video: VIDEO,
    packs: PACKS,
    bad: BAD,
    openP: 'p1',
    // AI 生成台
    tgts: ['朋友', '父母', '孩子', '自己'],
    buds: ['500 以内', '500-1000', '1000 以上', '没提预算'],
    cares: ['价格', '好看', '戴着舒服', '防蓝光'],
    tgt: '朋友',
    bud: '没提预算',
    care: '价格',
    genOn: false,
    genMsg: '',
    aiOn: false,
    // 按产品生成
    prodOpen: false,
    prodLoad: false,
    prodGroups: [],
    curProd: null,
    prodSrc: '',
    // 发布账号状态（发出去用的是店主自己的号）
    bindOk: false,
    bindText: '正在查…',
    // 发布额度（全平台共用发送口，每店每天 2 次）
    quotaLeft: -1,
    quotaText: '正在查…'
  },

  onLoad: function () {
    wx.setNavigationBarTitle({ title: '帮朋友配镜' });
  },

  onShow: function () {
    this.loadBind();
  },

  /* 查六平台绑定情况 + 今日发布额度：有号能发、还有额度，才算真的能发出去 */
  loadBind: function () {
    var that = this;
    get('/platform-accounts').then(function (d) {
      if (!d.success) { that.setData({ bindText: '账号状态读取失败，点这里去绑定' }); return; }
      var ok = [];
      var need = [];
      (d.platforms || []).forEach(function (p) {
        if (p.hasValid) ok.push(p.platformName);
        else need.push(p.platformName);
      });
      that.setData({
        bindOk: ok.length > 0,
        bindText: ok.length > 0
          ? ('可发布：' + ok.join('、') + (need.length ? ('；待绑：' + need.join('、')) : ''))
          : ('六平台都还没绑，绑定后才能直接发')
      });
    });
    get('/ai/publish/quota').then(function (q) {
      if (!q.success) { that.setData({ quotaText: '额度读取失败，点这里查看' }); return; }
      var left = q.leftToday;
      that.setData({
        quotaLeft: left,
        quotaText: left > 0
          ? ('今天还能发 ' + left + ' 次（每天 ' + q.dailyLimit + ' 次，一次发六平台）'
            + (q.queueTotal > 0 ? ('，前面排队 ' + q.queueTotal + ' 批') : ''))
          : ('今天 2 次已用完，新的一批会排到明天自动发'
            + (q.queueTotal > 0 ? ('，当前排队 ' + q.queueTotal + ' 批') : ''))
      });
    });
  },

  onQueue: function () {
    wx.navigateTo({ url: '/pages/store-admin/publish-queue/index' });
  },

  // 带着当前这一版的文案与分镜去出片页，店主不用再抄一遍
  onVideo: function () {
    var v = this.data.video || {};
    var script = (v.shots || []).map(function (s) {
      return (s.t || '') + ' ' + (s.shot || '') + (s.line ? '｜' + s.line : '');
    }).join('\n');
    var content = (v.lines || []).join(' ');
    wx.navigateTo({
      url: '/pages/store-admin/video-studio/index'
        + '?title=' + encodeURIComponent(v.title || '')
        + '&content=' + encodeURIComponent(content)
        + '&script=' + encodeURIComponent(script)
    });
  },

  onBindAccount: function () {
    wx.navigateTo({ url: '/pages/store-admin/platform-bind/index' });
  },

  onTab: function (e) {
    var k = e.currentTarget.dataset.k;
    if (k === this.data.tab) return;
    this.setData({ tab: k });
  },

  onOpenP: function (e) {
    var id = e.currentTarget.dataset.id;
    this.setData({ openP: this.data.openP === id ? '' : id });
  },

  /** 三个选择组：tgt / bud / care */
  onPick: function (e) {
    var f = e.currentTarget.dataset.f;
    var v = e.currentTarget.dataset.v;
    var o = {};
    o[f] = v;
    this.setData(o);
  },

  /**
   * 让 AI 按当前场景重写一整套。
   * 后端没失败就覆盖；失败只提示，页面继续用本地精编版——不拿假内容冒充生成结果。
   */
  onGen: function () {
    if (this.data.genOn) return;
    if (!tk()) { toLogin(); return; }
    var that = this;
    this.setData({ genOn: true, genMsg: '正在生成，大约 20-40 秒…' });

    var q = '?target=' + encodeURIComponent(this.data.tgt)
      + '&budget=' + encodeURIComponent(this.data.bud)
      + '&care=' + encodeURIComponent(this.data.care);

    get('/ai/friend-talk' + q).then(function (d) {
      if (!d || d.success !== true) {
        var msg = (d && d.message) ? d.message : '连不上服务器';
        that.setData({ genOn: false, genMsg: '这次没生成出来：' + msg });
        wx.showToast({ title: '生成失败，用的还是精编版', icon: 'none' });
        return;
      }

      var vd = d.video || {};
      var data = {
        genOn: false,
        aiOn: true,
        genMsg: '本版由 AI 生成' + (d.credits ? (' · 扣 ' + d.credits + ' 积分') : '')
      };
      if (d.qa && d.qa.length) data.qa = d.qa;
      if (d.wx && d.wx.length) data.wx = d.wx;
      if (vd.title || (vd.shots && vd.shots.length)) {
        data.video = {
          title: vd.title || '',
          dur: vd.dur || '',
          lines: vd.lines || [],
          shots: vd.shots || [],
          prod: vd.prod || ''
        };
      }
      if (d.packs && d.packs.length) {
        data.packs = d.packs;
        data.openP = d.packs[0].id || 'p1';
      }
      that.setData(data);
      wx.showToast({ title: '已生成', icon: 'success' });
    });
  },

  /** 展开选品面板，首次展开才拉列表 */
  onProd: function () {
    if (this.data.prodOpen) { this.setData({ prodOpen: false }); return; }
    this.setData({ prodOpen: true });
    if (this.data.prodGroups.length || this.data.prodLoad) return;
    if (!tk()) { toLogin(); return; }

    var that = this;
    this.setData({ prodLoad: true });
    get('/ai/product-know').then(function (d) {
      if (!d || d.success !== true) {
        that.setData({ prodLoad: false });
        wx.showToast({ title: '商品没拉到', icon: 'none' });
        return;
      }
      that.setData({ prodLoad: false, prodGroups: (d.groups || []).slice(0, 5) });
    });
  },

  /**
   * 选中某款 → 拉认货卡（AI 按这款生成卖点，首次会扣积分，扣多少以后端 creditPrice 为准）
   * 拿到卡片后立刻拼出该款的短视频与六平台文案，覆盖整页。
   */
  onPickProd: function (e) {
    var id = e.currentTarget.dataset.id;
    var no = e.currentTarget.dataset.no || '';
    if (this.data.prodLoad) return;
    if (!tk()) { toLogin(); return; }

    var that = this;
    this.setData({ prodLoad: true, genMsg: '正在生成本款卖点（' + no + '），大约 20-40 秒…' });

    get('/ai/product-know/' + id).then(function (d) {
      if (!d || d.success !== true || !d.card) {
        that.setData({ prodLoad: false, genMsg: '这款的卖点没生成出来，稍后再点一次' });
        wx.showToast({ title: '生成失败', icon: 'none' });
        return;
      }
      var prod = d.product || { no: no };
      var packs = buildPacks(d.card, prod);
      var data = {
        prodLoad: false,
        prodOpen: false,
        curProd: prod,
        prodSrc: '本页文案取自「' + (prod.no || no) + '」的认货卡',
        aiOn: true,
        genMsg: '',
        video: buildVideo(d.card, prod),
        packs: packs,
        openP: 'p1'
      };
      that.setData(data);
      wx.showToast({ title: '按这款生成好了', icon: 'success' });
    });
  },

  /** 复制任意文本 */
  copy: function (e) {
    var t = e.currentTarget.dataset.t || '';
    if (!t) return;
    wx.setClipboardData({
      data: t,
      success: function () {
        wx.showToast({ title: '已复制', icon: 'success' });
      }
    });
  },

  /** 复制某个平台整包 */
  copyPack: function (e) {
    var id = e.currentTarget.dataset.id;
    var p = null;
    for (var i = 0; i < PACKS.length; i++) {
      if (PACKS[i].id === id) { p = PACKS[i]; }
    }
    if (!p) return;
    var txt = '【' + p.name + '】\n' + p.title + '\n\n' + p.body + '\n\n' + p.tags;
    wx.setClipboardData({
      data: txt,
      success: function () {
        wx.showToast({ title: '整包已复制', icon: 'success' });
      }
    });
  },

  /** 复制短视频完整脚本 */
  copyVideo: function () {
    var v = VIDEO;
    var s = v.title + '\n（' + v.dur + '）\n\n【分镜】\n';
    for (var i = 0; i < v.shots.length; i++) {
      var x = v.shots[i];
      s += x.t + ' | ' + x.shot + '\n口播：' + x.line + '\n\n';
    }
    s += '【口播连读】\n' + v.lines.join('\n') + '\n\n【' + v.prod + '】';
    wx.setClipboardData({
      data: s,
      success: function () {
        wx.showToast({ title: '脚本已复制', icon: 'success' });
      }
    });
  }
});
