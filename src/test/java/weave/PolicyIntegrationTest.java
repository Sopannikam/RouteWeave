package weave;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.utility.DockerImageName;
import weave.ai.PolicyRetriever;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers(disabledWithoutDocker=true)
class PolicyIntegrationTest {
    @Container static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url",POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username",POSTGRES::getUsername);
        properties.add("spring.datasource.password",POSTGRES::getPassword);
    }
    @Autowired PolicyRetriever retriever;

    @Test void activeVersionOnlyAndNoApiKeyFallback() {
        var evidence=retriever.retrieve("luggage allowance");
        assertFalse(evidence.vectorSearch());
        assertFalse(evidence.sources().isEmpty());
        assertTrue(evidence.sources().stream().allMatch(s -> s.version().equals("2026-01")));
        assertTrue(evidence.sources().stream().anyMatch(s -> s.content().contains("15 kg")));
        assertTrue(retriever.retrieve("weather forecast").sources().isEmpty());
    }
}
