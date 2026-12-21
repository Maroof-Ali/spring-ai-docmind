package org.example.docmind;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point of DocMind. Spring Boot scans this package and every sub-package
 * (chat, rag, tools, ...) for beans.
 */
@SpringBootApplication
public class DocMindApplication {

    public static void main(String[] args) {
        SpringApplication.run(DocMindApplication.class, args);
    }
}
