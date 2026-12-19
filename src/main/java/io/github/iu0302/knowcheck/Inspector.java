package io.github.iu0302.knowcheck;

import java.text.Normalizer;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class Inspector {
    record Input(String name, byte[] bytes) {}
    record FileInfo(int id, String name, String type, int chars, int blocks) {}
    record Issue(String category, String level, String title, List<Integer> files,
                 String detail, String advice, List<String> evidence) {}
    record Report(boolean example, Instant created, List<FileInfo> files, List<Issue> issues) {}
    private record Fingerprint(int id, String text, long[] grams) {}

    private static final Pattern SPACE = Pattern.compile("(?U)\\s+");
    private static final Pattern NOISE = Pattern.compile("[\\uFFFD\\p{Cc}&&[^\\n\\r\\t]]|\\(cid:\\d+\\)");
    private static final Pattern CUT = Pattern.compile("[,，、（(【“《]$");
    private static final String[][] PAIRS = {{"（","）"},{"【","】"},{"“","”"},{"《","》"}};
    private final List<FileInfo> files = new ArrayList<>();
    private final List<Issue> issues = new ArrayList<>();
    private final Map<String, Fingerprint> unique = new LinkedHashMap<>();

    static Report scan(List<Input> inputs, boolean example) {
        var inspector = new Inspector();
        for (Input input : inputs) inspector.inspect(input);
        inspector.issues.sort(Comparator.comparingInt(i -> i.level.equals("high") ? 0 : 1));
        return new Report(example, Instant.now(), inspector.files, inspector.issues);
    }

    private void inspect(Input input) {
        int id = files.size() + 1;
        String name = Objects.toString(input.name, "").replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("\\p{Cc}", "");
        if (name.isBlank()) name = "未命名-" + id;
        String type = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        Extract.Content content;
        try {
            content = Extract.read(type, input.bytes);
        } catch (Exception failure) {
            files.add(new FileInfo(id, name, type, 0, 0));
            String reason = failure instanceof Extract.Problem ? failure.getMessage() : "解析失败，请核对文件格式、加密状态和文件完整性。";
            issues.add(new Issue("read", "high", "无法读取文档", List.of(id), reason,
                    "请重新导出可读文件后再检测。", List.of()));
            return;
        }
        var blocks = content.blocks();
        String text = blocks.stream().map(Extract.Block::text).collect(Collectors.joining("\n"));
        String canonical = SPACE.matcher(Normalizer.normalize(text, Normalizer.Form.NFC)).replaceAll(" ").strip();
        files.add(new FileInfo(id, name, type, text.codePointCount(0, text.length()), blocks.size()));
        if (canonical.isEmpty()) {
            issues.add(new Issue("read", "high", "未提取到正文", List.of(id), "没有可用于检索的文本。",
                    type.equals("pdf") ? "如果是扫描件，请先做 OCR 再导入。" : "请核对文件内容，移除空白草稿或补全正文。", List.of()));
            return;
        }
        if (content.fallback()) {
            issues.add(new Issue("read", "review", "请核对文本编码", List.of(id), "UTF-8 解码失败，已尝试 GB18030。",
                    "确认文字显示正常后，建议统一另存为 UTF-8。", List.of(excerpt(canonical, 0))));
        }
        checkBlocks(id, blocks);
        compare(id, canonical);
    }

    private void checkBlocks(int id, List<Extract.Block> blocks) {
        var noise = new ArrayList<String>();
        var sizes = new ArrayList<String>();
        var cuts = new ArrayList<String>();
        for (var block : blocks) {
            String text = block.text();
            int n = text.codePointCount(0, text.length());
            var bad = NOISE.matcher(text);
            if (bad.find()) noise.add(block.location() + " · " + excerpt(text, bad.start()));
            if (n > 800 || (n < 30 && !text.startsWith("#"))) {
                sizes.add(block.location() + " · " + n + " 字符 · " + excerpt(text, 0));
            }
            if (CUT.matcher(text).find() || unbalanced(text)) {
                cuts.add(block.location() + " · " + excerpt(text, text.length()));
            }
        }
        addBlocks(id, noise, "read", "high", "疑似乱码", "发现替换符、控制字符或未映射的 PDF 字形，请核对提取结果。");
        addBlocks(id, sizes, "chunk", "review", "文本块长度异常", "检查短于 30 或长于 800 字符的文本块。可合并上下文或按主题切分。");
        addBlocks(id, cuts, "chunk", "review", "疑似内容截断", "检查末尾的逗号、顿号或不成对的中文引号和括号，并与相邻文本核对。");
    }

    private static boolean unbalanced(String text) {
        for (String[] pair : PAIRS) {
            if (text.chars().filter(c -> c == pair[0].charAt(0)).count()
                    != text.chars().filter(c -> c == pair[1].charAt(0)).count()) return true;
        }
        return false;
    }

    private void addBlocks(int id, List<String> matches, String category, String level, String title, String advice) {
        if (matches.isEmpty()) return;
        issues.add(new Issue(category, level, title, List.of(id), "共 " + matches.size() + " 个文本块，最多显示前 4 处。",
                advice, matches.stream().limit(4).toList()));
    }

    private void compare(int id, String text) {
        Fingerprint same = unique.get(text);
        if (same != null) {
            issues.add(new Issue("exact", "high", "正文完全重复", List.of(same.id, id),
                    "合并连续空白后，两份正文一致。", "核对来源和访问权限后保留主版本，避免重复入库。", List.of(excerpt(text, 0))));
            return;
        }
        long[] grams = grams(text);
        if (grams.length > 0) {
            for (Fingerprint other : unique.values()) {
                double score = similarity(grams, other.grams);
                if (score < 0.75) continue;
                int offset = 0;
                while (offset < Math.min(text.length(), other.text.length())
                        && text.charAt(offset) == other.text.charAt(offset)) offset++;
                issues.add(new Issue("similar", "review", "正文高度相似", List.of(other.id, id),
                        "字面相似度 " + String.format(Locale.ROOT, "%.1f%%", score * 100) + " · 以下为首个差异附近的原文。",
                        "核对日期、数字与适用范围。相似内容可能属于不同版本，请勿直接删除。",
                        List.of(excerpt(other.text, offset), excerpt(text, offset))));
            }
        }
        unique.put(text, new Fingerprint(id, text, grams));
    }

    private static String excerpt(String text, int position) {
        int start = Math.max(0, position - 48);
        int end = Math.min(text.length(), start + 120);
        if (start > 0 && Character.isLowSurrogate(text.charAt(start))) start--;
        if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) end++;
        return (start > 0 ? "…" : "") + text.substring(start, end) + (end < text.length() ? "…" : "");
    }

    // Three Unicode code points fit losslessly into 63 bits. Keep repeated trigrams.
    private static long[] grams(String text) {
        int[] cp = text.codePoints().toArray();
        if (cp.length < 30) return new long[0];
        long[] result = new long[cp.length - 2];
        for (int i = 0; i < result.length; i++) {
            result[i] = ((long) cp[i] << 42) | ((long) cp[i+1] << 21) | cp[i+2];
        }
        Arrays.sort(result);
        return result;
    }

    private static double similarity(long[] a, long[] b) {
        if (2.0 * Math.min(a.length, b.length) < .75 * (a.length + b.length)) return 0;
        int shared = 0;
        for (int i = 0, j = 0; i < a.length && j < b.length;) {
            if (a[i] < b[j]) i++;
            else if (a[i] > b[j]) j++;
            else { shared++; i++; j++; }
        }
        return 2.0 * shared / (a.length + b.length);
    }
}
