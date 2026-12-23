package org.example.docmind.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.File;

/**
 * Phase 8: the vector store. SimpleVectorStore keeps all vectors in memory and can save them to a JSON file.
 * Fine for a few thousand chunks; a real vector database (pgvector) is the upgrade for more.
 *
 * The bean type is SimpleVectorStore (not just VectorStore) because save() is only on SimpleVectorStore.
 * Other code should depend on the VectorStore interface where it can.
 */
@Configuration(proxyBeanMethods = false)
public class VectorStoreConfig {

    private static final Logger log = LoggerFactory.getLogger(VectorStoreConfig.class);

    /**
     * The default store: in memory, saved to a JSON file. Off in profile "pgvector"
     * (spring.ai.vectorstore.type: pgvector), where Spring AI auto-configures a PgVectorStore instead.
     */
    @Bean
    @ConditionalOnProperty(name = "spring.ai.vectorstore.type", havingValue = "simple", matchIfMissing = true)
    SimpleVectorStore vectorStore(EmbeddingModel embeddingModel,
                                  @Value("${docmind.vector-store.file:data/vectors.json}") String file) {
        var store = SimpleVectorStore.builder(embeddingModel).build();
        File saved = new File(file);
        if (saved.isFile()) {
            store.load(saved);
            log.info("Loaded vector store from {}", saved);
        } else {
            log.info("No saved vector store at {} yet. Run POST /api/ingest.", saved);
        }
        return store;
    }
}
