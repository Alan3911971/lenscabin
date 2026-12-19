package com.lenscabin.merchant.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 开启 Spring 定时任务（2026-10-11 新增）
 *
 * 全项目此前**没有任何 @EnableScheduling / @Scheduled** —— 加了 @Scheduled 注解但不开启本开关，
 * 调度器不会跑，且没有任何报错，极易被误判为"已上线"。
 */
@Configuration
@EnableScheduling
public class AgentScheduleConfig {
}
