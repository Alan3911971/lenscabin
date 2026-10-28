package com.lenscabin.admin.service.agentcore.tools;

import com.lenscabin.admin.service.agentcore.AgentTool;
import com.lenscabin.admin.service.agentcore.AgentToolContext;
import org.springframework.stereotype.Component;

import java.util.Map;

import static com.lenscabin.admin.service.agentcore.tools.MemberQueryTool.nvl;

/**
 * 客群触达（高危，只登记不执行）。
 *
 * 短信/邮件一旦发出就收不回 —— 发错文案、发错人都是真实客诉。
 * 所以这里只生成待确认卡片，确认文案里把「发给谁、发什么」写全，让人一眼能判。
 */
@Component
public class ReachOutTool implements AgentTool {

    @Override
    public String name() {
        return "reach_out";
    }

    @Override
    public String description() {
        return "【高危·需人工确认】向指定客群发短信或邮件。调用前必须先用 query_members 确认客群与规模，"
                + "文案里不许出现未经证实的功效承诺。本工具只生成待确认卡片，不会真的发送。";
    }

    @Override
    public String argsExample() {
        return "{\"channel\":\"SMS\",\"audience\":\"沉睡90天以上会员\",\"size\":50,\"content\":\"老顾客专属验光邀约\"}";
    }

    @Override
    public boolean dangerous() {
        return true;
    }

    @Override
    public String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception {
        String channel = nvl(args.get("channel"));
        if (!"SMS".equalsIgnoreCase(channel) && !"EMAIL".equalsIgnoreCase(channel)) {
            throw new NonRetryable("channel 必须是 SMS 或 EMAIL");
        }
        String content = nvl(args.get("content"));
        if (content.length() < 5) {
            throw new NonRetryable("触达文案太短，必须写清具体内容");
        }
        if (content.length() > 500) {
            throw new NonRetryable("触达文案超过 500 字，请精简");
        }
        return "OK";
    }

    @Override
    public String confirmText(Map<String, Object> args) {
        String ch = "SMS".equalsIgnoreCase(nvl(args.get("channel"))) ? "短信" : "邮件";
        return "通过" + ch + "向「" + nvl(args.get("audience")) + "」(" + nvl(args.get("size"))
                + " 人)发送：\n“" + nvl(args.get("content")) + "”";
    }
}
