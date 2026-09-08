package com.lenscabin.site.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

@Controller
@RequestMapping("/api")
public class FileUploadController {

    @Value("${app.upload.dir:uploads}")
    private String uploadDir;

    @PostMapping("/upload")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) { return ResponseEntity.badRequest().body(Map.of("success", false, "message", "文件为空")); }
        try {
            String dateDir = LocalDate.now().toString().replace("-", "");
            String ext = "";
            String origName = file.getOriginalFilename();
            if (origName != null && origName.contains(".")) { ext = origName.substring(origName.lastIndexOf(".")); }
            String filename = UUID.randomUUID().toString().substring(0, 12) + ext;
            Path saveDir = Paths.get(uploadDir, dateDir);
            Files.createDirectories(saveDir);
            Path target = saveDir.resolve(filename);
            file.transferTo(target.toFile());
            String url = "/uploads/" + dateDir + "/" + filename;
            return ResponseEntity.ok(Map.of("success", true, "url", url, "message", "上传成功"));
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "message", "上传失败: " + e.getMessage()));
        }
    }
}
