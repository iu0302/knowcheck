package io.github.iu0302.knowcheck;

import java.io.IOException;
import java.util.Map;
import org.apache.lucene.store.LockObtainFailedException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping(value="/api/library",headers="X-KnowCheck=1")
final class LibraryApi {
    @ModelAttribute
    void noCache(jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    private final KnowledgeBase library;

    LibraryApi(KnowledgeBase library) { this.library = library; }

    record Query(String question, boolean generate) {}

    @GetMapping("/documents/{id}/review")
    SemanticReview.Report review(@PathVariable String id) throws IOException {
        return library.review(id);
    }

    @PostMapping("/assess")
    SemanticReview.Note assess(@RequestBody SemanticReview.Reference pair) throws IOException {
        return library.assess(pair);
    }

    @GetMapping
    KnowledgeBase.Overview status() throws IOException {
        return library.overview();
    }

    @PostMapping("/documents")
    KnowledgeBase.Source add(@RequestParam("file") MultipartFile file) throws IOException {
        return library.add(file);
    }

    @DeleteMapping("/documents/{id}")
    KnowledgeBase.Catalog remove(@PathVariable String id) throws IOException {
        return library.remove(id);
    }

    @PostMapping("/query")
    KnowledgeBase.Result query(@RequestBody Query query) throws IOException {
        return library.ask(query.question(),query.generate());
    }

    @ExceptionHandler(KnowledgeBase.Failure.class)
    ResponseEntity<?> failure(KnowledgeBase.Failure ex) {
        return ResponseEntity.status(ex.status).body(Map.of("message",ex.getMessage()));
    }

    @ExceptionHandler(IOException.class)
    ResponseEntity<?> storage(IOException ex) {
        if (ex instanceof LockObtainFailedException)
            return ResponseEntity.status(429).body(Map.of("message","其他进程正在使用该知识库。"));
        return ResponseEntity.status(500).body(Map.of("message","无法读写本地知识库，请检查目录、权限和可用空间。"));
    }
}
