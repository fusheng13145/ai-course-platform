package com.aicourse.storage.domain;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.UnderlinePatterns;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 资料站内预览渲染：文本转义、Word 结构、Excel 截断与坏文件降级。
 */
@DisplayName("资料站内预览渲染")
class ResourcePreviewRendererTest {

    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");

    private final ResourcePreviewRenderer renderer = new ResourcePreviewRenderer();

    @Test
    @DisplayName("文本：文件名与正文都做 HTML 转义，换行原样保留")
    void renderText_escapesMarkup() {
        String html = renderer.renderText("第一行\n<b>不是标签</b> & \"引号\"".getBytes(StandardCharsets.UTF_8),
                "a<b>&.txt");

        assertThat(html).contains("a&lt;b&gt;&amp;.txt");
        assertThat(html).contains("<pre>第一行\n&lt;b&gt;不是标签&lt;/b&gt; &amp; &quot;引号&quot;</pre>");
        assertThat(html).contains("文本文件 · 站内预览");
    }

    @Test
    @DisplayName("Word：标题层级、列表、粗斜体下划线、表格与图片都转为安全 HTML")
    void renderDocx_rendersStructuredContent() throws Exception {
        byte[] docx;
        try (XWPFDocument document = new XWPFDocument()) {
            paragraph(document, "Heading1", "章标题");
            paragraph(document, "Heading2", "节标题");
            paragraph(document, "Heading3", "小节标题");
            paragraph(document, "标题1", "中文标题一");
            paragraph(document, "标题2", "中文标题二");
            paragraph(document, "标题3", "中文标题三");
            paragraph(document, "ListParagraph", "列表项");
            paragraph(document, "Normal", "普通正文");

            XWPFParagraph styled = document.createParagraph();
            XWPFRun run = styled.createRun();
            run.setText("加粗");
            run.setBold(true);
            XWPFRun italic = styled.createRun();
            italic.setText("斜体");
            italic.setItalic(true);
            XWPFRun underline = styled.createRun();
            underline.setText("下划线");
            underline.setUnderline(UnderlinePatterns.SINGLE);
            XWPFRun picture = styled.createRun();
            picture.addPicture(new ByteArrayInputStream(PNG), Document.PICTURE_TYPE_PNG, "dot.png",
                    Units.toEMU(8), Units.toEMU(8));

            XWPFTable table = document.createTable(1, 2);
            table.getRow(0).getCell(0).setText("单元格 A");
            table.getRow(0).getCell(1).setText("单元格 B");

            document.createParagraph(); // 空段落必须被跳过
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.write(out);
            docx = out.toByteArray();
        }

        String html = renderer.renderDocx(docx, "网络 <讲义>.docx");

        assertThat(html).contains("网络 &lt;讲义&gt;.docx");
        assertThat(html).contains("<h2>章标题</h2>");
        assertThat(html).contains("<h3>节标题</h3>");
        assertThat(html).contains("<h4>小节标题</h4>");
        assertThat(html).contains("<h2>中文标题一</h2>");
        assertThat(html).contains("<h3>中文标题二</h3>");
        assertThat(html).contains("<h4>中文标题三</h4>");
        assertThat(html).contains("<li>列表项</li>");
        assertThat(html).contains("<p>普通正文</p>");
        assertThat(html).contains("<strong>加粗</strong>");
        assertThat(html).contains("<em>斜体</em>");
        assertThat(html).contains("<u>下划线</u>");
        assertThat(html).contains("<table><tbody><tr><td>");
        assertThat(html).contains("单元格 A");
        assertThat(html).contains("data:image/png;base64,");
    }

    @Test
    @DisplayName("Word：没有正文时给出空态而不是空白页")
    void renderDocx_emptyDocumentShowsNotice() throws Exception {
        byte[] docx;
        try (XWPFDocument document = new XWPFDocument()) {
            document.createParagraph();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.write(out);
            docx = out.toByteArray();
        }

        assertThat(renderer.renderDocx(docx, "空文档.docx"))
                .contains("该文档没有可提取的文本内容");
    }

    @Test
    @DisplayName("Excel：多工作表、空表、行列表截断都给出明确提示")
    void renderWorkbook_handlesSheetsAndLimits() throws Exception {
        byte[] xlsx;
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet first = workbook.createSheet("成绩表");
            Row header = first.createRow(0);
            header.createCell(0).setCellValue("姓名");
            header.createCell(4).setCellValue("备注");
            first.createRow(2).createCell(0).setCellValue("张三"); // 第 2 行为空，覆盖 null row

            workbook.createSheet("空表");

            Sheet wide = workbook.createSheet("超宽表");
            for (int rowIndex = 0; rowIndex < 70; rowIndex++) {
                Row row = wide.createRow(rowIndex);
                for (int cellIndex = 0; cellIndex < 25; cellIndex++) {
                    row.createCell(cellIndex).setCellValue(rowIndex + "-" + cellIndex);
                }
            }
            workbook.createSheet("第四表");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            xlsx = out.toByteArray();
        }

        String html = renderer.renderWorkbook(xlsx, "成绩.xlsx");

        assertThat(html).contains("成绩表").contains("空表").contains("超宽表");
        assertThat(html).contains("工作表为空");
        assertThat(html).contains("预览仅展示前 60 行、20 列");
        assertThat(html).contains("工作簿共 4 个工作表，预览仅展示前 3 个");
        assertThat(html).contains("张三");
        assertThat(html).contains("<td></td>"); // 稀疏行/空单元格仍保持表格结构
    }

    @Test
    @DisplayName("Excel：不超过 3 个工作表时不追加总数提示")
    void renderWorkbook_singleSheetHasNoOverflowNotice() throws Exception {
        byte[] xlsx;
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("单表");
            sheet.createRow(0).createCell(0).setCellValue("唯一内容");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            xlsx = out.toByteArray();
        }

        String html = renderer.renderWorkbook(xlsx, "单表.xlsx");

        assertThat(html).contains("唯一内容");
        assertThat(html).doesNotContain("工作簿共");
        assertThat(html).doesNotContain("预览仅展示前 60 行");
    }

    @Test
    @DisplayName("坏文件：Word / Excel 解析失败统一转 IllegalArgumentException")
    void invalidBytes_throwIllegalArgument() {
        byte[] broken = new byte[] {0x00, 0x01, 0x02, 0x03};

        assertThatThrownBy(() -> renderer.renderDocx(broken, "坏.docx"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Word 文档解析失败");
        assertThatThrownBy(() -> renderer.renderWorkbook(broken, "坏.xlsx"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Excel 文档解析失败");
    }

    @Test
    @DisplayName("Excel：无单元格工作表与仅超宽的工作表分别给出空态与截断提示")
    void renderWorkbook_handlesEmptyCellsAndWideSheet() throws Exception {
        byte[] xlsx;
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet emptyCells = workbook.createSheet("无单元格");
            emptyCells.createRow(0);

            Sheet wide = workbook.createSheet("宽表");
            Row row = wide.createRow(0);
            for (int cellIndex = 0; cellIndex < 21; cellIndex++) {
                row.createCell(cellIndex).setCellValue("列" + cellIndex);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            xlsx = out.toByteArray();
        }

        String html = renderer.renderWorkbook(xlsx, "边界.xlsx");

        assertThat(html).contains("工作表为空");
        assertThat(html).contains("预览仅展示前 60 行、20 列");
    }

    @Test
    @DisplayName("Word：常见图片格式转 data URI，非图片扩展名直接跳过")
    void renderDocx_imageMimeTypes() throws Exception {
        byte[] docx;
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFParagraph paragraph = document.createParagraph();
            addPicture(paragraph, Document.PICTURE_TYPE_JPEG, "a.jpg");
            addPicture(paragraph, Document.PICTURE_TYPE_GIF, "b.gif");
            addPicture(paragraph, Document.PICTURE_TYPE_BMP, "c.bmp");
            addPicture(paragraph, Document.PICTURE_TYPE_EMF, "d.emf");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.write(out);
            docx = out.toByteArray();
        }

        String html = renderer.renderDocx(docx, "图片.docx");

        assertThat(html).contains("data:image/jpeg;base64,");
        assertThat(html).contains("data:image/gif;base64,");
        assertThat(html).contains("data:image/bmp;base64,");
        assertThat(html).doesNotContain("data:image/emf");
    }

    @Test
    @DisplayName("文本：文件名为空时不渲染 null 字样")
    void renderText_handlesNullFileName() {
        String html = renderer.renderText("正文".getBytes(StandardCharsets.UTF_8), null);

        assertThat(html).contains("<h1 class=\"doc-title\"></h1>");
        assertThat(html).doesNotContain("null");
    }

    private static void addPicture(XWPFParagraph paragraph, int type, String fileName) throws Exception {
        // 字节内容必须不同：POI 会按内容复用图片部件，相同字节会让后续图片沿用首个扩展名
        byte[] bytes = new byte[] {1, 2, 3, (byte) type};
        paragraph.createRun().addPicture(new ByteArrayInputStream(bytes), type,
                fileName, Units.toEMU(8), Units.toEMU(8));
    }

    private static void paragraph(XWPFDocument document, String style, String text) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setStyle(style);
        paragraph.createRun().setText(text);
    }

    @Test
    @DisplayName("PPTX：逐页输出标题与正文，表格与过期文件降级")
    void renderPptx_extractsSlides() throws Exception {
        org.apache.poi.xslf.usermodel.XMLSlideShow show =
                new org.apache.poi.xslf.usermodel.XMLSlideShow();
        var slide = show.createSlide();
        var title = slide.createTextBox();
        title.setText("第一章 TCP/IP 体系结构");
        var body = slide.createTextBox();
        body.setText("三次握手\n四次挥手");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        show.write(out);
        show.close();

        String html = renderer.renderPptx(out.toByteArray(), "chapter1.pptx");

        assertThat(html).contains("chapter1.pptx");
        assertThat(html).contains("共 1 页");
        assertThat(html).contains("第 1 页");
        assertThat(html).contains("TCP/IP 体系结构");
        assertThat(html).contains("三次握手<br/>四次挥手");

        assertThatThrownBy(() -> renderer.renderPptx(new byte[] {1, 2, 3}, "broken.pptx"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PPT");
    }
}
