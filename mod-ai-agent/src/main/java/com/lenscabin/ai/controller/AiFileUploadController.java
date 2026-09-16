package com.lenscabin.ai.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * AI Agent 文件上传 Controller
 * 支持图片、PDF 等文件上传，返回可访问的 URL
 */
@RestController
@RequestMapping("/merchant/api/ai")
public class AiFileUploadController {

    private static final Logger log = LoggerFactory.getLogger(AiFileUploadController.class);

    @Value("${ai.upload.dir:/opt/lenscabin/uploads/ai}")
    private String uploadDir;

    @Value("${ai.upload.url-prefix:/merchant/ai-files}")
    private String urlPrefix;

    /**
     * 上传文件
     */
    @PostMapping("/upload")
    public Map<String, Object> upload(@RequestParam("file") MultipartFile file,
                                       @RequestParam(value = "storeId", required = false) Long storeId) {
        Map<String, Object> result = new HashMap<>();

        if (file.isEmpty()) {
            result.put("success", false);
            result.put("message", "文件不能为空");
            return result;
        }

        String originalFilename = file.getOriginalFilename();
        String contentType = file.getContentType();
        long size = file.getSize();

        // 验证文件类型
        boolean isImage = contentType != null && contentType.startsWith("image/");
        boolean isPdf = contentType != null && contentType.equals("application/pdf");
        if (!isImage && !isPdf) {
            result.put("success", false);
            result.put("message", "仅支持图片和PDF文件");
            return result;
        }

        // 验证文件大小（最大 20MB）
        if (size > 20 * 1024 * 1024) {
            result.put("success", false);
            result.put("message", "文件大小不能超过20MB");
            return result;
        }

        try {
            // 创建按日期分目录
            String datePath = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String storePath = storeId != null ? "store_" + storeId : "common";
            Path targetDir = Paths.get(uploadDir, storePath, datePath);
            Files.createDirectories(targetDir);

            // 生成唯一文件名
            String ext = originalFilename != null && originalFilename.contains(".")
                    ? originalFilename.substring(originalFilename.lastIndexOf("."))
                    : "";
            String newFilename = UUID.randomUUID().toString().replace("-", "") + ext;
            Path targetPath = targetDir.resolve(newFilename);

            // 保存文件
            file.transferTo(targetPath.toFile());

            // 构建访问 URL
            String fileUrl = urlPrefix + "/" + storePath + "/" + datePath + "/" + newFilename;

            result.put("success", true);
            result.put("message", "上传成功");
            result.put("data", Map.of(
                    "url", fileUrl,
                    "filename", originalFilename,
                    "contentType", contentType,
                    "size", size,
                    "fileType", isImage ? "IMAGE" : "PDF"
            ));

            log.info("文件上传成功: {} -> {}", originalFilename, fileUrl);

        } catch (IOException e) {
            log.error("文件上传失败", e);
            result.put("success", false);
            result.put("message", "文件上传失败: " + e.getMessage());
        }

        return result;
    }
}
