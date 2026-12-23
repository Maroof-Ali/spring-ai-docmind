package org.example.docmind.ingest;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Profile "pgvector" against a throwaway PostgreSQL + pgvector container (Testcontainers).
 * Needs Docker (Colima), no Gemini call: embeddings are local.
 *   ./mvnw test -Dgroups=docker
 * @ServiceConnection points the app's DataSource at the container, so the real database is not touched.
 */
@Tag("docker")
@Testcontainers
@SpringBootTest
@ActiveProfiles("pgvector")
@TestPropertySource(properties = {
        "DOCMIND_DB_PASSWORD=unused",                                  // the container's own login is used instead
        "docmind.vector-store.manifest=target/test-ingested-pgvector.json"})
class PgVectorStoreTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Autowired
    VectorStore vectorStore;

    @Autowired
    IngestService ingest;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void ingestAndSearchInPostgres() throws Exception {
        java.nio.file.Files.deleteIfExists(java.nio.file.Path.of("target/test-ingested-pgvector.json"));
        assertThat(vectorStore).isInstanceOf(PgVectorStore.class);

        var first = ingest.ingestAll();
        var second = ingest.ingestAll();

        assertThat(first.chunksAdded()).isPositive();
        assertThat(second.filesSkipped()).isEqualTo(first.filesRead());   // stable ids + manifest: no duplicates
        Integer rows = jdbc.queryForObject("select count(*) from vector_store", Integer.class);
        assertThat(rows).isEqualTo(first.chunksAdded());

        var hits = vectorStore.similaritySearch(SearchRequest.builder()
                .query("How much does a flat white cost?").topK(1).similarityThreshold(0.4).build());
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().getMetadata()).containsEntry(IngestService.SOURCE, "acme-opening-hours.pdf");
        assertThat(hits.getFirst().getScore()).isGreaterThan(0.4);
    }
}
