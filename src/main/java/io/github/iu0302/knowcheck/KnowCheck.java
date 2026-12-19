package io.github.iu0302.knowcheck;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;

@SpringBootApplication
@RestController
public class KnowCheck {
    private final Semaphore slot = new Semaphore(1);

    public static void main(String[] args) {
        SpringApplication.run(KnowCheck.class, args);
    }

    @PostMapping(value = "/api/check", headers = "X-KnowCheck=1")
    ResponseEntity<?> check(@RequestParam("files") List<MultipartFile> files) throws IOException {
        if (files.isEmpty() || files.size() > 24) return error(400, "每次请选择 1 至 24 份文档。");
        if (!slot.tryAcquire()) return error(429, "已有任务正在运行，请稍后重试。");
        try {
            var inputs = new ArrayList<Inspector.Input>();
            for (MultipartFile file : files) {
                inputs.add(new Inspector.Input(file.getOriginalFilename(), file.getBytes()));
            }
            return report(inputs, false);
        } finally {
            slot.release();
        }
    }

    @GetMapping("/api/example")
    ResponseEntity<?> example() throws IOException {
        List<Inspector.Input> inputs = new ArrayList<>();
        for (String name : List.of("退换货须知.md", "退换货须知_副本.txt", "售后政策_新版.md",
                "配送时效.txt", "开票常见问题.md", "会员积分.txt", "空白草稿.txt", "付款流程.md")) {
            inputs.add(new Inspector.Input(name, new ClassPathResource("sample/" + name).getContentAsByteArray()));
        }
        return report(inputs, true);
    }

    private ResponseEntity<?> report(List<Inspector.Input> inputs, boolean example) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Inspector.scan(inputs, example));
    }

    private ResponseEntity<?> error(int code, String message) {
        return ResponseEntity.status(code).body(Map.of("message", message));
    }

    @RestControllerAdvice
    static class Errors {
        @ExceptionHandler(MultipartException.class)
        ResponseEntity<?> tooLarge() {
            return ResponseEntity.status(413).body(Map.of("message", "请检查上传内容。单份上限 8 MB，整批请求上限 32 MB。"));
        }
    }
}
