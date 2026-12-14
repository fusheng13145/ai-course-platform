package com.aicourse.storage.domain;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTableCell;
import org.apache.poi.xslf.usermodel.XSLFTableRow;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFPicture;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.poi.xwpf.usermodel.UnderlinePatterns;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * 课程资料站内预览渲染器。
 *
 * <p>只把文件内容转成可安全内嵌的展示文本/HTML，不改变原文件、不新增存储。
 * Word/Excel 由 Apache POI 解析，文本节点全部 HTML 转义；图片以 data URI 内嵌，
 * 避免预览页再去请求任何未经 ACL 校验的地址。</p>
 */
public class ResourcePreviewRenderer {

    private static final String PAGE_STYLE = """
            <style>
              :root { color-scheme: light; }
              * { box-sizing: border-box; }
              body { margin: 0; padding: 28px 34px 42px; background: #fff; color: #1f2937;
                     font: 15px/1.85 "Segoe UI", "Microsoft YaHei", "PingFang SC", sans-serif; }
              .doc-title { margin: 0 0 18px; font-size: 22px; line-height: 1.35; color: #0f172a; }
              .doc-meta { margin: -10px 0 22px; color: #64748b; font-size: 12px; }
              h1, h2, h3, h4 { color: #0f172a; line-height: 1.4; margin: 22px 0 10px; }
              h1 { font-size: 24px; } h2 { font-size: 20px; } h3 { font-size: 17px; } h4 { font-size: 15px; }
              p { margin: 8px 0; }
              ul, ol { margin: 8px 0 8px 22px; padding: 0; }
              table { width: 100%; border-collapse: collapse; margin: 14px 0 20px; font-size: 14px; }
              td, th { border: 1px solid #dbe3ef; padding: 8px 10px; vertical-align: top; }
              th { background: #f1f5fb; text-align: left; }
              img { max-width: 100%; height: auto; border-radius: 6px; }
              .muted { color: #64748b; }
              .notice { margin: 12px 0 18px; padding: 10px 12px; border-radius: 8px;
                        background: #f5f8ff; border: 1px solid #dbe6fb; color: #475569; font-size: 13px; }
              .sheet-title { margin-top: 24px; padding-bottom: 6px; border-bottom: 2px solid #e2e8f0; }
              .empty { color: #64748b; padding: 18px 0; }
            </style>
            """;

    /** 渲染 Word（.docx）。坏文件抛 IllegalArgumentException，由控制器转 422。 */
    public String renderDocx(byte[] bytes, String fileName) {
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            StringBuilder body = new StringBuilder();
            body.append("<h1 class=\"doc-title\">").append(escape(fileName)).append("</h1>");
            body.append("<div class=\"doc-meta\">Word 文档 · 站内预览</div>");
            int contentStart = body.length();
            renderBody(document.getBodyElements(), body);
            if (body.length() == contentStart) {
                body.append("<p class=\"empty\">该文档没有可提取的文本内容，请下载原文件查看。</p>");
            }
            return wrapHtml(body.toString());
        } catch (Exception e) {
            throw new IllegalArgumentException("Word 文档解析失败", e);
        }
    }

    /** 渲染 PowerPoint（.pptx）：逐页提取文本框、表格与备注，最多 40 页。 */
    public String renderPptx(byte[] bytes, String fileName) {
        try (XMLSlideShow slideShow = new XMLSlideShow(new ByteArrayInputStream(bytes))) {
            StringBuilder body = new StringBuilder();
            body.append("<h1 class=\"doc-title\">").append(escape(fileName)).append("</h1>");
            List<XSLFSlide> slides = slideShow.getSlides();
            body.append("<div class=\"doc-meta\">PowerPoint 演示文稿 · 站内预览 · 共 ")
                    .append(slides.size()).append(" 页</div>");
            int rendered = 0;
            for (XSLFSlide slide : slides) {
                if (rendered >= 40) {
                    break;
                }
                rendered++;
                body.append("<h2 class=\"sheet-title\">第 ").append(rendered).append(" 页</h2>");
                boolean hasContent = false;
                for (XSLFShape shape : slide.getShapes()) {
                    if (shape instanceof XSLFTextShape textShape) {
                        String text = textShape.getText();
                        if (text == null || text.isBlank()) {
                            continue;
                        }
                        hasContent = true;
                        body.append("<p>").append(escape(text).replace("\n", "<br/>")).append("</p>");
                    } else if (shape instanceof XSLFTable table) {
                        hasContent = true;
                        body.append("<table><tbody>");
                        for (XSLFTableRow row : table.getRows()) {
                            body.append("<tr>");
                            for (XSLFTableCell cell : row.getCells()) {
                                body.append("<td>").append(escape(cell.getText())).append("</td>");
                            }
                            body.append("</tr>");
                        }
                        body.append("</tbody></table>");
                    }
                }
                String notes = notesTextOf(slide);
                if (notes != null && !notes.isBlank()) {
                    hasContent = true;
                    body.append("<p class=\"muted\">备注：").append(escape(notes).replace("\n", "<br/>"))
                            .append("</p>");
                }
                if (!hasContent) {
                    body.append("<p class=\"empty\">本页无可提取的文字。</p>");
                }
            }
            if (slides.size() > 40) {
                body.append("<p class=\"notice\">共 ").append(slides.size())
                        .append(" 页，预览仅展示前 40 页；完整内容请下载原文件。</p>");
            }
            return wrapHtml(body.toString());
        } catch (Exception e) {
            throw new IllegalArgumentException("PPT 文档解析失败", e);
        }
    }

    /** 备注页文本：备注页同样是形状集合，逐形状取文本。 */
    private String notesTextOf(XSLFSlide slide) {
        if (slide.getNotes() == null) {
            return null;
        }
        StringBuilder notes = new StringBuilder();
        for (XSLFShape shape : slide.getNotes().getShapes()) {
            if (shape instanceof XSLFTextShape textShape && textShape.getText() != null) {
                notes.append(textShape.getText()).append('\n');
            }
        }
        return notes.toString().trim();
    }

    /** 渲染 Excel（.xlsx/.xls 首个工作簿，最多 60 行、20 列，避免超大表拖垮浏览器）。 */
    public String renderWorkbook(byte[] bytes, String fileName) {
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            StringBuilder body = new StringBuilder();
            body.append("<h1 class=\"doc-title\">").append(escape(fileName)).append("</h1>");
            body.append("<div class=\"doc-meta\">Excel 工作簿 · 站内预览</div>");
            DataFormatter formatter = new DataFormatter(Locale.CHINA);
            int sheetCount = workbook.getNumberOfSheets();
            for (int index = 0; index < Math.min(sheetCount, 3); index++) {
                Sheet sheet = workbook.getSheetAt(index);
                body.append("<h2 class=\"sheet-title\">").append(escape(sheet.getSheetName()))
                        .append("</h2>");
                int lastRow = Math.min(sheet.getLastRowNum(), 59);
                int lastCell = Math.min(maxColumns(sheet), 19);
                if (lastRow < sheet.getFirstRowNum() || lastCell < 0) {
                    body.append("<p class=\"empty\">工作表为空。</p>");
                    continue;
                }
                body.append("<table><tbody>");
                for (int rowIndex = sheet.getFirstRowNum(); rowIndex <= lastRow; rowIndex++) {
                    Row row = sheet.getRow(rowIndex);
                    body.append("<tr>");
                    for (int cellIndex = 0; cellIndex <= lastCell; cellIndex++) {
                        Cell cell = row == null ? null : row.getCell(cellIndex);
                        body.append("<td>")
                                .append(escape(cell == null ? "" : formatter.formatCellValue(cell)))
                                .append("</td>");
                    }
                    body.append("</tr>");
                }
                body.append("</tbody></table>");
                if (sheet.getLastRowNum() > 59 || maxColumns(sheet) > 19) {
                    body.append("<p class=\"notice\">预览仅展示前 60 行、20 列；完整内容请下载原文件。</p>");
                }
            }
            if (sheetCount > 3) {
                body.append("<p class=\"notice\">工作簿共 ").append(sheetCount)
                        .append(" 个工作表，预览仅展示前 3 个。</p>");
            }
            return wrapHtml(body.toString());
        } catch (Exception e) {
            throw new IllegalArgumentException("Excel 文档解析失败", e);
        }
    }

    /** 纯文本按原样展示（已转义，保留换行）。 */
    public String renderText(byte[] bytes, String fileName) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        return wrapHtml("<h1 class=\"doc-title\">" + escape(fileName)
                + "</h1><div class=\"doc-meta\">文本文件 · 站内预览</div><pre>"
                + escape(text) + "</pre>");
    }

    private void renderBody(List<org.apache.poi.xwpf.usermodel.IBodyElement> elements,
                            StringBuilder out) {
        for (org.apache.poi.xwpf.usermodel.IBodyElement element : elements) {
            if (element instanceof XWPFParagraph paragraph) {
                renderParagraph(paragraph, out);
            } else if (element instanceof XWPFTable table) {
                renderTable(table, out);
            }
        }
    }

    private void renderParagraph(XWPFParagraph paragraph, StringBuilder out) {
        String text = paragraph.getText();
        boolean hasPicture = paragraph.getRuns().stream()
                .anyMatch(run -> !run.getEmbeddedPictures().isEmpty());
        if ((text == null || text.isBlank()) && !hasPicture) {
            return;
        }
        String style = paragraph.getStyle();
        String tag = "p";
        if (style != null) {
            String normalized = style.toLowerCase(Locale.ROOT);
            if (normalized.contains("heading1") || normalized.contains("标题1")) {
                tag = "h2";
            } else if (normalized.contains("heading2") || normalized.contains("标题2")) {
                tag = "h3";
            } else if (normalized.contains("heading3") || normalized.contains("标题3")) {
                tag = "h4";
            } else if (normalized.contains("list")) {
                tag = "li";
            }
        }
        out.append('<').append(tag).append('>');
        for (XWPFRun run : paragraph.getRuns()) {
            renderRun(run, out);
        }
        out.append("</").append(tag).append('>');
    }

    private void renderRun(XWPFRun run, StringBuilder out) {
        String text = run.text();
        if (text != null && !text.isEmpty()) {
            String safe = escape(text).replace("\n", "<br/>");
            if (run.isBold()) {
                safe = "<strong>" + safe + "</strong>";
            }
            if (run.isItalic()) {
                safe = "<em>" + safe + "</em>";
            }
            if (run.getUnderline() != UnderlinePatterns.NONE) {
                safe = "<u>" + safe + "</u>";
            }
            out.append(safe);
        }
        for (XWPFPicture picture : run.getEmbeddedPictures()) {
            XWPFPictureData data = picture.getPictureData();
            if (data == null || data.getData() == null) {
                continue;
            }
            String mime = imageMime(data.suggestFileExtension());
            if (mime == null) {
                continue;
            }
            out.append("<img alt=\"文档图片\" src=\"data:").append(mime)
                    .append(";base64,")
                    .append(Base64.getEncoder().encodeToString(data.getData()))
                    .append("\"/>");
        }
    }

    private void renderTable(XWPFTable table, StringBuilder out) {
        out.append("<table><tbody>");
        for (XWPFTableRow row : table.getRows()) {
            out.append("<tr>");
            for (XWPFTableCell cell : row.getTableCells()) {
                out.append("<td>");
                for (XWPFParagraph paragraph : cell.getParagraphs()) {
                    renderParagraph(paragraph, out);
                }
                out.append("</td>");
            }
            out.append("</tr>");
        }
        out.append("</tbody></table>");
    }

    private int maxColumns(Sheet sheet) {
        int max = 0;
        for (Row row : sheet) {
            if (row != null && row.getLastCellNum() > max) {
                max = row.getLastCellNum();
            }
        }
        return max - 1;
    }

    private String wrapHtml(String body) {
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\"/>"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"/>"
                + PAGE_STYLE + "</head><body>" + body + "</body></html>";
    }

    private String imageMime(String extension) {
        if (extension == null) {
            return null;
        }
        return switch (extension.toLowerCase(Locale.ROOT)) {
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "bmp" -> "image/bmp";
            case "webp" -> "image/webp";
            default -> null;
        };
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
