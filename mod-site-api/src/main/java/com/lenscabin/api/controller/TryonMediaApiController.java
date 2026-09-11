package com.lenscabin.api.controller;

import com.lenscabin.common.entity.TryonMedia;
import com.lenscabin.common.repository.TryonMediaRepository;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 试戴舱媒体公开API - 用于登录页屏保背景（视频/图片轮播）
 */
@RestController
@RequestMapping("/api/v1/tryon/media")
public class TryonMediaApiController {

    private final TryonMediaRepository tryonMediaRepository;

    public TryonMediaApiController(TryonMediaRepository tryonMediaRepository) {
        this.tryonMediaRepository = tryonMediaRepository;
    }

    /**
     * 获取门店的激活媒体列表（用于登录页屏保背景）
     * 视频优先，按sortOrder排序
     */
    @GetMapping("/list")
    public Map<String, Object> list(@RequestParam(required = false) Long storeId) {
        Map<String, Object> result = new HashMap<>();
        try {
            // 默认storeId=1（总店）
            if (storeId == null) storeId = 1L;

            List<TryonMedia> list = tryonMediaRepository
                .findByStoreIdAndStatusOrderBySortOrderAscCreatedAtDesc(storeId, "ACTIVE");

            result.put("success", true);
            result.put("total", list.size());
            result.put("data", list);
            return result;
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "获取媒体列表失败: " + e.getMessage());
            return result;
        }
    }
}
