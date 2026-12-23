package org.example.docmind.rag;

import org.example.docmind.chat.ModelChoice;
import org.example.docmind.ingest.IngestService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/** Calls Gemini (about 3 requests). Run with ./mvnw test -Dgroups=live */
@Tag("live")
@SpringBootTest
class RagLiveTest {

    @Autowired
    IngestService ingestService;

    @Autowired
    RagService ragService;

    @Test
    void answersFromTheDocumentsWithSources() {
        ingestService.ingestAll();

        var answer = ragService.ask("How much does a flat white cost?", null, null, ModelChoice.LITE);

        assertThat(answer.answer()).contains("3.40");
        assertThat(answer.sources()).extracting(RagAnswer.Source::file).contains("acme-opening-hours.pdf");
    }

    @Test
    void v2RewritesAndAnswers() {
        ingestService.ingestAll();

        var answer = ragService.askAdvanced("hi! quick one: within how many days do we have to finish an opened carton of oat milk?",
                null, null, ModelChoice.LITE);

        assertThat(answer.answer()).contains("3");
        assertThat(answer.searchQuery()).isNotBlank();
    }
}
