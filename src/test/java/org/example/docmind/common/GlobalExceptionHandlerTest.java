package org.example.docmind.common;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Checks that errors come back as clean JSON, without stack traces. */
@WebMvcTest(controllers = GlobalExceptionHandlerTest.BrokenController.class)
@Import({GlobalExceptionHandler.class, AiFailureResolver.class, GlobalExceptionHandlerTest.BrokenController.class})
class GlobalExceptionHandlerTest {

    /** A tiny controller that exists only in this test. */
    @RestController
    static class BrokenController {

        @GetMapping("/test/boom")
        String boom() {
            throw new IllegalStateException("secret internal detail");
        }

        @org.springframework.web.bind.annotation.PostMapping("/test/json")
        String json(@org.springframework.web.bind.annotation.RequestBody java.util.Map<String, Object> body) {
            return "ok";
        }

        @GetMapping("/test/echo")
        String echo(@RequestParam String message) {
            return message;
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void unexpectedErrorReturnsPlain500() throws Exception {
        mvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value("Something went wrong. Check the server log."))
                .andExpect(jsonPath("$.path").value("/test/boom"))
                .andExpect(content().string(not(containsString("secret internal detail"))))
                .andExpect(content().string(not(containsString("at org.example"))));
    }

    @Test
    void wrongContentTypeReturns415() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/test/json")
                        .contentType("text/plain").content("hi"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.message").value(containsString("application/json")));
    }

    @Test
    void missingParameterReturns400() throws Exception {
        mvc.perform(get("/test/echo"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing parameter: message"));
    }

    @Test
    void unknownPathReturns404() throws Exception {
        mvc.perform(get("/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("No endpoint at this path"));
    }
}
