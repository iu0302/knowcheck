package io.github.iu0302.knowcheck;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ApiTest {
    @Autowired MockMvc client;

    @Test void demoUsesTheRealScanner() throws Exception {
        client.perform(get("/api/example")).andExpect(status().isOk())
                .andExpect(jsonPath("$.example").value(true))
                .andExpect(jsonPath("$.files.length()").value(8))
                .andExpect(jsonPath("$.issues.length()").value(6));
    }

    @Test void limitsBatchCount() throws Exception {
        var request = multipart("/api/check");
        for (int i=0; i<25; i++) request.file("files",new byte[0]);
        client.perform(request.header("X-KnowCheck","1")).andExpect(status().isBadRequest());
    }

    @Test void postReturnsDuplicatesWithoutCaching() throws Exception {
        byte[] bytes = "A sample with enough content to pass the length check.".getBytes();
        var file = new MockMultipartFile("files","document.txt","text/plain",bytes);
        client.perform(multipart("/api/check").file(file).file(file).header("X-KnowCheck","1"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.example").value(false))
                .andExpect(jsonPath("$.issues[0].category").value("exact"));
    }
}
