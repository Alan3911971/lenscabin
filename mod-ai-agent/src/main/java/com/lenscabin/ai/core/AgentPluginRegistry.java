package com.lenscabin.ai.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Agent 插件注册中心
 * <p>
 * Spring 启动时自动扫描所有实现 AgentPlugin 接口的 Bean 并注册。
 * 插件能力封闭式固化，运行时不能动态新增/修改 Agent 功能。
 * </p>
 */
@Component
public class AgentPluginRegistry {

    private static final Logger log = LoggerFactory.getLogger(AgentPluginRegistry.class);

    private final Map<String, AgentPlugin> plugins = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private List<AgentPlugin> pluginList;

    @PostConstruct
    public void init() {
        if (pluginList != null) {
            for (AgentPlugin plugin : pluginList) {
                register(plugin);
            }
        }
        log.info("Agent插件注册完成，共注册 {} 个Agent: {}", plugins.size(), plugins.keySet());
    }

    /**
     * 注册插件
     */
    public void register(AgentPlugin plugin) {
        if (plugin == null || plugin.getAgentType() == null) {
            log.warn("尝试注册空插件或无类型插件，跳过");
            return;
        }
        String type = plugin.getAgentType().toUpperCase();
        if (plugins.containsKey(type)) {
            log.warn("Agent类型 {} 已存在，将被覆盖: {} -> {}", type,
                    plugins.get(type).getAgentName(), plugin.getAgentName());
        }
        plugins.put(type, plugin);
        log.info("注册Agent插件: {} - {} ({})", type, plugin.getAgentName(), plugin.getDescription());
    }

    /**
     * 获取插件
     */
    public AgentPlugin getPlugin(String agentType) {
        if (agentType == null) return null;
        return plugins.get(agentType.toUpperCase());
    }

    /**
     * 获取所有插件
     */
    public List<AgentPlugin> getAllPlugins() {
        return new ArrayList<>(plugins.values());
    }

    /**
     * 检查插件是否存在
     */
    public boolean contains(String agentType) {
        if (agentType == null) return false;
        return plugins.containsKey(agentType.toUpperCase());
    }

    /**
     * 获取插件数量
     */
    public int size() {
        return plugins.size();
    }
}
