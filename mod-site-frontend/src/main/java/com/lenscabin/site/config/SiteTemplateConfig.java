package com.lenscabin.site.config;

import com.lenscabin.common.entity.Site;
import com.lenscabin.saas.filter.TenantFilter;
import org.springframework.context.annotation.Configuration;
import org.thymeleaf.IEngineConfiguration;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.thymeleaf.templateresource.ITemplateResource;
import org.thymeleaf.templateresource.StringTemplateResource;
import java.util.Map;

/**
 * 站点模板解析器：根据当前站点 template 字段选择模板目录
 * site/default/ → 默认；site/chenguang/ → 晨光；site/mingshi/ → 明视
 */
@Configuration
public class SiteTemplateConfig {

    // 使用 Spring Resource 模板解析器，在 view name 中直接包含路径
    // Controllers 仍然返回 "site/index"，但在配置文件 application.yml 中
    // 通过 thymeleaf.prefix 配置为基础路径
    // 此配置类仅作为预留扩展点
}
