package org.example.docmind.extract;

import org.example.docmind.chat.ChatTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.model.tool.StructuredOutputChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phase 4: structured output with a fake model that returns JSON text. No call to Gemini. */
@WebMvcTest(ExtractController.class)
@Import({ChatTestConfig.class, ExtractService.class})
class ExtractControllerTest {

    private static final String SUMMARY_JSON = """
            {"title": "Acme Coffee Handbook", "topics": ["shifts", "holidays"],
             "keyPoints": ["The shop opens at 7:00.", "Staff get 25 days of holiday."],
             "difficulty": "BEGINNER"}""";

    @MockitoBean
    ChatModel chatModel;

    @Autowired
    MockMvc mvc;

    @BeforeEach
    void defaultOptions() {
        // Like Gemini's options: they support a provider JSON schema (StructuredOutputChatOptions)
        when(chatModel.getOptions()).thenReturn(StructuredOutputChatOptions.builder().model("gemini-3.5-flash-lite").build());
    }

    private void modelAnswers(String... texts) {
        var stub = when(chatModel.call(any(Prompt.class)));
        for (String text : texts) {
            stub = stub.thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
        }
    }

    private static String body(String text) {
        return "{\"text\": \"" + text + "\"}";
    }

    @Test
    void schemaComesFromTheRecord() {
        String schema = new BeanOutputConverter<>(DocSummary.class).getJsonSchema();
        assertThat(schema).contains("\"keyPoints\"", "\"BEGINNER\"", "\"ADVANCED\"", "at most 10 words");
    }

    @Test
    void summaryReturnsTheRecordAndSendsTheSchemaToTheModel() throws Exception {
        modelAnswers(SUMMARY_JSON);

        mvc.perform(post("/api/extract/summary").contentType(MediaType.APPLICATION_JSON).content(body("Some handbook text")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.title").value("Acme Coffee Handbook"))
                .andExpect(jsonPath("$.summary.topics[1]").value("holidays"))
                .andExpect(jsonPath("$.summary.difficulty").value("BEGINNER"));

        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        var options = (StructuredOutputChatOptions) captor.getValue().getOptions();
        assertThat(options.getOutputSchema()).contains("keyPoints");   // provider JSON mode gets the schema
        assertThat(options.getTemperature()).isEqualTo(0.0);
    }

    @Test
    void sectionsReturnAList() throws Exception {
        modelAnswers("[" + SUMMARY_JSON + "," + SUMMARY_JSON.replace("Acme Coffee Handbook", "Safety") + "]");

        mvc.perform(post("/api/extract/sections").contentType(MediaType.APPLICATION_JSON).content(body("## A\\n## B")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sections.length()").value(2))
                .andExpect(jsonPath("$.sections[1].title").value("Safety"));
    }

    @Test
    void badJsonIsRetriedThenFixed() throws Exception {
        modelAnswers("this is not json", SUMMARY_JSON);

        mvc.perform(post("/api/extract/summary").contentType(MediaType.APPLICATION_JSON).content(body("text")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.title").value("Acme Coffee Handbook"));

        verify(chatModel, atLeast(2)).call(any(Prompt.class));
    }

    @Test
    void jsonThatNeverFitsIsACleanError() throws Exception {
        modelAnswers("not json at all");

        mvc.perform(post("/api/extract/summary").contentType(MediaType.APPLICATION_JSON).content(body("text")))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("The model did not return valid structured data. Try again."));

        // StructuredOutputValidationAdvisor default: first try + 3 repeats
        verify(chatModel, times(4)).call(any(Prompt.class));
    }

    @Test
    void emptyTextIs400() throws Exception {
        mvc.perform(post("/api/extract/summary").contentType(MediaType.APPLICATION_JSON).content(body(" ")))
                .andExpect(status().isBadRequest());
    }
}
