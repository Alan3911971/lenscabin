package com.lenscabin.ai.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 多媒体文件解析服务
 * 支持 PDF 文本提取、Excel 数据解析
 */
@Slf4j
@Service
public class MediaParseService {

    /**
     * 提取 PDF 文本内容
     * @param filePath PDF文件路径
     * @param maxChars 最大字符数（防止文本过长）
     * @return 提取的文本内容
     */
    public String extractPdfText(String filePath, int maxChars) {
        if (filePath == null || filePath.isEmpty()) {
            return "";
        }

        File file = new File(filePath);
        if (!file.exists()) {
            log.warn("PDF文件不存在: {}", filePath);
            return "";
        }

        try (PDDocument document = PDDocument.load(file)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(document);

            // 限制最大字符数
            if (text.length() > maxChars) {
                text = text.substring(0, maxChars) + "\n...（内容过长，已截断）";
            }

            log.info("PDF文本提取成功: file={}, pages={}, chars={}",
                    filePath, document.getNumberOfPages(), text.length());
            return text;
        } catch (Exception e) {
            log.error("PDF文本提取失败: {}", filePath, e);
            return "[PDF解析失败: " + e.getMessage() + "]";
        }
    }

    /**
     * 解析 Excel 文件为文本表格
     * @param filePath Excel文件路径
     * @param maxRows 最大行数
     * @param maxCols 最大列数
     * @return 解析后的文本表格
     */
    public String parseExcelToText(String filePath, int maxRows, int maxCols) {
        if (filePath == null || filePath.isEmpty()) {
            return "";
        }

        File file = new File(filePath);
        if (!file.exists()) {
            log.warn("Excel文件不存在: {}", filePath);
            return "";
        }

        StringBuilder result = new StringBuilder();

        try (InputStream is = new FileInputStream(file);
             Workbook workbook = createWorkbook(filePath, is)) {

            int sheetCount = workbook.getNumberOfSheets();
            result.append("【Excel文件，共").append(sheetCount).append("个工作表】\n\n");

            for (int s = 0; s < sheetCount; s++) {
                Sheet sheet = workbook.getSheetAt(s);
                String sheetName = sheet.getSheetName();
                result.append("=== 工作表: ").append(sheetName).append(" ===\n");

                int rowCount = Math.min(sheet.getLastRowNum() + 1, maxRows);
                List<String[]> rows = new ArrayList<>();
                int[] colWidths = new int[maxCols];

                // 读取数据
                for (int r = 0; r < rowCount; r++) {
                    Row row = sheet.getRow(r);
                    if (row == null) continue;

                    String[] cells = new String[maxCols];
                    int colCount = Math.min(row.getLastCellNum(), maxCols);

                    for (int c = 0; c < colCount; c++) {
                        Cell cell = row.getCell(c);
                        String value = getCellValueAsString(cell);
                        cells[c] = value;
                        colWidths[c] = Math.max(colWidths[c], value.length());
                    }
                    rows.add(cells);
                }

                // 格式化输出
                for (String[] cells : rows) {
                    StringBuilder line = new StringBuilder("| ");
                    for (int c = 0; c < maxCols; c++) {
                        String value = cells[c] != null ? cells[c] : "";
                        line.append(String.format("%-" + (colWidths[c] + 2) + "s | ", value));
                    }
                    result.append(line).append("\n");
                }

                if (sheet.getLastRowNum() + 1 > maxRows) {
                    result.append("...（共").append(sheet.getLastRowNum() + 1)
                          .append("行，仅显示前").append(maxRows).append("行）\n");
                }
                result.append("\n");
            }

            log.info("Excel解析成功: file={}, sheets={}", filePath, sheetCount);
            return result.toString();
        } catch (Exception e) {
            log.error("Excel解析失败: {}", filePath, e);
            return "[Excel解析失败: " + e.getMessage() + "]";
        }
    }

    /**
     * 根据文件扩展名创建对应的 Workbook
     */
    private Workbook createWorkbook(String filePath, InputStream is) throws Exception {
        if (filePath.toLowerCase().endsWith(".xlsx")) {
            return new XSSFWorkbook(is);
        } else if (filePath.toLowerCase().endsWith(".xls")) {
            return new HSSFWorkbook(is);
        } else {
            // 默认尝试 xlsx
            return new XSSFWorkbook(is);
        }
    }

    /**
     * 获取单元格值为字符串
     */
    private String getCellValueAsString(Cell cell) {
        if (cell == null) return "";

        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue().trim();
            case NUMERIC:
                if (DateUtil.isCellDateFormatted(cell)) {
                    return cell.getLocalDateTimeCellValue().toString();
                }
                double num = cell.getNumericCellValue();
                if (num == Math.floor(num) && !Double.isInfinite(num)) {
                    return String.valueOf((long) num);
                }
                return String.valueOf(num);
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                try {
                    return cell.getStringCellValue();
                } catch (Exception e) {
                    try {
                        return String.valueOf(cell.getNumericCellValue());
                    } catch (Exception e2) {
                        return cell.getCellFormula();
                    }
                }
            case BLANK:
            default:
                return "";
        }
    }

    /**
     * 判断文件是否为 PDF
     */
    public boolean isPdf(String fileName) {
        return fileName != null && fileName.toLowerCase().endsWith(".pdf");
    }

    /**
     * 判断文件是否为 Excel
     */
    public boolean isExcel(String fileName) {
        return fileName != null &&
                (fileName.toLowerCase().endsWith(".xlsx") || fileName.toLowerCase().endsWith(".xls"));
    }
}
