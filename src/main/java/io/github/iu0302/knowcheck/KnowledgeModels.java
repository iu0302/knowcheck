package io.github.iu0302.knowcheck;

import java.util.List;

/** The model boundary is injectable so storage and HTTP tests need no model downloads. */
interface KnowledgeModels {
    record Status(String embedding, String chat, String digest, boolean connected, boolean chatReady) {}
    record Answer(String text, int source) {}
    record Assessment(String kind, String reason, String advice) {}
    Assessment assess(String left, String right);
    Status status();
    List<float[]> embed(List<String> texts);
    Answer answer(String question, List<String> passages);
}
