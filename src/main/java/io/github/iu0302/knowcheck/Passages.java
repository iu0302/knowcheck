package io.github.iu0302.knowcheck;

import java.util.ArrayList;
import java.util.List;

final class Passages {
    static final int SIZE = 420;
    static final int OVERLAP = 60;
    record Part(String location, String text) {}

    // Preserve page and paragraph boundaries. Prefer a nearby sentence end for long blocks.
    static List<Part> split(List<Extract.Block> blocks) {
        var result = new ArrayList<Part>();
        for (var block : blocks) {
            int[] cp = block.text().codePoints().toArray();
            for (int start = 0; start < cp.length;) {
                int end = Math.min(cp.length, start + SIZE);
                if (end < cp.length) {
                    for (int i = end - 1; i >= start + SIZE * 2 / 3; i--) {
                        if ("。！？；.!?\n".indexOf(cp[i]) >= 0) {
                            end = i + 1;
                            break;
                        }
                    }
                }
                String text = new String(cp, start, end - start).strip();
                String pos = block.location() + (cp.length > SIZE ? " · 字符 " + (start + 1) + "–" + end : "");
                if (!text.isEmpty()) result.add(new Part(pos, text));
                if (end == cp.length) break;
                start = end - OVERLAP;
            }
        }
        return result;
    }
}
