package org.example.supplier;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** A tiny MCP server with made-up data. No AI inside: it only offers tools. */
@SpringBootApplication
public class SupplierServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(SupplierServerApplication.class, args);
    }
}
