package org.example.docmind.vision;

import org.example.docmind.chat.ModelChoice;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Reads the sample sign image and PDF with the real Gemini API (2 requests). Run with -Dgroups=live. */
@Tag("live")
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
@SpringBootTest
class VisionLiveTest {

    @Autowired
    VisionService visionService;

    @Test
    void readsTheOpeningHoursFromTheSign() throws Exception {
        byte[] png = Files.readAllBytes(Path.of("docs-sample/images/acme-sign.png"));
        var answer = visionService.ask(png, "When does the shop open on Saturday? Answer with the time only.", true, ModelChoice.LITE);
        System.out.println("LIVE image: " + answer);
        assertThat(answer.answer()).contains("8");
    }

    @Test
    void readsAPriceFromThePdf() throws Exception {
        byte[] pdf = Files.readAllBytes(Path.of("docs-sample/acme-opening-hours.pdf"));
        var answer = visionService.ask(pdf, "How much is a flat white? Answer with the price only.", false, ModelChoice.LITE);
        System.out.println("LIVE pdf: " + answer);
        assertThat(answer.answer()).contains("3.40");
    }
}
