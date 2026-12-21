package io.github.iu0302.knowcheck;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

import org.apache.lucene.index.*;
import org.apache.lucene.search.*;

import static org.apache.lucene.search.BooleanClause.Occur.*;
import static org.apache.lucene.search.DocIdSetIterator.NO_MORE_DOCS;

/** Cross-document comparison using only live passages of the existing index. */
final class SemanticReview {
    static final int LIMIT = 12;
    static final double MINIMUM = .70;
    private static final int NEIGHBORS = 4;
    private static final Pattern NUMBER = Pattern.compile(
            "(?:[0-9]+(?:[.,][0-9]+)?|[零一二三四五六七八九十百千万两]+(?=个?工作日|天|日|周|年|月|小时|分钟|元|次))"
            + "(?:个?工作日|自然日|天|日|周|年|月|小时|分钟|元|次|%|％)?");
    private static final Pattern AUDIENCE = Pattern.compile(
            "(?:普通|高级|白金|黄金|银卡|金卡|非|付费|免费|VIP|企业|个人)(?:会员|用户|客户)|新用户|老用户|试用期|正式员工",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NEGATIVE = Pattern.compile("不(?:支持|能|可|允许|得|予|接受|提供|需要)|禁止|严禁|无需|\\b(?:not|never)\\b",
            Pattern.CASE_INSENSITIVE);

    record Passage(String id, String name, String location, String text) {}
    record Note(String kind, String reason, String advice) {
        boolean ruleOnly() { return Set.of("exact","scope","conflict").contains(kind); }
    }
    record Pair(Passage left, Passage right, double similarity, Note initial) {}
    record Report(int scanned, int found, List<Pair> pairs) {}
    record Reference(String leftId, String leftLocation, String rightId, String rightLocation) {}

    private static Passage passage(StoredFields fields, int doc) throws IOException {
        var d = fields.document(doc);
        return new Passage(d.get("id"),d.get("name"),d.get("location"),d.get("text"));
    }

    static Report candidates(DirectoryReader reader, String id) throws IOException {
        var searcher = new IndexSearcher(reader);
        var fields = reader.storedFields();
        var source = new TermQuery(new Term("id",id));
        var otherDocs = new BooleanQuery.Builder().add(new MatchAllDocsQuery(),FILTER)
                .add(source,MUST_NOT).build();
        List<Pair> matches = new ArrayList<>();
        int scanned = 0;
        for (var leaf : reader.leaves()) {
            var local = leaf.reader();
            var ids = local.postings(new Term("id",id),PostingsEnum.NONE);
            var vectors = local.getFloatVectorValues("vector");
            if (ids == null || vectors == null) continue;
            var active = local.getLiveDocs();
            var it = vectors.iterator();
            for (int doc = ids.nextDoc(); doc != NO_MORE_DOCS; doc = ids.nextDoc()) {
                if (active != null && !active.get(doc)) continue;
                if (it.advance(doc) != doc) throw new IOException("Missing passage vector");
                var vector = vectors.vectorValue(it.index());
                var query = new KnnFloatVectorQuery("vector", vector, NEIGHBORS, otherDocs);
                var left = passage(fields, leaf.docBase + doc);
                scanned++;
                for (var hit : searcher.search(query,NEIGHBORS).scoreDocs) {
                    double similarity = Math.min(1, 2.0 * hit.score - 1);
                    if (similarity < MINIMUM) continue;
                    var right = passage(fields,hit.doc);
                    matches.add(new Pair(left,right,similarity,screen(left.text,right.text,similarity)));
                }
            }
        }
        if (scanned == 0) throw stale();
        matches.sort(Comparator.comparingDouble(Pair::similarity).reversed()
                .thenComparing(p -> p.right.name).thenComparing(p -> p.left.location));
        return new Report(scanned,matches.size(),matches.stream().limit(LIMIT).toList());
    }

    private static KnowledgeBase.Failure stale() {
        return new KnowledgeBase.Failure(409,"文档或片段已变化，请刷新后重新检查。");
    }

    // Resolve references against live postings. Never treat client text as indexed evidence.
    static Passage resolve(DirectoryReader reader, String id, String location) throws IOException {
        if (id == null || !id.matches("[a-f0-9]{64}") || location == null) throw stale();
        var searcher = new IndexSearcher(reader);
        var fields = reader.storedFields();
        for (var hit : searcher.search(new TermQuery(new Term("id",id)),256).scoreDocs) {
            var p = passage(fields,hit.doc);
            if (p.location.equals(location)) return p;
        }
        throw stale();
    }

    private static List<String> signals(Pattern p, String text) {
        return p.matcher(text).results().map(m -> m.group()).toList();
    }

    private static String compact(String text) {
        return text.replaceAll("(?U)\\s+","");
    }

    private static final Pattern DECIMAL = Pattern.compile("[0-9]+(?:\\.[0-9]+)?");

    // Keep units in the template. A week vs seven days requires interpretation.
    private static boolean changedNumber(String a, String b) {
        if (!DECIMAL.matcher(a).replaceAll("#").equals(DECIMAL.matcher(b).replaceAll("#"))) return false;
        var left = DECIMAL.matcher(a);
        var right = DECIMAL.matcher(b);
        while (left.find() && right.find()) {
            if (new java.math.BigDecimal(left.group()).compareTo(new java.math.BigDecimal(right.group())) != 0)
                return true;
        }
        return false;
    }

    static Note screen(String left, String right, double score) {
        String a = compact(left), b = compact(right);
        if (left.strip().replaceAll("(?U)\\s+"," ").equals(right.strip().replaceAll("(?U)\\s+"," ")))
            return new Note("exact","合并连续空白后，两段内容相同。","检查上下文与权限后，考虑共用一个权威版本。");
        if (!signals(AUDIENCE,a).equals(signals(AUDIENCE,b)))
            return new Note("scope","检测到不同的适用对象，或有一段没有说明对象。","分别标注适用人群和条件，暂时保留两段。");
        var n1 = signals(NUMBER,a);
        var n2 = signals(NUMBER,b);
        if (!n1.equals(n2)) {
            if (changedNumber(a,b))
                return new Note("conflict","相同表述中的数值不同。","核对适用范围、生效日期和权威来源，确认后再统一规定。");
            return new Note("difference","两段的数字或单位不一致。","请核对时间、金额、数量及计量单位是否等价。");
        }
        if (NEGATIVE.matcher(left).find() != NEGATIVE.matcher(right).find())
            return new Note("difference","两段使用了不同的否定表达。","请核对是否对同一事项给出了相反的规定。");
        if (score >= .88) return new Note("duplicate","向量高度相似，仍需核实含义和条件。","确认对象和要求一致后，再考虑合并表述。");
        return new Note("related","两段内容在语义上接近。","请核对两段是否互补，必要时增加交叉引用。");
    }

    static Note interpret(String left, String right, KnowledgeModels.Assessment model) {
        var check = screen(left,right,0);
        if (check.ruleOnly()) return check;
        if (model.kind().equals("冲突"))
            return new Note("conflict",model.reason(),"先核实双方的适用范围和生效日期，再依据权威来源修改。");
        if (check.kind.equals("difference")) return check;
        if (model.kind().equals("重复"))
            return new Note("duplicate",model.reason(),model.advice());
        return new Note(model.kind().equals("相关") ? "related" : "uncertain",model.reason(),model.advice());
    }
}
