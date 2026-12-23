package org.example.docmind.vision;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.example.docmind.chat.ModelChoice;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * Phase 5: ask questions about an uploaded image or PDF (multipart form upload, max 5 MB).
 * Each call is 1 Gemini request, but a file costs many input tokens.
 */
@RestController
@RequestMapping("/api/vision")
public class VisionController {

    private final VisionService visionService;

    public VisionController(VisionService visionService) {
        this.visionService = visionService;
    }

    /** POST /api/vision/describe  form fields: file (image), question (optional), model (optional) */
    @PostMapping(path = "/describe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public VisionAnswer describe(@RequestPart("file") MultipartFile file,
                                 @RequestParam(defaultValue = "Describe this image in 2 or 3 sentences.")
                                 @NotBlank @Size(max = 1000) String question,
                                 @RequestParam(required = false) String model) throws IOException {
        return visionService.ask(file.getBytes(), question, true, ModelChoice.parse(model));
    }

    /** POST /api/vision/pdf  form fields: file (PDF), question (optional), model (optional) */
    @PostMapping(path = "/pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public VisionAnswer pdf(@RequestPart("file") MultipartFile file,
                            @RequestParam(defaultValue = "Summarise this document in 3 short bullet points.")
                            @NotBlank @Size(max = 1000) String question,
                            @RequestParam(required = false) String model) throws IOException {
        return visionService.ask(file.getBytes(), question, false, ModelChoice.parse(model));
    }
}
