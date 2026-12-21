package io.github.iu0302.knowcheck;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.lucene.document.*;
import org.apache.lucene.index.*;
import org.apache.lucene.search.*;
import org.apache.lucene.store.FSDirectory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.Semaphore;

@Service
final class KnowledgeBase {
    static class Failure extends RuntimeException {
        final int status;
        Failure(int status, String message) { super(message); this.status = status; }
    }
    record Source(String id, String name, int parts) {}
    record Catalog(String model, String digest, int dimensions, List<Source> documents) {
        static Catalog empty() { return new Catalog("", "", 0, List.of()); }
    }
    record Overview(Catalog library, KnowledgeModels.Status models) {}
    record Hit(String id, String name, String location, String text, double similarity) {}
    record Result(List<Hit> hits, String answer, int source, String notice) {}

    private final Semaphore access = new Semaphore(1);
    private final Path path;
    private final KnowledgeModels models;
    private final ObjectMapper json;
    private final double minimum;

    KnowledgeBase(@Value("${knowcheck.directory:${user.home}/.knowcheck/library}") String directory,
                  @Value("${knowcheck.minimum-similarity:0.48}") double minimum,
                  KnowledgeModels models, ObjectMapper json) {
        this.path = Path.of(directory);
        if (!(minimum >= 0 && minimum <= 1)) throw new IllegalArgumentException("Invalid similarity threshold");
        this.minimum = minimum;
        this.models = models;
        this.json = json;
    }

    private interface Operation<T> { T run(FSDirectory dir, Catalog catalog) throws IOException; }

    // One operation at a time. A writer lock also protects against another running instance.
    private <T> T run(Operation<T> operation) throws IOException {
        if (!access.tryAcquire()) throw new Failure(429, "知识库正在处理其他请求，请稍后重试。");
        try (var dir = FSDirectory.open(path); var lock = dir.obtainLock("knowcheck.lock")) {
            Catalog catalog = Catalog.empty();
            if (DirectoryReader.indexExists(dir)) {
                try (var reader = DirectoryReader.open(dir)) {
                    String data = reader.getIndexCommit().getUserData().get("knowcheck-v1");
                    if (data == null) throw new Failure(409, "该目录已有其他索引，请指定独立的知识库目录。");
                    catalog = json.readValue(data, Catalog.class);
                }
            }
            return operation.run(dir,catalog);
        } finally {
            access.release();
        }
    }

    Overview overview() throws IOException {
        return run((dir,catalog) -> new Overview(catalog,models.status()));
    }

    SemanticReview.Report review(String id) throws IOException {
        return run((dir,catalog) -> {
            if (catalog.documents.size() < 2) throw new Failure(400,"请先加入至少两份文档。");
            if (catalog.documents.stream().noneMatch(d -> d.id.equals(id)))
                throw new Failure(404,"找不到待检查的文档。");
            try (var reader = DirectoryReader.open(dir)) {
                return SemanticReview.candidates(reader,id);
            }
        });
    }

    SemanticReview.Note assess(SemanticReview.Reference ref) throws IOException {
        return run((dir,catalog) -> {
            if (catalog.documents.size() < 2 || Objects.equals(ref.leftId(),ref.rightId()))
                throw new Failure(400,"请对照两份不同的在库文档。");
            try (var reader = DirectoryReader.open(dir)) {
                var a = SemanticReview.resolve(reader,ref.leftId(),ref.leftLocation());
                var b = SemanticReview.resolve(reader,ref.rightId(),ref.rightLocation());
                var initial = SemanticReview.screen(a.text(),b.text(),0);
                if (initial.ruleOnly()) return initial;
                if (!models.status().chatReady()) throw new Failure(503,"问答模型未就绪，仍可查看向量初筛结果。");
                return SemanticReview.interpret(a.text(),b.text(),models.assess(a.text(),b.text()));
            }
        });
    }

    private KnowledgeModels.Status requireModel(Catalog catalog) {
        var status = models.status();
        if (!status.connected() || status.digest().isBlank())
            throw new Failure(503, "请启动 Ollama 并准备向量模型 " + status.embedding());
        if (!catalog.documents.isEmpty() && !catalog.digest.equals(status.digest()))
            throw new Failure(409, "向量模型与当前索引不一致。请恢复原模型，或指定新目录重新入库。");
        return status;
    }

    private List<float[]> vectors(List<String> texts, int expected) {
        var batch = models.embed(texts);
        if (batch == null || batch.size() != texts.size()) throw badVector();
        for (float[] vector : batch) {
            if (vector == null || vector.length == 0 || vector.length > 1024) throw badVector();
            if (expected == 0) expected = vector.length;
            if (vector.length != expected) throw badVector();
            double norm = 0;
            for (float x : vector) norm += (double)x * x;
            if (!Double.isFinite(norm) || norm < 1e-20) throw badVector();
            double scale = Math.sqrt(norm);
            for (int i=0; i<vector.length; i++) vector[i] = (float)(vector[i] / scale);
        }
        return batch;
    }

    private static Failure badVector() {
        return new Failure(503, "模型返回的向量无效或维度不一致。请选择 1–1024 维的向量模型。");
    }

    private static String fingerprint(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private void commit(IndexWriter writer, Catalog next) throws IOException {
        writer.setLiveCommitData(Map.of("knowcheck-v1",json.writeValueAsString(next)).entrySet());
        writer.commit();
    }

    private static IndexWriter writer(FSDirectory dir) throws IOException {
        return new IndexWriter(dir,new IndexWriterConfig().setCommitOnClose(false));
    }

    Source add(MultipartFile file) throws IOException {
        return run((dir,catalog) -> {
            byte[] bytes = file.getBytes();
            String name = Objects.toString(file.getOriginalFilename(),"").replace('\\','/');
            name = name.substring(name.lastIndexOf('/')+1).replaceAll("\\p{Cc}","");
            if (name.length() > 255 || !name.contains(".")) throw new Failure(400,"请提供带扩展名的文件名，最长 255 个字符。");
            String id = fingerprint(bytes);
            for (var doc : catalog.documents) {
                if (doc.id.equals(id)) throw new Failure(409,"相同文件已入库：" + doc.name);
                if (doc.name.equals(name)) throw new Failure(409,"已存在同名文档。请区分版本或先移除旧文档。");
            }
            if (catalog.documents.size() >= 200) throw new Failure(400,"本地库最多容纳 200 份文档。");
            List<Passages.Part> parts;
            try {
                parts = Passages.split(Extract.read(name.substring(name.lastIndexOf('.')+1),bytes).blocks());
            } catch (Extract.Problem e) {
                throw new Failure(400,e.getMessage());
            } catch (Exception e) {
                throw new Failure(400,"解析失败，请检查文档格式或加密状态。");
            }
            if (parts.isEmpty()) throw new Failure(400,"未提取到可入库正文。扫描件请先做 OCR。");
            if (parts.size()>256) throw new Failure(400,"单份文档不能超过 256 个片段，请拆分后入库。");
            var status = requireModel(catalog);
            var source = new Source(id,name,parts.size());
            int dimensions = catalog.dimensions;
            // No partial document is visible if embedding a later batch fails.
            try (var writer = writer(dir)) {
                for (int i=0; i<parts.size(); i+=8) {
                    var batch = parts.subList(i,Math.min(parts.size(),i+8));
                    var embeddings = vectors(batch.stream().map(Passages.Part::text).toList(), dimensions);
                    dimensions = embeddings.getFirst().length;
                    for (int j=0; j<batch.size(); j++) {
                        var part = batch.get(j);
                        var doc = new Document();
                        doc.add(new StringField("id",id,Field.Store.YES));
                        doc.add(new StoredField("name",name));
                        doc.add(new StoredField("location",part.location()));
                        doc.add(new StoredField("text",part.text()));
                        doc.add(new KnnFloatVectorField("vector",embeddings.get(j),VectorSimilarityFunction.DOT_PRODUCT));
                        writer.addDocument(doc);
                    }
                }
                if (!requireModel(catalog).digest().equals(status.digest()))
                    throw new Failure(409,"入库过程中向量模型发生变化，请重试。");
                var next = new ArrayList<>(catalog.documents);
                next.add(source);
                commit(writer,new Catalog(status.embedding(),status.digest(),dimensions,next));
            }
            return source;
        });
    }

    Catalog remove(String id) throws IOException {
        return run((dir,catalog) -> {
            var remaining = catalog.documents.stream().filter(d -> !d.id.equals(id)).toList();
            if (remaining.size()==catalog.documents.size()) throw new Failure(404,"文档不存在。");
            try (var writer = writer(dir)) {
                if (remaining.isEmpty()) writer.deleteAll();
                else writer.deleteDocuments(new Term("id",id));
                var next = remaining.isEmpty() ? Catalog.empty()
                        : new Catalog(catalog.model,catalog.digest,catalog.dimensions,remaining);
                commit(writer,next);
                return next;
            }
        });
    }

    Result ask(String question, boolean generate) throws IOException {
        if (question == null || question.isBlank() || question.length()>500)
            throw new Failure(400,"请输入 1–500 个字符的问题。");
        return run((dir,catalog) -> {
            if (catalog.documents.isEmpty()) throw new Failure(400,"请先添加文档。");
            var status = requireModel(catalog);
            float[] query = vectors(List.of(question.strip()),catalog.dimensions).getFirst();
            var hits = new ArrayList<Hit>();
            try (var reader = DirectoryReader.open(dir)) {
                var searcher = new IndexSearcher(reader);
                var fields = reader.storedFields();
                var top = searcher.search(new KnnFloatVectorQuery("vector",query,5),5);
                for (var row : top.scoreDocs) {
                    // Lucene maps unit-vector dot products to (1 + cosine) / 2.
                    double cosine = Math.min(1,2.0*row.score - 1);
                    if (cosine < minimum) continue;
                    var doc = fields.document(row.doc);
                    hits.add(new Hit(doc.get("id"),doc.get("name"),doc.get("location"),doc.get("text"),cosine));
                }
            }
            if (hits.isEmpty()) return new Result(hits,"",0,"没有达到相似度门槛的资料，未调用问答模型。");
            if (!generate) return new Result(hits,"",0,"");
            if (!status.chatReady()) return new Result(hits,"",0,"问答模型未就绪，已返回检索原文。");
            var context = hits.stream().limit(3).map(Hit::text).toList();
            KnowledgeModels.Answer answer;
            try {
                answer = models.answer(question,context);
            } catch (Failure failed) {
                return new Result(hits,"",0,failed.getMessage());
            }
            if (answer.source()<1 || answer.source()>context.size() || answer.text().isBlank())
                return new Result(hits,"",0,"没有可核对的回答，请检查原文或换个问法。");
            return new Result(hits,answer.text(),answer.source(),"");
        });
    }
}
