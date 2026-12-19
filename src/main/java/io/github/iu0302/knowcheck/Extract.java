package io.github.iu0302.knowcheck;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipInputStream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;

/** Extract review units without writing files or following document links. */
final class Extract {
    static final int LIMIT = 250_000;

    record Block(String location, String text) {}
    record Content(List<Block> blocks, boolean fallback) {}

    static class Problem extends IOException {
        Problem(String message) { super(message); }
    }

    private final List<Block> blocks = new ArrayList<>();
    private int length;
    private boolean fallback;

    static Content read(String type, byte[] bytes) throws IOException {
        var result = new Extract();
        switch (type.toLowerCase(Locale.ROOT)) {
            case "txt", "md", "markdown" -> result.text(bytes);
            case "pdf" -> result.pdf(bytes);
            case "docx" -> result.docx(bytes);
            case "doc" -> result.doc(bytes);
            default -> throw new Problem("不支持的文件格式，请转换为 PDF、Word、Markdown 或 TXT。");
        }
        return new Content(result.blocks, result.fallback);
    }

    private void add(String location, String raw) throws Problem {
        String text = raw.replace("\uFEFF", "").replace("\u200B", "").strip();
        if (text.isEmpty()) return;
        length += text.length();
        if (length > LIMIT || blocks.size() >= 5000) throw new Problem("超过单份文本或段落上限，请拆分文件。");
        blocks.add(new Block(location, text));
    }

    private void text(byte[] bytes) throws IOException {
        String content;
        boolean bom = bytes.length >= 2 && ((bytes[0] == -1 && bytes[1] == -2)
                || (bytes[0] == -2 && bytes[1] == -1));
        try {
            var encoding = bom ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8;
            content = encoding.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException badEncoding) {
            if (bom) throw new Problem("UTF-16 文本损坏，请重新导出。");
            fallback = true;
            try {
                content = Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            } catch (CharacterCodingException invalid) {
                throw new Problem("无法解码文本，请另存为 UTF-8。");
            }
        }
        if (content.indexOf('\0') >= 0) throw new Problem("包含二进制数据，请检查格式或另存为 UTF-8。");
        int line = 0, start = 1;
        var paragraph = new StringBuilder();
        for (String row : (Iterable<String>) content.lines()::iterator) {
            line++;
            if (row.isBlank()) {
                add("第 " + start + " 行起", paragraph.toString());
                paragraph.setLength(0);
                start = line + 1;
            } else {
                paragraph.append(row).append('\n');
            }
        }
        add("第 " + start + " 行起", paragraph.toString());
    }

    private void pdf(byte[] bytes) throws IOException {
        try (var pdf = Loader.loadPDF(bytes)) {
            if (!pdf.getCurrentAccessPermission().canExtractContent()) throw new Problem("此 PDF 未授权提取文本。");
            if (pdf.getNumberOfPages() > 150) throw new Problem("PDF 超过 150 页，请按章节拆分。");
            var stripper = new PDFTextStripper();
            for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                var text = new StringWriter();
                stripper.writeText(pdf, new Writer() {
                    @Override public void write(char[] buf, int offset, int len) throws IOException {
                        if (text.getBuffer().length() + len > LIMIT) throw new Problem("PDF 单页正文过长，请拆分文件。");
                        text.write(buf, offset, len);
                    }
                    @Override public void flush() {}
                    @Override public void close() {}
                });
                add("第 " + page + " 页", text.toString());
            }
        } catch (InvalidPasswordException locked) {
            throw new Problem("PDF 需要密码，请提供已授权的可读版本。");
        }
    }

    private void docx(byte[] bytes) throws IOException {
        // Cap expanded size across entries before POI materializes XML.
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            int entries = 0, total = 0;
            byte[] buffer = new byte[8192];
            while (zip.getNextEntry() != null) {
                if (++entries > 1000) throw new Problem("Word 内部文件数量超限。");
                int n;
                while ((n = zip.read(buffer)) != -1) {
                    total += n;
                    if (total > 32 * 1024 * 1024) throw new Problem("Word 解压后超过 32 MB。");
                }
            }
        }
        try (var doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            int index = 0;
            for (var item : doc.getBodyElements()) {
                index++;
                if (item instanceof XWPFParagraph p) add("正文块 " + index, p.getText());
                if (item instanceof XWPFTable t) add("表格块 " + index, t.getText());
            }
        }
    }

    private void doc(byte[] bytes) throws IOException {
        try (var doc = new HWPFDocument(new ByteArrayInputStream(bytes))) {
            var range = doc.getRange();
            for (int i = 0; i < range.numParagraphs(); i++) {
                add("第 " + (i + 1) + " 段", range.getParagraph(i).text().replace('\u0007', ' '));
            }
        }
    }
}
