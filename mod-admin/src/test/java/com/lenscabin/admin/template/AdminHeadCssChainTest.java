package com.lenscabin.admin.template;

import com.lenscabin.common.entity.SessionUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * admin 页面 head 样式层补齐的端到端验证（2026-12-13）。
 *
 * 背景：122 个页面各自手写 &lt;head&gt; 复制样式链，谁漏掉 saas-menu-v2.css，
 *      谁 的侧栏就退回浏览器默认样式（分组标题变成白底方块）。
 *
 * 本测试用 MockMvc 打真实路由，断言响应 HTML 里出现完整 CSS 链，
 * ——是「真实渲染」而非「静态文本扫描」。
 */
@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("dev")
class AdminHeadCssChainTest {

    /** 每个后台页面 head 必须带的样式层。 */
    private static final String[] REQUIRED_CSS = {
            "saas-menu-v2.css",   // V2 侧栏（含分组色相）—— 本次改造的核心目标
            "saas-ops-v2.css",    // V2 版面层
            "theme.css",          // 双主题
            "layout-v2.css",
            "store-spec.css",
            "admin.css"
    };

    /** 抽样的路由：覆盖平台页、门店页、开店申请页、看板页。 */
    private static final String[] PATHS = {
            "/admin/store/apply",        // 开店申请（本次报障页面）
            "/admin/products",            // 产品列表
            "/admin/users",               // 用户管理
            "/admin/dashboard",           // 控制台（Dashboard V2）
            "/admin/store/customer",      // 消费者管理（门店页）
            "/admin/store/pos/orders",    // 配镜订单（门店页）
            "/admin/store/frames",        // 镜架管理（门店页）
            "/admin/purchase-records",    // 购买记录（曾因缺 admin-wrapper 整页空白）
            "/admin/purchase-records?type=store"  // 门店购买记录（另一个 tab 分支）
    };

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession saasSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("session_user", SessionUser.of(1L, "u", "SAAS_ADMIN", 1L, 1L));
        return session;
    }

    @Test
    void everyBackendPage_headContainsFullCssChain() throws Exception {
        int checked = 0;
        StringBuilder problems = new StringBuilder();
        for (String path : PATHS) {
            String html;
            int status;
            try {
                var res = mockMvc.perform(get(path).session(saasSession())).andReturn();
                status = res.getResponse().getStatus();
                html = res.getResponse().getContentAsString();
            } catch (Exception e) {
                problems.append(path).append(" -> 请求异常: ").append(e.getClass().getSimpleName())
                        .append(": ").append(e.getMessage()).append('\n');
                continue;
            }
            if (status != 200) {
                problems.append(path).append(" -> HTTP ").append(status).append("（未取到渲染后的 HTML）\n");
                continue;
            }
            checked++;
            for (String need : REQUIRED_CSS) {
                if (!html.contains(need)) {
                    problems.append(path).append(" -> head 缺少 ").append(need).append('\n');
                }
            }
            // 侧栏分组容器存在（证明 sidebar fragment 渲染出来了）
            if (!html.contains("menu-group")) {
                problems.append(path).append(" -> 未渲染出侧栏分组(menu-group)\n");
            }
            // V2 框架三件套必须齐全，且主内容区不能是空的
            for (String need : new String[]{"admin-wrapper", "admin-main", "admin-content"}) {
                if (!html.contains(need)) {
                    problems.append(path).append(" -> 缺框架容器 ").append(need).append('\n');
                }
            }
            if (html.contains("class=\"main-content\"")) {
                problems.append(path).append(" -> 误用未定义的 main-content 类（主区会塌成空白）\n");
            }
        }
        assertTrue(checked > 0, "没有任何页面渲染成功，测试无效:\n" + problems);
        assertTrue(problems.length() == 0, "以下页面 head 渲染不达标:\n" + problems);
    }
}
