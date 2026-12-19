package com.lenscabin.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 数字员工中心 Controller
 * 9大Agent独立操作界面入口
 */
@Controller
@RequestMapping("/admin/store/mavis")
public class MavisOfficeController {

    @GetMapping
    public String home(Model model) {
        model.addAttribute("pageTitle", "数字员工中心");
        return "admin/store/mavis-office";
    }

    // ─── 各Agent专属操作页 ───

    @GetMapping("/product")
    public String productAgent(Model model) {
        model.addAttribute("pageTitle", "商品上架Agent");
        model.addAttribute("agentType", "PRODUCT");
        model.addAttribute("agentName", "商品上架Agent");
        model.addAttribute("agentDesc", "输入镜架/镜片基本信息，AI自动生成专业商品详情");
        model.addAttribute("placeholder", "请输入商品信息，例如：\n镜架名称：TR90超轻半框眼镜\n材质：进口TR90记忆材质\n颜色：哑光黑/枪灰/银色\n供货价：128元\n零售价：398元");
        return "admin/store/mavis-agent";
    }

    @GetMapping("/content")
    public String contentAgent(Model model) {
        model.addAttribute("pageTitle", "内容生成Agent");
        model.addAttribute("agentType", "CONTENT");
        model.addAttribute("agentName", "内容生成Agent");
        model.addAttribute("agentDesc", "输入文章主题，AI生成公众号/小红书风格种草内容");
        model.addAttribute("placeholder", "请输入内容主题，例如：\n2025夏季眼镜搭配指南，面向25-35岁女性，突出轻量TR90材质的优势");
        return "admin/store/mavis-agent";
    }

    @GetMapping("/video")
    public String videoAgent(Model model) {
        model.addAttribute("pageTitle", "视频创作Agent");
        model.addAttribute("agentType", "VIDEO");
        model.addAttribute("agentName", "视频创作Agent");
        model.addAttribute("agentDesc", "输入产品信息，AI生成15-60秒种草视频脚本+发布计划");
        model.addAttribute("placeholder", "请输入产品特点，例如：\nLensCabin 720系列超轻眼镜，仅重18g，适合学生和上班族，定价399元");
        return "admin/store/mavis-agent";
    }

    @GetMapping("/marketing")
    public String marketingAgent(Model model) {
        model.addAttribute("pageTitle", "营销推广Agent");
        model.addAttribute("agentType", "MARKETING");
        model.addAttribute("agentName", "营销推广Agent");
        model.addAttribute("agentDesc", "输入促销需求，AI生成完整营销方案+邮件/短信文案");
        model.addAttribute("placeholder", "请输入促销需求，例如：\n开学季活动，全场镜架8折，老客带新客各减50元，目标吸引100人到店");
        return "admin/store/mavis-agent";
    }

    @GetMapping("/data")
    public String dataAgent(Model model) {
        model.addAttribute("pageTitle", "数据Agent");
        model.addAttribute("agentType", "DATA");
        model.addAttribute("agentName", "数据Agent");
        model.addAttribute("agentDesc", "输入经营数据，AI给出分析洞察和优化建议");
        model.addAttribute("placeholder", "请输入经营数据，例如：\n本月销售额12万，镜架占比60%，周末客流日均30人，工作日10人");
        return "admin/store/mavis-agent";
    }

    @GetMapping("/aftersale")
    public String aftersaleAgent(Model model) {
        model.addAttribute("pageTitle", "售后Agent");
        model.addAttribute("agentType", "AFTERSALE");
        model.addAttribute("agentName", "售后Agent");
        model.addAttribute("agentDesc", "输入售后问题，AI生成专业回复话术+解决方案");
        model.addAttribute("placeholder", "请输入售后问题，例如：\n顾客反映配镜2周后镜框有些松，鼻托压痕明显，希望解决");
        return "admin/store/mavis-agent";
    }

    @GetMapping("/frontend")
    public String frontendAgent(Model model) {
        model.addAttribute("pageTitle", "前端设计Agent");
        model.addAttribute("agentType", "FRONTEND");
        model.addAttribute("agentName", "前端设计Agent");
        model.addAttribute("agentDesc", "输入页面需求，AI生成工厂店装修HTML代码+视觉建议");
        model.addAttribute("placeholder", "请输入页面需求，例如：\n设计一个夏季促销首页，主推防蓝光眼镜，需要产品轮播图和优惠券领取区");
        return "admin/store/mavis-agent";
    }
}