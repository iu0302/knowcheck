package io.github.iu0302.knowcheck;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;

class InspectorTest {
    private static final String POLICY = "申请退款时，请在签收后 7 天内通过订单详情页提交申请。请保留商品原包装以及物流凭证。";

    Inspector.Input doc(String text) {
        return new Inspector.Input("测试.md", text.getBytes(UTF_8));
    }

    Inspector.Report scan(String... texts) {
        return Inspector.scan(java.util.Arrays.stream(texts).map(this::doc).toList(), false);
    }

    @Test void whitespaceAndUnicodeDuplicatesKeepSeparateIds() {
        var r = scan(POLICY+"é", POLICY.replace(" ", "\t ")+"e\u0301", POLICY+"é");
        assertThat(r.issues()).extracting(Inspector.Issue::files).containsExactly(List.of(1,2),List.of(1,3));
        assertThat(r.issues()).extracting(Inspector.Issue::category).containsOnly("exact");
    }

    @Test void changingNumbersRequiresReview() {
        var r = scan(POLICY, POLICY.replace("7", "15"), POLICY);
        assertThat(r.issues()).extracting(Inspector.Issue::category).containsExactly("exact","similar");
        assertThat(r.issues().getLast().evidence()).containsExactly(POLICY, POLICY.replace("7", "15"));
    }

    @Test void blanksAreNotDuplicates() {
        var r = scan(" \n", "\uFEFF\u200B", "　");
        assertThat(r.issues()).hasSize(3).extracting(Inspector.Issue::title).containsOnly("未提取到正文");
    }

    @Test void sizeThresholdsUseCodePoints() {
        assertThat(scan("🚀".repeat(30),"文".repeat(800)).issues()).isEmpty();
        assertThat(scan("🚀".repeat(29),"文".repeat(801)).issues()).hasSize(2);
    }

    @Test void detectsNoiseAndCutWithLocation() {
        var r = scan("# 新版\n\n第一段包含\uFFFD字符，\n\n第二段有【未配对括号。");
        assertThat(r.issues()).extracting(Inspector.Issue::title)
                .containsExactly("疑似乱码", "文本块长度异常", "疑似内容截断");
        assertThat(r.issues().getLast().evidence()).hasSize(2).first().asString().startsWith("第 3 行起");
    }

    @Test void errorsAreIsolated() {
        var r = Inspector.scan(List.of(new Inspector.Input("../bad.doc", new byte[]{1}),
                new Inspector.Input("bad.pdf", new byte[]{2}),new Inspector.Input("bad.docx", new byte[]{3}),
                new Inspector.Input("bad.exe", new byte[]{4}),doc(POLICY)),false);
        assertThat(r.files()).hasSize(5);
        assertThat(r.files().getFirst().name()).isEqualTo("bad.doc");
        assertThat(r.files().getLast().blocks()).isOne();
        assertThat(r.issues()).hasSize(4).extracting(Inspector.Issue::category).containsOnly("read");
    }

    @Test void handlesLegacyChineseAndRejectsBinary() throws Exception {
        var text = Extract.read("txt", POLICY.getBytes(Charset.forName("GB18030")));
        assertThat(text.fallback()).isTrue();
        assertThat(text.blocks().getFirst().text()).isEqualTo(POLICY);
        assertThatThrownBy(()->Extract.read("txt",new byte[]{0,0})).isInstanceOf(Extract.Problem.class);
    }

    @Test void textCapDoesNotReturnPartialResults() {
        var r = scan("x".repeat(250001));
        assertThat(r.files().getFirst().chars()).isZero();
        assertThat(r.issues().getFirst().detail()).contains("上限");
    }

    @Test void docxIncludesTables() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var word = new XWPFDocument()) {
            word.createParagraph().createRun().setText(POLICY);
            word.createTable(1,1).getRow(0).getCell(0).setText("售后服务");
            word.write(bytes);
        }
        var r = Extract.read("docx",bytes.toByteArray());
        assertThat(r.blocks()).extracting(Extract.Block::text).containsExactly(POLICY,"售后服务");
    }

    @Test void pdfKeepsPhysicalPageNumber() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var pdf = new PDDocument()) {
            pdf.addPage(new PDPage());
            var page = new PDPage();
            pdf.addPage(page);
            try (var out = new PDPageContentStream(pdf,page)) {
                out.beginText();
                out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                out.newLineAtOffset(10, 500);
                out.showText("Return policy");
                out.endText();
            }
            pdf.save(bytes);
        }
        var r = Extract.read("pdf",bytes.toByteArray());
        assertThat(r.blocks()).containsExactly(new Extract.Block("第 2 页","Return policy"));
    }
}
