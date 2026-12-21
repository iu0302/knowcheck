package io.github.iu0302.knowcheck;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Path;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;

class KnowledgeBaseTest {
    @TempDir Path dir;
    final FakeModels models = new FakeModels();

    static class FakeModels implements KnowledgeModels {
        String digest = "version1";
        boolean chat = true;
        int calls, chats, failAt;
        int citation = 1;
        boolean invalid;

        public Status status() { return new Status("test","chat",digest,true,chat); }

        public List<float[]> embed(List<String> texts) {
            if (++calls == failAt) throw new KnowledgeBase.Failure(503,"offline");
            return texts.stream().map(text -> {
                if (invalid) return new float[]{Float.NaN,1};
                if (text.contains("invoice")) return new float[]{0,1};
                if (text.contains("unrelated")) return new float[]{-1,-1};
                return new float[]{3,0};
            }).toList();
        }

        public Answer answer(String q, List<String> context) {
            chats++;
            return new Answer("7 days",citation);
        }

        public Assessment assess(String left, String right) {
            chats++;
            return new Assessment("重复", "含义接近", "核实后合并。");
        }
    }

    private KnowledgeBase library() {
        return new KnowledgeBase(dir.toString(),0.48,models,new ObjectMapper());
    }

    private MockMultipartFile file(String name, String text) {
        return new MockMultipartFile("file",name+".md","text/plain",text.getBytes(UTF_8));
    }

    @Test void spansUnicodeWithoutDroppingCharacters() {
        var text = "文".repeat(300)+"。"+"🚀".repeat(400);
        var parts = Passages.split(List.of(new Extract.Block("第 1 页",text)));
        assertThat(parts).hasSize(3);
        assertThat(parts.getFirst().text()).endsWith("。");
        assertThat(parts.get(1).text()).startsWith("文".repeat(59)+"。");
        assertThat(parts.getLast().text()).isEqualTo("🚀".repeat(100));
    }

    @Test void persistenceRetrievalAndCitations() throws Exception {
        var source = library().add(file("policy","refund in 7 days\n\ninvoice by email"));
        var reopened = library();
        assertThat(reopened.overview().library().documents()).containsExactly(source);
        var search = reopened.ask("invoice",false);
        assertThat(search.hits()).hasSize(1);
        assertThat(search.hits().getFirst().location()).contains("3");
        assertThat(search.hits().getFirst().similarity()).isCloseTo(1.0,within(0.00001));
        assertThat(models.chats).isZero();
        var result = reopened.ask("refund",true);
        assertThat(result.answer()).isEqualTo("7 days");
        assertThat(result.hits().get(result.source()-1).text()).contains("7 days");
    }

    @Test void noMatchSkipsChat() throws Exception {
        library().add(file("policy","refund in 7 days"));
        assertThat(library().ask("unrelated",true).hits()).isEmpty();
        assertThat(models.chats).isZero();
    }

    @Test void unavailableChatStillShowsHits() throws Exception {
        library().add(file("a","refund"));
        models.chat = false;
        var result = library().ask("refund",true);
        assertThat(result.hits()).hasSize(1);
        assertThat(result.answer()).isEmpty();
        assertThat(models.chats).isZero();
    }

    @Test void invalidCitationsCannotProduceAnswers() throws Exception {
        library().add(file("policy","refund"));
        models.citation = 2;
        assertThat(library().ask("refund",true).answer()).isEmpty();
    }

    @Test void rollbackOnLaterBatchFailure() throws Exception {
        var previous = library().add(file("ok","invoice"));
        models.failAt = 3;
        assertThatThrownBy(()->library().add(file("broken","paragraph\n\n".repeat(9))))
                .isInstanceOf(KnowledgeBase.Failure.class);
        assertThat(library().overview().library().documents()).containsExactly(previous);
        assertThat(library().ask("refund",false).hits()).isEmpty();
    }

    @Test void changedModelRequiresReindexButAllowsDeletion() throws Exception {
        var previous = library().add(file("old","refund"));
        models.digest = "version2";
        assertThatThrownBy(()->library().ask("refund",true)).hasMessageContaining("不一致");
        assertThatThrownBy(()->library().add(file("new","policy"))).hasMessageContaining("不一致");
        assertThat(library().remove(previous.id()).documents()).isEmpty();
        library().add(file("new","policy"));
        assertThat(library().overview().library().digest()).isEqualTo("version2");
    }

    @Test void deleteOneKeepsOtherDocument() throws Exception {
        var first = library().add(file("1","refund"));
        var second = library().add(file("2","invoice"));
        library().remove(first.id());
        assertThat(library().overview().library().documents()).containsExactly(second);
        assertThat(library().ask("refund",true).hits()).isEmpty();
    }

    @Test void rejectsEmptyDuplicateAndCorruptVectors() throws Exception {
        assertThatThrownBy(()->library().add(file("blank"," "))).hasMessageContaining("未提取");
        library().add(file("policy","return"));
        assertThatThrownBy(()->library().add(file("backup","return"))).hasMessageContaining("相同文件");
        assertThatThrownBy(()->library().add(file("policy","different"))).hasMessageContaining("同名");
        models.invalid = true;
        assertThatThrownBy(()->library().add(file("wrong","test"))).hasMessageContaining("向量无效");
        assertThat(library().overview().library().documents()).hasSize(1);
    }
}
