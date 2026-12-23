package org.example.docmind.extract;

import org.example.docmind.chat.ModelChoice;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Summarises the sample handbook with the real Gemini API (1 request). Run with -Dgroups=live. */
@Tag("live")
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
@SpringBootTest
class ExtractLiveTest {

    @Autowired
    ExtractService extractService;

    @Test
    void summarisesTheHandbook() throws Exception {
        String text = Files.readString(Path.of("docs-sample/acme-coffee-handbook.md"));

        DocSummary summary = extractService.summarise(text, ModelChoice.LITE).value();

        assertThat(summary.title()).isNotBlank();
        assertThat(summary.topics()).isNotEmpty();
        assertThat(summary.keyPoints()).isNotEmpty();
        assertThat(summary.difficulty()).isNotNull();
        System.out.println("LIVE summary: " + summary);
    }
}
