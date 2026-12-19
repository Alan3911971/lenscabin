import json
import io

P = "task_board.lenscabin.json"
d = json.load(open(P, encoding="utf-8"))
tasks = d["tasks"]

new = {
    "id": "LC-PROD-PARITY-1104",
    "title": "生产对齐收口：本机 JDK17+Maven 落地、方法级等价验收推翻上轮结论、补回丢逻辑并带加固发版 + 打生产 tag",
    "status": "done",
    "owner": "workbuddy-agent(architect)",
    "updated": "2026-11-04 22:20",
    "priority": "P0",
    "progress": 100,
    "summary": (
        "① 本机装 Maven 3.9.16（D:\\devtools\\apache-maven-3.9.16）+ 复用 JDK17（D:\\devtools\\jdk-17.0.20.1+1），"
        "阿里云镜像，首建 5m24s、离线增量 ~40s，不再借生产机 /tmp 构建（规矩 286）。"
        "② 用生产机取回的线上 jar（46707b8b…，620 条目）做基线做方法级比对，推翻坑 #201「已等价」的结论（坑 #202）："
        "上一轮是拿服务器 /tmp 构建物比生产包，两次构建同源同缺，必然全过。"
        "③ 实际仍丢 3 处逻辑并已按生产写法补回：upload() 只支持图片 20MB（生产支持图片/视频/语音 + kind）、"
        "draftByIdOf() 只认顶层 Number（生产兼容 draftData.draftId 与字符串 id）、nz() 整个方法缺失（null/\"null\" 未清洗）。"
        "④ 重建后控制器仅剩 recognize() 1 条等价 codegen 差异；门禁实跑全 PASS/WARN 0；"
        "22:08 备份 backup/mod-merchant.jar.bak-20261104-220841，22:09 上线 47018ce0…（97,537,608B），"
        "启动 12.975s、NRestarts=0、/merchant/login 200、/merchant/api/app/ai/recognize 401（映射在）、重启后 ERROR 0。"
        "⑤ 沉淀工具 _tools/compare_prod_bytecode.py 与 _tools/diff_method.py；打 tag prod-20261103-1924。"
    ),
    "evidence": [
        "git HEAD 重建 vs 线上 jar：外层 620=620、仅生产有 0、同名不同内容 6（MerchantAppAiController + application.yml + 3 嵌套 jar + pom.properties）",
        "mod-saas-core：实质差异仅 ModelRouterService 家族（新增 normalizeImageUrls/getImagePublicBase，有意）",
        "mod-ai-agent：OrderAssistAgent 仅方法声明顺序不同（nvlOrNull），指令序列一致",
        "mod-common：317 条目零类差异",
        "发版门禁 pre-deploy-verify.sh：8 节全 PASS，WARN × 0",
        "线上 sha256 47018ce0170e8ced4c622f5dbe4f24b6f6842c878e4211d7281c51288488e04b，gsize 97537608",
        "回滚点 /opt/lenscabin/backup/mod-merchant.jar.bak-20261104-220841 = 46707b8b…",
    ],
    "next": (
        "残余风险：App 端拍视频/录语音开单需真机回归一次（服务端已与生产同源，新增面仅 normalizeImageUrls："
        "绝对地址放过、相对路径补公网基址、空串丢弃）。另：生产机 javap 17.0.18 与本机 17.0.20 小版本差异，"
        "出现大面积「只差偏移/宽度」时先查 JDK 大版本。"
    ),
    "tags": ["生产对齐", "坑202", "规矩285", "规矩286", "方法级字节码", "本机构建", "发版", "tag", "App视频语音开单"],
}

ids = {t.get("id") for t in tasks}
if new["id"] in ids:
    tasks = [new if t.get("id") == new["id"] else t for t in tasks]
else:
    tasks.append(new)

d["tasks"] = tasks
d["updated_at"] = "2026-11-04 22:20"
with io.open(P, "w", encoding="utf-8") as f:
    json.dump(d, f, ensure_ascii=False, indent=1)
print("tasks=%d" % len(tasks))
