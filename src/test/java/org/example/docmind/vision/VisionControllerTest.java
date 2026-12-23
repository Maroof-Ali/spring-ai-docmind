package org.example.docmind.vision;

import org.example.docmind.chat.ChatTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phase 5: uploads with a fake model. No call to Gemini. */
@WebMvcTest(VisionController.class)
@Import({ChatTestConfig.class, VisionService.class})
class VisionControllerTest {

    @MockitoBean
    ChatModel chatModel;

    @Autowired
    MockMvc mvc;

    @BeforeEach
    void fakeModel() {
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().model("gemini-3.5-flash-lite").build());
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("A coffee shop sign.")))));
    }

    private static MockMultipartFile file(String path, String contentType) throws Exception {
        return new MockMultipartFile("file", Path.of(path).getFileName().toString(), contentType, Files.readAllBytes(Path.of(path)));
    }

    private UserMessage sentUserMessage() {
        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        return captor.getValue().getUserMessage();
    }

    @Test
    void imageIsSentAsMediaWithTheQuestion() throws Exception {
        mvc.perform(multipart("/api/vision/describe")
                        .file(file("docs-sample/images/acme-sign.png", "image/png"))
                        .param("question", "When is the shop open on Saturday?"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("A coffee shop sign."))
                .andExpect(jsonPath("$.fileType").value("PNG"));

        UserMessage user = sentUserMessage();
        assertThat(user.getText()).isEqualTo("When is the shop open on Saturday?");
        assertThat(user.getMedia()).hasSize(1);
        assertThat(user.getMedia().getFirst().getMimeType().toString()).isEqualTo("image/png");
    }

    @Test
    void pdfIsSentAsApplicationPdf() throws Exception {
        mvc.perform(multipart("/api/vision/pdf").file(file("docs-sample/acme-opening-hours.pdf", "application/pdf")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileType").value("PDF"));

        assertThat(sentUserMessage().getMedia().getFirst().getMimeType().toString()).isEqualTo("application/pdf");
    }

    @Test
    void fakeImageIsRejectedByItsBytes() throws Exception {
        // Says it is a PNG, but the bytes are plain text
        var fake = new MockMultipartFile("file", "photo.png", "image/png", "hello".getBytes());

        mvc.perform(multipart("/api/vision/describe").file(fake))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unsupported file type. Use PNG, JPEG, WEBP or PDF."));
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void pdfOnTheImageEndpointIsRejected() throws Exception {
        mvc.perform(multipart("/api/vision/describe").file(file("docs-sample/acme-opening-hours.pdf", "application/pdf")))
                .andExpect(status().isBadRequest());
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void missingFileIs400() throws Exception {
        mvc.perform(multipart("/api/vision/describe").param("question", "Hi"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing file: file"));
    }
}
