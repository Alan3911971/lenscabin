package com.lenscabin.ai.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.ai.service.MediaParseService;
import com.lenscabin.saas.service.ModelRouterService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Agent 插件基类
 * <p>
 * 提供通用方法：
 * 1. AI 模型调用（通过 ModelRouterService 对接 OmniRoute）
 * 2. 系统提示词构建
 * 3. JSON 解析
 * 4. 对话历史管理
 * </p>
 * <p>
 * 所有具体 Agent 应继承此类，实现 handle() 方法和 getAgentType() 等抽象方法。
 * </p>
 */
public abstract class BaseAgentPlugin implements AgentPlugin {

    protected static final Logger log = LoggerFactory.getLogger(BaseAgentPlugin.class);
    protected static final ObjectMapper JSON = new ObjectMapper();

    @Autowired(required = false)
    protected ModelRouterService modelRouterService;

    @Autowired(required = false)
    protected DraftWriter draftWriter;

    @Autowired(required = false)
    protected MediaParseService mediaParseService;

    public BaseAgentPlugin() {
    }

    /**
     * 调用 AI 模型（带配额扣费）
     * @param request Agent 请求（含 storeId, agentType, history）
     * @param systemPrompt 系统提示词
     * @param userInput 用户输入
     * @param maxTokens 最大token
     * @return AI 回复内容
     */
    protected String callAiModel(AgentRequest request, String systemPrompt,
                                  String userInput, int maxTokens) {
        if (modelRouterService == null) {
            log.error("ModelRouterService 未注入，无法调用AI模型");
            return null;
        }

        try {
            // 转换对话历史
            List<ModelRouterService.ChatMessage> history = new ArrayList<>();
            if (request.getHistory() != null) {
                history = request.getHistory().stream()
                        .map(msg -> new ModelRouterService.ChatMessage(msg.getRole(), msg.getContent()))
                        .collect(Collectors.toList());
            }

            // 2026-11-24：图片型 PDF（扫描件/画册，正文只有页数没有文字）PDFBox 抽不出内容，
            // 直接喂文本等于「没有商品信息」。这里先把它渲染成前几页 JPG，转成图片走视觉通道。
            expandScannedPdfToImages(request);

            // 判断是否有图片，有图片走多模态调用
            if (request.getImageUrls() != null && !request.getImageUrls().isEmpty()) {
                log.info("使用多模态调用: imageCount={}", request.getImageUrls().size());
                // PDF 信息拼接到文本中
                String enhancedInput = enhanceInputWithPdf(request, userInput);
                return modelRouterService.chatCompletionWithImages(
                        request.getStoreId(),
                        getAgentType(),
                        systemPrompt,
                        enhancedInput,
                        request.getImageUrls(),
                        history,
                        maxTokens
                );
            } else {
                // 无图片，普通调用，把所有多媒体信息拼接到文本中
                String enhancedInput = enhanceInputWithMedia(request, userInput);
                return modelRouterService.chatCompletion(
                        request.getStoreId(),
                        getAgentType(),
                        systemPrompt,
                        enhancedInput,
                        history,
                        maxTokens
                );
            }
        } catch (ModelRouterService.QuotaInsufficientException e) {
            log.warn("配额不足: storeId={}, agentType={}", request.getStoreId(), getAgentType());
            throw e;
        } catch (ModelRouterService.ModelCallException e) {
            log.error("模型调用失败: agentType={}", getAgentType(), e);
            return null;
        } catch (Exception e) {
            log.error("AI模型调用异常: agentType={}", getAgentType(), e);
            return null;
        }
    }

    /**
     * 把多媒体信息（图片/PDF/Excel）拼接到用户输入中
     * PDF 和 Excel 会先解析提取文本内容，再拼接到输入中
     */
    protected String enhanceInputWithMedia(AgentRequest request, String userInput) {
        StringBuilder sb = new StringBuilder();

        if (userInput != null && !userInput.isEmpty()) {
            sb.append(userInput);
        }

        // 添加图片信息（图片走多模态，这里只在无图片多模态时作为备用）
        if (request.getImageUrls() != null && !request.getImageUrls().isEmpty()) {
            sb.append("\n\n【附件图片】\n");
            for (int i = 0; i < request.getImageUrls().size(); i++) {
                sb.append("图片").append(i + 1).append(": ").append(request.getImageUrls().get(i)).append("\n");
            }
            sb.append("请根据图片内容识别相关信息。");
        }

        // 添加PDF文本内容（先解析提取文本）
        if (request.getPdfUrls() != null && !request.getPdfUrls().isEmpty()) {
            for (int i = 0; i < request.getPdfUrls().size(); i++) {
                String pdfUrl = request.getPdfUrls().get(i);
                String localPath = urlToLocalPath(pdfUrl);
                String pdfText = extractPdfText(localPath);

                sb.append("\n\n【附件PDF文档").append(i + 1).append("内容】\n");
                if (pdfText != null && !pdfText.isEmpty()) {
                    sb.append(pdfText);
                } else {
                    sb.append("（PDF解析失败或为空，URL: ").append(pdfUrl).append("）");
                }
            }
        }

        // 添加Excel数据内容（先解析提取表格）
        if (request.getExcelUrls() != null && !request.getExcelUrls().isEmpty()) {
            for (int i = 0; i < request.getExcelUrls().size(); i++) {
                String excelUrl = request.getExcelUrls().get(i);
                String localPath = urlToLocalPath(excelUrl);
                String excelText = parseDocumentText(localPath);

                sb.append("\n\n【附件").append(documentLabel(localPath)).append("文件").append(i + 1).append("内容】\n");
                if (excelText != null && !excelText.isEmpty()) {
                    sb.append(excelText);
                } else {
                    sb.append("（Excel解析失败或为空，URL: ").append(excelUrl).append("）");
                }
            }
        }

        // 添加附件名称信息
        if (request.getAttachments() != null && !request.getAttachments().isEmpty()) {
            sb.append("\n\n【附件列表】\n");
            for (Map<String, Object> att : request.getAttachments()) {
                sb.append("- ").append(att.get("name"));
                if (att.get("type") != null) {
                    sb.append(" (").append(att.get("type")).append(")");
                }
                sb.append("\n");
            }
        }

        return sb.toString();
    }

    /**
     * 仅把PDF信息拼接到用户输入中（图片走多模态时使用）
     */
    protected String enhanceInputWithPdf(AgentRequest request, String userInput) {
        StringBuilder sb = new StringBuilder();

        if (userInput != null && !userInput.isEmpty()) {
            sb.append(userInput);
        }

        // 添加PDF文本内容（先解析提取文本）
        if (request.getPdfUrls() != null && !request.getPdfUrls().isEmpty()) {
            for (int i = 0; i < request.getPdfUrls().size(); i++) {
                String pdfUrl = request.getPdfUrls().get(i);
                String localPath = urlToLocalPath(pdfUrl);
                String pdfText = extractPdfText(localPath);

                sb.append("\n\n【附件PDF文档").append(i + 1).append("内容】\n");
                if (pdfText != null && !pdfText.isEmpty()) {
                    sb.append(pdfText);
                } else {
                    sb.append("（PDF解析失败或为空，URL: ").append(pdfUrl).append("）");
                }
            }
        }

        // 添加Excel数据内容
        if (request.getExcelUrls() != null && !request.getExcelUrls().isEmpty()) {
            for (int i = 0; i < request.getExcelUrls().size(); i++) {
                String excelUrl = request.getExcelUrls().get(i);
                String localPath = urlToLocalPath(excelUrl);
                String excelText = parseDocumentText(localPath);

                sb.append("\n\n【附件").append(documentLabel(localPath)).append("文件").append(i + 1).append("内容】\n");
                if (excelText != null && !excelText.isEmpty()) {
                    sb.append(excelText);
                } else {
                    sb.append("（Excel解析失败或为空，URL: ").append(excelUrl).append("）");
                }
            }
        }

        return sb.toString();
    }

    /** 图片型 PDF 转成图片时的最大页数（前 N 页足够识别第一款商品） */
    private static final int PDF_RASTER_MAX_PAGES = 4;
    /** 每页抽到的有效字符少于这个数，就认为它是扫描件/纯图页 */
    private static final int PDF_TEXT_MIN_CHARS = 200;

    /**
     * 本次请求刚渲染出来的页图 URL（ThreadLocal）。
     * <p>为什么要留一份：AgentRouter 会复制请求对象，Controller 拿到手的 request.imageUrls
     * 里没有这些页图，而批量确认单要靠「图N → 真实 URL」把每款商品的正面照绑回去。</p>
     */
    private static final ThreadLocal<List<String>> LAST_RASTER_PAGES = new ThreadLocal<>();

    /** 本次渲染的页窗口：{起始页, 结束页, PDF 总页数}，1 起算，用于「继续识别后面的页」 */
    private static final ThreadLocal<int[]> LAST_PDF_WINDOW = new ThreadLocal<>();

    /** Controller 在 agentRouter.route() 之后调用：取走本次渲染的页图（取完即清，避免串请求） */
    public static List<String> takeLastRasterPages() {
        List<String> v = LAST_RASTER_PAGES.get();
        LAST_RASTER_PAGES.remove();
        return v == null ? new ArrayList<>() : v;
    }

    /** 取走本次的页窗口 {from,to,total}；没渲染过返回 null */
    public static int[] takeLastPdfWindow() {
        int[] v = LAST_PDF_WINDOW.get();
        LAST_PDF_WINDOW.remove();
        return v;
    }

    /**
     * 图片型 PDF → 前几页 JPG，塞进 request.imageUrls 走视觉通道。
     *
     * <p>为什么需要：品牌画册 / 扫描镜架目录的 PDF 里只有图片，PDFBox 抽出的
     * "文本"只有每页的空格和页码（实测 140 页只抽出 140 个字符），
     * 喂给模型就是「未读取到有效商品信息、confidence 0」。</p>
     */
    protected void expandScannedPdfToImages(AgentRequest request) {
        if (request == null || request.getPdfUrls() == null || request.getPdfUrls().isEmpty()) {
            return;
        }
        List<String> extra = new ArrayList<>();
        for (String pdfUrl : request.getPdfUrls()) {
            String localPath = urlToLocalPath(pdfUrl);
            String text = extractPdfText(localPath);
            int chars = text == null ? 0 : text.replaceAll("[\\s\\u3000]", "").length();
            if (chars >= PDF_TEXT_MIN_CHARS) continue;   // 有真实文字，走文本就够
            try {
                // 2026-11-24：样册批量建档要把更多页喂给模型（一页一两个型号，4 页不够）。
                // 调用方通过 context.pdfRasterPages 指定，默认 4。
                int maxPages = PDF_RASTER_MAX_PAGES;
                Object want = request.getContextValue("pdfRasterPages");
                if (want instanceof Number) {
                    maxPages = Math.max(1, Math.min(24, ((Number) want).intValue()));
                }
                /* 2026-11-25：样册超过一批页数时，前端用 pageFrom 续读后面的页 */
                int pageFrom = 1;
                Object pf = request.getContextValue("pdfPageFrom");
                if (pf instanceof Number) pageFrom = Math.max(1, ((Number) pf).intValue());
                List<String> pages = rasterizePdfToJpgs(localPath, maxPages, pageFrom);
                extra.addAll(pages);
                log.info("PDF疑似图片型(有效字符{}), 已渲染{}页转视觉识别: {}",
                        chars, pages.size(), pdfUrl);
            } catch (Exception e) {
                log.warn("PDF转图片失败，仍按文本处理: {} - {}", pdfUrl, e.getMessage());
            }
        }
        if (!extra.isEmpty()) {
            LAST_RASTER_PAGES.set(new ArrayList<>(extra));
            if (request.getImageUrls() == null) {
                request.setImageUrls(new ArrayList<>());
            }
            request.getImageUrls().addAll(extra);
        }
    }

    /**
     * 把 PDF 前 N 页渲染成 JPG，写到 /opt/lenscabin/uploads/ai/app/日期/pdfpages/ 下，
     * 返回可直接给模型用的绝对 URL（/merchant/ai-files/ 目录对外可访问）。
     */
    protected List<String> rasterizePdfToJpgs(String localPath, int maxPages) throws Exception {
        return rasterizePdfToJpgs(localPath, maxPages, 1);
    }

    /**
     * 把 PDF 第 {@code startPage} 页起的前 N 页渲染成 JPG（1 起算）。
     */
    protected List<String> rasterizePdfToJpgs(String localPath, int maxPages, int startPage) throws Exception {
        List<String> urls = new ArrayList<>();
        if (localPath == null) return urls;
        File pdf = new File(localPath);
        if (!pdf.exists()) return urls;

        String day = new SimpleDateFormat("yyyyMMdd").format(new java.util.Date());
        String relDir = "app/" + day + "/pdfpages/";
        File dir = new File("/opt/lenscabin/uploads/ai/" + relDir);
        if (!dir.exists() && !dir.mkdirs()) {
            log.warn("PDF转图片目录创建失败: {}", dir.getAbsolutePath());
            return urls;
        }

        String base = pdf.getName().replaceAll("[^A-Za-z0-9.-]", "_");
        base = base.replaceAll("\\.pdf$", "");
        long stamp = System.currentTimeMillis();

        try (org.apache.pdfbox.pdmodel.PDDocument doc =
                     org.apache.pdfbox.pdmodel.PDDocument.load(pdf)) {
            org.apache.pdfbox.rendering.PDFRenderer renderer =
                    new org.apache.pdfbox.rendering.PDFRenderer(doc);
            int total = doc.getNumberOfPages();
            int begin = Math.max(1, Math.min(startPage, total));
            int end = Math.min(total, begin + maxPages - 1);
            LAST_PDF_WINDOW.set(new int[]{begin, end, total});
            for (int p = begin; p <= end; p++) {
                String name = base + "_" + stamp + "_p" + p + ".jpg";
                java.awt.image.BufferedImage img = renderer.renderImageWithDPI(p - 1, 140);
                /* 2026-11-24：140DPI 的画册页单张 1.5MB，12 页一次给多模态模型会触发
                   「Timeout while downloading url」400。缩到宽 ≤1050 并按 0.78 压缩，
                   单页降到 200-400KB，型号文字仍清晰可读。 */
                img = downscaleToWidth(img, 1050);
                writeJpeg(img, new File(dir, name), 0.78f);
                urls.add("https://lenscabin.com/merchant/ai-files/" + relDir + name);
            }
        }
        return urls;
    }

    /**
     * 2026-11-29：AI 给的 box 只能定位到「大概哪儿」，实测一页 3-4 副斜排时 box 常偏松，
     * 裁出来边缘会带进邻款的一角（镜腿/镜框碎片）。这里在白底页图上先以 box 中心为种子做连通域，
     * 把真实镜身范围量出来再裁，等于自动收紧边界。
     *
     * <p>做法：box 外扩 15% 当搜索区 → 非白像素（任一通道 &lt; 228）二值化 → 从中心 4-连通泛洪 →
     * 取该连通块的外接框，四边各留 4% 余白。连通块太小（&lt;搜索区 2%）时认为没量准，退回原 box 硬裁。</p>
     */
    public static java.awt.image.BufferedImage cropByBoxAuto(
            java.awt.image.BufferedImage src, double[] box) {
        if (src == null || box == null || box.length != 4) return null;
        int W = src.getWidth(), H = src.getHeight();
        int bx = (int) Math.round(box[0] * W);
        int by = (int) Math.round(box[1] * H);
        int bw = (int) Math.round(box[2] * W);
        int bh = (int) Math.round(box[3] * H);
        if (bw < 8 || bh < 8) return cropByBox(src, box);
        int m = (int) Math.round(Math.max(bw, bh) * 0.15);
        int rx0 = Math.max(0, bx - m), ry0 = Math.max(0, by - m);
        int rx1 = Math.min(W - 1, bx + bw + m), ry1 = Math.min(H - 1, by + bh + m);
        int rw = rx1 - rx0 + 1, rh = ry1 - ry0 + 1;
        if (rw < 10 || rh < 10) return cropByBox(src, box);

        boolean[] ink = new boolean[rw * rh];
        for (int y = 0; y < rh; y++) {
            int py = ry0 + y;
            for (int x = 0; x < rw; x++) {
                int px = rx0 + x;
                int rgb = src.getRGB(px, py);
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                ink[y * rw + x] = (r < 228 || g < 228 || b < 228);
            }
        }

        /* 种子：box 中心；中心是白底时取搜索区内离中心最近的非白点 */
        int cx = Math.min(rw - 1, Math.max(0, bx + bw / 2 - rx0));
        int cy = Math.min(rh - 1, Math.max(0, by + bh / 2 - ry0));
        int seed = -1;
        if (ink[cy * rw + cx]) seed = cy * rw + cx;
        else {
            int best = Integer.MAX_VALUE;
            for (int y = 0; y < rh; y++) {
                for (int x = 0; x < rw; x++) {
                    if (!ink[y * rw + x]) continue;
                    int d = (x - cx) * (x - cx) + (y - cy) * (y - cy);
                    if (d < best) { best = d; seed = y * rw + x; }
                }
            }
        }
        if (seed < 0) return cropByBox(src, box);

        int[] stack = new int[rw * rh];
        int sp = 0;
        stack[sp++] = seed;
        boolean[] seen = new boolean[rw * rh];
        seen[seed] = true;
        int minx = rw, miny = rh, maxx = -1, maxy = -1, count = 0;
        while (sp > 0) {
            int cur = stack[--sp];
            int x = cur % rw, y = cur / rw;
            count++;
            if (x < minx) minx = x;
            if (x > maxx) maxx = x;
            if (y < miny) miny = y;
            if (y > maxy) maxy = y;
            if (x > 0) { int n = cur - 1; if (!seen[n] && ink[n]) { seen[n] = true; stack[sp++] = n; } }
            if (x < rw - 1) { int n = cur + 1; if (!seen[n] && ink[n]) { seen[n] = true; stack[sp++] = n; } }
            if (y > 0) { int n = cur - rw; if (!seen[n] && ink[n]) { seen[n] = true; stack[sp++] = n; } }
            if (y < rh - 1) { int n = cur + rw; if (!seen[n] && ink[n]) { seen[n] = true; stack[sp++] = n; } }
        }
        if (count < rw * rh * 0.02) return cropByBox(src, box);

        int pad = Math.max(4, (int) Math.round(Math.max(maxx - minx, maxy - miny) * 0.04));
        int fx0 = Math.max(0, rx0 + minx - pad);
        int fy0 = Math.max(0, ry0 + miny - pad);
        int fx1 = Math.min(W - 1, rx0 + maxx + pad);
        int fy1 = Math.min(H - 1, ry0 + maxy + pad);
        try {
            java.awt.image.BufferedImage out = src.getSubimage(fx0, fy0, fx1 - fx0 + 1, fy1 - fy0 + 1);
            return copyImage(out);
        } catch (Throwable e) {
            return cropByBox(src, box);
        }
    }

    /**
     * 2026-11-29：按 AI 给的归一化框，把页图裁成单款正面照，给商品主图/试戴图用。
     *
     * <p>为什么要按页重新渲染：喂给模型的是缩到 1050 宽的页图，直接在上面裁只有 400px 左右，
     * 手机上看试戴图会糊。这里回到 PDF 重渲染整页再裁，单款图宽 600-900px。</p>
     *
     * <p><b>内存</b>：140MB 的画册 PDF 一页 200DPI 就 40MB+ 位图，一次多页会 OOM（实测 1.5G 堆打爆），
     * 所以一次只渲染一页、按 {@code maxWidth} 封顶，裁完立刻丢。</p>
     */
    public static java.awt.image.BufferedImage renderPdfPageCapped(
            String localPdfPath, int pageNo, int maxWidth) {
        if (localPdfPath == null || pageNo < 1) return null;
        File pdf = new File(localPdfPath);
        if (!pdf.exists()) return null;
        try (org.apache.pdfbox.pdmodel.PDDocument doc =
                     org.apache.pdfbox.pdmodel.PDDocument.load(pdf)) {
            if (pageNo > doc.getNumberOfPages()) return null;
            org.apache.pdfbox.rendering.PDFRenderer renderer =
                    new org.apache.pdfbox.rendering.PDFRenderer(doc);
            org.apache.pdfbox.pdmodel.PDPage page = doc.getPage(pageNo - 1);
            float pageW = page.getCropBox().getWidth();
            if (pageW <= 0) pageW = 595f;
            /* 以 72dpi 为 1.0：先按 200DPI 算，再按 maxWidth 封顶，避免超大页爆内存 */
            float scale = Math.min(200f / 72f, maxWidth / pageW);
            return renderer.renderImage(pageNo - 1, scale);
        } catch (Throwable e) {
            log.warn("裁图渲染第{}页失败: {}", pageNo, e.getMessage());
            return null;
        }
    }

    /**
     * 2026-11-29：裁好之后再「收拾一遍」——把框里残留的邻款一角/边角碎块刷成白底。
     *
     * <p>模型现在给的框基本能框住一整副，但斜排版式下偶尔还会带进邻款 5%-10% 的一角。
     * 这里在已经裁好的小图里重新找主体（离中心最近的那块墨迹），只要它是像样的主体
     * （占比够、宽高比像一副眼镜），就把不属于它、又不在它 8px 之内的墨迹刷白；
     * 任何一步不合常理就直接原样返回，宁可留一点背景也不切坏商品。</p>
     */
    public static java.awt.image.BufferedImage tidyShot(java.awt.image.BufferedImage base) {
        if (base == null || base.getWidth() < 40 || base.getHeight() < 40) return base;
        int W = base.getWidth(), H = base.getHeight();
        boolean[] ink = new boolean[W * H];
        boolean[] edge = new boolean[W * H];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int rgb = base.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
                int l = (r * 299 + g * 587 + b * 114) / 1000;
                ink[y * W + x] = (l < 165) || (mx - mn > 12 && l < 240);
            }
        }
        for (int y = 1; y < H - 1; y++) {
            for (int x = 1; x < W - 1; x++) {
                int dx = Math.abs(lumOf(base.getRGB(x + 1, y)) - lumOf(base.getRGB(x - 1, y)));
                int dy = Math.abs(lumOf(base.getRGB(x, y + 1)) - lumOf(base.getRGB(x, y - 1)));
                edge[y * W + x] = (dx + dy) >= 22;
            }
        }
        int cx = W / 2, cy = H / 2, seed = -1;
        if (ink[cy * W + cx]) seed = cy * W + cx;
        else {
            int best = Integer.MAX_VALUE;
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    if (!ink[y * W + x]) continue;
                    int d = (x - cx) * (x - cx) + (y - cy) * (y - cy);
                    if (d < best) { best = d; seed = y * W + x; }
                }
            }
        }
        if (seed < 0) return base;
        boolean[] keep = floodMask(ink, W, H, seed);
        int minx = W, miny = H, maxx = -1, maxy = -1, cnt = 0;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                if (!keep[y * W + x]) continue;
                cnt++;
                if (x < minx) minx = x;
                if (x > maxx) maxx = x;
                if (y < miny) miny = y;
                if (y > maxy) maxy = y;
            }
        }
        if (cnt < W * H * 0.05) return base;
        int bw = maxx - minx + 1, bh = maxy - miny + 1;
        double ratio = (double) bw / bh;
        /* 单副「正面打开」的眼镜：宽高比一般 1.5-3.5、宽度占大半画面；
           不满足就认为主体没量准（比如只圈到一片镜片），原样返回，绝不硬抹 */
        if (ratio < 1.2 || ratio > 4.2 || bw < W * 0.5) return base;

        /* 主体 + 周边 20px 之内保留；之外整片刷白 —— 邻款残角多半是浅色（银色/透明框），
           光看「墨迹」判不出来，索性按「离主体远不远」来处理 */
        boolean[] prot = new boolean[W * H];
        int R = 20;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                if (!keep[y * W + x]) continue;
                for (int dy = -R; dy <= R; dy++) {
                    for (int dx = -R; dx <= R; dx++) {
                        int ny = y + dy, nx = x + dx;
                        if (ny >= 0 && ny < H && nx >= 0 && nx < W) prot[ny * W + nx] = true;
                    }
                }
            }
        }
        int pad = Math.max(6, (int) Math.round(Math.max(bw, bh) * 0.05));
        int ox0 = Math.max(0, minx - pad), oy0 = Math.max(0, miny - pad);
        int ox1 = Math.min(W - 1, maxx + pad), oy1 = Math.min(H - 1, maxy + pad);
        int ow = ox1 - ox0 + 1, oh = oy1 - oy0 + 1;
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(
                ow, oh, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < oh; y++) {
            for (int x = 0; x < ow; x++) {
                int gx = ox0 + x, gy = oy0 + y, li = gy * W + gx;
                if (keep[li]) {
                    out.setRGB(x, y, base.getRGB(gx, gy));
                    continue;
                }
                int rgb = base.getRGB(gx, gy);
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
                int l = (r * 299 + g * 587 + b * 114) / 1000;
                /* 主体附近那条「灰底」也要漂白，否则边框留一圈脏影子；
                   但浅色/彩色框（米色、银色）亮度低或有彩度，照样保留 */
                boolean bgish = l > 212 && (mx - mn) < 8;
                out.setRGB(x, y, (prot[li] && !bgish) ? rgb : 0xFFFFFF);
            }
        }
        return out;
    }

    /**
     * 2026-11-29：商品主图裁切（样册一页 3-4 副，必须只出「这一副」正面打开的镜身）。
     *
     * <p>踩过的坑：① 直接按 AI 的 box 裁，box 普遍偏松，边缘会带进邻款镜框/编号文字；
     * ② 按「非白像素连通域」收紧，纸张暗角和阴影会把整页连成一片，邻款照样进来；
     * ③ 按行/列扫描找空白带，相邻款贴近时根本没有整行空白，照样穿过去。</p>
     *
     * <p>现在的做法：墨迹只认「够暗 或 有彩度」（阴影/纸纹是中性灰，被排除）→ 在 box 周围标出所有
     * 墨迹连通块 → 取与 box 重叠最多的块当左/右镜片，再把水平相邻、纵向重叠的另一块并进来
     * （透明鼻梁的款两片本来就不连通）→ 按这两块的外接框加余白裁剪 → 框内不属于主体、
     * 但离主体 9px 以外的像素一律刷白，输出电商白底图。透明框靠「轮廓梯度」保留线条。</p>
     *
     * <p>量不准（重叠面积太小）时退回按 box 硬裁，宁可多留背景也不切坏。</p>
     */
    public static java.awt.image.BufferedImage cropMainShot(
            java.awt.image.BufferedImage src, double[] box) {
        if (src == null || box == null || box.length != 4) return null;
        int W = src.getWidth(), H = src.getHeight();
        int bx = (int) Math.round(box[0] * W);
        int by = (int) Math.round(box[1] * H);
        int bw = (int) Math.round(box[2] * W);
        int bh = (int) Math.round(box[3] * H);
        if (bw < 20 || bh < 20) return cropByBox(src, box);
        int PROTECT = 9;
        int m = Math.max((int) Math.round(Math.max(bw, bh) * 0.14), PROTECT * 4);
        int rx0 = Math.max(0, bx - m), ry0 = Math.max(0, by - m);
        int rx1 = Math.min(W - 1, bx + bw + m), ry1 = Math.min(H - 1, by + bh + m);
        int rw = rx1 - rx0 + 1, rh = ry1 - ry0 + 1;
        if (rw < 30 || rh < 30) return cropByBox(src, box);

        boolean[] ink = new boolean[rw * rh];
        boolean[] edge = new boolean[rw * rh];
        for (int y = 0; y < rh; y++) {
            for (int x = 0; x < rw; x++) {
                int rgb = src.getRGB(rx0 + x, ry0 + y);
                int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
                int l = (r * 299 + g * 587 + b * 114) / 1000;
                ink[y * rw + x] = (l < 165) || (mx - mn > 12 && l < 240);
            }
        }
        for (int y = 1; y < rh - 1; y++) {
            for (int x = 1; x < rw - 1; x++) {
                int dx = Math.abs(lumOf(src.getRGB(rx0 + x + 1, ry0 + y)) - lumOf(src.getRGB(rx0 + x - 1, ry0 + y)));
                int dy = Math.abs(lumOf(src.getRGB(rx0 + x, ry0 + y + 1)) - lumOf(src.getRGB(rx0 + x, ry0 + y - 1)));
                edge[y * rw + x] = (dx + dy) >= 22;
            }
        }

        java.util.List<boolean[]> comps = new java.util.ArrayList<>();
        java.util.List<int[]> metas = new java.util.ArrayList<>();
        boolean[] done = new boolean[rw * rh];
        for (int i = 0; i < rw * rh; i++) {
            if (!ink[i] || done[i]) continue;
            boolean[] comp = floodMask(ink, rw, rh, i);
            int minx = rw, miny = rh, maxx = -1, maxy = -1, cnt = 0, ov = 0;
            for (int y = 0; y < rh; y++) {
                for (int x = 0; x < rw; x++) {
                    int idx = y * rw + x;
                    if (!comp[idx]) continue;
                    done[idx] = true;
                    cnt++;
                    if (x < minx) minx = x;
                    if (x > maxx) maxx = x;
                    if (y < miny) miny = y;
                    if (y > maxy) maxy = y;
                    int gx = rx0 + x, gy = ry0 + y;
                    if (gx >= bx && gx < bx + bw && gy >= by && gy < by + bh) ov++;
                }
            }
            if (ov <= 0) continue;
            comps.add(comp);
            metas.add(new int[]{minx, miny, maxx, maxy, ov, cnt});
        }
        if (comps.isEmpty()) return cropByBox(src, box);

        int first = -1, bestOv = -1;
        for (int j = 0; j < comps.size(); j++) {
            if (metas.get(j)[4] > bestOv) { bestOv = metas.get(j)[4]; first = j; }
        }
        if (first < 0 || bestOv < bw * bh * 0.02) return cropByBox(src, box);
        int[] m1 = metas.get(first);
        int second = -1;
        for (int j = 0; j < comps.size(); j++) {
            if (j == first) continue;
            int[] m2 = metas.get(j);
            int yov = Math.min(m1[3], m2[3]) - Math.max(m1[1], m2[1]);
            int gap = Math.max(0, Math.max(m1[0], m2[0]) - Math.min(m1[2], m2[2]));
            int h1 = m1[3] - m1[1], h2 = m2[3] - m2[1];
            if (yov > 0.4 * Math.min(h1, h2) && gap < Math.max(gap, (int) (0.12 * rw)) && m2[5] > 0.3 * m1[5]) {
                second = j;
                break;
            }
        }
        boolean[] keep = comps.get(first);
        int kx0 = m1[0], ky0 = m1[1], kx1 = m1[2], ky1 = m1[3];
        if (second >= 0) {
            int[] m2 = metas.get(second);
            boolean[] k2 = comps.get(second);
            for (int i = 0; i < keep.length; i++) if (k2[i]) keep[i] = true;
            kx0 = Math.min(kx0, m2[0]);
            ky0 = Math.min(ky0, m2[1]);
            kx1 = Math.max(kx1, m2[2]);
            ky1 = Math.max(ky1, m2[3]);
        }
        int pad = Math.max(10, (int) Math.round(Math.max(kx1 - kx0, ky1 - ky0) * 0.08));
        int cx0 = Math.max(rx0, rx0 + kx0 - pad), cy0 = Math.max(ry0, ry0 + ky0 - pad);
        int cx1 = Math.min(rx1, rx0 + kx1 + pad), cy1 = Math.min(ry1, ry0 + ky1 + pad);
        int cw = cx1 - cx0 + 1, ch = cy1 - cy0 + 1;
        if (cw < 20 || ch < 20) return cropByBox(src, box);

        boolean[] prot = new boolean[rw * rh];
        for (int y = 0; y < rh; y++) {
            for (int x = 0; x < rw; x++) {
                if (!keep[y * rw + x]) continue;
                for (int dy = -PROTECT; dy <= PROTECT; dy++) {
                    for (int dx = -PROTECT; dx <= PROTECT; dx++) {
                        int ny = y + dy, nx = x + dx;
                        if (ny >= 0 && ny < rh && nx >= 0 && nx < rw) prot[ny * rw + nx] = true;
                    }
                }
            }
        }
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(
                cw, ch, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < ch; y++) {
            for (int x = 0; x < cw; x++) {
                int li = (cy0 + y - ry0) * rw + (cx0 + x - rx0);
                boolean keepPix = li >= 0 && li < keep.length
                        && (keep[li] || (prot[li] && (ink[li] || edge[li])));
                out.setRGB(x, y, keepPix ? src.getRGB(cx0 + x, cy0 + y) : 0xFFFFFF);
            }
        }
        return out;
    }

    static int lumOf(int rgb) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        return (r * 299 + g * 587 + b * 114) / 1000;
    }

    static boolean[] floodMask(boolean[] ink, int rw, int rh, int seed) {
        boolean[] seen = new boolean[rw * rh];
        int[] st = new int[rw * rh];
        int sp = 0;
        st[sp++] = seed;
        seen[seed] = true;
        while (sp > 0) {
            int cur = st[--sp];
            int x = cur % rw, y = cur / rw;
            if (x > 0) { int n = cur - 1; if (!seen[n] && ink[n]) { seen[n] = true; st[sp++] = n; } }
            if (x < rw - 1) { int n = cur + 1; if (!seen[n] && ink[n]) { seen[n] = true; st[sp++] = n; } }
            if (y > 0) { int n = cur - rw; if (!seen[n] && ink[n]) { seen[n] = true; st[sp++] = n; } }
            if (y < rh - 1) { int n = cur + rw; if (!seen[n] && ink[n]) { seen[n] = true; st[sp++] = n; } }
        }
        return seen;
    }

    /** 按归一化框裁图；框不合法返回 null */
    public static java.awt.image.BufferedImage cropByBox(
            java.awt.image.BufferedImage src, double[] box) {
        if (src == null || box == null || box.length != 4) return null;
        int W = src.getWidth(), H = src.getHeight();
        int x = (int) Math.round(box[0] * W);
        int y = (int) Math.round(box[1] * H);
        int w = (int) Math.round(box[2] * W);
        int h = (int) Math.round(box[3] * H);
        if (w <= 8 || h <= 8) return null;
        x = Math.max(0, Math.min(x, W - 9));
        y = Math.max(0, Math.min(y, H - 9));
        w = Math.min(w, W - x);
        h = Math.min(h, H - y);
        if (w <= 8 || h <= 8) return null;
        try {
            /* getSubimage 与原图共享像素缓冲，拿着它整页位图就释放不掉（OOM 元凶），必须复制出来 */
            return copyImage(src.getSubimage(x, y, w, h));
        } catch (Exception e) {
            return null;
        }
    }

    /** 把（可能与其他图共享 raster 的）子图复制成独立位图，便于早期释放原页 */
    protected static java.awt.image.BufferedImage copyImage(java.awt.image.BufferedImage src) {
        if (src == null) return null;
        java.awt.image.BufferedImage dst = new java.awt.image.BufferedImage(
                src.getWidth(), src.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = dst.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return dst;
    }

    /** 裁出来的单款图落盘：app/日期/productshots/，返回相对路径（拼 /merchant/ai-files/ 前缀对外） */
    public static String saveProductShot(java.awt.image.BufferedImage img, String base, String tag) {
        try {
            String day = new SimpleDateFormat("yyyyMMdd").format(new java.util.Date());
            String relDir = "app/" + day + "/productshots/";
            File dir = new File("/opt/lenscabin/uploads/ai/" + relDir);
            if (!dir.exists() && !dir.mkdirs()) return "";
            String safe = (base == null ? "shot" : base).replaceAll("[^A-Za-z0-9._-]", "_");
            String name = safe + "_" + System.currentTimeMillis() + "_" + tag + ".jpg";
            java.awt.image.BufferedImage outImg = downscaleToWidth(img, 1000);
            writeJpeg(outImg, new File(dir, name), 0.9f);
            return relDir + name;
        } catch (Exception e) {
            log.warn("保存商品裁图失败: {}", e.getMessage());
            return "";
        }
    }

    /** 等比缩到指定最大宽度（已经更窄就原样返回） */
    protected static java.awt.image.BufferedImage downscaleToWidth(java.awt.image.BufferedImage src, int maxW) {
        if (src == null || src.getWidth() <= maxW) return src;
        int w = maxW;
        int h = Math.max(1, (int) Math.round(src.getHeight() * (double) maxW / src.getWidth()));
        java.awt.image.BufferedImage dst =
                new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = dst.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING,
                java.awt.RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return dst;
    }

    /** 按质量写 JPEG（ImageIO.write 默认质量 0.75 且不能控，这里显式设压缩质量） */
    protected static void writeJpeg(java.awt.image.BufferedImage img, java.io.File out, float quality)
            throws java.io.IOException {
        javax.imageio.ImageWriter writer =
                javax.imageio.ImageIO.getImageWritersByFormatName("jpg").next();
        javax.imageio.ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(quality);
        try (javax.imageio.stream.ImageOutputStream os = javax.imageio.ImageIO.createImageOutputStream(out)) {
            writer.setOutput(os);
            writer.write(null, new javax.imageio.IIOImage(img, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    /**
     * URL 转换为本地文件路径
     */
    protected String urlToLocalPath(String url) {
        if (url == null) return null;
        // URL 前缀 /merchant/ai-files/ 对应本地目录 /opt/lenscabin/uploads/ai/
        String urlPrefix = "/merchant/ai-files/";
        String uploadDir = "/opt/lenscabin/uploads/ai/";

        if (url.startsWith(urlPrefix)) {
            return uploadDir + url.substring(urlPrefix.length());
        }
        // 如果是完整URL，提取文件名
        if (url.startsWith("http")) {
            int lastSlash = url.lastIndexOf('/');
            if (lastSlash >= 0) {
                return uploadDir + url.substring(lastSlash + 1);
            }
        }
        return url;
    }

    /**
     * 提取 PDF 文本
     */
    protected String extractPdfText(String localPath) {
        if (mediaParseService == null || localPath == null) {
            return "";
        }
        try {
            return mediaParseService.extractPdfText(localPath, 8000);
        } catch (Exception e) {
            log.error("PDF文本提取异常: {}", localPath, e);
            return "[PDF解析异常: " + e.getMessage() + "]";
        }
    }

    /**
     * 解析 Excel 文本
     */
    protected String parseExcelText(String localPath) {
        if (mediaParseService == null || localPath == null) {
            return "";
        }
        try {
            return mediaParseService.parseExcelToText(localPath, 100, 20);
        } catch (Exception e) {
            log.error("Excel解析异常: {}", localPath, e);
            return "[Excel解析异常: " + e.getMessage() + "]";
        }
    }

    /**
     * 按扩展名解析办公文档：Excel 走表格，Word(.docx) 走段落文本。
     * <p>商品建档要求「不论文档、图片都必须采集型号/编号」，Word 报价表/样册清单
     * 不能因为不是 Excel 就被静默丢掉。</p>
     */
    protected String parseDocumentText(String localPath) {
        if (localPath == null) return "";
        String lower = localPath.toLowerCase();
        if (lower.endsWith(".docx")) return parseWordText(localPath);
        if (lower.endsWith(".doc")) return "[Word .doc 旧格式暂不支持，请另存为 .docx 或 PDF]";
        return parseExcelText(localPath);
    }

    protected String documentLabel(String localPath) {
        if (localPath == null) return "文档";
        String lower = localPath.toLowerCase();
        if (lower.endsWith(".docx") || lower.endsWith(".doc")) return "Word";
        return "Excel";
    }

    /** Word(.docx) 正文 + 表格文本；POI 已在 mod-ai-agent 依赖里，不新增包 */
    protected String parseWordText(String localPath) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(localPath);
             org.apache.poi.xwpf.usermodel.XWPFDocument doc =
                     new org.apache.poi.xwpf.usermodel.XWPFDocument(in)) {
            StringBuilder sb = new StringBuilder();
            for (org.apache.poi.xwpf.usermodel.XWPFParagraph p : doc.getParagraphs()) {
                String t = p.getText();
                if (t != null && !t.trim().isEmpty()) sb.append(t.trim()).append("\n");
            }
            for (org.apache.poi.xwpf.usermodel.XWPFTable table : doc.getTables()) {
                for (org.apache.poi.xwpf.usermodel.XWPFTableRow row : table.getRows()) {
                    StringBuilder line = new StringBuilder();
                    for (org.apache.poi.xwpf.usermodel.XWPFTableCell cell : row.getTableCells()) {
                        if (line.length() > 0) line.append(" | ");
                        line.append(cell.getText() == null ? "" : cell.getText().trim());
                    }
                    if (line.length() > 0) sb.append(line).append("\n");
                }
            }
            return sb.toString();
        } catch (Exception e) {
            log.error("Word解析异常: {}", localPath, e);
            return "[Word解析异常: " + e.getMessage() + "]";
        }
    }

    /**
     * 调用 AI 模型（简化版，使用默认系统提示词）
     */
    protected String callAiModel(AgentRequest request, String userInput, int maxTokens) {
        return callAiModel(request, getSystemPrompt(), userInput, maxTokens);
    }

    /**
     * 调用 AI 模型（无配额扣费，用于系统内部调用）
     */
    protected String callAiModelNoQuota(String systemPrompt, String userInput,
                                          List<ChatMessage> history, int maxTokens) {
        if (modelRouterService == null) {
            log.error("ModelRouterService 未注入");
            return null;
        }
        try {
            List<ModelRouterService.ChatMessage> msgs = new ArrayList<>();
            if (history != null) {
                msgs = history.stream()
                        .map(msg -> new ModelRouterService.ChatMessage(msg.getRole(), msg.getContent()))
                        .collect(Collectors.toList());
            }
            return modelRouterService.chatCompletionNoQuota(systemPrompt, userInput, msgs, maxTokens);
        } catch (Exception e) {
            log.error("AI模型调用异常(无配额)", e);
            return null;
        }
    }

    /**
     * 从 AI 回复中提取 JSON（AI 可能返回 think 推理块 + markdown 代码块包裹的 JSON）
     */
    protected String extractJson(String aiReply) {
        if (aiReply == null) return null;
        String trimmed = aiReply.trim();
        // 去除 <think>...</think> 推理块（可能多次出现）
        while (trimmed.contains("<think>") && trimmed.contains("</think>")) {
            int ts = trimmed.indexOf("<think>");
            int te = trimmed.indexOf("</think>", ts) + "</think>".length();
            trimmed = (trimmed.substring(0, ts) + trimmed.substring(te)).trim();
        }
        // 去除 markdown 代码块标记
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
            trimmed = trimmed.trim();
        }
        // 去除可能的 "json" 标记
        if (trimmed.startsWith("json")) {
            trimmed = trimmed.substring(4).trim();
        }
        // 兜底：截取第一个 { 到最后一个 }（AI 可能混入额外文本）
        int firstBrace = trimmed.indexOf('{');
        int lastBrace = trimmed.lastIndexOf('}');
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            trimmed = trimmed.substring(firstBrace, lastBrace + 1).trim();
        }
        return trimmed;
    }

    /**
     * 解析 AI 回复为 JSON 对象
     */
    protected JsonNode parseJson(String aiReply) {
        try {
            String jsonStr = extractJson(aiReply);
            if (jsonStr != null) {
                return JSON.readTree(jsonStr);
            }
        } catch (Exception e) {
            log.error("解析AI回复JSON失败: reply={}", abbrev(aiReply, 200), e);
        }
        return null;
    }

    /**
     * 字符串截断
     */
    protected static String abbrev(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}
