package io.github.iu0302.knowcheck;

import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;

class SemanticReviewTest {
    @TempDir Path dir;
    private final KnowledgeBaseTest.FakeModels models = new KnowledgeBaseTest.FakeModels();
    private static final String RULE = "普通会员签收后 7 天可退货。";

    private KnowledgeBase library() {
        return new KnowledgeBase(dir.toString(),.48,models,new ObjectMapper());
    }

    private KnowledgeBase.Source add(String name,String text) throws Exception {
        return library().add(new MockMultipartFile("file",name+".md","text/plain",text.getBytes(UTF_8)));
    }

    private SemanticReview.Reference reference(SemanticReview.Pair p) {
        return new SemanticReview.Reference(p.left().id(),p.left().location(),p.right().id(),p.right().location());
    }

    @Test void reusesLiveVectorsAndExcludesSelf() throws Exception {
        var source=add("first",RULE+"\n\n"+RULE);
        var other=add("second","refund\n\ninvoice");
        int calls=models.calls;
        models.digest="";
        var report=library().review(source.id());
        assertThat(report.scanned()).isEqualTo(2);
        assertThat(report.found()).isEqualTo(2);
        assertThat(report.pairs()).allSatisfy(pair->{
            assertThat(pair.right().id()).isEqualTo(other.id());
            assertThat(pair.right().text()).isEqualTo("refund");
        });
        assertThat(models.calls).isEqualTo(calls);
        assertThat(models.chats).isZero();
    }

    @Test void staleReferencesCannotRecoverRemovedText() throws Exception {
        var first=add("first",RULE);
        var second=add("second","policy");
        add("other","invoice");
        var ref=reference(library().review(first.id()).pairs().getFirst());
        library().remove(second.id());
        assertThat(library().review(first.id()).pairs()).isEmpty();
        assertThatThrownBy(()->library().assess(ref)).isInstanceOf(KnowledgeBase.Failure.class);
        assertThat(models.chats).isZero();
    }

    @Test void ruleOnlyPairsDoNotCallTheModel() throws Exception {
        var first=add("first",RULE);
        add("second",RULE.replace("7","15"));
        var p=library().review(first.id()).pairs().getFirst();
        assertThat(p.initial().kind()).isEqualTo("conflict");
        assertThat(library().assess(reference(p))).isEqualTo(p.initial());
        assertThat(models.chats).isZero();
    }

    @Test void modelUsesLiveExcerptAndFailsClosedWhenOffline() throws Exception {
        var first=add("first","return requests");
        add("other","apply for a return");
        var pair=library().review(first.id()).pairs().getFirst();
        var ref=reference(pair);
        assertThat(library().assess(ref).kind()).isEqualTo("duplicate");
        assertThat(models.chats).isOne();
        models.chat=false;
        assertThatThrownBy(()->library().assess(ref)).hasMessageContaining("问答模型");
        assertThat(library().review(first.id()).pairs()).hasSize(1);
    }

    @Test void limitsAndCountsCandidatePairs() throws Exception {
        var first=add("first","return\n\n".repeat(5));
        for(int i=0;i<6;i++) add("other"+i,"return rules "+i);
        var report=library().review(first.id());
        assertThat(report.scanned()).isEqualTo(5);
        assertThat(report.found()).isEqualTo(20);
        assertThat(report.pairs()).hasSize(12);
    }

    @Test void incompatibleAudienceTakesPriorityOverNumbers() {
        var model=new KnowledgeModels.Assessment("冲突","冲突","删除");
        var note=SemanticReview.interpret(RULE,"高级会员签收后 15 天可退货。",model);
        assertThat(note.kind()).isEqualTo("scope");
        assertThat(note.advice()).doesNotContain("删除");
    }

    @Test void differentValuesCannotBeSilentlyMerged() {
        var model=new KnowledgeModels.Assessment("重复","相似","合并");
        for (String value: List.of("7 个工作日","七天","15 天")) {
            assertThat(SemanticReview.interpret(RULE,RULE.replace("7 天",value),model).kind())
                    .isIn("conflict","difference");
        }
        assertThat(SemanticReview.interpret("支持退货","不支持退货",model).kind()).isEqualTo("difference");
        assertThat(SemanticReview.screen("申请  退款","申请 退款",1).kind()).isEqualTo("exact");
    }

    @Test void equivalentUnitsAndNotationAreNotAutomaticConflicts() {
        for (String value: List.of("7 个工作日","七天","1 周","7.0 天","07 天"))
            assertThat(SemanticReview.screen(RULE,RULE.replace("7 天",value),.99).kind()).isEqualTo("difference");
        assertThat(SemanticReview.screen("满 30 减 10","满 10 减 30",.99).kind()).isEqualTo("conflict");
    }

    @Test void emptyOrSameSourceCannotBeCompared() throws Exception {
        var first=add("first",RULE);
        assertThatThrownBy(()->library().review(first.id())).hasMessageContaining("至少两份");
        add("second","other");
        var invalid=new SemanticReview.Reference(first.id(),"1",first.id(),"2");
        assertThatThrownBy(()->library().assess(invalid)).hasMessageContaining("不同");
        assertThatThrownBy(()->library().review("missing")).hasMessageContaining("找不到");
    }
}
