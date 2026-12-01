package com.fangke.visitor.common;

import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 导出统一成 Excel（整改第 9 项：所有导出改为 Excel）。
 *
 * <p>各列表原先都是手拼 CSV（UTF-8 BOM）直接写响应。为了不改动每个报表的取数与列序，
 * 这里接收已经拼好的 CSV 文本，解析后写成真正的 .xlsx：列名与页面一致，中文不乱码，
 * 也不会出现「数字被 Excel 当文本」以外的格式问题。
 */
public final class ExcelExport {

    private static final String CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private ExcelExport() {
    }

    /**
     * 把 CSV 文本写成 xlsx 并输出到响应。
     *
     * @param fileNameBase 文件名主干（不含扩展名与日期），如 {@code approval-ledger}
     * @param csv          首行为表头、逗号分隔、字段可带双引号的 CSV 文本（可带 BOM）
     */
    public static void write(HttpServletResponse response, String fileNameBase, String csv)
            throws IOException {
        write(response, fileNameBase, csv, null);
    }

    /**
     * 动态导出（整改第 21 项）：按前端勾选的列名裁剪后再输出。
     *
     * @param cols 逗号分隔的列名（与表头一致）；为空表示导出全部列。
     *             <p>只有表头里真实存在的列才生效，避免前端传了不存在的列导致整表空掉。
     */
    public static void write(HttpServletResponse response, String fileNameBase, String csv, String cols)
            throws IOException {
        List<List<String>> rows = filterColumns(parse(csv), cols);
        String fileName = fileNameBase + "-" + LocalDate.now() + ".xlsx";

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("数据");
            CellStyle headerStyle = workbook.createCellStyle();
            Font bold = workbook.createFont();
            bold.setBold(true);
            headerStyle.setFont(bold);

            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r);
                List<String> values = rows.get(r);
                for (int c = 0; c < values.size(); c++) {
                    Cell cell = row.createCell(c);
                    cell.setCellValue(values.get(c));
                    if (r == 0) {
                        cell.setCellStyle(headerStyle);
                    }
                }
            }
            // 列宽按内容粗调，避免打开后整屏 ####
            int columns = rows.isEmpty() ? 0 : rows.get(0).size();
            for (int c = 0; c < columns; c++) {
                sheet.setColumnWidth(c, 18 * 256);
            }

            String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
            response.setContentType(CONTENT_TYPE);
            response.setHeader("Content-Disposition",
                    "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''" + encoded);
            workbook.write(response.getOutputStream());
            response.flushBuffer();
        }
    }

    /** 按列名裁剪：列序沿用原表头顺序，未命中任何列时退回全列（避免导出空表）。 */
    private static List<List<String>> filterColumns(List<List<String>> rows, String cols) {
        if (cols == null || cols.isBlank() || rows.isEmpty()) {
            return rows;
        }
        List<String> header = rows.get(0);
        List<String> wanted = new ArrayList<>();
        for (String item : cols.split(",")) {
            String name = item.trim();
            if (!name.isEmpty()) {
                wanted.add(name);
            }
        }
        List<Integer> keep = new ArrayList<>();
        for (int i = 0; i < header.size(); i++) {
            if (wanted.contains(header.get(i))) {
                keep.add(i);
            }
        }
        if (keep.isEmpty()) {
            return rows;
        }
        List<List<String>> filtered = new ArrayList<>(rows.size());
        for (List<String> row : rows) {
            List<String> projected = new ArrayList<>(keep.size());
            for (int index : keep) {
                projected.add(index < row.size() ? row.get(index) : "");
            }
            filtered.add(projected);
        }
        return filtered;
    }

    /** 最小 CSV 解析：支持双引号包裹、引号内逗号与换行、"" 转义；忽略 BOM。 */
    private static List<List<String>> parse(String csv) {
        List<List<String>> rows = new ArrayList<>();
        if (csv == null || csv.isEmpty()) {
            return rows;
        }
        String text = csv.charAt(0) == '\ufeff' ? csv.substring(1) : csv;
        List<String> current = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;

        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(ch);
                }
                continue;
            }
            switch (ch) {
                case '"' -> quoted = true;
                case ',' -> {
                    current.add(field.toString());
                    field.setLength(0);
                }
                case '\r' -> {
                    // 交给 \n 处理，避免 \r\n 产生空行
                }
                case '\n' -> {
                    current.add(field.toString());
                    field.setLength(0);
                    rows.add(current);
                    current = new ArrayList<>();
                }
                default -> field.append(ch);
            }
        }
        if (field.length() > 0 || !current.isEmpty()) {
            current.add(field.toString());
            rows.add(current);
        }
        return rows;
    }
}
