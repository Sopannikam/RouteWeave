package weave;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import java.time.Duration;
import weave.ai.AssistantController;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.utility.DockerImageName;
import weave.ai.PolicyRetriever;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@AutoConfigureMockMvc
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
    @Autowired MockMvc mvc;
    @Autowired AssistantController assistant;

    @Test void activeVersionOnlyAndNoApiKeyFallback() {
        var evidence=retriever.retrieve("luggage allowance");
        assertFalse(evidence.vectorSearch());
        assertFalse(evidence.sources().isEmpty());
        assertTrue(evidence.sources().stream().allMatch(s -> s.version().equals("2026-01")));
        assertTrue(evidence.sources().stream().anyMatch(s -> s.content().contains("15 kg")));
        assertTrue(retriever.retrieve("weather forecast").sources().isEmpty());
    }
    @Test void offlineAssistantHttpEndpointReturnsEvidence() throws Exception {
        mvc.perform(post("/api/assistant")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"luggage allowance\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mode").value("KEYWORD_EXCERPTS"))
            .andExpect(jsonPath("$.sources[0].version").value("2026-01"));
    }

    @Test void offlineAssistantStreamReturnsFallbackEvent() {
        var events=assistant.stream(new AssistantController.Question("luggage allowance"))
                .collectList().block(Duration.ofSeconds(5));
        assertNotNull(events);
        assertEquals(1,events.size());
        assertEquals("result",events.getFirst().event());
        assertTrue(events.getFirst().data().contains("KEYWORD_EXCERPTS"));
    }
}
